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

internal data class GuestOsImageSpec(
    val id: String,
    val title: String,
    val fileName: String,
    val downloadUrl: String,
    val checksumUrl: String,
    val minimumBytes: Long,
    val expectedBytes: Long,
    val description: String
)

/**
 * x86_64 installation media hosted by their upstream projects.
 *
 * Checksum manifests are fetched over HTTPS at download time and the matching
 * filename is selected from the manifest. We intentionally do not trust a
 * checksum copied from a third-party mirror or a stale hard-coded release.
 */
internal object GuestOsImageCatalog {
    val alpineVirtual = GuestOsImageSpec(
        id = "alpine_virt_3_25_1_x86_64",
        title = "Alpine Linux Virtual 3.25.1",
        fileName = "alpine-virt-3.25.1-x86_64.iso",
        downloadUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/x86_64/alpine-virt-3.25.1-x86_64.iso",
        checksumUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/x86_64/alpine-virt-3.25.1-x86_64.iso.sha256",
        minimumBytes = 68_000_000L,
        expectedBytes = 71_303_168L,
        description = "Bản Virtual cực nhẹ, khởi động vào console; không có desktop đồ họa."
    )

    val debian13Netinst = GuestOsImageSpec(
        id = "debian_13_8_netinst_amd64",
        title = "Debian 13.8 Netinst (x86_64)",
        fileName = "debian-13.8.0-amd64-netinst.iso",
        downloadUrl = "https://cdimage.debian.org/debian-cd/current/amd64/iso-cd/debian-13.8.0-amd64-netinst.iso",
        checksumUrl = "https://cdimage.debian.org/debian-cd/current/amd64/iso-cd/SHA256SUMS",
        minimumBytes = 650_000_000L,
        expectedBytes = 794_820_608L,
        description = "Bộ cài mạng gọn nhẹ; cần Internet trong máy ảo để tải các gói và môi trường desktop khi cài."
    )

    val ubuntu26Server = GuestOsImageSpec(
        id = "ubuntu_26_04_1_server_amd64",
        title = "Ubuntu Server 26.04.1 LTS (x86_64)",
        fileName = "ubuntu-26.04.1-live-server-amd64.iso",
        downloadUrl = "https://releases.ubuntu.com/26.04/ubuntu-26.04.1-live-server-amd64.iso",
        checksumUrl = "https://releases.ubuntu.com/26.04/SHA256SUMS",
        minimumBytes = 2_000_000_000L,
        expectedBytes = 3_000_000_000L,
        description = "Bản Server chính thức, giao diện dòng lệnh; phù hợp máy ảo ít RAM hơn bản Desktop."
    )

    val ubuntu26Desktop = GuestOsImageSpec(
        id = "ubuntu_26_04_1_desktop_amd64",
        title = "Ubuntu Desktop 26.04.1 LTS (x86_64)",
        fileName = "ubuntu-26.04.1-desktop-amd64.iso",
        downloadUrl = "https://releases.ubuntu.com/26.04/ubuntu-26.04.1-desktop-amd64.iso",
        checksumUrl = "https://releases.ubuntu.com/26.04/SHA256SUMS",
        minimumBytes = 5_000_000_000L,
        expectedBytes = 6_500_000_000L,
        description = "Bản Desktop có giao diện đồ họa; ISO khoảng 6 GB và cần nhiều RAM/dung lượng hơn."
    )

    val all: List<GuestOsImageSpec> = listOf(
        alpineVirtual,
        debian13Netinst,
        ubuntu26Server,
        ubuntu26Desktop
    )

    fun find(id: String): GuestOsImageSpec? = all.firstOrNull { it.id == id }

    fun require(id: String): GuestOsImageSpec =
        find(id) ?: throw IllegalArgumentException("Bộ cài Linux không nằm trong danh mục ORVEXA.")
}

/**
 * Downloads an official Linux ISO, resumes interrupted transfers, and verifies
 * the image against the upstream SHA-256 manifest before making it bootable.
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
            connectTimeout = 30_000
            readTimeout = 90_000
            useCaches = false
            setRequestProperty("User-Agent", "ORVEXA-VM Android")
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Accept", "application/octet-stream,*/*")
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

    fun fetchExpectedSha256(): String {
        val connection = openConnection(spec.checksumUrl)
        try {
            val response = connection.responseCode
            if (response != HttpURLConnection.HTTP_OK) {
                throw IOException("Không lấy được checksum từ máy chủ chính thức (HTTP $response).")
            }
            val manifest = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val hashPattern = Regex("([0-9a-fA-F]{64})")
            val matchingLine = manifest.lineSequence().firstOrNull { line ->
                line.contains(spec.fileName, ignoreCase = true) && hashPattern.containsMatchIn(line)
            }
            val hash = matchingLine?.let { hashPattern.find(it)?.groupValues?.get(1) }
                ?: if (spec.checksumUrl.endsWith(".sha256")) {
                    hashPattern.find(manifest)?.groupValues?.get(1)
                } else {
                    null
                }
            return hash ?: throw SecurityException(
                "Tệp checksum chính thức không có mục cho ${spec.fileName}; đã dừng để bảo vệ máy ảo."
            )
        } finally {
            connection.disconnect()
        }
    }

    val expectedSha256 = fetchExpectedSha256()
    val directory = File(context.filesDir, "os-images")
    if (!directory.exists() && !directory.mkdirs()) {
        throw IOException("Không thể tạo thư mục lưu bộ cài Linux.")
    }

    val target = File(directory, spec.fileName)
    val partial = File(directory, spec.fileName + ".part")

    if (target.isFile && target.length() >= spec.minimumBytes) {
        if (sha256(target).equals(expectedSha256, ignoreCase = true)) {
            onProgress(100)
            return target
        }
        if (!target.delete()) throw IOException("Không thể xóa bộ cài Linux cũ bị lỗi.")
    }

    val initialFree = StatFs(context.filesDir.absolutePath).availableBytes
    val estimatedRemaining = (spec.expectedBytes - partial.length()).coerceAtLeast(64L * 1024L * 1024L)
    if (initialFree < estimatedRemaining + 64L * 1024L * 1024L) {
        throw IOException(
            "Không đủ dung lượng trống. Cần khoảng " +
                ((estimatedRemaining + 64L * 1024L * 1024L) / (1024L * 1024L)) +
                " MB để tải hoặc tiếp tục bộ cài."
        )
    }

    var lastError: Exception? = null
    for (attempt in 0 until 5) {
        var connection: HttpURLConnection? = null
        try {
            var offset = if (partial.isFile) partial.length() else 0L
            connection = openConnection(spec.downloadUrl)
            if (offset > 0L) connection.setRequestProperty("Range", "bytes=$offset-")

            val response = connection.responseCode
            val append = response == HttpURLConnection.HTTP_PARTIAL
            if (response != HttpURLConnection.HTTP_OK && !append) {
                throw IOException("Máy chủ ${spec.title} trả về HTTP $response.")
            }

            val rangeMatch = Regex(
                """bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)""",
                RegexOption.IGNORE_CASE
            ).matchEntire(connection.getHeaderField("Content-Range").orEmpty().trim())

            if (append) {
                val rangeStart = rangeMatch?.groupValues?.getOrNull(1)?.toLongOrNull()
                    ?: throw IOException("Máy chủ trả về Content-Range không hợp lệ.")
                if (rangeStart != offset) {
                    throw IOException("Vị trí tải tiếp không khớp; sẽ thử lại an toàn.")
                }
            } else {
                // A server that ignores Range sends 200; restart instead of corrupting the ISO.
                offset = 0L
                if (partial.exists() && !partial.delete()) {
                    throw IOException("Không thể làm mới file tải tạm Linux.")
                }
            }

            val contentRangeTotal = rangeMatch?.groupValues?.getOrNull(3)
                ?.takeUnless { it == "*" }?.toLongOrNull()
            val contentLength = connection.contentLengthLong
            val totalBytes = contentRangeTotal
                ?: if (response == HttpURLConnection.HTTP_OK) contentLength else -1L

            if (totalBytes > 0L) {
                val freeNow = StatFs(context.filesDir.absolutePath).availableBytes
                val requiredNow = (totalBytes - offset).coerceAtLeast(0L) + 64L * 1024L * 1024L
                if (freeNow < requiredNow) {
                    throw IOException(
                        "Không đủ dung lượng để tải ${spec.title}. Cần thêm khoảng " +
                            (requiredNow / (1024L * 1024L)) + " MB."
                    )
                }
            }

            var downloaded = offset
            var lastProgress = -1
            fun reportProgress() {
                val denominator = totalBytes.takeIf { it > 0L } ?: spec.expectedBytes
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
                    "Tải ${spec.title} chưa đủ (${actualLength / (1024L * 1024L)} / " +
                        "${totalBytes / (1024L * 1024L)} MB). Phần đã tải vẫn được giữ để tiếp tục."
                )
            }
            if (actualLength < spec.minimumBytes) {
                throw IOException("ISO ${spec.title} tải về quá nhỏ.")
            }

            val actualSha256 = sha256(partial)
            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                partial.delete()
                throw SecurityException(
                    "SHA-256 ${spec.title} không khớp với máy chủ chính thức. File lỗi đã bị xóa."
                )
            }

            if (target.exists() && !target.delete()) {
                throw IOException("Không thể thay thế ISO Linux cũ.")
            }
            if (!partial.renameTo(target)) {
                throw IOException("Không thể lưu ISO Linux đã xác minh.")
            }
            onProgress(100)
            return target
        } catch (error: SecurityException) {
            throw error
        } catch (error: Exception) {
            lastError = error
            if (attempt < 4) {
                try {
                    Thread.sleep((1_000L shl attempt).coerceAtMost(12_000L))
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Tải ${spec.title} đã bị gián đoạn; có thể tiếp tục sau.", interrupted)
                }
            }
        } finally {
            connection?.disconnect()
        }
    }

    throw IOException(
        "Không thể tải xong ${spec.title}. ORVEXA giữ phần đã tải; nhấn TẠO MÁY lần nữa để tiếp tục.",
        lastError
    )
}
