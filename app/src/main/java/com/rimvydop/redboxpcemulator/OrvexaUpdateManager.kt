package com.rimvydop.redboxpcemulator

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal data class OrvexaUpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val minimumSupportedVersionCode: Int,
    val apkFileName: String,
    val apkUrl: String,
    val sha256: String,
    val releaseNotes: String,
    val releasePage: String
)

internal object OrvexaUpdateManager {
    private const val RELEASE_API =
        "https://api.github.com/repos/dev-nero-vn/Orvexa-VM/releases/latest"
    private const val USER_AGENT = "ORVEXA-VM-UpdateClient"

    /** Returns a mandatory update only when a published release requires this install to upgrade. */
    fun checkForRequiredUpdate(context: Context): OrvexaUpdateInfo? {
        val release = getJson(RELEASE_API)
        if (release.optBoolean("draft", false) || release.optBoolean("prerelease", false)) {
            return null
        }

        val assets = release.optJSONArray("assets") ?: return null
        var manifestUrl: String? = null
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            if (asset.optString("name") == "orvexa-update.json") {
                manifestUrl = asset.optString("browser_download_url").takeIf { it.startsWith("https://") }
                break
            }
        }
        val updateUrl = manifestUrl ?: return null
        val metadata = getJson(updateUrl)

        val versionName = metadata.optString("versionName").trim()
        val versionCode = metadata.optInt("versionCode", 0)
        val minimumSupported = metadata.optInt("minimumSupportedVersionCode", versionCode)
        val apkFileName = metadata.optString("apkFileName").trim()
        val sha256 = metadata.optString("sha256").trim().lowercase()
        val releaseNotes = release.optString("body").take(6000)
        val releasePage = release.optString("html_url")

        if (versionName.isBlank() || versionCode <= 0 || minimumSupported <= 0 ||
            apkFileName.isBlank() || !apkFileName.endsWith(".apk", ignoreCase = true) ||
            !sha256.matches(Regex("[a-f0-9]{64}"))
        ) {
            throw IOException("Thông tin bản phát hành ORVEXA không đầy đủ hoặc không hợp lệ.")
        }

        val apkUrl = (0 until assets.length()).asSequence()
            .mapNotNull { assets.optJSONObject(it) }
            .firstOrNull { it.optString("name") == apkFileName }
            ?.optString("browser_download_url")
            ?.takeIf { it.startsWith("https://") }
            ?: throw IOException("Bản phát hành mới không có APK đúng tên: $apkFileName")

        val currentVersionCode = currentVersionCode(context)
        if (currentVersionCode >= minimumSupported && currentVersionCode >= versionCode) {
            return null
        }

        return OrvexaUpdateInfo(
            versionName = versionName,
            versionCode = versionCode,
            minimumSupportedVersionCode = minimumSupported,
            apkFileName = apkFileName,
            apkUrl = apkUrl,
            sha256 = sha256,
            releaseNotes = releaseNotes,
            releasePage = releasePage
        )
    }

    fun downloadAndVerify(
        context: Context,
        update: OrvexaUpdateInfo,
        onProgress: (Int) -> Unit = {}
    ): File {
        val folder = File(context.cacheDir, "updates")
        if (!folder.exists() && !folder.mkdirs()) {
            throw IOException("Không thể tạo thư mục cập nhật.")
        }
        val target = File(folder, update.apkFileName)
        val partial = File(folder, update.apkFileName + ".part")
        if (target.isFile && sha256(target) == update.sha256) {
            onProgress(100)
            return target
        }
        if (target.exists()) target.delete()

        var lastError: Exception? = null
        for (attempt in 0 until 4) {
            var connection: HttpURLConnection? = null
            try {
                val offset = if (partial.isFile) partial.length() else 0L
                connection = (URL(update.apkUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept-Encoding", "identity")
                    if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
                }

                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                    throw IOException("Máy chủ cập nhật trả về HTTP $code.")
                }
                val append = code == HttpURLConnection.HTTP_PARTIAL
                if (append) {
                    val header = connection.getHeaderField("Content-Range").orEmpty()
                    val match = Regex("""bytes\s+(\d+)-\d+/(\d+|\*)""").matchEntire(header.trim())
                    val start = match?.groupValues?.getOrNull(1)?.toLongOrNull()
                        ?: throw IOException("Máy chủ trả về dải tải cập nhật không hợp lệ.")
                    if (start != offset) throw IOException("Vị trí tải tiếp APK không khớp.")
                }

                val total = if (append) {
                    connection.getHeaderField("Content-Range")?.substringAfterLast("/")?.toLongOrNull()
                        ?: -1L
                } else connection.contentLengthLong

                connection.inputStream.buffered(256 * 1024).use { input ->
                    java.io.FileOutputStream(partial, append).buffered(256 * 1024).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var downloaded = offset
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0L) {
                                onProgress(((downloaded * 100L) / total).toInt().coerceIn(0, 99))
                            }
                        }
                        output.flush()
                        outputFileSync(partial)
                    }
                }

                if (total > 0L && partial.length() != total) {
                    throw IOException("Tải APK chưa hoàn tất; phần đã tải được giữ lại để tiếp tục.")
                }
                if (sha256(partial) != update.sha256) {
                    partial.delete()
                    throw SecurityException("SHA-256 APK không khớp. File cập nhật lỗi đã bị loại bỏ.")
                }
                if (target.exists()) target.delete()
                if (!partial.renameTo(target)) throw IOException("Không thể lưu APK cập nhật đã xác minh.")
                onProgress(100)
                return target
            } catch (error: SecurityException) {
                throw error
            } catch (error: Exception) {
                lastError = error
                if (attempt < 3) {
                    try {
                        Thread.sleep((1_000L shl attempt).coerceAtMost(8_000L))
                    } catch (interrupted: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw IOException("Tải cập nhật bị gián đoạn; có thể tiếp tục lần sau.", interrupted)
                    }
                }
            } finally {
                connection?.disconnect()
            }
        }
        throw IOException("Không thể tải bản cập nhật. ORVEXA giữ lại phần APK đã tải để thử tiếp.", lastError)
    }

    fun installOrRequestPermission(context: Context, apk: File): Boolean {
        if (!apk.isFile || apk.length() == 0L) throw IOException("Không tìm thấy APK cập nhật.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.packageName)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
            return false
        }

        val contentUri = FileProvider.getUriForFile(
            context,
            context.packageName + ".fileprovider",
            apk
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }

    private fun currentVersionCode(context: Context): Int {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            info.versionCode
        }
    }

    private fun getJson(url: String): JSONObject {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            }
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw IOException("Kiểm tra cập nhật thất bại (HTTP $status).")
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return JSONObject(body)
        } finally {
            connection?.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1024 * 1024).use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun outputFileSync(file: File) {
        java.io.RandomAccessFile(file, "rw").use { it.fd.sync() }
    }
}
