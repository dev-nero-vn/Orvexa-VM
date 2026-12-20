package com.rimvydop.redboxpcemulator

import android.content.Context
import android.os.StatFs
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal data class GuestOsImageSpec(
    val id: String,
    val title: String,
    val fileName: String,
    val downloadUrl: String,
    val checksumUrl: String,
    val minimumBytes: Long,
    val expectedBytes: Long
)

internal object GuestOsImageCatalog {
    val alpineVirtual = GuestOsImageSpec(
        id = "alpine_virt_3_25_1_x86_64",
        title = "Alpine Linux Virtual 3.25.1",
        fileName = "alpine-virt-3.25.1-x86_64.iso",
        downloadUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/x86_64/alpine-virt-3.25.1-x86_64.iso",
        checksumUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/x86_64/alpine-virt-3.25.1-x86_64.iso.sha256",
        minimumBytes = 68_000_000L,
        expectedBytes = 71_303_168L
    )
}

/**
 * Downloads an official Linux ISO, resumes interrupted transfers, and verifies
 * the complete file against the publisher's SHA-256 sidecar over HTTPS.
 */
internal fun ensureGuestOsIso(
    context: Context,
    spec: GuestOsImageSpec,
    onProgress: (Int) -> Unit = {}
): File {
    fun openConnection(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 60_000
            useCaches = false
            setRequestProperty("User-Agent", "ORVEXA-VM Android")
            setRequestProperty("Accept-Encoding", "identity")
        }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1024 * 1024).use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    val checksumConnection = openConnection(spec.checksumUrl)
    val expectedSha256 = try {
        val code = checksumConnection.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            throw java.io.IOException("Máy chủ Alpine không cung cấp SHA-256 (HTTP $code).")
        }
        val checksumText = checksumConnection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        Regex("([0-9a-fA-F]{64})").find(checksumText)?.groupValues?.get(1)
            ?: throw SecurityException("File SHA-256 của Alpine không đúng định dạng.")
    } finally {
        checksumConnection.disconnect()
    }

    val directory = File(context.filesDir, "os-images")
    if (!directory.exists() && !directory.mkdirs()) {
        throw java.io.IOException("Không thể tạo thư mục lưu bộ cài Linux.")
    }
    val target = File(directory, spec.fileName)
    val partial = File(directory, spec.fileName + ".part")

    if (target.isFile && target.length() >= spec.minimumBytes) {
        if (sha256(target).equals(expectedSha256, ignoreCase = true)) {
            onProgress(100)
            return target
        }
        if (!target.delete()) throw java.io.IOException("Không thể xóa bộ cài Linux cũ bị lỗi.")
    }

    val freeBytes = StatFs(context.filesDir.absolutePath).availableBytes
    val requiredBytes = (spec.expectedBytes - partial.length()).coerceAtLeast(8L * 1024L * 1024L)
    if (freeBytes < requiredBytes) {
        throw java.io.IOException(
            "Không đủ dung lượng trống. Cần thêm khoảng " +
                (requiredBytes / (1024L * 1024L)) + " MB để tải Alpine Linux."
        )
    }

    var lastError: Exception? = null
    for (attempt in 0 until 4) {
        var connection: HttpURLConnection? = null
        try {
            var offset = if (partial.isFile) partial.length() else 0L
            connection = openConnection(spec.downloadUrl)
            if (offset > 0L) connection.setRequestProperty("Range", "bytes=$offset-")

            val response = connection.responseCode
            val append = response == HttpURLConnection.HTTP_PARTIAL
            if (response != HttpURLConnection.HTTP_OK && !append) {
                throw java.io.IOException("Máy chủ Alpine trả về HTTP $response.")
            }

            if (append) {
                val contentRange = connection.getHeaderField("Content-Range").orEmpty()
                val rangeStartText = contentRange.removePrefix("bytes ").substringBefore("-")
                val rangeStart = rangeStartText.toLongOrNull()
                    ?: throw java.io.IOException("Máy chủ trả về Content-Range không hợp lệ.")
                if (rangeStart != offset) {
                    throw java.io.IOException("Vị trí tải tiếp không khớp; sẽ thử tải lại.")
                }
            } else {
                offset = 0L
                if (partial.exists() && !partial.delete()) {
                    throw java.io.IOException("Không thể làm mới file tải tạm Alpine.")
                }
            }

            var downloaded = offset
            onProgress(((downloaded * 100L) / spec.expectedBytes).toInt().coerceIn(0, 99))

            connection.inputStream.buffered(1024 * 1024).use { input ->
                FileOutputStream(partial, append).buffered(1024 * 1024).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        onProgress(((downloaded * 100L) / spec.expectedBytes).toInt().coerceIn(0, 99))
                    }
                    output.flush()
                }
            }

            val actualLength = partial.length()
            if (actualLength != spec.expectedBytes) {
                throw EOFException(
                    "Tải Alpine chưa đủ (" +
                        (actualLength / (1024L * 1024L)) + " / " +
                        (spec.expectedBytes / (1024L * 1024L)) +
                        " MB). Phần đã tải vẫn được giữ để tiếp tục."
                )
            }
            if (actualLength < spec.minimumBytes) {
                throw java.io.IOException("ISO Alpine tải về quá nhỏ.")
            }

            val actualSha256 = sha256(partial)
            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                partial.delete()
                throw SecurityException("SHA-256 Alpine không khớp. File lỗi đã bị xóa.")
            }

            if (target.exists() && !target.delete()) {
                throw java.io.IOException("Không thể thay thế ISO Linux cũ.")
            }
            if (!partial.renameTo(target)) {
                throw java.io.IOException("Không thể lưu ISO Linux đã xác minh.")
            }
            onProgress(100)
            return target
        } catch (error: SecurityException) {
            throw error
        } catch (error: Exception) {
            lastError = error
            if (attempt < 3) {
                try {
                    Thread.sleep(1_000L * (attempt + 1))
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw java.io.IOException("Tải Alpine đã bị gián đoạn; có thể tiếp tục sau.", interrupted)
                }
            }
        } finally {
            connection?.disconnect()
        }
    }

    throw java.io.IOException(
        "Không thể tải xong Alpine Linux. ORVEXA giữ phần đã tải; nhấn TẠO MÁY lần nữa để tiếp tục.",
        lastError
    )
}
