package com.rimvydop.redboxpcemulator

import android.content.Context
import android.os.StatFs
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Properties

internal data class WindowsGuestImageSpec(
    val id: String,
    val title: String,
    val fileName: String,
    val microsoftDownloadPage: String,
    val expectedSha256: String,
    val description: String
)

/**
 * Windows 11 26H2 x64, English International.
 *
 * Microsoft generates short-lived CDN URLs on its official software-download
 * page, so ORVEXA opens that page in an embedded WebView and only accepts the
 * HTTPS download URL emitted by the page's download action.
 */
internal object WindowsGuestImageCatalog {
    val windows11_26h2 = WindowsGuestImageSpec(
        id = "windows_11_26h2_x64_en_intl",
        title = "Windows 11 2026 Update (26H2) • x64 • English International",
        fileName = "Windows11-26H2-EnglishInternational-x64.iso",
        microsoftDownloadPage = "https://www.microsoft.com/en-us/software-download/windows11",
        // SHA-256 published in Microsoft's Windows 11 26H2 ISO verification table.
        expectedSha256 = "7e3f373bd3c2321b5d5125dfcf718dfbf1a0abc50a267118669951890df98a5d",
        description = "Bộ cài nhiều phiên bản do Microsoft phát hành. Cần giấy phép Windows hợp lệ để kích hoạt; ORVEXA không kèm khóa bản quyền."
    )
}

internal fun isMicrosoftWindowsIsoUrl(rawUrl: String): Boolean {
    val parsed = runCatching { URL(rawUrl) }.getOrNull() ?: return false
    val host = parsed.host.lowercase(java.util.Locale.ROOT)
    return parsed.protocol.equals("https", ignoreCase = true) &&
        (host == "microsoft.com" || host.endsWith(".microsoft.com"))
}

/**
 * Downloads a user-triggered Microsoft ISO URL. The temporary URL itself is
 * never stored in the app catalog; partial data is resumed only for the same
 * signed URL and every completed image must match Microsoft's published hash.
 */
internal fun ensureWindowsGuestIso(
    context: Context,
    rawUrl: String,
    onProgress: (Int) -> Unit = {}
): File {
    val spec = WindowsGuestImageCatalog.windows11_26h2
    if (!isMicrosoftWindowsIsoUrl(rawUrl)) {
        throw SecurityException("Liên kết ISO không đến từ máy chủ HTTPS của Microsoft.")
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

    fun sha256Text(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    val directory = File(context.filesDir, "os-images")
    if (!directory.exists() && !directory.mkdirs()) {
        throw IOException("Không thể tạo thư mục lưu bộ cài Windows.")
    }

    val target = File(directory, spec.fileName)
    val partial = File(directory, spec.fileName + ".part")
    val metadataFile = File(directory, spec.fileName + ".part.properties")
    val requestedUrlDigest = sha256Text(rawUrl)

    if (target.isFile && target.length() > 1_000_000_000L) {
        if (sha256(target).equals(spec.expectedSha256, ignoreCase = true)) {
            onProgress(100)
            return target
        }
        if (!target.delete()) throw IOException("Không thể xóa ISO Windows cũ bị lỗi.")
    }

    val metadata = Properties()
    if (metadataFile.isFile) {
        runCatching { metadataFile.inputStream().use { metadata.load(it) } }
    }
    if (metadata.getProperty("urlSha256") != requestedUrlDigest) {
        partial.delete()
        metadata.clear()
        metadata.setProperty("urlSha256", requestedUrlDigest)
        runCatching { metadataFile.outputStream().use { metadata.store(it, "ORVEXA temporary Windows link identity") } }
    }

    val estimatedRemaining = (7_000_000_000L - partial.length()).coerceAtLeast(128L * 1024L * 1024L)
    val initialFree = StatFs(context.filesDir.absolutePath).availableBytes
    if (initialFree < estimatedRemaining + 128L * 1024L * 1024L) {
        throw IOException(
            "Không đủ dung lượng trống để tải Windows 11. Cần khoảng " +
                ((estimatedRemaining + 128L * 1024L * 1024L) / (1024L * 1024L)) + " MB."
        )
    }

    var lastError: Exception? = null
    for (attempt in 0 until 4) {
        var connection: HttpURLConnection? = null
        try {
            var offset = if (partial.isFile) partial.length() else 0L
            connection = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 30_000
                readTimeout = 120_000
                useCaches = false
                setRequestProperty("User-Agent", "ORVEXA-VM Android")
                setRequestProperty("Referer", spec.microsoftDownloadPage)
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Accept", "application/octet-stream,*/*")
                if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
            }

            val response = connection.responseCode
            if (response == 416 && partial.isFile &&
                partial.length() > 1_000_000_000L &&
                sha256(partial).equals(spec.expectedSha256, ignoreCase = true)
            ) {
                if (target.exists()) target.delete()
                if (!partial.renameTo(target)) throw IOException("Không thể lưu ISO Windows đã xác minh.")
                metadataFile.delete()
                onProgress(100)
                return target
            }

            val append = response == HttpURLConnection.HTTP_PARTIAL
            if (response != HttpURLConnection.HTTP_OK && !append) {
                throw IOException(
                    "Máy chủ Microsoft không còn chấp nhận liên kết tải (HTTP $response). " +
                        "Hãy mở lại trang Microsoft để lấy liên kết mới."
                )
            }

            val rangeMatch = Regex(
                """bytes\s+(\d+)-(\d+)/(\d+|\*)""",
                RegexOption.IGNORE_CASE
            ).matchEntire(connection.getHeaderField("Content-Range").orEmpty().trim())

            if (append) {
                val rangeStart = rangeMatch?.groupValues?.getOrNull(1)?.toLongOrNull()
                    ?: throw IOException("Microsoft trả về Content-Range không hợp lệ.")
                if (rangeStart != offset) {
                    throw IOException("Vị trí tải tiếp không khớp; sẽ thử lại an toàn.")
                }
            } else {
                offset = 0L
                if (partial.exists() && !partial.delete()) {
                    throw IOException("Không thể làm mới file tải tạm Windows.")
                }
            }

            val contentRangeTotal = rangeMatch?.groupValues?.getOrNull(3)
                ?.takeUnless { it == "*" }?.toLongOrNull()
            val contentLength = connection.contentLengthLong
            val totalBytes = contentRangeTotal
                ?: if (response == HttpURLConnection.HTTP_OK) contentLength else -1L

            if (totalBytes > 12_000_000_000L) {
                throw IOException("Kích thước ISO vượt giới hạn kiểm tra an toàn của ORVEXA.")
            }
            if (totalBytes > 0L) {
                val freeNow = StatFs(context.filesDir.absolutePath).availableBytes
                val required = (totalBytes - offset).coerceAtLeast(0L) + 128L * 1024L * 1024L
                if (freeNow < required) {
                    throw IOException(
                        "Không đủ dung lượng để tải Windows 11. Cần thêm khoảng " +
                            (required / (1024L * 1024L)) + " MB."
                    )
                }
            }

            var downloaded = offset
            var lastProgress = -1
            fun reportProgress() {
                val denominator = totalBytes.takeIf { it > 0L } ?: 7_000_000_000L
                val progress = ((downloaded * 100L) / denominator).toInt().coerceIn(0, 99)
                if (progress != lastProgress) {
                    lastProgress = progress
                    onProgress(progress)
                }
            }
            reportProgress()

            connection.inputStream.buffered(1024 * 1024).use { input ->
                FileOutputStream(partial, append).buffered(1024 * 1024).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        reportProgress()
                    }
                    output.flush()
                }
            }

            val actualLength = partial.length()
            if (totalBytes > 0L && actualLength != totalBytes) {
                throw EOFException(
                    "Tải Windows chưa đủ (${actualLength / (1024L * 1024L)} / " +
                        "${totalBytes / (1024L * 1024L)} MB). ORVEXA giữ phần đã tải."
                )
            }
            if (actualLength < 1_000_000_000L) {
                throw IOException("File tải về quá nhỏ để là bộ cài Windows 11.")
            }

            val actualHash = sha256(partial)
            if (!actualHash.equals(spec.expectedSha256, ignoreCase = true)) {
                partial.delete()
                metadataFile.delete()
                throw SecurityException(
                    "SHA-256 không khớp với Windows 11 26H2 English International do Microsoft công bố. File đã bị xóa."
                )
            }

            if (target.exists() && !target.delete()) {
                throw IOException("Không thể thay thế ISO Windows cũ.")
            }
            if (!partial.renameTo(target)) {
                throw IOException("Không thể lưu ISO Windows đã xác minh.")
            }
            metadataFile.delete()
            onProgress(100)
            return target
        } catch (error: SecurityException) {
            throw error
        } catch (error: Exception) {
            lastError = error
            if (attempt < 3) {
                try {
                    Thread.sleep((1_500L shl attempt).coerceAtMost(10_000L))
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Tải Windows bị gián đoạn; phần đã tải vẫn được giữ lại.", interrupted)
                }
            }
        } finally {
            connection?.disconnect()
        }
    }

    throw IOException(
        "Không tải xong ISO Windows. Liên kết Microsoft có thể đã hết hạn; mở lại trang Microsoft rồi nhấn tải lần nữa.",
        lastError
    )
}
