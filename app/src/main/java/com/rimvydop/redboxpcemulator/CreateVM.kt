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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowQuay lại
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Lưu trữ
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
private fun ensureAndroidX86LiveIso(context: android.content.Context): File {
    val expectedSha256 = "91cedb534ba095a0c9b3eceede4147967fd27beea9bba640776f787dc3555021"
    val url = "https://sourceforge.net/projects/android-x86/files/Release%209.0/android-x86_64-9.0-r2.iso/download"
    val directory = File(context.filesDir, "os-images")
    if (!directory.exists() && !directory.mkdirs()) {
        throw java.io.IOException("Could not create the Android image cache folder")
    }
    val target = File(directory, "android-x86_64-9.0-r2.iso")

    fun sha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    if (target.isFile && target.length() > 900_000_000L && sha256(target) == expectedSha256) {
        return target
    }

    val availableBytes = android.os.StatFs(context.filesDir.absolutePath).availableBytes
    if (availableBytes < 1_150_000_000L) {
        throw java.io.IOException("At least 1.2 GB of free app storage is needed to download Android-x86")
    }

    val partial = File(directory, target.name + ".part")
    if (partial.exists() && !partial.delete()) {
        throw java.io.IOException("Could not clear an incomplete Android download")
    }

    val connection = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
        requestMethod = "GET"
        instanceFollowRedirects = true
        connectTimeout = 30_000
        readTimeout = 120_000
        setRequestProperty("User-Agent", "ORVEXA-VM Android")
        setRequestProperty("Accept", "application/octet-stream,*/*")
    }

    try {
        val response = connection.responseCode
        if (response !in 200..299) {
            throw java.io.IOException("Android download server returned HTTP " + response)
        }

        val digest = java.security.MessageDigest.getInstance("SHA-256")
        var downloaded = 0L
        connection.inputStream.buffered().use { input ->
            partial.outputStream().buffered().use { output ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    downloaded += read
                }
                output.flush()
            }
        }

        if (downloaded < 900_000_000L) {
            throw java.io.IOException("The downloaded Android image is incomplete (" + downloaded + " bytes)")
        }
        val actualSha256 = digest.digest().joinToString("") { byte -> "%02x".format(byte) }
        if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
            throw java.io.IOException("Android ISO checksum verification failed")
        }

        if (target.exists() && !target.delete()) {
            throw java.io.IOException("Could not replace the old Android ISO")
        }
        if (!partial.renameTo(target)) {
            throw java.io.IOException("Could not save the verified Android ISO")
        }
        return target
    } catch (error: Throwable) {
        partial.delete()
        throw error
    } finally {
        connection.disconnect()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TạoVMScreen(
    onQuay lại: () -> Unit,
    onVMTạod: (VMChế độl) -> Unit
) {
    var vmName by remember { mutableStateOf("ORVEXA Android") }
    var architecture by remember { mutableStateOf("x86_64") }
    var ram by remember { mutableStateOf("1024 MB") }
    var cpuCores by remember { mutableStateOf("2 cores") }

    // Performance tuning
    var performancePreset by remember { mutableStateOf("Compatibility") }
    var cpuChế độl by remember { mutableStateOf("qemu64") }
    var cpuFlags by remember { mutableStateOf("") }
    var tcgCache by remember { mutableStateOf("128 MB") }
    var multiThreadedTcg by remember { mutableStateOf(true) }
    var machineType by remember { mutableStateOf("pc") }
    var diskInterface by remember { mutableStateOf("IDE") }
    var displayBộ điều hợp by remember { mutableStateOf("Standard VGA") }
    var threeDAcceleration by remember { mutableStateOf(false) }
    var graphicsEngine by remember { mutableStateOf("RGE") }

    // v1.5.0 Hardware & Optimization options
    var displayResolution by remember { mutableStateOf("Auto") }
    var vramMb by remember { mutableStateOf(32) }
    var diskCacheChế độ by remember { mutableStateOf("Writeback") }
    var bootMenu by remember { mutableStateOf(false) }
    var virtioBalloon by remember { mutableStateOf(false) }
    var usbDriveImage by remember { mutableStateOf("") }
    var usbDriveImageName by remember { mutableStateOf("") }

    // RedBox blank disk creator.
    var showTạoDiskDialog by remember { mutableStateOf(false) }
    var showCpuOptions by remember { mutableStateOf(false) }
    var showRamOptions by remember { mutableStateOf(false) }
    var showMáy ảoOptions by remember { mutableStateOf(false) }
    var newDiskName by remember { mutableStateOf("OrvexaDisk.img") }
    var newDiskSizeGb by remember { mutableStateOf(32) }

    // Network
    var networkEnabled by remember { mutableStateOf(true) }
    var networkBộ điều hợp by remember { mutableStateOf("Realtek RTL8139") }
    var networkChế độ by remember { mutableStateOf("User (NAT)") }
    var qemuParams by remember { mutableStateOf("") }
    var biosDate by remember { mutableStateOf("Default") }
    var soundCard by remember { mutableStateOf("Intel HDA") }
    var audioQuay lạiend by remember { mutableStateOf("Default") }
    var bootPriority by remember { mutableStateOf("CD/DVD ISO First") }
    var firmwareChế độ by remember { mutableStateOf("Legacy BIOS") }
    var highPriority by remember { mutableStateOf(true) }

    // v1.4.2 Performance & Control options (safe crash-free defaults)
    var usbController by remember { mutableStateOf("UHCI") }
    var pointerChế độ by remember { mutableStateOf("Tablet") }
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
    var cpuChế độlMenu by remember { mutableStateOf(false) }
    var tcgCacheMenu by remember { mutableStateOf(false) }
    var machineTypeMenu by remember { mutableStateOf(false) }
    var diskInterfaceMenu by remember { mutableStateOf(false) }
    var displayBộ điều hợpMenu by remember { mutableStateOf(false) }
    var graphicsEngineMenu by remember { mutableStateOf(false) }
    var networkBộ điều hợpMenu by remember { mutableStateOf(false) }
    var networkChế độMenu by remember { mutableStateOf(false) }

    val context = androidx.compose.ui.platform.LocalContext.current
    val ioScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    var createStep by remember { mutableStateOf(0) }
    var selectedOs by remember { mutableStateOf("Android") }
    var storageBusyMessage by remember { mutableStateOf<String?>(null) }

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

    val createDiskLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TạoDocument("application/octet-stream")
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
                        "Tạod $finalName ($requestedSizeGb GB)",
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
                    RedBoxSafeIo.queryDocumentMeta(context, uri, fallbackName = "ISO trình điều khiển").displayName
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
    val background = RedBoxQuay lạiground
    val surface = RedBoxSurface
    val surfaceVariant = RedBoxSurfaceElevated
    val secondaryText = RedBoxTextSecondary

    if (showCpuOptions) {
        AlertDialog(
            onDismissRequest = { showCpuOptions = false },
            title = { Text("Tùy chọn CPU", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Số lõi CPU (tối ưu đa lõi)", fontWeight = FontWeight.SemiBold)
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

                    Text("Chế độ hiệu năng", fontWeight = FontWeight.SemiBold)
                    listOf("Compatibility", "Balanced", "Performance", "Turbo", "Custom").forEach { option ->
                        FilterChip(
                            selected = performancePreset == option,
                            onClick = {
                                performancePreset = option
                                when (option) {
                                    "Compatibility" -> {
                                        cpuChế độl = "Default"
                                        tcgCache = "128 MB"
                                        multiThreadedTcg = false
                                        machineType = "pc"
                                        usbController = "UHCI"
                                        disableHpet = false
                                    }
                                    "Balanced" -> {
                                        cpuChế độl = "Default"
                                        tcgCache = "256 MB"
                                        multiThreadedTcg = true
                                        machineType = "pc"
                                        usbController = "XHCI"
                                        disableHpet = false
                                    }
                                    "Performance" -> {
                                        cpuChế độl = "Haswell"
                                        cpuCores = "4 cores"
                                        tcgCache = "256 MB"
                                        multiThreadedTcg = true
                                        highPriority = true
                                        machineType = "pc"
                                        diskInterface = "AHCI"
                                        displayBộ điều hợp = "Standard VGA"
                                        usbController = "XHCI"
                                        disableHpet = false
                                        virtioIoThread = false
                                        bigCorePinning = true
                                    }
                                    "Turbo" -> {
                                        cpuChế độl = "Haswell"
                                        cpuCores = "4 cores"
                                        tcgCache = "256 MB"
                                        multiThreadedTcg = true
                                        highPriority = true
                                        machineType = "q35"
                                        diskInterface = "AHCI"
                                        displayBộ điều hợp = "Standard VGA"
                                        graphicsEngine = "RGE"
                                        usbController = "XHCI"
                                        pointerChế độ = "Tablet"
                                        disableHpet = false
                                        virtioIoThread = false
                                        bigCorePinning = true
                                    }
                                }
                            },
                            label = { Text(option) }
                        )
                    }

                    Text("Mẫu CPU (Atom N270 trở lên)", fontWeight = FontWeight.SemiBold)
                    val cpuChế độlRows = remember { RedBoxCpuCatalog.models.chunked(3) }
                    cpuChế độlRows.forEach { rowChế độls ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            rowChế độls.forEach { spec ->
                                FilterChip(
                                    selected = cpuChế độl == spec.id,
                                    onClick = {
                                        cpuChế độl = spec.id
                                        performancePreset = "Custom"
                                    },
                                    label = { Text(spec.label, fontSize = 11.sp, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    Text("Cờ CPU", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Tính năng CPU tùy chọn. Nếu để Mặc định, ORVEXA sẽ dùng qemu64 khi bật cờ CPU.",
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

                    Text("Bộ nhớ đệm TCG", fontWeight = FontWeight.SemiBold)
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
                            Text("TCG đa luồng", fontWeight = FontWeight.SemiBold)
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
                TextButton(onClick = { showCpuOptions = false }) { Text("Xong") }
            }
        )
    }

    if (showRamOptions) {
        AlertDialog(
            onDismissRequest = { showRamOptions = false },
            title = { Text("Tùy chọn RAM", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Chọn dung lượng bộ nhớ máy ảo được phép sử dụng.",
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
                TextButton(onClick = { showRamOptions = false }) { Text("Xong") }
            }
        )
    }

    if (showMáy ảoOptions) {
        AlertDialog(
            onDismissRequest = { showMáy ảoOptions = false },
            title = { Text("Tùy chọn bo mạch", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Chọn chipset máy tính được mô phỏng cho máy ảo này.",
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
                TextButton(onClick = { showMáy ảoOptions = false }) { Text("Xong") }
            }
        )
    }

    if (showTạoDiskDialog) {
        AlertDialog(
            onDismissRequest = { showTạoDiskDialog = false },
            title = { Text("Tạo ổ đĩa mới") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newDiskName,
                        onValueChange = { newDiskName = it },
                        label = { Text("Tên ổ đĩa") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "Dung lượng ổ đĩa",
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
                        text = "Ổ đĩa dạng thưa: ban đầu gần như không chiếm dung lượng, chỉ tăng khi hệ điều hành ghi dữ liệu.",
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
                        showTạoDiskDialog = false
                        createDiskLauncher.launch(safeName)
                    }
                ) {
                    Text("Tạo")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showTạoDiskDialog = false }
                ) {
                    Text("Hủy")
                }
            }
        )
    }

    val stepTitles = listOf("Máy ảo", "Lưu trữ", "Thiết bị", "Nâng cao")
    LaunchedEffect(createStep) { scrollState.scrollTo(0) }

    Scaffold(
        containerColor = background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Tạo your PC",
                            color = RedBoxTextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 19.sp
                        )
                        Text(
                            text = "ORVEXA  /  BƯỚC ${createStep + 1}/${stepTitles.size}",
                            color = secondaryText,
                            fontSize = 11.sp
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (createStep > 0) createStep-- else onQuay lại()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ArrowQuay lại,
                            contentDescription = "Quay lại",
                            tint = RedBoxTextPrimary
                        )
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
                shadowElevation = 12.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        stepTitles.forEachIndexed { index, title ->
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp),
                                shape = RoundedCornerShape(99.dp),
                                color = if (index <= createStep) red else RedBoxDivider
                            ) {}
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (createStep > 0) {
                            OutlinedButton(
                                onClick = { createStep-- },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Quay lại")
                            }
                        }

                        if (createStep < stepTitles.lastIndex) {
                            Button(
                                onClick = { createStep++ },
                                enabled = if (createStep == 0) vmName.isNotBlank() else true,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(15.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = red,
                                    contentColor = Color.White,
                                    disabledContainerColor = red.copy(alpha = 0.25f),
                                    disabledContentColor = RedBoxTextMuted
                                )
                            ) {
                                Text("Tiếp tục  →", fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Button(
                                onClick = {
                                    val createVmWithDisk: (String, String) -> Unit = { diskPath, diskName ->
                                        val newVM = VMChế độl(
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
                                            cpuChế độl = cpuChế độl,
                                            cpuFlags = cpuFlags,
                                            tcgCache = tcgCache,
                                            multiThreadedTcg = multiThreadedTcg,
                                            machineType = machineType,
                                            diskInterface = diskInterface,
                                            displayBộ điều hợp = displayBộ điều hợp,
                                            threeDAcceleration = threeDAcceleration && displayBộ điều hợp == "VirtIO VGA",
                                            graphicsEngine = graphicsEngine,
                                            networkEnabled = networkEnabled,
                                            networkBộ điều hợp = networkBộ điều hợp,
                                            networkChế độ = networkChế độ,
                                            qemuParams = qemuParams.trim(),
                                            biosDate = biosDate.trim().ifBlank { "Default" },
                                            soundCard = soundCard,
                                            audioQuay lạiend = audioQuay lạiend,
                                            bootPriority = if (selectedOs.equals("Android", ignoreCase = true) && isoImage.isNotBlank()) "CD/DVD ISO First" else if (diskImage.isBlank() && isoImage.isNotBlank()) "CD/DVD ISO First" else bootPriority,
                                            firmwareChế độ = firmwareChế độ,
                                            highPriority = highPriority,
                                            usbController = usbController,
                                            pointerChế độ = pointerChế độ,
                                            disableHpet = disableHpet,
                                            virtioIoThread = virtioIoThread,
                                            bigCorePinning = bigCorePinning,
                                            portForwards = portForwards.trim(),
                                            displayResolution = displayResolution,
                                            vramMb = vramMb,
                                            diskCacheChế độ = diskCacheChế độ,
                                            bootMenu = bootMenu,
                                            virtioBalloon = virtioBalloon,
                                            usbDriveImage = usbDriveImage,
                                            usbDriveImageName = usbDriveImageName
                                        )
                                        onVMTạod(newVM)
                                    }

                                    val prepareDiskAndTạoVm: () -> Unit = {
                                        if (diskImage.isNotBlank()) {
                                            createVmWithDisk(diskImage, diskImageName)
                                        } else {
                                            storageBusyMessage = "Preparing a private 32 GB system disk..."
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
                                                        java.io.RandomAccessFile(image, "rw").use { disk ->
                                                            disk.setLength(32L * 1024L * 1024L * 1024L)
                                                        }
                                                        if (image.length() != 32L * 1024L * 1024L * 1024L) {
                                                            throw IllegalStateException("Could not size the virtual disk")
                                                        }
                                                        Pair(image, null)
                                                    } catch (error: Throwable) {
                                                        Pair(null, error.message ?: error.javaClass.simpleName)
                                                    }
                                                }
                                                storageBusyMessage = null
                                                val createdDisk = diskResult.first
                                                if (createdDisk != null) {
                                                    diskImage = createdDisk.absolutePath
                                                    diskImageName = createdDisk.name
                                                    Toast.makeText(
                                                        context,
                                                        "Private system disk created: " + createdDisk.name + " (32 GB)",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                    createVmWithDisk(createdDisk.absolutePath, createdDisk.name)
                                                } else {
                                                    Toast.makeText(
                                                        context,
                                                        "Could not prepare the system disk: " + diskResult.second,
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                            }
                                        }
                                    }

                                    if (selectedOs.equals("Android", ignoreCase = true) && isoImage.isBlank()) {
                                        storageBusyMessage = "Downloading Android-x86 9.0 (about 966 MB)..."
                                        ioScope.launch {
                                            val isoResult: Pair<File?, String?> = withContext(Dispatchers.IO) {
                                                try {
                                                    Pair(ensureAndroidX86LiveIso(context), null)
                                                } catch (error: Throwable) {
                                                    Pair(null, error.message ?: error.javaClass.simpleName)
                                                }
                                            }
                                            val downloadedIso = isoResult.first
                                            if (downloadedIso == null) {
                                                storageBusyMessage = null
                                                Toast.makeText(
                                                    context,
                                                    "Android download failed: " + isoResult.second,
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            } else {
                                                isoImage = downloadedIso.absolutePath
                                                isoImageName = downloadedIso.name
                                                bootPriority = "CD/DVD ISO First"
                                                Toast.makeText(
                                                    context,
                                                    "Android-x86 ready. Preparing your VM...",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                                prepareDiskAndTạoVm()
                                            }
                                        }
                                    } else {
                                        prepareDiskAndTạoVm()
                                    }                                }
                                },
                                enabled = vmName.isNotBlank() && storageBusyMessage == null,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(15.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = red,
                                    contentColor = Color.White,
                                    disabledContainerColor = red.copy(alpha = 0.25f),
                                    disabledContentColor = RedBoxTextMuted
                                )
                            ) {
                                Text(
                                    if (storageBusyMessage != null) "Finishing storage..." else "Tạo VM",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(background)
                .verticalScroll(scrollState)
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            storageBusyMessage?.let { statusMsg ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = surfaceVariant,
                    border = androidx.compose.foundation.BorderStroke(1.dp, red.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = red
                        )
                        Text(
                            text = statusMsg,
                            color = RedBoxTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, RedBoxCardBorder)
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.redbox_logo),
                            contentDescription = "RedBox logo",
                            modifier = Modifier.size(54.dp).clip(RoundedCornerShape(14.dp))
                        )
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text("CẤU HÌNH MÁY ẢO", color = red, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(stepTitles[createStep], color = RedBoxTextPrimary, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                            Text("Bước ${createStep + 1}/4 · Bộ cấu hình ORVEXA", color = secondaryText, fontSize = 12.sp)
                        }
                    }
                    LinearProgressIndicator(
                        progress = { (createStep + 1) / 4f },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(9.dp)),
                        color = red,
                        trackColor = RedBoxDivider
                    )
                }
            }

            AnimatedContent(
                targetState = createStep,
                transitionSpec = {
                    (fadeIn(tween(240)) + slideInHorizontally(tween(260)) { it / 5 }) togetherWith
                        (fadeOut(tween(120)) + slideOutHorizontally(tween(180)) { -it / 6 })
                },
                label = "RedBox setup steps"
            ) { animatedStep ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (animatedStep) {
                0 -> {
                    Text("CHỌN HỆ ĐIỀU HÀNH", color = secondaryText, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Windows", "Linux").forEach { os ->
                            RedBoxOsTile(os, selectedOs == os, red, Modifier.weight(1f)) { selectedOs = os }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Android", "Khác").forEach { os ->
                            RedBoxOsTile(os, selectedOs == os, red, Modifier.weight(1f)) { selectedOs = os }
                        }
                    }
                    Text("Lựa chọn này dùng để thiết lập cấu hình phù hợp; bạn vẫn có thể đổi kiến trúc và thiết bị.", color = secondaryText, fontSize = 11.sp)

                    // v1.4.0 One-Tap OS Quick-Setup Templates
                    SectionCard(
                        "ONE-TAP OS QUICK-SETUP",
                        "Auto-configures optimal CPU, RAM, chipset, USB, HPET & audio in one tap.",
                        surface
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val presetRows = remember { RedBoxOsPresetCatalog.presets.chunked(2) }
                            presetRows.forEach { rowPresets ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowPresets.forEach { preset ->
                                        val isApplied = selectedPresetId == preset.id
                                        Surface(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable {
                                                    selectedPresetId = preset.id
                                                    selectedOs = preset.osCategory
                                                    if (vmName.isBlank()) vmName = preset.title.substringBefore(" (")
                                                    architecture = preset.architecture
                                                    ram = preset.ram
                                                    cpuCores = preset.cpuCores
                                                    cpuChế độl = preset.cpuChế độl
                                                    tcgCache = preset.tcgCache
                                                    multiThreadedTcg = preset.multiThreadedTcg
                                                    machineType = preset.machineType
                                                    diskInterface = preset.diskInterface
                                                    displayBộ điều hợp = preset.displayBộ điều hợp
                                                    soundCard = preset.soundCard
                                                    networkBộ điều hợp = preset.networkBộ điều hợp
                                                    usbController = preset.usbController
                                                    pointerChế độ = preset.pointerChế độ
                                                    disableHpet = preset.disableHpet
                                                    virtioIoThread = preset.virtioIoThread
                                                    bigCorePinning = preset.bigCorePinning
                                                    performancePreset = preset.performancePreset
                                                    Toast.makeText(context, "Applied ${preset.title} preset", Toast.LENGTH_SHORT).show()
                                                },
                                            shape = RoundedCornerShape(14.dp),
                                            color = if (isApplied) red.copy(alpha = 0.16f) else RedBoxSurfaceElevated,
                                            border = androidx.compose.foundation.BorderStroke(
                                                1.dp,
                                                if (isApplied) red else RedBoxCardBorder
                                            )
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp)) {
                                                Text(
                                                    text = preset.title,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp,
                                                    color = RedBoxTextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = preset.subtitle,
                                                    fontSize = 10.sp,
                                                    color = secondaryText,
                                                    maxLines = 2,
                                                    lineHeight = 13.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SectionCard("MACHINE IDENTITY", "Give your virtual PC a name and architecture.", surface) {
                        OutlinedTextField(
                            value = vmName,
                            onValueChange = { vmName = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = {
                                Text(
                                    "Tên máy ảo",
                                    color = RedBoxTextSecondary
                                )
                            },
                            placeholder = {
                                Text(
                                    "Máy tính ${selectedOs}",
                                    color = RedBoxTextMuted
                                )
                            },
                            textStyle = androidx.compose.ui.text.TextStyle(
                                color = RedBoxTextPrimary
                            ),
                            singleLine = true,
                            shape = RoundedCornerShape(18.dp),
                            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                focusedTextColor = RedBoxTextPrimary,
                                unfocusedTextColor = RedBoxTextPrimary,
                                disabledTextColor = RedBoxTextPrimary,
                                cursorColor = red,
                                focusedLabelColor = red,
                                unfocusedLabelColor = RedBoxTextSecondary,
                                focusedBorderColor = red,
                                unfocusedBorderColor = RedBoxCardBorder,
                                focusedPlaceholderColor = RedBoxTextMuted,
                                unfocusedPlaceholderColor = RedBoxTextMuted
                            )
                        )
                        Spacer(Modifier.height(12.dp))
                        Text("Kiến trúc bộ xử lý", color = secondaryText, fontSize = 12.sp)
                        Spacer(Modifier.height(6.dp))
                        BoxSelector(architecture, architectureMenu, { architectureMenu = true }, surfaceVariant, red)
                        DropdownMenu(expanded = architectureMenu, onDismissRequest = { architectureMenu = false }) {
                            listOf("x86_64", "x86").forEach { option ->
                                DropdownMenuItem(text = { Text(option) }, onClick = {
                                    architecture = option
                                    architectureMenu = false
                                })
                            }
                        }
                    }

                    SectionCard("PERFORMANCE LAB", "Tune CPU and memory live. 6 & 8 core multi-core topology + N270+ CPUs supported.", surface) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Computer, contentDescription = null, tint = red)
                            Spacer(Modifier.width(10.dp))
                            Text("LÕI CPU", color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(cpuCores, color = red, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = (cpuCores.substringBefore(' ').toFloatOrNull() ?: 4f),
                            onValueChange = { value ->
                                val options = listOf(1, 2, 4, 6, 8)
                                val nearest = options.minByOrNull { kotlin.math.abs(it - value) } ?: 4
                                cpuCores = "$nearest ${if (nearest == 1) "core" else "cores"}"
                            },
                            valueRange = 1f..8f,
                            steps = 6
                        )
                        OutlinedButton(onClick = { showCpuOptions = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("CPU nâng cao · ${RedBoxCpuCatalog.labelFor(cpuChế độl)} · $performancePreset")
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Memory, contentDescription = null, tint = red)
                            Spacer(Modifier.width(10.dp))
                            Text("BỘ NHỚ", color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(ram, color = red, fontWeight = FontWeight.Bold)
                        }
                        val ramChoices = listOf(128, 256, 384, 512, 640, 768, 1024, 2048, 4096, 6144, 8192)
                        val ramIndex = ramChoices.indexOf(ram.substringBefore(' ').toIntOrNull() ?: 4096).coerceAtLeast(0)
                        Slider(
                            value = ramIndex.toFloat(),
                            onValueChange = { ram = "${ramChoices[it.roundToInt().coerceIn(0, ramChoices.lastIndex)]} MB" },
                            valueRange = 0f..ramChoices.lastIndex.toFloat(),
                            steps = ramChoices.size - 2
                        )
                        OutlinedButton(onClick = { showRamOptions = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Tất cả tùy chọn RAM")
                        }
                    }
                    SectionCard("CHIPSET", "Choose the emulated PC motherboard.", surface) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf("pc" to "i440FX", "q35" to "Q35").forEach { (value, title) ->
                                OutlinedButton(
                                    onClick = {
                                        machineType = value
                                        if (value == "q35" && diskInterface == "IDE") diskInterface = "AHCI"
                                        performancePreset = "Custom"
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (machineType == value) red.copy(alpha = .18f) else Color.Transparent,
                                        contentColor = if (machineType == value) red else secondaryText
                                    )
                                ) { Text(if (machineType == value) "✓ $title" else title) }
                            }
                        }
                    }
                }

                1 -> {
                    SectionCard(
                        title = "Disk Interface",
                        subtitle = when (diskInterface) {
                            "IDE" -> "Legacy-compatible storage on PC (i440FX)."
                            "VirtIO Block" -> "Fast paravirtualized storage with dedicated iothread."
                            "VirtIO SCSI" -> "Ultra-fast modern paravirtualized SCSI with dedicated iothread."
                            else -> "SATA-style AHCI storage for supported guests."
                        },
                        surfaceColor = surface
                    ) {
                        BoxSelector(
                            value = diskInterface,
                            expanded = diskInterfaceMenu,
                            onClick = { diskInterfaceMenu = true },
                            surfaceColor = surfaceVariant,
                            accent = red
                        )
                        DropdownMenu(
                            expanded = diskInterfaceMenu,
                            onDismissRequest = { diskInterfaceMenu = false }
                        ) {
                            listOf("AHCI", "IDE", "VirtIO Block", "VirtIO SCSI").forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option) },
                                    onClick = {
                                        diskInterface = option
                                        if (diskInterface == "IDE") {
                                            machineType = "pc"
                                            performancePreset = "Custom"
                                        }
                                        diskInterfaceMenu = false
                                    }
                                )
                            }
                        }
                    }

                    SectionCard(
                        title = "Firmware",
                        subtitle = "Choose the firmware used to start this virtual machine.",
                        surfaceColor = surface
                    ) {
                        listOf("Legacy BIOS", "UEFI (EDK2)").forEach { option ->
                            FilterChip(
                                selected = firmwareChế độ == option,
                                onClick = { firmwareChế độ = option },
                                label = { Text(option) }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }

                        Text(
                            text = if (firmwareChế độ == "UEFI (EDK2)")
                                "Uses RedBox's bundled EDK2 x86_64 UEFI firmware. Choose this for UEFI-capable operating systems."
                            else
                                "Uses the existing SeaBIOS-compatible legacy firmware. Recommended for existing RedBox VMs.",
                            color = secondaryText,
                            fontSize = 12.sp
                        )
                    }

                    SectionCard(
                        title = "High Priority",
                        subtitle = "Give the QEMU VM worker a higher Android scheduling priority.",
                        surfaceColor = surface
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (highPriority) "Enabled" else "Disabled",
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "May help RedBox stay responsive under load. Android can still limit CPU scheduling and background execution.",
                                    color = secondaryText,
                                    fontSize = 12.sp
                                )
                            }
                            Switch(
                                checked = highPriority,
                                onCheckedChange = { highPriority = it }
                            )
                        }
                    }

                    SectionCard(
                        title = "Boot Priority",
                        subtitle = "Choose which bootable device RedBox tries first.",
                        surfaceColor = surface
                    ) {
                        listOf("Hard Disk First", "CD/DVD ISO First").forEach { option ->
                            FilterChip(
                                selected = bootPriority == option,
                                onClick = { bootPriority = option },
                                label = { Text(option) }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }

                        Text(
                            text = if (bootPriority == "CD/DVD ISO First")
                                "Useful while installing an operating system from the ISO hệ điều hành."
                            else
                                "Recommended after installation so the virtual hard disk boots first.",
                            color = secondaryText,
                            fontSize = 12.sp
                        )
                    }

                    FileSection(
                        title = "Ổ đĩa hệ thống",
                        description = "Selected guest disk. If none is selected, ORVEXA creates a private sparse 32 GB disk automatically.",
                        fileName = diskImageName,
                        selected = diskImage.isNotEmpty(),
                        buttonText = if (diskImage.isEmpty()) "Chọn ổ đĩa" else "Đổi ổ đĩa",
                        surfaceColor = surface,
                        accent = red,
                        onSelect = {
                            diskPicker.launch(
                                arrayOf("application/octet-stream", "application/x-qcow2", "*/*")
                            )
                        }
                    )

                    OutlinedButton(
                        onClick = { showTạoDiskDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("＋ Tạo Blank Disk")
                    }

                    FileSection(
                        title = "ISO hệ điều hành",
                        description = "Optional boot or operating-system installation media.",
                        fileName = isoImageName,
                        selected = isoImage.isNotEmpty(),
                        buttonText = if (isoImage.isEmpty()) "Chọn ISO" else "Đổi ISO",
                        surfaceColor = surface,
                        accent = red,
                        onSelect = {
                            isoPicker.launch(
                                arrayOf("application/x-iso9660-image", "application/octet-stream", "*/*")
                            )
                        }
                    )

                    FileSection(
                        title = "ISO trình điều khiển",
                        description = "Optional second CD-ROM, useful for VirtIO drivers.",
                        fileName = driverIsoImageName,
                        selected = driverIsoImage.isNotEmpty(),
                        buttonText = if (driverIsoImage.isEmpty()) "Chọn ISO trình điều khiển" else "Đổi ISO trình điều khiển",
                        surfaceColor = surface,
                        accent = red,
                        onSelect = {
                            driverIsoPicker.launch(
                                arrayOf("application/x-iso9660-image", "application/octet-stream", "*/*")
                            )
                        }
                    )

                    FileSection(
                        title = "Shared Hard Drive",
                        description = "Optional second virtual disk for guest file transfer.",
                        fileName = sharedDiskImageName,
                        selected = sharedDiskImage.isNotEmpty(),
                        buttonText = if (sharedDiskImage.isEmpty()) "Select Shared Drive" else "Change Shared Drive",
                        surfaceColor = surface,
                        accent = red,
                        onSelect = {
                            sharedDiskPicker.launch(
                                arrayOf("application/octet-stream", "application/x-qcow2", "*/*")
                            )
                        }
                    )

                    FileSection(
                        title = "Virtual USB Flash Drive (v1.5)",
                        description = "Optional removable USB thumb drive (.img/.raw/.qcow2) attached over USB.",
                        fileName = usbDriveImageName,
                        selected = usbDriveImage.isNotEmpty(),
                        buttonText = if (usbDriveImage.isEmpty()) "Select USB Drive Image" else "Change USB Drive",
                        surfaceColor = surface,
                        accent = red,
                        onSelect = {
                            usbDrivePicker.launch(
                                arrayOf("application/octet-stream", "application/x-qcow2", "*/*")
                            )
                        }
                    )

                    SectionCard(
                        title = "Disk Cache Chế độ (v1.5)",
                        subtitle = if (diskCacheChế độ == "Turbo (No-Flush)")
                            "2x–4x faster Windows/Linux setup & boot by skipping host fsync."
                        else
                            "Writeback (balanced safety & speed).",
                        surfaceColor = surface
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf("Writeback", "Turbo (No-Flush)").forEach { mode ->
                                FilterChip(
                                    selected = diskCacheChế độ == mode,
                                    onClick = { diskCacheChế độ = mode },
                                    label = { Text(mode, fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    SectionCard(
                        title = "Shared Folder",
                        subtitle = "Import Android files into a Windows-readable QEMU VVFAT drive.",
                        surfaceColor = surface
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (sharedFolderEnabled) "Enabled" else "Disabled",
                                    color = RedBoxTextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    if (sharedFolderLastFileName.isNotEmpty())
                                        "Last added: $sharedFolderLastFileName"
                                    else
                                        "No imported file yet",
                                    color = secondaryText,
                                    fontSize = 12.sp
                                )
                            }
                            Switch(
                                checked = sharedFolderEnabled,
                                onCheckedChange = {
                                    sharedFolderEnabled = it
                                    if (it) {
                                        sharedDiskImage = ""
                                        sharedDiskImageName = ""
                                    }
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Button(
                            onClick = { sharedFolderFilePicker.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = red,
                                contentColor = Color.White
                            )
                        ) {
                            Text("Thêm tệp")
                        }
                    }
                }

                2 -> {
                    SectionCard(
                        title = "Display",
                        subtitle = when (displayBộ điều hợp) {
                            "Bochs Display" -> "Chế độrn software framebuffer."
                            "VirtIO VGA" -> "Paravirtualized graphics; guest support may be required."
                            "VMware SVGA-II" -> "Fast SVGA-II adapter with broad Linux/Windows driver support."
                            "QXL VGA" -> "SPICE QXL high-res paravirtualized display adapter."
                            "Cirrus VGA" -> "Legacy adapter for older operating systems."
                            else -> "Standard VGA for broad compatibility."
                        },
                        surfaceColor = surface
                    ) {
                        BoxSelector(
                            value = displayBộ điều hợp,
                            expanded = displayBộ điều hợpMenu,
                            onClick = { displayBộ điều hợpMenu = true },
                            surfaceColor = surfaceVariant,
                            accent = red
                        )
                        DropdownMenu(
                            expanded = displayBộ điều hợpMenu,
                            onDismissRequest = { displayBộ điều hợpMenu = false }
                        ) {
                            listOf("Standard VGA", "Bochs Display", "VirtIO VGA", "VMware SVGA-II", "QXL VGA", "Cirrus VGA").forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option) },
                                    onClick = {
                                        displayBộ điều hợp = option
                                        displayBộ điều hợpMenu = false
                                    }
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Text("Độ phân giải màn hình EDID", color = secondaryText, fontSize = 11.sp)
                        Spacer(Modifier.height(6.dp))
                        listOf(
                            listOf("Auto", "800x600", "1024x768"),
                            listOf("1280x720", "1366x768", "1920x1080")
                        ).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                row.forEach { res ->
                                    FilterChip(
                                        selected = displayResolution == res,
                                        onClick = { displayResolution = res },
                                        label = { Text(res, fontSize = 10.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text("Bộ nhớ đồ họa (VRAM)", color = secondaryText, fontSize = 11.sp)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(16, 32, 64).forEach { mb ->
                                FilterChip(
                                    selected = vramMb == mb,
                                    onClick = { vramMb = mb },
                                    label = { Text("$mb MB", fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    SectionCard(
                        title = "Graphics Engine",
                        subtitle = when (graphicsEngine) {
                            "RGE" -> "RedBox Graphics Engine (Beta) · Pure native direct presentation with lowest latency."
                            else -> "SDL2 · Legacy compatibility backend."
                        },
                        surfaceColor = surface
                    ) {
                        BoxSelector(
                            value = if (graphicsEngine == "RGE") "RGE (đang thử nghiệm)" else "SDL (cũ)",
                            expanded = graphicsEngineMenu,
                            onClick = { graphicsEngineMenu = true },
                            surfaceColor = surfaceVariant,
                            accent = red
                        )
                        DropdownMenu(
                            expanded = graphicsEngineMenu,
                            onDismissRequest = { graphicsEngineMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("RGE (đang thử nghiệm)") },
                                onClick = {
                                    graphicsEngine = "RGE"
                                    graphicsEngineMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("SDL (cũ)") },
                                onClick = {
                                    graphicsEngine = "SDL"
                                    graphicsEngineMenu = false
                                }
                            )
                        }
                    }

                    SectionCard(
                        title = "3D Acceleration",
                        subtitle = if (displayBộ điều hợp == "VirtIO VGA") {
                            if (threeDAcceleration)
                                "Enabled · VirGL/OpenGL ES acceleration"
                            else
                                "Disabled · standard VirtIO VGA"
                        } else {
                            "Available only with VirtIO VGA."
                        },
                        surfaceColor = surface
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (threeDAcceleration && displayBộ điều hợp == "VirtIO VGA") "Enabled" else "Disabled",
                                    color = RedBoxTextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (displayBộ điều hợp == "VirtIO VGA")
                                        "Uses RedBox's existing VirtIO VirGL/GLES path. Guest driver support is still required."
                                    else
                                        "Select VirtIO VGA above to enable this option.",
                                    color = RedBoxTextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            Switch(
                                checked = threeDAcceleration && displayBộ điều hợp == "VirtIO VGA",
                                onCheckedChange = { threeDAcceleration = it },
                                enabled = displayBộ điều hợp == "VirtIO VGA"
                            )
                        }
                    }

                    SectionCard(
                        title = "Network",
                        subtitle = if (networkEnabled) "$networkBộ điều hợp · $networkChế độ" else "No virtual network adapter.",
                        surfaceColor = surface
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (networkEnabled) "Enabled" else "Disabled",
                                modifier = Modifier.weight(1f),
                                color = RedBoxTextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Switch(
                                checked = networkEnabled,
                                onCheckedChange = { networkEnabled = it }
                            )
                        }

                        if (networkEnabled) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Bộ điều hợp", color = secondaryText, fontSize = 11.sp)
                            Spacer(modifier = Modifier.height(5.dp))
                            BoxSelector(
                                value = networkBộ điều hợp,
                                expanded = networkBộ điều hợpMenu,
                                onClick = { networkBộ điều hợpMenu = true },
                                surfaceColor = surfaceVariant,
                                accent = red
                            )
                            DropdownMenu(
                                expanded = networkBộ điều hợpMenu,
                                onDismissRequest = { networkBộ điều hợpMenu = false }
                            ) {
                                listOf(
                                    "Realtek RTL8139",
                                    "Intel E1000",
                                    "Intel E1000E",
                                    "AMD PCnet",
                                    "VirtIO Network",
                                    "NE2000 (PCI)"
                                ).forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option) },
                                        onClick = {
                                            networkBộ điều hợp = option
                                            networkBộ điều hợpMenu = false
                                        }
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Chế độ", color = secondaryText, fontSize = 11.sp)
                            Spacer(modifier = Modifier.height(5.dp))
                            BoxSelector(
                                value = networkChế độ,
                                expanded = networkChế độMenu,
                                onClick = { networkChế độMenu = true },
                                surfaceColor = surfaceVariant,
                                accent = red
                            )
                            DropdownMenu(
                                expanded = networkChế độMenu,
                                onDismissRequest = { networkChế độMenu = false }
                            ) {
                                listOf("User (NAT)").forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option) },
                                        onClick = {
                                            networkChế độ = option
                                            networkChế độMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    SectionCard(
                        title = "Sound Card",
                        subtitle = "Intel HDA runs playback-only in v1.5; VirtIO Sound offers ultra-low overhead on Linux/VirtIO.",
                        surfaceColor = surface
                    ) {
                        listOf("Intel HDA", "VirtIO Sound", "AC97", "Sound Blaster 16", "None (Max Speed)").forEach { option ->
                            FilterChip(
                                selected = soundCard == option,
                                onClick = { soundCard = option },
                                label = { Text(option) }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }

                    SectionCard(
                        title = "Audio Quay lạiend",
                        subtitle = if (audioQuay lạiend == "AAudio")
                            "Experimental low-latency Android output."
                        else
                            "Default SDL Android audio output.",
                        surfaceColor = surface
                    ) {
                        listOf("Default", "AAudio").forEach { option ->
                            FilterChip(
                                selected = audioQuay lạiend == option,
                                onClick = { audioQuay lạiend = option },
                                label = { Text(option) }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                }

                else -> {
                    SectionCard(
                        title = "BIOS / Guest Date",
                        subtitle = "Optional RTC date for Windows beta builds.",
                        surfaceColor = surface
                    ) {
                        listOf("Default", "2001-07-01", "2003-10-01", "2005-04-01").forEach { option ->
                            FilterChip(
                                selected = biosDate == option,
                                onClick = { biosDate = option },
                                label = {
                                    Text(
                                        when (option) {
                                            "Default" -> "Default"
                                            "2001-07-01" -> "2001 (Whistler)"
                                            "2003-10-01" -> "2003 (Longhorn)"
                                            else -> "2005 (Longhorn)"
                                        }
                                    )
                                }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }

                        OutlinedTextField(
                            value = if (biosDate == "Default") "" else biosDate,
                            onValueChange = { biosDate = it.trim().ifBlank { "Default" } },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Ngày tùy chỉnh") },
                            placeholder = { Text("Năm-Tháng-Ngày", color = secondaryText) },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(color = RedBoxTextPrimary)
                        )
                    }

                    SectionCard(
                        title = "v1.5.0 Turbo Optimizations & Input",
                        subtitle = "Event-driven XHCI USB, Direct Touch tablet, BIOS Boot Menu & VirtIO Balloon.",
                        surfaceColor = surface
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf("XHCI" to "USB 3.0 (Fast)", "UHCI" to "USB 1.1 (Win98/7)").forEach { (id, label) ->
                                FilterChip(
                                    selected = usbController == id,
                                    onClick = { usbController = id },
                                    label = { Text(label, fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf("Tablet" to "Direct Touch + Pad", "Mouse" to "Trackpad Only").forEach { (id, label) ->
                                FilterChip(
                                    selected = pointerChế độ == id,
                                    onClick = { pointerChế độ = id },
                                    label = { Text(label, fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Menu khởi động BIOS (nhấn Esc khi bật máy)", color = RedBoxTextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Switch(checked = bootMenu, onCheckedChange = { bootMenu = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Thu hồi RAM VirtIO (Linux/VirtIO)", color = RedBoxTextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Switch(checked = virtioBalloon, onCheckedChange = { virtioBalloon = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Tắt HPET (khuyên dùng cho Linux)", color = RedBoxTextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Switch(checked = disableHpet, onCheckedChange = { disableHpet = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Luồng xử lý I/O riêng cho ổ VirtIO", color = RedBoxTextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Switch(checked = virtioIoThread, onCheckedChange = { virtioIoThread = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Tinh chỉnh hiệu năng + tăng tốc ADPF", color = RedBoxTextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Switch(checked = bigCorePinning, onCheckedChange = { bigCorePinning = it })
                        }
                    }

                    SectionCard(
                        title = "SLIRP Port Forwarding",
                        subtitle = "Optional host->guest rules (e.g. tcp:2222-22,tcp:8080-80).",
                        surfaceColor = surface
                    ) {
                        OutlinedTextField(
                            value = portForwards,
                            onValueChange = { portForwards = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("tcp:2222-22,tcp:8080-80", color = secondaryText) },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(color = RedBoxTextPrimary)
                        )
                    }

                    SectionCard(
                        title = "QEMU Parameters",
                        subtitle = "Extra command-line arguments. Invalid or conflicting parameters can prevent startup.",
                        surfaceColor = surface
                    ) {
                        OutlinedTextField(
                            value = qemuParams,
                            onValueChange = { qemuParams = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("-rtc base=localtime", color = secondaryText) },
                            minLines = 3,
                            maxLines = 6,
                            textStyle = androidx.compose.ui.text.TextStyle(color = RedBoxTextPrimary)
                        )
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = surface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, RedBoxCardBorder)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                "Sẵn sàng tạo máy",
                                color = RedBoxTextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                "${vmName.ifBlank { "Unnamed VM" }} · $architecture · $ram · $cpuCores",
                                color = secondaryText,
                                fontSize = 12.sp
                            )
                            Text(
                                "${if (diskImageName.isBlank()) "No disk selected" else diskImageName} · $displayBộ điều hợp",
                                color = secondaryText,
                                fontSize = 12.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "Bạn có thể thay đổi cấu hình máy ảo sau này.",
                                color = secondaryText,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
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
 * - Linux: crisp White in Dark Chế độ (and deep charcoal in Light Chế độ for contrast)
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
                    imageVector = Icons.Filled.Lưu trữ,
                    contentDescription = "Khác operating system",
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
