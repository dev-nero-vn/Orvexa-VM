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
private fun ensureAndroidX86LiveIso(context: android.content.Context, onProgress: (Int) -> Unit = {}): File {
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
        val expectedLength = connection.contentLengthLong
        onProgress(0)
        connection.inputStream.buffered().use { input ->
            partial.outputStream().buffered().use { output ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    downloaded += read
                    if (expectedLength > 0L) {
                        onProgress(((downloaded * 100L) / expectedLength).toInt().coerceIn(0, 99))
                    }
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
        onProgress(100)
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
fun CreateVMScreen(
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
    var firmwareMode by remember { mutableStateOf("Legacy BIOS") }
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
    var storageBusyMessage by remember { mutableStateOf<String?>(null) }
    var creationProgressPercent by remember { mutableStateOf<Int?>(null) }
    var showIosInfoDialog by remember { mutableStateOf(false) }

    fun applyPreset(preset: RedBoxOsPreset) {
        selectedPresetId = preset.id
        selectedOs = preset.osCategory
        vmName = "ORVEXA " + preset.title.substringBefore(" (")
        architecture = preset.architecture
        ram = preset.ram
        cpuCores = preset.cpuCores
        cpuModel = preset.cpuModel
        tcgCache = preset.tcgCache
        multiThreadedTcg = preset.multiThreadedTcg
        machineType = preset.machineType
        diskInterface = preset.diskInterface
        displayAdapter = preset.displayAdapter
        soundCard = preset.soundCard
        networkAdapter = preset.networkAdapter
        usbController = preset.usbController
        pointerMode = preset.pointerMode
        disableHpet = preset.disableHpet
        virtioIoThread = preset.virtioIoThread
        bigCorePinning = preset.bigCorePinning
        performancePreset = preset.performancePreset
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
        if ((selectedOs.equals("Windows", ignoreCase = true) || selectedOs.equals("Linux", ignoreCase = true)) && isoImage.isBlank()) {
                                        Toast.makeText(
                                            context,
                                            if (selectedOs.equals("Windows", ignoreCase = true))
                                                "Chưa có bộ cài Windows. ORVEXA không tạo ổ đĩa trống để tránh lỗi No bootable device."
                                            else
                                                "Chưa có bộ cài Linux. ORVEXA không tạo ổ đĩa trống để tránh lỗi No bootable device.",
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
                                            vramMb = vramMb,
                                            diskCacheMode = diskCacheMode,
                                            bootMenu = bootMenu,
                                            virtioBalloon = virtioBalloon,
                                            usbDriveImage = usbDriveImage,
                                            usbDriveImageName = usbDriveImageName
                                        )
                                        onVMCreated(newVM)
                                    }

                                    val prepareDiskAndCreateVm: () -> Unit = {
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
                                        creationProgressPercent = 0
                                        storageBusyMessage = "Đang tải Android-x86: 0%"
                                        ioScope.launch {
                                            val isoResult: Pair<File?, String?> = withContext(Dispatchers.IO) {
                                                try {
                                                    Pair(ensureAndroidX86LiveIso(context) { progress ->
                                                        creationProgressPercent = progress
                                                        storageBusyMessage = "Đang tải Android-x86: $progress%"
                                                    }, null)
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
                        Text("Tạo máy ảo", color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Text("CHỌN HỆ ĐIỀU HÀNH  •  CHỌN PHIÊN BẢN  •  TẠO MÁY", color = secondaryText, fontSize = 10.sp)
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
            Surface(color = surface, shadowElevation = 12.dp) {
                Button(
                    onClick = createVMAction,
                    enabled = storageBusyMessage == null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .height(54.dp),
                    shape = RoundedCornerShape(16.dp),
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
                        Text("TẠO MÁY ẢO", fontWeight = FontWeight.Bold)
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, RedBoxCardBorder)
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.redbox_logo),
                        contentDescription = "Logo ORVEXA",
                        modifier = Modifier.size(58.dp).clip(RoundedCornerShape(15.dp))
                    )
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("ORVEXA VM STUDIO", color = red, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("Tạo máy ảo thật bằng QEMU", color = RedBoxTextPrimary, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        Text("Chỉ cần chọn hệ điều hành và phiên bản máy.", color = secondaryText, fontSize = 12.sp)
                    }
                }
            }

            Text("1. CHỌN HỆ ĐIỀU HÀNH", color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Android", "Windows", "Linux").forEach { os ->
                    RedBoxOsTile(
                        name = os,
                        selected = selectedOs == os,
                        accent = red,
                        modifier = Modifier.weight(1f)
                    ) {
                        val firstPreset = RedBoxOsPresetCatalog.presets.firstOrNull {
                            it.osCategory == os && it.id != "bliss_os_16_9_7"
                        }
                        if (firstPreset != null) applyPreset(firstPreset)
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth().clickable { showIosInfoDialog = true },
                shape = RoundedCornerShape(16.dp),
                color = surfaceVariant,
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFDA9A36))
            ) {
                Row(
                    modifier = Modifier.padding(13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Computer, contentDescription = null, tint = Color(0xFFDA9A36), modifier = Modifier.size(25.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("iOS • Tương thích thử nghiệm", color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("Chưa có bộ máy iOS chạy trực tiếp trên Android này. Chạm để xem mã nguồn và yêu cầu thật.", color = secondaryText, fontSize = 11.sp)
                    }
                    Text("CHI TIẾT", color = Color(0xFFDA9A36), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (showIosInfoDialog) {
                AlertDialog(
                    onDismissRequest = { showIosInfoDialog = false },
                    title = { Text("Tình trạng hỗ trợ iOS", fontWeight = FontWeight.Bold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("ioswine là lớp tương thích chạy ứng dụng iOS trên Android đã root bằng KernelSU. Đây không phải máy ảo QEMU; dự án còn thử nghiệm và mới được kiểm tra trên một mẫu Snapdragon 8 Gen 1 / Adreno 730 với Android 16. Không thể bảo đảm chạy trên điện thoại Android thông thường.")
                            Text("vphone-windows tạo iPhone ảo iOS 27 trên máy tính Windows x64, không chạy trong APK Android. Dự án yêu cầu WSL2, GPU Vulkan tương thích, ít nhất 16 GB RAM và khoảng 150 GB dung lượng trống.")
                            Text("ORVEXA chỉ bật tạo máy iOS khi có bộ máy tương thích thật. Hiện tại mục này chỉ cung cấp thông tin, không tạo máy giả.")
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            showIosInfoDialog = false
                            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/dipa-studio/ioswine")))
                        }) { Text("Mã nguồn iOS cho Android") }
                    },
                    dismissButton = {
                        Column(horizontalAlignment = Alignment.End) {
                            TextButton(onClick = {
                                context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/atomsprout/vphone-windows")))
                            }) { Text("iOS Window cho Windows") }
                            TextButton(onClick = { showIosInfoDialog = false }) { Text("Đóng") }
                        }
                    }
                )
            }

            Text("2. CHỌN PHIÊN BẢN / LOẠI MÁY", color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            val visiblePresets = RedBoxOsPresetCatalog.presets.filter {
                it.osCategory == selectedOs && it.id != "bliss_os_16_9_7"
            }
            visiblePresets.forEach { preset ->
                val isSelected = selectedPresetId == preset.id
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { applyPreset(preset) },
                    shape = RoundedCornerShape(18.dp),
                    color = if (isSelected) red.copy(alpha = 0.14f) else surface,
                    border = androidx.compose.foundation.BorderStroke(
                        if (isSelected) 2.dp else 1.dp,
                        if (isSelected) red else RedBoxCardBorder
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(15.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when (selectedOs) {
                            "Android" -> Image(
                                painter = painterResource(id = R.drawable.redbox_android_logo),
                                contentDescription = null,
                                modifier = Modifier.size(38.dp)
                            )
                            "Windows" -> Image(
                                painter = painterResource(id = R.drawable.redbox_windows_logo),
                                contentDescription = null,
                                colorFilter = redBoxOsLogoColorFilter(R.drawable.redbox_windows_logo),
                                modifier = Modifier.size(38.dp)
                            )
                            else -> Image(
                                painter = painterResource(id = R.drawable.redbox_linux_logo),
                                contentDescription = null,
                                colorFilter = redBoxOsLogoColorFilter(R.drawable.redbox_linux_logo),
                                modifier = Modifier.size(38.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(preset.title, color = RedBoxTextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Spacer(Modifier.height(3.dp))
                            Text(preset.subtitle, color = secondaryText, fontSize = 11.sp)
                        }
                        if (isSelected) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = "Đã chọn", tint = red)
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, RedBoxCardBorder)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("CẤU HÌNH ĐÃ CHỌN", color = red, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(vmName, color = RedBoxTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("RAM: $ram    •    CPU: $cpuCores", color = RedBoxTextPrimary, fontSize = 12.sp)
                    Text("Kiến trúc: $architecture  •  Chipset: $machineType  •  Đĩa: $diskInterface", color = secondaryText, fontSize = 11.sp)
                }
            }

            if (selectedOs.equals("Android", ignoreCase = true)) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = surfaceVariant,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF3AA879))
                ) {
                    Text(
                        "Android-x86 9.0 Live khởi động trực tiếp từ ISO để bạn dùng thử. Dữ liệu trong phiên Live có thể không được giữ sau khi tắt máy. ORVEXA hiện chưa tự động cài Android vào ổ đĩa ảo, vì vậy đây chưa phải bản cài cố định.",
                        modifier = Modifier.padding(14.dp),
                        color = RedBoxTextPrimary,
                        fontSize = 12.sp
                    )
                }
            } else if (selectedOs.equals("Windows", ignoreCase = true) && isoImage.isBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = surfaceVariant,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFDA9A36))
                ) {
                    Text(
                        "Windows cần bộ cài ISO để khởi động. ORVEXA sẽ không tạo máy trống gây lỗi “No bootable device”. Tích hợp tải bộ cài chính thức là phần còn cần hoàn thiện.",
                        modifier = Modifier.padding(14.dp),
                        color = RedBoxTextPrimary,
                        fontSize = 12.sp
                    )
                }
            } else if (selectedOs.equals("Linux", ignoreCase = true) && isoImage.isBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = surfaceVariant,
                    border = androidx.compose.foundation.BorderStroke(1.dp, RedBoxCardBorder)
                ) {
                    Text(
                        "Linux cũng cần ảnh khởi động. Máy Linux chưa được tạo cho tới khi có bộ cài tương ứng.",
                        modifier = Modifier.padding(14.dp),
                        color = RedBoxTextPrimary,
                        fontSize = 12.sp
                    )
                }
            }

            if (storageBusyMessage != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(
                        progress = { (creationProgressPercent ?: 0) / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = red,
                        trackColor = RedBoxDivider
                    )
                    Text(storageBusyMessage ?: "Đang chuẩn bị máy…", color = RedBoxTextPrimary, fontSize = 12.sp)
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
