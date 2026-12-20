package com.rimvydop.redboxpcemulator

import android.content.Intent
import android.provider.OpenableColumns
import android.system.Os
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Slider
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import com.rimvydop.redboxpcemulator.ui.theme.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.PaddingValues
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

import java.io.File


/**
 * Downloads and verifies the official Android-x86 9.0-r2 x86_64 live ISO.
 * The ISO is cached in app-private storage so later Android VMs can reuse it.
 */
private fun ensureAndroidGuestIso(
    context: android.content.Context,
    imageId: String,
    onProgress: (Int) -> Unit = {}
): File {
    val imageSpec = AndroidGuestImageCatalog.require(imageId)
    val expectedSha256 = imageSpec.sha256
    val url = imageSpec.downloadUrl
    val minimumIsoBytes = imageSpec.minimumBytes
    val estimatedRequiredBytes = imageSpec.estimatedBytes
    val directory = File(context.filesDir, "os-images")
    if (!directory.exists() && !directory.mkdirs()) {
        throw java.io.IOException("Không thể tạo thư mục lưu bộ cài Android.")
    }

    val target = File(directory, imageSpec.fileName)
    val partial = File(directory, target.name + ".part")
    val metadataFile = File(directory, target.name + ".part.properties")

    fun sha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1024 * 1024).use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    fun moveVerifiedFile(): File {
        if (target.exists() && !target.delete()) {
            throw java.io.IOException("Không thể thay thế bộ cài Android cũ.")
        }
        if (!partial.renameTo(target)) {
            throw java.io.IOException("Không thể lưu bộ cài Android đã xác minh.")
        }
        metadataFile.delete()
        onProgress(100)
        return target
    }

    if (target.isFile && target.length() >= minimumIsoBytes) {
        if (sha256(target).equals(expectedSha256, ignoreCase = true)) {
            onProgress(100)
            return target
        }
        if (!target.delete()) {
            throw java.io.IOException("Bộ cài Android cũ bị lỗi và không thể xóa.")
        }
    }

    val metadata = java.util.Properties()
    if (metadataFile.isFile) {
        try {
            metadataFile.inputStream().use { metadata.load(it) }
        } catch (_: Exception) {
            metadataFile.delete()
            metadata.clear()
        }
    }

    // Preserve partial bytes between retries and app launches.
    val availableBytes = android.os.StatFs(context.filesDir.absolutePath).availableBytes
    val requiredRemaining = (estimatedRequiredBytes - partial.length()).coerceAtLeast(64L * 1024L * 1024L)
    if (availableBytes < requiredRemaining) {
        throw java.io.IOException(
            "Không đủ dung lượng trống. Cần khoảng " +
                (requiredRemaining / (1024L * 1024L)) + " MB để tải tiếp bộ cài."
        )
    }

    var lastError: Exception? = null
    for (attempt in 0 until 6) {
        var connection: java.net.HttpURLConnection? = null
        try {
            val offset = if (partial.isFile) partial.length() else 0L
            connection = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 60_000
                useCaches = false
                setRequestProperty("User-Agent", "ORVEXA-VM Android")
                setRequestProperty("Accept", "application/octet-stream,*/*")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Connection", "keep-alive")
                if (offset > 0L) {
                    setRequestProperty("Range", "bytes=" + offset + "-")
                    val savedEtag = metadata.getProperty("etag").orEmpty()
                    val savedLastModified = metadata.getProperty("lastModified").orEmpty()
                    when {
                        savedEtag.isNotBlank() -> setRequestProperty("If-Range", savedEtag)
                        savedLastModified.isNotBlank() -> setRequestProperty("If-Range", savedLastModified)
                    }
                }
            }

            val response = connection.responseCode
            if (response == 416) {
                if (partial.isFile && partial.length() >= minimumIsoBytes &&
                    sha256(partial).equals(expectedSha256, ignoreCase = true)
                ) {
                    return moveVerifiedFile()
                }
                partial.delete()
                metadataFile.delete()
                metadata.clear()
                throw java.io.IOException("Máy chủ từ chối tải tiếp; ORVEXA sẽ thử tải lại.")
            }
            if (response != java.net.HttpURLConnection.HTTP_OK &&
                response != java.net.HttpURLConnection.HTTP_PARTIAL
            ) {
                throw java.io.IOException("Máy chủ tải " + imageSpec.title + " trả về HTTP " + response + ".")
            }

            val contentRange = connection.getHeaderField("Content-Range").orEmpty()
            val rangeMatch = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
                .matchEntire(contentRange.trim())
            val append = response == java.net.HttpURLConnection.HTTP_PARTIAL

            if (append) {
                val rangeStart = rangeMatch?.groupValues?.getOrNull(1)?.toLongOrNull()
                    ?: throw java.io.IOException("Máy chủ trả về dải tải không hợp lệ.")
                if (rangeStart != offset) {
                    throw java.io.IOException("Vị trí tải tiếp không khớp; cần thử lại.")
                }
            }

            // A server that ignores Range returns 200; truncate rather than corrupting the ISO.
            val writeOffset = if (append) offset else 0L
            val contentRangeTotal = rangeMatch?.groupValues?.getOrNull(3)
                ?.takeUnless { it == "*" }?.toLongOrNull()
            val contentLength = connection.contentLengthLong
            val totalBytes = contentRangeTotal
                ?: if (response == java.net.HttpURLConnection.HTTP_OK) contentLength else -1L

            if (totalBytes > 0L) {
                val freeNow = android.os.StatFs(context.filesDir.absolutePath).availableBytes
                val remainingNow = (totalBytes - writeOffset).coerceAtLeast(0L) + 32L * 1024L * 1024L
                if (freeNow < remainingNow) {
                    throw java.io.IOException(
                        "Không đủ dung lượng để tải tiếp. Còn cần khoảng " +
                            (remainingNow / (1024L * 1024L)) + " MB."
                    )
                }
            }

            val responseEtag = connection.getHeaderField("ETag").orEmpty()
            val responseLastModified = connection.getHeaderField("Last-Modified").orEmpty()
            if (responseEtag.isNotBlank()) metadata.setProperty("etag", responseEtag)
            if (responseLastModified.isNotBlank()) metadata.setProperty("lastModified", responseLastModified)
            if (totalBytes > 0L) metadata.setProperty("totalBytes", totalBytes.toString())
            try {
                metadataFile.outputStream().use { metadata.store(it, "ORVEXA resumable " + imageSpec.title + " download") }
            } catch (_: Exception) {
                // SHA-256 still protects the final file if metadata cannot be persisted.
            }

            val digest = java.security.MessageDigest.getInstance("SHA-256")
            if (append && writeOffset > 0L) {
                partial.inputStream().buffered(1024 * 1024).use { existing ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val read = existing.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                    }
                }
            }

            var downloaded = writeOffset
            var lastReportedProgress = -1
            onProgress(
                if (totalBytes > 0L) ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                else 0
            )

            connection.inputStream.buffered(1024 * 1024).use { input ->
                java.io.FileOutputStream(partial, append).buffered(1024 * 1024).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read

                        if (totalBytes > 0L) {
                            val progress = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                            if (progress != lastReportedProgress) {
                                lastReportedProgress = progress
                                onProgress(progress)
                            }
                        }
                    }
                    output.flush()
                }
            }

            if (totalBytes > 0L && downloaded != totalBytes) {
                throw java.io.EOFException(
                    "Kết nối kết thúc sớm (" +
                        (downloaded / (1024L * 1024L)) + " / " +
                        (totalBytes / (1024L * 1024L)) +
                        " MB). Đang giữ phần đã tải để tiếp tục."
                )
            }
            if (downloaded < minimumIsoBytes) {
                throw java.io.IOException("Máy chủ gửi về bộ cài không đầy đủ (" + downloaded + " bytes).")
            }

            val actualSha256 = digest.digest().joinToString("") { byte -> "%02x".format(byte) }
            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                partial.delete()
                metadataFile.delete()
                throw SecurityException("SHA-256 không khớp. File lỗi đã được xóa để tránh khởi động máy ảo hỏng.")
            }

            return moveVerifiedFile()
        } catch (error: SecurityException) {
            throw error
        } catch (error: Exception) {
            lastError = error
            if (attempt < 5) {
                // Retry with exponential backoff, resuming through HTTP Range.
                try {
                    Thread.sleep((1_000L shl attempt).coerceAtMost(15_000L))
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw java.io.IOException("Tải Android đã bị gián đoạn. Phần đã tải vẫn được giữ lại.", interrupted)
                }
            }
        } finally {
            connection?.disconnect()
        }
    }

    throw java.io.IOException(
        "Không thể tải xong " + imageSpec.title + " sau nhiều lần thử. ORVEXA đã giữ file tạm; nhấn Tạo máy lần nữa để tiếp tục tải.",
        lastError
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateVMScreen(
    initialVmDraft: VMModel? = null,
    onBack: () -> Unit,
    onVMCreated: (VMModel) -> Unit
) {
    var vmName by remember { mutableStateOf("ORVEXA Android") }
    var architecture by remember { mutableStateOf("x86_64") }
    var ram by remember { mutableStateOf("1536 MB") }
    var cpuCores by remember { mutableStateOf("2 cores") }

    // Performance tuning
    var performancePreset by remember { mutableStateOf("Compatibility") }
    var cpuModel by remember { mutableStateOf("qemu64") }
    var cpuFlags by remember { mutableStateOf("") }
    var tcgCache by remember { mutableStateOf("128 MB") }
    var multiThreadedTcg by remember { mutableStateOf(true) }
    var machineType by remember { mutableStateOf("pc") }
    var diskInterface by remember { mutableStateOf("IDE") }
    var displayAdapter by remember { mutableStateOf("Standard VGA") }
    var threeDAcceleration by remember { mutableStateOf(false) }
    var graphicsEngine by remember { mutableStateOf("RGE") }

    // v1.5.0 Hardware & Optimization options
    var displayResolution by remember { mutableStateOf("Auto") }
    var vramMb by remember { mutableStateOf(32) }
    var diskCacheMode by remember { mutableStateOf("Writeback") }
    var bootMenu by remember { mutableStateOf(false) }
    var virtioBalloon by remember { mutableStateOf(false) }
    var usbDriveImage by remember { mutableStateOf("") }
    var usbDriveImageName by remember { mutableStateOf("") }

    // RedBox blank disk creator.
    var showCreateDiskDialog by remember { mutableStateOf(false) }
    var showCpuOptions by remember { mutableStateOf(false) }
    var showRamOptions by remember { mutableStateOf(false) }
    var showMachineOptions by remember { mutableStateOf(false) }
    var newDiskName by remember { mutableStateOf("OrvexaDisk.img") }
    var newDiskSizeGb by remember { mutableStateOf(32) }

    // Network
    var networkEnabled by remember { mutableStateOf(true) }
    var networkAdapter by remember { mutableStateOf("Realtek RTL8139") }
    var networkMode by remember { mutableStateOf("User (NAT)") }
    var qemuParams by remember { mutableStateOf("") }
    var biosDate by remember { mutableStateOf("Default") }
    var soundCard by remember { mutableStateOf("Intel HDA") }
    var audioBackend by remember { mutableStateOf("Default") }
    var bootPriority by remember { mutableStateOf("CD/DVD ISO First") }
    var firmwareMode by remember { mutableStateOf("UEFI (EDK2)") }
    var highPriority by remember { mutableStateOf(true) }

    // v1.4.2 Performance & Control options (safe crash-free defaults)
    var usbController by remember { mutableStateOf("UHCI") }
    var pointerMode by remember { mutableStateOf("Tablet") }
    var disableHpet by remember { mutableStateOf(true) }
    var virtioIoThread by remember { mutableStateOf(false) }
    var bigCorePinning by remember { mutableStateOf(true) }
    var portForwards by remember { mutableStateOf("") }
    var selectedPresetId by remember { mutableStateOf<String?>( "android_x86_64_9" ) }

    var diskImage by remember { mutableStateOf("") }
    var diskImageName by remember { mutableStateOf("") }
    var isoImage by remember { mutableStateOf("") }
    var isoImageName by remember { mutableStateOf("") }
    var driverIsoImage by remember { mutableStateOf("") }
    var driverIsoImageName by remember { mutableStateOf("") }
    var sharedDiskImage by remember { mutableStateOf("") }
    var sharedDiskImageName by remember { mutableStateOf("") }
    var sharedFolderEnabled by remember { mutableStateOf(false) }
    var sharedFolderLastFileName by remember { mutableStateOf("") }

    var architectureMenu by remember { mutableStateOf(false) }
    var ramMenu by remember { mutableStateOf(false) }
    var cpuMenu by remember { mutableStateOf(false) }
    var performancePresetMenu by remember { mutableStateOf(false) }
    var cpuModelMenu by remember { mutableStateOf(false) }
    var tcgCacheMenu by remember { mutableStateOf(false) }
    var machineTypeMenu by remember { mutableStateOf(false) }
    var diskInterfaceMenu by remember { mutableStateOf(false) }
    var displayAdapterMenu by remember { mutableStateOf(false) }
    var graphicsEngineMenu by remember { mutableStateOf(false) }
    var networkAdapterMenu by remember { mutableStateOf(false) }
    var networkModeMenu by remember { mutableStateOf(false) }

    val context = androidx.compose.ui.platform.LocalContext.current
    val ioScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    var createStep by remember { mutableStateOf(0) }
    var selectedOs by remember { mutableStateOf("Android") }
    var selectedLinuxImageId by remember { mutableStateOf(GuestOsImageCatalog.alpineVirtual.id) }
    var showWindowsIsoWebView by remember { mutableStateOf(false) }
    var storageBusyMessage by remember { mutableStateOf<String?>(null) }
    var creationProgressPercent by remember { mutableStateOf<Int?>(null) }
    var showIosInfoDialog by remember { mutableStateOf(false) }

    // AI output is only a draft. Hydrate the real creation form; do not persist
    // or claim the VM exists until media and a real virtual disk are prepared.
    LaunchedEffect(initialVmDraft?.name) {
        val draft = initialVmDraft ?: return@LaunchedEffect
        val draftName = draft.name.lowercase(java.util.Locale.ROOT)
        selectedOs = when {
            "android" in draftName -> "Android"
            "linux" in draftName || "ubuntu" in draftName || "debian" in draftName -> "Linux"
            else -> "Windows"
        }
        selectedLinuxImageId = when {
            "ubuntu" in draftName -> GuestOsImageCatalog.ubuntu26Server.id
            "debian" in draftName -> GuestOsImageCatalog.debian13Netinst.id
            else -> GuestOsImageCatalog.alpineVirtual.id
        }
        vmName = draft.name
        architecture = draft.architecture
        ram = draft.ram
        cpuCores = draft.cpuCores
        performancePreset = draft.performancePreset
        cpuModel = draft.cpuModel
        cpuFlags = draft.cpuFlags
        tcgCache = draft.tcgCache
        multiThreadedTcg = draft.multiThreadedTcg
        machineType = draft.machineType
        diskInterface = draft.diskInterface
        displayAdapter = draft.displayAdapter
        threeDAcceleration = draft.threeDAcceleration
        graphicsEngine = draft.graphicsEngine
        displayResolution = draft.displayResolution
        vramMb = draft.vramMb
        diskCacheMode = draft.diskCacheMode
        bootMenu = draft.bootMenu
        virtioBalloon = draft.virtioBalloon
        usbDriveImage = draft.usbDriveImage
        usbDriveImageName = draft.usbDriveImageName
        networkEnabled = draft.networkEnabled
        networkAdapter = draft.networkAdapter
        networkMode = draft.networkMode
        qemuParams = draft.qemuParams
        biosDate = draft.biosDate
        soundCard = draft.soundCard
        audioBackend = draft.audioBackend
        bootPriority = draft.bootPriority
        firmwareMode = if (selectedOs.equals("Android", ignoreCase = true)) "UEFI (EDK2)" else draft.firmwareMode
        highPriority = draft.highPriority
        usbController = draft.usbController
        pointerMode = if (selectedOs.equals("Android", ignoreCase = true)) "Tablet" else "Mouse"
        disableHpet = draft.disableHpet
        virtioIoThread = draft.virtioIoThread
        bigCorePinning = draft.bigCorePinning
        portForwards = draft.portForwards
        newDiskSizeGb = draft.diskCapacityGb.coerceIn(8, 128)
        selectedPresetId = if (selectedOs == "Android") "android_x86_64_9" else null
        diskImage = ""
        diskImageName = ""
        isoImage = draft.isoImage
        isoImageName = draft.isoImageName
        driverIsoImage = draft.driverIsoImage
        driverIsoImageName = draft.driverIsoImageName
        sharedDiskImage = draft.sharedDiskImage
        sharedDiskImageName = draft.sharedDiskImageName
        sharedFolderEnabled = draft.sharedFolderEnabled
        sharedFolderLastFileName = draft.sharedFolderLastFileName
    }

    fun applyPreset(preset: RedBoxOsPreset) {
        if (!selectedOs.equals(preset.osCategory, ignoreCase = true)) {
            isoImage = ""
            isoImageName = ""
        }
        selectedPresetId = preset.id
        selectedOs = preset.osCategory
        // Never carry an ISO from a different OS preset into the next VM.
        isoImage = ""
        isoImageName = ""
        if (preset.osCategory.equals("Linux", ignoreCase = true)) {
            val presetName = preset.title.lowercase(java.util.Locale.ROOT)
            selectedLinuxImageId = when {
                "ubuntu" in presetName -> GuestOsImageCatalog.ubuntu26Server.id
                "debian" in presetName -> GuestOsImageCatalog.debian13Netinst.id
                else -> GuestOsImageCatalog.alpineVirtual.id
            }
        }
        vmName = "ORVEXA " + preset.title.substringBefore(" (")
        architecture = preset.architecture
        ram = preset.ram
        cpuCores = preset.cpuCores
        cpuModel = preset.cpuModel
        tcgCache = preset.tcgCache
        multiThreadedTcg = preset.multiThreadedTcg
        machineType = preset.machineType
        diskInterface = preset.diskInterface
        firmwareMode = if (preset.osCategory.equals("Android", ignoreCase = true)) "UEFI (EDK2)" else "Legacy BIOS"
        bootPriority = "CD/DVD ISO First"
        displayAdapter = preset.displayAdapter
        soundCard = preset.soundCard
        networkAdapter = preset.networkAdapter
        usbController = preset.usbController
        pointerMode = if (preset.osCategory.equals("Android", ignoreCase = true)) "Tablet" else "Mouse"
        disableHpet = preset.disableHpet
        virtioIoThread = preset.virtioIoThread
        bigCorePinning = preset.bigCorePinning
        performancePreset = preset.performancePreset
        displayResolution = preset.displayResolution
        newDiskSizeGb = preset.diskSizeGb.coerceIn(8, 128)
    }


    fun persistSafUriReadWrite(uri: android.net.Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
        } catch (_: Exception) {
        }
    }

    fun persistSafUriReadOnly(uri: android.net.Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
        }
    }

    fun startWindowsIsoDownload(downloadUrl: String) {
        if (!isMicrosoftWindowsIsoUrl(downloadUrl)) {
            Toast.makeText(context, "Liên kết tải không phải HTTPS chính thức của Microsoft.", Toast.LENGTH_LONG).show()
            return
        }
        if (storageBusyMessage != null) return

        showWindowsIsoWebView = false
        creationProgressPercent = 0
        storageBusyMessage = "Đang tải Windows 10 22H2: 0%"
        ioScope.launch {
            val result: Pair<File?, String?> = withContext(Dispatchers.IO) {
                try {
                    Pair(
                        ensureWindowsGuestIso(context, downloadUrl) { progress ->
                            creationProgressPercent = (progress * 85) / 100
                            storageBusyMessage = "Đang tải Windows 10 22H2: $progress%"
                        },
                        null
                    )
                } catch (error: Throwable) {
                    Pair(null, error.message ?: error.javaClass.simpleName)
                }
            }
            val verifiedIso = result.first
            if (verifiedIso == null) {
                storageBusyMessage = null
                creationProgressPercent = null
                Toast.makeText(
                    context,
                    "Không thể tải/xác minh ISO Windows: " + result.second,
                    Toast.LENGTH_LONG
                ).show()
            } else {
                isoImage = verifiedIso.absolutePath
                isoImageName = verifiedIso.name
                creationProgressPercent = null
                storageBusyMessage = null
                bootPriority = "CD/DVD ISO First"
                Toast.makeText(
                    context,
                    "Windows 10 22H2 đã được kiểm tra SHA-256. Nhấn TẠO MÁY ẢO để tiếp tục.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val createDiskLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            val finalName = newDiskName
                .trim()
                .ifBlank { "OrvexaDisk.img" }
                .let { if (it.endsWith(".img", ignoreCase = true)) it else "$it.img" }
            val requestedSizeGb = newDiskSizeGb
            val sizeBytes = requestedSizeGb.toLong() * 1024L * 1024L * 1024L

            storageBusyMessage = "Creating $finalName ($requestedSizeGb GB)..."
            ioScope.launch {
                val errorMsg = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                            Os.ftruncate(pfd.fileDescriptor, sizeBytes)
                        } ?: throw IllegalStateException("Could not open the new disk file")
                        persistSafUriReadWrite(uri)
                        null
                    } catch (error: Throwable) {
                        error.message ?: error.javaClass.simpleName
                    }
                }
                storageBusyMessage = null
                if (errorMsg == null) {
                    diskImage = uri.toString()
                    diskImageName = finalName
                    Toast.makeText(
                        context,
                        "Created $finalName ($requestedSizeGb GB)",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    Toast.makeText(
                        context,
                        "Could not create disk: $errorMsg",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val diskPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            diskImage = uri.toString()
            storageBusyMessage = "Reading disk file details..."
            ioScope.launch {
                val resolvedName = withContext(Dispatchers.IO) {
                    persistSafUriReadWrite(uri)
                    RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = "Selected disk").displayName
                }
                diskImageName = resolvedName
                storageBusyMessage = null
            }
        }
    }

    val isoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isoImage = uri.toString()
            storageBusyMessage = "Reading ISO file details..."
            ioScope.launch {
                val resolvedName = withContext(Dispatchers.IO) {
                    persistSafUriReadOnly(uri)
                    RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = "Selected ISO").displayName
                }
                isoImageName = resolvedName
                storageBusyMessage = null
            }
        }
    }

    val driverIsoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            driverIsoImage = uri.toString()
            storageBusyMessage = "Reading driver ISO details..."
            ioScope.launch {
                val resolvedName = withContext(Dispatchers.IO) {
                    persistSafUriReadOnly(uri)
                    RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = "Driver ISO").displayName
                }
                driverIsoImageName = resolvedName
                storageBusyMessage = null
            }
        }
    }

    val sharedDiskPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            sharedDiskImage = uri.toString()
            storageBusyMessage = "Reading shared drive details..."
            ioScope.launch {
                val resolvedName = withContext(Dispatchers.IO) {
                    persistSafUriReadWrite(uri)
                    RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = "Shared disk").displayName
                }
                sharedDiskImageName = resolvedName
                storageBusyMessage = null
            }
        }
    }

    fun importFileToSharedFolder(uri: android.net.Uri) {
        storageBusyMessage = "Importing file to RedBox Shared Folder..."
        ioScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                var tempFile: File? = null
                try {
                    val meta = RedBoxSafeIo.queryDocumentMeta(
                        context = context,
                        uri = uri,
                        fallbackName = uri.lastPathSegment ?: "shared_file"
                    )
                    val safeName = File(meta.displayName).name
                        .replace(Regex("""[\\/:*?"<>|]"""), "_")
                        .ifBlank { "shared_file" }
                    val sharedFolder = File(context.filesDir, "redbox_shared")
                    sharedFolder.mkdirs()

                    val destination = File(sharedFolder, safeName)
                    tempFile = File(sharedFolder, ".${safeName}.tmp")

                    context.contentResolver.openInputStream(uri)?.use { input ->
                        tempFile.outputStream().use { output ->
                            RedBoxSafeIo.copyStreamBuffered(input, output)
                        }
                    } ?: throw IllegalStateException("Could not open selected file")

                    if (destination.exists()) {
                        destination.delete()
                    }
                    if (!tempFile.renameTo(destination)) {
                        tempFile.copyTo(destination, overwrite = true)
                        tempFile.delete()
                    }
                    tempFile = null
                    Pair(safeName, null as String?)
                } catch (error: Throwable) {
                    try { tempFile?.delete() } catch (_: Throwable) {}
                    Pair(null as String?, error.message ?: "unknown error")
                }
            }
            storageBusyMessage = null
            val (safeName, errorMsg) = outcome
            if (safeName != null) {
                sharedFolderEnabled = true
                sharedFolderLastFileName = safeName

                // Part 2 uses either a selected second disk OR the VVFAT shared folder.
                sharedDiskImage = ""
                sharedDiskImageName = ""

                Toast.makeText(
                    context,
                    "Added $safeName to RedBox Shared Folder",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    context,
                    "Could not add file: ${errorMsg ?: "unknown error"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val sharedFolderFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            importFileToSharedFolder(uri)
        }
    }

    val usbDrivePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            usbDriveImage = uri.toString()
            storageBusyMessage = "Reading USB drive image details..."
            ioScope.launch {
                val resolvedName = withContext(Dispatchers.IO) {
                    persistSafUriReadWrite(uri)
                    RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = "USB drive").displayName
                }
                usbDriveImageName = resolvedName
                storageBusyMessage = null
            }
        }
    }

    val red = RedBoxCrimson
    val background = RedBoxBackground
    val surface = RedBoxSurface
    val surfaceVariant = RedBoxSurfaceElevated
    val secondaryText = RedBoxTextSecondary

    if (showCpuOptions) {
        AlertDialog(
            onDismissRequest = { showCpuOptions = false },
            title = { Text("CPU Options", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("CPU Cores (1-Socket Multi-Core Optimized)", fontWeight = FontWeight.SemiBold)
                    listOf(
                        listOf("1 core", "2 cores", "4 cores"),
                        listOf("6 cores", "8 cores")
                    ).forEach { options ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            options.forEach { option ->
                                FilterChip(
                                    selected = cpuCores == option,
                                    onClick = {
                                        cpuCores = option
                                        if (option == "6 cores" || option == "8 cores") {
                                            multiThreadedTcg = true
                                            if (tcgCache == "128 MB" || tcgCache == "256 MB") {
                                                tcgCache = "512 MB"
                                            }
                                        }
                                    },
                                    label = { Text(option) }
                                )
                            }
                        }
                    }

                    Text("Performance Preset", fontWeight = FontWeight.SemiBold)
                    listOf("Compatibility", "Balanced", "Performance", "Turbo", "Custom").forEach { option ->
                        FilterChip(
                            selected = performancePreset == option,
                            onClick = {
                                performancePreset = option
                                when (option) {
                                    "Compatibility" -> {
                                        cpuModel = "Default"
                                        tcgCache = "128 MB"
                                        multiThreadedTcg = false
                                        machineType = "pc"
                                        usbController = "UHCI"
                                        disableHpet = false
                                    }
                                    "Balanced" -> {
                                        cpuModel = "Default"
                                        tcgCache = "256 MB"
                                        multiThreadedTcg = true
                                        machineType = "pc"
                                        usbController = "XHCI"
                                        disableHpet = false
                                    }
                                    "Performance" -> {
                                        cpuModel = "Haswell"
                                        cpuCores = "4 cores"
                                        tcgCache = "256 MB"
                                        multiThreadedTcg = true
                                        highPriority = true
                                        machineType = "pc"
                                        diskInterface = "AHCI"
                                        displayAdapter = "Standard VGA"
                                        usbController = "XHCI"
                                        disableHpet = false
                                        virtioIoThread = false
                                        bigCorePinning = true
                                    }
                                    "Turbo" -> {
                                        cpuModel = "Haswell"
                                        cpuCores = "4 cores"
                                        tcgCache = "256 MB"
                                        multiThreadedTcg = true
                                        highPriority = true
                                        machineType = "q35"
                                        diskInterface = "AHCI"
                                        displayAdapter = "Standard VGA"
                                        graphicsEngine = "RGE"
                                        usbController = "XHCI"
                                        pointerMode = "Tablet"
                                        disableHpet = false
                                        virtioIoThread = false
                                        bigCorePinning = true
                                    }
                                }
                            },
                            label = { Text(option) }
                        )
                    }

                    Text("CPU Model (Atom N270 & Above)", fontWeight = FontWeight.SemiBold)
                    val cpuModelRows = remember { RedBoxCpuCatalog.models.chunked(3) }
                    cpuModelRows.forEach { rowModels ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            rowModels.forEach { spec ->
                                FilterChip(
                                    selected = cpuModel == spec.id,
                                    onClick = {
                                        cpuModel = spec.id
                                        performancePreset = "Custom"
                                    },
                                    label = { Text(spec.label, fontSize = 11.sp, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    Text("CPU Flags", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Optional CPU features. If CPU Model is Default, RedBox uses qemu64 when flags are enabled.",
                        color = secondaryText,
                        fontSize = 12.sp
                    )
                    val selectedCpuFlags =
                        cpuFlags.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                    listOf(
                        "SSE3" to "sse3",
                        "SSSE3" to "ssse3",
                        "SSE4.1" to "sse4.1",
                        "SSE4.2" to "sse4.2",
                        "POPCNT" to "popcnt",
                        "AES" to "aes",
                        "AVX" to "avx"
                    ).forEach { (label, flag) ->
                        FilterChip(
                            selected = flag in selectedCpuFlags,
                            onClick = {
                                val updated = selectedCpuFlags.toMutableSet()
                                if (flag in updated) updated.remove(flag) else updated.add(flag)
                                cpuFlags = updated.joinToString(",")
                                performancePreset = "Custom"
                            },
                            label = { Text(label) }
                        )
                    }

                    Text("TCG Cache", fontWeight = FontWeight.SemiBold)
                    listOf(
                        listOf("128 MB", "256 MB", "512 MB"),
                        listOf("1024 MB", "2048 MB")
                    ).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { option ->
                                FilterChip(
                                    selected = tcgCache == option,
                                    onClick = {
                                        tcgCache = option
                                        performancePreset = "Custom"
                                    },
                                    label = { Text(option) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Multi-threaded TCG", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (multiThreadedTcg) "Enabled" else "Disabled",
                                color = secondaryText,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = multiThreadedTcg,
                            onCheckedChange = {
                                multiThreadedTcg = it
                                performancePreset = "Custom"
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCpuOptions = false }) { Text("Done") }
            }
        )
    }

    if (showRamOptions) {
        AlertDialog(
            onDismissRequest = { showRamOptions = false },
            title = { Text("RAM Options", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Choose how much memory the virtual machine can use.",
                        color = secondaryText,
                        fontSize = 12.sp
                    )
                    listOf(
                        listOf("128 MB", "256 MB", "384 MB"),
                        listOf("512 MB", "640 MB", "768 MB"),
                        listOf("1024 MB", "2048 MB"),
                        listOf("4096 MB", "6144 MB", "8192 MB")
                    ).forEach { options ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            options.forEach { option ->
                                FilterChip(
                                    selected = ram == option,
                                    onClick = { ram = option },
                                    label = { Text(option) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRamOptions = false }) { Text("Done") }
            }
        )
    }

    if (showMachineOptions) {
        AlertDialog(
            onDismissRequest = { showMachineOptions = false },
            title = { Text("Machine Options", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Choose the emulated PC chipset used by this virtual machine.",
                        color = secondaryText,
                        fontSize = 12.sp
                    )
                    FilterChip(
                        selected = machineType == "pc",
                        onClick = {
                            machineType = "pc"
                            performancePreset = "Custom"
                        },
                        label = { Text("PC (i440FX)") }
                    )
                    FilterChip(
                        selected = machineType == "q35",
                        onClick = {
                            machineType = "q35"
                            if (diskInterface == "IDE") diskInterface = "AHCI"
                            performancePreset = "Custom"
                        },
                        label = { Text("Q35") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showMachineOptions = false }) { Text("Done") }
            }
        )
    }

    if (showCreateDiskDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDiskDialog = false },
            title = { Text("Create New Disk") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newDiskName,
                        onValueChange = { newDiskName = it },
                        label = { Text("Disk name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "Disk size",
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(16, 32).forEach { size ->
                            OutlinedButton(
                                onClick = { newDiskSizeGb = size },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (newDiskSizeGb == size) "✓ $size GB" else "$size GB")
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(64, 128).forEach { size ->
                            OutlinedButton(
                                onClick = { newDiskSizeGb = size },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (newDiskSizeGb == size) "✓ $size GB" else "$size GB")
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "The disk is sparse, so it starts mostly empty and grows as Windows writes data.",
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val safeName = newDiskName
                            .trim()
                            .ifBlank { "RedBoxDisk.img" }
                            .let { if (it.endsWith(".img", ignoreCase = true)) it else "$it.img" }

                        newDiskName = safeName
                        showCreateDiskDialog = false
                        createDiskLauncher.launch(safeName)
                    }
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCreateDiskDialog = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }


    val createVMAction: () -> Unit = {
        if (!selectedOs.equals("Android", ignoreCase = true) &&
            !selectedOs.equals("Linux", ignoreCase = true) && isoImage.isBlank()) {
                                        Toast.makeText(
                                            context,
                                            if (selectedOs.equals("Windows", ignoreCase = true))
                                                "Chưa có file ISO Windows. Hãy chọn bộ cài trước khi tạo máy."
                                            else if (selectedOs.equals("Linux", ignoreCase = true))
                                                "Chưa có file ISO Linux. Hãy chọn bộ cài trước khi tạo máy."
                                            else
                                                "Hệ điều hành này cần file ISO khởi động hợp lệ. Hãy chọn ISO trước khi tạo máy.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    } else {
                                    val createVmWithDisk: (String, String) -> Unit = { diskPath, diskName ->
                                        val newVM = VMModel(
                                            name = vmName,
                                            architecture = architecture,
                                            ram = ram,
                                            cpuCores = cpuCores,
                                            diskImage = diskPath,
                                            diskImageName = diskName,
                                            isoImage = isoImage,
                                            isoImageName = isoImageName,
                                            driverIsoImage = driverIsoImage,
                                            driverIsoImageName = driverIsoImageName,
                                            sharedDiskImage = sharedDiskImage,
                                            sharedDiskImageName = sharedDiskImageName,
                                            sharedFolderEnabled = sharedFolderEnabled,
                                            sharedFolderLastFileName = sharedFolderLastFileName,
                                            performancePreset = performancePreset,
                                            cpuModel = cpuModel,
                                            cpuFlags = cpuFlags,
                                            tcgCache = tcgCache,
                                            multiThreadedTcg = multiThreadedTcg,
                                            machineType = machineType,
                                            diskInterface = diskInterface,
                                            displayAdapter = displayAdapter,
                                            threeDAcceleration = threeDAcceleration && displayAdapter == "VirtIO VGA",
                                            graphicsEngine = graphicsEngine,
                                            networkEnabled = networkEnabled,
                                            networkAdapter = networkAdapter,
                                            networkMode = networkMode,
                                            qemuParams = qemuParams.trim(),
                                            biosDate = biosDate.trim().ifBlank { "Default" },
                                            soundCard = soundCard,
                                            audioBackend = audioBackend,
                                            bootPriority = if (selectedOs.equals("Android", ignoreCase = true) && isoImage.isNotBlank()) "CD/DVD ISO First" else if (diskImage.isBlank() && isoImage.isNotBlank()) "CD/DVD ISO First" else bootPriority,
                                            firmwareMode = firmwareMode,
                                            highPriority = highPriority,
                                            usbController = usbController,
                                            pointerMode = pointerMode,
                                            disableHpet = disableHpet,
                                            virtioIoThread = virtioIoThread,
                                            bigCorePinning = bigCorePinning,
                                            portForwards = portForwards.trim(),
                                            displayResolution = displayResolution,
                                            diskCapacityGb = newDiskSizeGb,
                                            vramMb = vramMb,
                                            diskCacheMode = diskCacheMode,
                                            bootMenu = bootMenu,
                                            virtioBalloon = virtioBalloon,
                                            usbDriveImage = usbDriveImage,
                                            usbDriveImageName = usbDriveImageName
                                        )
                                        // The 100% state is shown only after the ISO has been verified,
                                        // the disk exists and the VM configuration is complete.
                                        creationProgressPercent = 100
                                        storageBusyMessage = "Hoàn tất tạo máy 100% • Đang chuẩn bị khởi động..."
                                        ioScope.launch {
                                            kotlinx.coroutines.delay(450L)
                                            storageBusyMessage = null
                                            creationProgressPercent = null
                                            onVMCreated(newVM)
                                        }
                                    }

                                    val prepareDiskAndCreateVm: () -> Unit = {
                                        if (diskImage.isNotBlank()) {
                                            createVmWithDisk(diskImage, diskImageName)
                                        } else {
                                            storageBusyMessage = if (selectedOs.equals("Android", ignoreCase = true)) "Bộ cài đã xác minh • Đang tạo ổ đĩa ảo ${newDiskSizeGb} GB..." else "Đang tạo ổ đĩa ảo ${newDiskSizeGb} GB..."
                                            ioScope.launch {
                                                val diskResult: Pair<File?, String?> = withContext(Dispatchers.IO) {
                                                    try {
                                                        val safeVmName = vmName.trim()
                                                            .replace(Regex("[^A-Za-z0-9._-]"), "_")
                                                            .trim('_')
                                                            .ifBlank { "OrvexaVM" }
                                                        val diskDirectory = File(
                                                            context.filesDir,
                                                            "vm-disks/" + System.currentTimeMillis() + "-" + java.util.UUID.randomUUID().toString().take(8)
                                                        )
                                                        if (!diskDirectory.mkdirs() && !diskDirectory.isDirectory) {
                                                            throw IllegalStateException("Could not create the VM storage folder")
                                                        }
                                                        val image = File(diskDirectory, "$safeVmName.img")
                                                        val requestedDiskBytes = newDiskSizeGb.toLong() * 1024L * 1024L * 1024L
                                                        java.io.RandomAccessFile(image, "rw").use { disk ->
                                                            disk.setLength(requestedDiskBytes)
                                                        }
                                                        if (image.length() != requestedDiskBytes) {
                                                            throw IllegalStateException("Could not size the virtual disk")
                                                        }
                                                        Pair(image, null)
                                                    } catch (error: Throwable) {
                                                        Pair(null, error.message ?: error.javaClass.simpleName)
                                                    }
                                                }
                                                val createdDisk = diskResult.first
                                                if (createdDisk != null) {
                                                    creationProgressPercent = if (creationProgressPercent != null) 95 else null
                                                    storageBusyMessage = "Ổ đĩa đã sẵn sàng • Đang hoàn tất cấu hình máy..."
                                                    diskImage = createdDisk.absolutePath
                                                    diskImageName = createdDisk.name
                                                    Toast.makeText(
                                                        context,
                                                        "Đã tạo ổ đĩa ảo ${newDiskSizeGb} GB: " + createdDisk.name,
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                    createVmWithDisk(createdDisk.absolutePath, createdDisk.name)
                                                } else {
                                                    storageBusyMessage = null
                                                    creationProgressPercent = null
                                                    Toast.makeText(
                                                        context,
                                                        "Không thể chuẩn bị ổ đĩa hệ thống: " + diskResult.second,
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                            }
                                        }
                                    }

                                    if (selectedOs.equals("Android", ignoreCase = true) && isoImage.isBlank()) {
                                        creationProgressPercent = 0
                                        storageBusyMessage = "Đang tải Android: 0%"
                                        ioScope.launch {
                                            val isoResult: Pair<File?, String?> = withContext(Dispatchers.IO) {
                                                try {
                                                    Pair(
                                                        ensureAndroidGuestIso(context, selectedPresetId?.let { presetId ->
                                                            RedBoxOsPresetCatalog.presets.firstOrNull { it.id == presetId }?.androidImageId
                                                        }?.takeIf { it.isNotBlank() } ?: "android_x86_64_9") { progress ->
                                                            creationProgressPercent = (progress * 80) / 100
                                                            storageBusyMessage = "Đang tải bộ cài Android: $progress%"
                                                        },
                                                        null
                                                    )
                                                } catch (error: Throwable) {
                                                    Pair(null, error.message ?: error.javaClass.simpleName)
                                                }
                                            }
                                            val downloadedIso = isoResult.first
                                            if (downloadedIso == null) {
                                                storageBusyMessage = null
                                                creationProgressPercent = null
                                                Toast.makeText(
                                                    context,
                                                    "Không thể tải bộ cài Android: " + isoResult.second,
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            } else {
                                                isoImage = downloadedIso.absolutePath
                                                isoImageName = downloadedIso.name
                                                creationProgressPercent = 85
                                                storageBusyMessage = "Bộ cài đã xác minh • 85% • Đang tạo ổ đĩa ảo..."
                                                bootPriority = "CD/DVD ISO First"
                                                Toast.makeText(
                                                    context,
                                                    "Bộ cài Android đã xác minh. Đang tạo ổ đĩa và chuẩn bị khởi động máy...",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                                prepareDiskAndCreateVm()
                                            }
                                        }
                                    } else if (selectedOs.equals("Linux", ignoreCase = true) && isoImage.isBlank()) {
                                        val linuxImage = GuestOsImageCatalog.require(selectedLinuxImageId)
                                        creationProgressPercent = 0
                                        storageBusyMessage = "Đang chuẩn bị tải ${linuxImage.title}: 0%"
                                        ioScope.launch {
                                            val isoResult: Pair<File?, String?> = withContext(Dispatchers.IO) {
                                                try {
                                                    Pair(
                                                        ensureGuestOsIso(context, linuxImage) { progress ->
                                                            creationProgressPercent = (progress * 80) / 100
                                                            storageBusyMessage = "Đang tải ${linuxImage.title}: $progress%"
                                                        },
                                                        null
                                                    )
                                                } catch (error: Throwable) {
                                                    Pair(null, error.message ?: error.javaClass.simpleName)
                                                }
                                            }
                                            val downloadedIso = isoResult.first
                                            if (downloadedIso == null) {
                                                storageBusyMessage = null
                                                creationProgressPercent = null
                                                Toast.makeText(
                                                    context,
                                                    "Không thể tải ${linuxImage.title}: " + isoResult.second,
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            } else {
                                                isoImage = downloadedIso.absolutePath
                                                isoImageName = downloadedIso.name
                                                creationProgressPercent = 85
                                                storageBusyMessage = "ISO đã xác minh • 85% • Đang tạo ổ đĩa ảo..."
                                                bootPriority = "CD/DVD ISO First"
                                                Toast.makeText(
                                                    context,
                                                    "${linuxImage.title} đã xác minh SHA-256. Đang chuẩn bị máy ảo...",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                                prepareDiskAndCreateVm()
                                            }
                                        }
                                    } else {
                                        prepareDiskAndCreateVm()
                                    }
                                    }
    }

    Scaffold(
        containerColor = background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Tạo máy", color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Text("CHỌN THIẾT BỊ  •  CẤU HÌNH  •  KHỞI TẠO", color = secondaryText, fontSize = 10.sp, letterSpacing = 0.7.sp)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Quay lại", tint = RedBoxTextPrimary)
                    }
                },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = background,
                    titleContentColor = RedBoxTextPrimary,
                    navigationIconContentColor = RedBoxTextPrimary
                )
            )
        },
        bottomBar = {
            Surface(
                color = surface,
                shadowElevation = 16.dp,
                border = androidx.compose.foundation.BorderStroke(1.dp, RedBoxCardBorder)
            ) {
                Button(
                    onClick = createVMAction,
                    enabled = storageBusyMessage == null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .height(56.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = red,
                        contentColor = Color.White,
                        disabledContainerColor = red.copy(alpha = 0.3f),
                        disabledContentColor = RedBoxTextMuted
                    )
                ) {
                    if (storageBusyMessage != null) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(19.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(storageBusyMessage ?: "Đang chuẩn bị máy…", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    } else {
                        Icon(Icons.Filled.Computer, contentDescription = null, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(9.dp))
                        Text("TẠO MÁY ẢO", fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(background)
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Cloud-phone inspired hero. This changes presentation only; VM data and QEMU flow stay intact.
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                color = surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, RedBoxCardBorder)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color(0xFF263A70).copy(alpha = if (RedBoxIsDark) 0.72f else 0.22f),
                                    Color(0xFF583E87).copy(alpha = if (RedBoxIsDark) 0.62f else 0.14f),
                                    surface
                                )
                            )
                        )
                        .padding(19.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(id = R.drawable.redbox_logo),
                                contentDescription = "Logo ORVEXA",
                                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("ORVEXA VM", color = RedBoxTextPrimary, fontWeight = FontWeight.Black, fontSize = 19.sp, letterSpacing = 1.2.sp)
                                Text("Không gian máy ảo của bạn", color = secondaryText, fontSize = 11.sp)
                            }
                            Surface(shape = RoundedCornerShape(50), color = Color(0xFF347D64).copy(alpha = 0.18f)) {
                                Text("VM STUDIO", modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp), color = Color(0xFF48B98A), fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
                            }
                        }
                        Text(
                            "Chọn máy phù hợp",
                            color = RedBoxTextPrimary,
                            fontWeight = FontWeight.Black,
                            fontSize = 26.sp,
                            letterSpacing = (-0.5).sp
                        )
                        Text(
                            "Chọn hệ điều hành, phiên bản và tài nguyên. ORVEXA sẽ kiểm tra cấu hình trước khi khởi tạo.",
                            color = secondaryText,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("01", color = Color(0xFF8394FF), fontSize = 11.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.width(9.dp))
                    Text("HỆ ĐIỀU HÀNH", color = RedBoxTextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, letterSpacing = 0.8.sp)
                    Spacer(Modifier.weight(1f))
                    Text("CHỌN MỘT", color = secondaryText, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    listOf("Android", "Windows", "Linux").forEach { os ->
                        val chosen = selectedOs == os
                        val tint = when (os) {
                            "Android" -> Color(0xFF3DDC84)
                            "Windows" -> Color(0xFF48A6F8)
                            else -> Color(0xFFB7A5FF)
                        }
                        Surface(
                            modifier = Modifier.weight(1f).height(104.dp).clickable {
                                val firstPreset = RedBoxOsPresetCatalog.presets.firstOrNull {
                                    it.osCategory == os && it.id != "bliss_os_16_9_7"
                                }
                                if (firstPreset != null) applyPreset(firstPreset)
                            },
                            shape = RoundedCornerShape(20.dp),
                            color = if (chosen) tint.copy(alpha = if (RedBoxIsDark) 0.16f else 0.10f) else surface,
                            border = androidx.compose.foundation.BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) tint else RedBoxCardBorder)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(12.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                when (os) {
                                    "Android" -> Image(painter = painterResource(id = R.drawable.redbox_android_logo), contentDescription = "Android", modifier = Modifier.size(31.dp))
                                    "Windows" -> Image(painter = painterResource(id = R.drawable.redbox_windows_logo), contentDescription = "Windows", colorFilter = redBoxOsLogoColorFilter(R.drawable.redbox_windows_logo), modifier = Modifier.size(31.dp))
                                    else -> Image(painter = painterResource(id = R.drawable.redbox_linux_logo), contentDescription = "Linux", colorFilter = redBoxOsLogoColorFilter(R.drawable.redbox_linux_logo), modifier = Modifier.size(31.dp))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(os, color = RedBoxTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f), maxLines = 1)
                                    if (chosen) Icon(Icons.Filled.CheckCircle, contentDescription = "Đã chọn", tint = tint, modifier = Modifier.size(17.dp))
                                }
                            }
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth().clickable { showIosInfoDialog = true },
                shape = RoundedCornerShape(18.dp),
                color = surfaceVariant,
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFDA9A36).copy(alpha = 0.65f))
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Computer, contentDescription = null, tint = Color(0xFFDA9A36), modifier = Modifier.size(25.dp))
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("iOS • iPhone và iPad cổ điển", color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("Engine riêng đang được chuẩn bị tích hợp; chưa bật tạo máy", color = secondaryText, fontSize = 10.sp)
                    }
                    Text("XEM", color = Color(0xFFDA9A36), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                }
            }

            if (showIosInfoDialog) {
                AlertDialog(
                    onDismissRequest = { showIosInfoDialog = false },
                    title = { Text("Tình trạng tích hợp iOS", fontWeight = FontWeight.Bold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Nguồn khả thi hiện tại là Chestnut + qemu-ios: engine QEMU riêng cho iPhone, iPod touch và iPad đời cũ, chạy trên Android ARM64. Dự án đã thử nghiệm một số máy như iPod touch 2G/3G/4G, iPhone 3GS/4 và iPad đời đầu.")
                            Text("Một số firmware đời cũ đã được kiểm thử; iPhone 5 với iOS 10.3.4 còn ở mức thử nghiệm. Đây không phải máy iOS hiện đại và không hỗ trợ chung iOS 11–17.")
                            Text("Ứng dụng nguồn tự tải IPSW theo danh mục, kiểm tra checksum và chuẩn bị thiết bị. Link IPSW chỉ là firmware cho đúng mẫu máy, không phải ảnh ISO có thể khởi động trực tiếp.")
                            Text("ORVEXA chưa đóng gói engine iOS và firmware kit vào APK, nên mục này hiện chỉ thông báo trạng thái. Nút tạo máy iOS sẽ chỉ được bật sau khi engine chạy trong cùng ứng dụng và qua kiểm thử khởi động, cảm ứng, lưu dữ liệu.")
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            showIosInfoDialog = false
                            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/blake-lucas/Chestnut")))
                        }) { Text("Mã nguồn Chestnut") }
                    },
                    dismissButton = {
                        Column(horizontalAlignment = Alignment.End) {
                            TextButton(onClick = {
                                context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/blake-lucas/qemu-ios")))
                            }) { Text("Engine QEMU-iOS") }
                            TextButton(onClick = { showIosInfoDialog = false }) { Text("Đóng") }
                        }
                    }
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("02", color = Color(0xFF8394FF), fontSize = 11.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.width(9.dp))
                    Text("CHỌN PHIÊN BẢN", color = RedBoxTextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, letterSpacing = 0.8.sp)
                    Spacer(Modifier.weight(1f))
                    Text("${RedBoxOsPresetCatalog.presets.count { it.osCategory == selectedOs }} MẪU", color = secondaryText, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                val visiblePresets = RedBoxOsPresetCatalog.presets.filter {
                    it.osCategory == selectedOs
                }
                visiblePresets.forEach { preset ->
                    val isSelected = selectedPresetId == preset.id
                    val osTint = when (selectedOs) {
                        "Android" -> Color(0xFF3DDC84)
                        "Windows" -> Color(0xFF48A6F8)
                        else -> Color(0xFFB7A5FF)
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { applyPreset(preset) },
                        shape = RoundedCornerShape(22.dp),
                        color = if (isSelected) osTint.copy(alpha = if (RedBoxIsDark) 0.13f else 0.08f) else surface,
                        border = androidx.compose.foundation.BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) osTint else RedBoxCardBorder)
                    ) {
                        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = RoundedCornerShape(16.dp), color = osTint.copy(alpha = 0.14f), modifier = Modifier.size(48.dp)) {
                                Box(contentAlignment = Alignment.Center) {
                                    when (selectedOs) {
                                        "Android" -> Image(painter = painterResource(id = R.drawable.redbox_android_logo), contentDescription = null, modifier = Modifier.size(27.dp))
                                        "Windows" -> Image(painter = painterResource(id = R.drawable.redbox_windows_logo), contentDescription = null, colorFilter = redBoxOsLogoColorFilter(R.drawable.redbox_windows_logo), modifier = Modifier.size(27.dp))
                                        else -> Image(painter = painterResource(id = R.drawable.redbox_linux_logo), contentDescription = null, colorFilter = redBoxOsLogoColorFilter(R.drawable.redbox_linux_logo), modifier = Modifier.size(27.dp))
                                    }
                                }
                            }
                            Spacer(Modifier.width(13.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(preset.title, color = RedBoxTextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                    if (isSelected) {
                                        Surface(shape = RoundedCornerShape(50), color = osTint.copy(alpha = 0.17f)) {
                                            Text("ĐÃ CHỌN", modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), color = osTint, fontWeight = FontWeight.Black, fontSize = 8.sp)
                                        }
                                    }
                                }
                                Text(preset.subtitle, color = secondaryText, fontSize = 10.sp, lineHeight = 15.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(preset.ram, preset.cpuCores, preset.architecture).forEach { info ->
                                        Surface(shape = RoundedCornerShape(8.dp), color = surfaceVariant) {
                                            Text(info, modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp), color = secondaryText, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.width(5.dp))
                            Icon(if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.Computer, contentDescription = null, tint = if (isSelected) osTint else secondaryText, modifier = Modifier.size(21.dp))
                        }
                    }
                }
            }

            // Use the existing RAM/CPU/disk dialogs and VM model. Only their entry points are redesigned.
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("03", color = Color(0xFF8394FF), fontSize = 11.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.width(9.dp))
                    Text("TÙY CHỈNH MÁY", color = RedBoxTextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, letterSpacing = 0.8.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        Triple("RAM", ram, Icons.Filled.Memory),
                        Triple("CPU", cpuCores, Icons.Filled.Settings),
                        Triple("Ổ đĩa", if (diskImageName.isBlank()) "$newDiskSizeGb GB" else diskImageName, Icons.Filled.Storage)
                    ).forEachIndexed { index, entry ->
                        Surface(
                            modifier = Modifier.weight(1f).height(94.dp).clickable {
                                when (index) {
                                    0 -> showRamOptions = true
                                    1 -> showCpuOptions = true
                                    else -> showCreateDiskDialog = true
                                }
                            },
                            shape = RoundedCornerShape(18.dp),
                            color = surface,
                            border = androidx.compose.foundation.BorderStroke(1.dp, RedBoxCardBorder)
                        ) {
                            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
                                Icon(entry.third, contentDescription = null, tint = Color(0xFF8394FF), modifier = Modifier.size(20.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(entry.first, color = secondaryText, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    Text(entry.second, color = RedBoxTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth().clickable { showMachineOptions = true },
                    shape = RoundedCornerShape(16.dp),
                    color = surfaceVariant,
                    border = androidx.compose.foundation.BorderStroke(1.dp, RedBoxCardBorder)
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Settings, contentDescription = null, tint = secondaryText, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(9.dp))
                        Text("Chipset và thiết bị nâng cao", color = RedBoxTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(machineType.uppercase(), color = Color(0xFF8394FF), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, RedBoxCardBorder)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("TÓM TẮT MÁY ẢO", color = Color(0xFF8394FF), fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                    Text(vmName, color = RedBoxTextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Black)
                    Text("RAM $ram  •  $cpuCores  •  $architecture", color = RedBoxTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text("Chipset $machineType  •  Ổ đĩa $diskInterface  •  $performancePreset", color = secondaryText, fontSize = 10.sp)
                    Text("Màn hình $displayResolution  •  Ổ đĩa ảo $newDiskSizeGb GB", color = secondaryText, fontSize = 10.sp)
                }
            }

            val selectedAndroidImageId = selectedPresetId?.let { presetId ->
                RedBoxOsPresetCatalog.presets.firstOrNull { it.id == presetId }?.androidImageId
            }.orEmpty()
            val selectedAndroidImage = AndroidGuestImageCatalog.find(selectedAndroidImageId)
            if (selectedOs.equals("Android", ignoreCase = true) && selectedAndroidImage != null) {
                val isExperimentalAndroid = selectedAndroidImage.experimental
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = if (isExperimentalAndroid) Color(0xFF8B641F).copy(alpha = if (RedBoxIsDark) 0.20f else 0.09f)
                        else Color(0xFF1D6A4B).copy(alpha = if (RedBoxIsDark) 0.22f else 0.10f),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (isExperimentalAndroid) Color(0xFFDA9A36).copy(alpha = 0.75f)
                        else Color(0xFF3AA879).copy(alpha = 0.75f)
                    )
                ) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = if (isExperimentalAndroid) Color(0xFFDA9A36) else Color(0xFF3AA879),
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                if (isExperimentalAndroid) "BỘ CÀI ANDROID • THỬ NGHIỆM" else "BỘ CÀI TỰ TẢI TRONG APP",
                                color = if (isExperimentalAndroid) Color(0xFFDA9A36) else Color(0xFF3AA879),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.5.sp
                            )
                        }
                        Text(
                            "ORVEXA tự tải ${selectedAndroidImage.title}, kiểm tra SHA-256 và lưu cache trong app. Không cần tự tìm hoặc chọn ISO.",
                            color = RedBoxTextPrimary,
                            fontSize = 11.sp,
                            lineHeight = 17.sp
                        )
                        Text(
                            if (isExperimentalAndroid) "Bliss OS 16 dựa trên Android 13; khả năng boot và tốc độ còn phụ thuộc QEMU TCG trên thiết bị. Chưa xác nhận ổn định trên mọi máy."
                            else "Android-x86 Live có thể chưa giữ dữ liệu sau khi tắt máy nếu chưa cài hệ điều hành vào ổ đĩa ảo.",
                            color = secondaryText,
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            } else if (selectedOs.equals("Android", ignoreCase = true)) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = surfaceVariant,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFDA9A36).copy(alpha = 0.65f))
                ) {
                    Text("Chưa có bộ cài Android tương thích được ORVEXA xác minh. App sẽ không tạo máy rỗng.", modifier = Modifier.padding(14.dp), color = RedBoxTextPrimary, fontSize = 11.sp, lineHeight = 17.sp)
                }
            } else if (selectedOs.equals("Linux", ignoreCase = true)) {
                val selectedLinuxImage = GuestOsImageCatalog.require(selectedLinuxImageId)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF1D6A4B).copy(alpha = if (RedBoxIsDark) 0.18f else 0.08f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF3AA879).copy(alpha = 0.75f))
                ) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("CHỌN BỘ CÀI LINUX • x86_64", color = Color(0xFF3AA879), fontSize = 10.sp, fontWeight = FontWeight.Black)
                        GuestOsImageCatalog.all.forEach { image ->
                            FilterChip(
                                selected = selectedLinuxImageId == image.id,
                                onClick = {
                                    selectedLinuxImageId = image.id
                                    isoImage = ""
                                    isoImageName = ""
                                    bootPriority = "CD/DVD ISO First"
                                },
                                label = {
                                    Text(
                                        image.title,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        fontSize = 10.sp
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Text(
                            selectedLinuxImage.title + " • ước tính " +
                                if (selectedLinuxImage.expectedBytes >= 1_000_000_000L)
                                    String.format(java.util.Locale.ROOT, "%.1f GB", selectedLinuxImage.expectedBytes / 1_000_000_000.0)
                                else
                                    (selectedLinuxImage.expectedBytes / 1_000_000L).toString() + " MB",
                            color = RedBoxTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (isoImage.isBlank())
                                "ORVEXA tải ISO từ máy chủ chính thức, giữ phần tải dở để tiếp tục và xác minh SHA-256 trước khi tạo máy."
                            else
                                "Đã chọn bộ cài: $isoImageName",
                            color = secondaryText,
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )
                        Text(
                            selectedLinuxImage.description,
                            color = secondaryText,
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            } else if (selectedOs.equals("Windows", ignoreCase = true)) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = surfaceVariant,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFDA9A36).copy(alpha = 0.65f))
                ) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("WINDOWS 10 22H2 • x64", color = Color(0xFFDA9A36), fontSize = 10.sp, fontWeight = FontWeight.Black)
                        Text(
                            if (isoImage.isBlank())
                                "ORVEXA mở trang ISO Windows 10 22H2 chính thức của Microsoft bên trong app. Chọn English International rồi tải bản 64-bit; ORVEXA tự nhận liên kết Microsoft, tải file và kiểm tra SHA-256."
                            else
                                "Đã tải và xác minh: $isoImageName",
                            color = RedBoxTextPrimary,
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )
                        Text(
                            WindowsGuestImageCatalog.windows10_22h2.description,
                            color = secondaryText,
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                        if (isoImage.isBlank()) {
                            Button(
                                onClick = { showWindowsIsoWebView = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Tải Windows 10 ngay trong app")
                            }
                            OutlinedButton(
                                onClick = {
                                    isoPicker.launch(arrayOf("application/octet-stream", "application/x-iso9660-image", "*/*"))
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Chọn ISO khác (tùy chọn)")
                            }
                        }
                    }
                }
            }

            if (showWindowsIsoWebView) {
                AlertDialog(
                    onDismissRequest = { showWindowsIsoWebView = false },
                    title = {
                        Text("Tải Windows 10 từ Microsoft")
                    },
                    text = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(510.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "Trong trang dưới đây, chọn Windows 10 22H2 → English International → Confirm → Download 64-bit. Khi bấm liên kết tải, ORVEXA sẽ tự tải và xác minh SHA-256.",
                                color = RedBoxTextPrimary,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                            AndroidView(
                                factory = { webContext ->
                                    WebView(webContext).apply {
                                        settings.javaScriptEnabled = true
                                        settings.domStorageEnabled = true
                                        webViewClient = WebViewClient()
                                        setDownloadListener { url, _, _, _, _ ->
                                            if (!url.isNullOrBlank()) {
                                                startWindowsIsoDownload(url)
                                            } else {
                                                Toast.makeText(
                                                    context,
                                                    "Microsoft chưa cung cấp liên kết tải ISO.",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                        loadUrl(WindowsGuestImageCatalog.windows10_22h2.microsoftDownloadPage)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(420.dp)
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showWindowsIsoWebView = false }) {
                            Text("Đóng")
                        }
                    }
                )
            }

            if (storageBusyMessage != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = surface,
                    border = androidx.compose.foundation.BorderStroke(1.dp, RedBoxCardBorder)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(17.dp), strokeWidth = 2.dp, color = red)
                            Spacer(Modifier.width(9.dp))
                            Text(storageBusyMessage ?: "Đang chuẩn bị máy…", color = RedBoxTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (creationProgressPercent != null) {
                            LinearProgressIndicator(
                                progress = { (creationProgressPercent ?: 0) / 100f },
                                modifier = Modifier.fillMaxWidth(),
                                color = red,
                                trackColor = RedBoxDivider
                            )
                        }
                    }
                }
            }
        }
    }

}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String,
    surfaceColor: Color,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(containerColor = surfaceColor)
    ) {
        Column(
            modifier = Modifier.padding(18.dp)
        ) {
            Text(
                text = title,
                color = RedBoxTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = subtitle,
                color = RedBoxTextSecondary,
                fontSize = 12.sp
            )

            Spacer(modifier = Modifier.height(12.dp))

            content()
        }
    }
}

@Composable
private fun BoxSelector(
    value: String,
    expanded: Boolean,
    onClick: () -> Unit,
    surfaceColor: Color,
    accent: Color
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = surfaceColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = value,
                color = RedBoxTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = if (expanded) "▲" else "▼",
                color = accent,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
private fun FileSection(
    title: String,
    description: String,
    fileName: String,
    selected: Boolean,
    buttonText: String,
    surfaceColor: Color,
    accent: Color,
    onSelect: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = surfaceColor)
    ) {
        Column(
            modifier = Modifier.padding(18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = RedBoxIconBoxBg
                ) {
                    BoxedFileIcon(accent = accent)
                }

                Spacer(modifier = Modifier.padding(horizontal = 6.dp))

                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = title,
                        color = RedBoxTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        text = description,
                        color = RedBoxTextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Button(
                onClick = onSelect,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = accent,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = buttonText,
                    fontWeight = FontWeight.Bold
                )
            }

            if (selected && fileName.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = RedBoxChipBg
                ) {
                    Text(
                        text = "✓  $fileName",
                        modifier = Modifier.padding(12.dp),
                        color = RedBoxTextPrimary,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxedFileIcon(accent: Color) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "▣",
            color = accent,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Consistent theme-safe tint for monochrome OS logo assets:
 * - Windows: vibrant Windows Blue (#00A4EF) in both Dark & Light modes
 * - Linux: crisp White in Dark Mode (and deep charcoal in Light Mode for contrast)
 * - Android: keeps its native green artwork
 */
@Composable
fun redBoxOsLogoColorFilter(drawableId: Int): ColorFilter? = when (drawableId) {
    R.drawable.redbox_windows_logo -> ColorFilter.tint(Color(0xFF00A4EF))
    R.drawable.redbox_linux_logo -> ColorFilter.tint(if (RedBoxIsDark) Color.White else Color(0xFF1F242D))
    else -> null
}

@Composable
private fun RedBoxOsTile(
    name: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val borderColor = if (selected) accent else RedBoxCardBorder
    Surface(
        modifier = modifier.height(90.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = if (selected) accent.copy(alpha = 0.14f) else RedBoxSurface,
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            when (name) {
                "Windows" -> Image(
                    painter = painterResource(id = R.drawable.redbox_windows_logo),
                    contentDescription = "Windows logo",
                    colorFilter = redBoxOsLogoColorFilter(R.drawable.redbox_windows_logo),
                    modifier = Modifier.size(30.dp)
                )
                "Linux" -> Image(
                    painter = painterResource(id = R.drawable.redbox_linux_logo),
                    contentDescription = "Linux logo",
                    colorFilter = redBoxOsLogoColorFilter(R.drawable.redbox_linux_logo),
                    modifier = Modifier.size(30.dp)
                )
                "Android" -> Image(
                    painter = painterResource(id = R.drawable.redbox_android_logo),
                    contentDescription = "Android logo",
                    modifier = Modifier.size(30.dp)
                )
                else -> Icon(
                    imageVector = Icons.Filled.Storage,
                    contentDescription = "Other operating system",
                    tint = if (selected) accent else RedBoxTextSecondary,
                    modifier = Modifier.size(30.dp)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (selected) Icon(Icons.Filled.CheckCircle, null, tint = accent, modifier = Modifier.size(16.dp))
            }
        }
    }
}
