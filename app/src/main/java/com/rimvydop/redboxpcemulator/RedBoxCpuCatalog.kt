package com.rimvydop.redboxpcemulator

/**
 * Verified QEMU 11.1.1 x86/x86_64 emulated CPU models supported by RedBox
 * starting from Intel Atom N270 and above.
 */
data class RedBoxCpuModelSpec(
    val id: String,
    val label: String,
    val tier: String,
    val summary: String
)

/**
 * One-tap tuned OS Quick-Setup Template (v1.4.0).
 */
data class RedBoxOsPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val osCategory: String,
    val architecture: String,
    val ram: String,
    val cpuCores: String,
    val cpuModel: String,
    val tcgCache: String,
    val multiThreadedTcg: Boolean,
    val machineType: String,
    val diskInterface: String,
    val displayAdapter: String,
    val soundCard: String,
    val networkAdapter: String,
    val usbController: String,
    val pointerMode: String,
    val disableHpet: Boolean,
    val virtioIoThread: Boolean,
    val bigCorePinning: Boolean,
    val performancePreset: String,
    /** Presentation-only device profile. The guest is still a QEMU x86_64 machine. */
    val displayResolution: String = "Auto",
    /** Initial virtual disk capacity; the backing file is sparse where the filesystem supports it. */
    val diskSizeGb: Int = 32,
    /** Stable ID in AndroidGuestImageCatalog; empty for non-Android operating systems. */
    val androidImageId: String = ""
)

object RedBoxOsPresetCatalog {
    val presets: List<RedBoxOsPreset> = listOf(
        RedBoxOsPreset(
 id = "win10_11_turbo",
 title = "Windows 11 (Turbo)",
 subtitle = "Haswell • 4C • 3 GB • Q35 • XHCI • RGE v2.1",
            osCategory = "Windows",
            architecture = "x86_64",
            ram = "3072 MB",
            cpuCores = "4 cores",
            cpuModel = "Haswell",
            tcgCache = "256 MB",
            multiThreadedTcg = true,
            machineType = "q35",
            diskInterface = "AHCI",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Intel E1000E",
            usbController = "XHCI",
            pointerMode = "Tablet",
            disableHpet = false, // Stable Windows multi-core TCG clock
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Turbo"
        ),
        RedBoxOsPreset(
 id = "win10_turbo",
 title = "Windows 10 (Turbo)",
 subtitle = "Haswell • 4C • 3 GB • Q35 • XHCI • RGE v2.1",
            osCategory = "Windows",
            architecture = "x86_64",
            ram = "3072 MB",
            cpuCores = "4 cores",
            cpuModel = "Haswell",
            tcgCache = "256 MB",
            multiThreadedTcg = true,
            machineType = "q35",
            diskInterface = "AHCI",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Intel E1000E",
            usbController = "XHCI",
            pointerMode = "Tablet",
            disableHpet = false, // Stable Windows multi-core TCG clock
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Turbo"
        ),
        RedBoxOsPreset(
            id = "win7_fast",
            title = "Windows 7 (Fast)",
            subtitle = "SandyBridge • 4C • AHCI • UHCI • Tablet",
            osCategory = "Windows",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "4 cores",
            cpuModel = "SandyBridge",
            tcgCache = "256 MB",
            multiThreadedTcg = true,
            machineType = "pc",
            diskInterface = "AHCI",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Intel E1000",
            usbController = "UHCI", // Win 7 SP1 lacks built-in USB 3.0 XHCI driver
            pointerMode = "Tablet",
            disableHpet = false,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Performance"
        ),
        RedBoxOsPreset(
            id = "winxp_classic",
            title = "Windows XP SP3",
            subtitle = "Core 2 Duo • 2C • IDE • AC97 • RTL8139",
            osCategory = "Windows",
            architecture = "x86",
            ram = "1024 MB",
            cpuCores = "2 cores",
            cpuModel = "core2duo",
            tcgCache = "256 MB",
            multiThreadedTcg = true,
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "AC97",
            networkAdapter = "Realtek RTL8139",
            usbController = "UHCI",
            pointerMode = "Tablet",
            disableHpet = false,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Balanced"
        ),
        RedBoxOsPreset(
            id = "win98_retro",
            title = "Windows 98 SE (Retro)",
            subtitle = "Atom N270 • 1C • 256 MB • IDE • SB16",
            osCategory = "Windows",
            architecture = "x86",
            ram = "256 MB",
            cpuCores = "1 core",
            cpuModel = "n270",
            tcgCache = "128 MB",
            multiThreadedTcg = false,
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Cirrus VGA",
            soundCard = "Sound Blaster 16",
            networkAdapter = "AMD PCnet",
            usbController = "UHCI",
            pointerMode = "Mouse",
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Compatibility"
        ),
        RedBoxOsPreset(
            id = "linux_turbo",
            title = "Linux Desktop (Turbo)",
            subtitle = "Skylake • 4C • Q35 • VirtIO SCSI • XHCI",
            osCategory = "Linux",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "4 cores",
            cpuModel = "Skylake-Client",
            tcgCache = "256 MB",
            multiThreadedTcg = true,
            machineType = "q35",
            diskInterface = "VirtIO SCSI",
            displayAdapter = "VirtIO VGA",
            soundCard = "Intel HDA",
            networkAdapter = "VirtIO Network",
            usbController = "XHCI",
            pointerMode = "Tablet",
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Turbo"
        ),
        // Android-x86 9.0: generic, phone-style and tablet-style profiles.
        // These are QEMU x86_64 profiles, not a hardware emulator for the named retail phones.
        RedBoxOsPreset(
            id = "android_x86_64_9",
            title = "Android 9 • Generic",
            subtitle = "Android-x86 9.0 • x86_64 • 2 vCPU • 1536 MB • 16 GB",
            osCategory = "Android",
            architecture = "x86_64",
            ram = "1536 MB",
            cpuCores = "2 cores",
            cpuModel = "qemu64",
            tcgCache = "128 MB",
            multiThreadedTcg = true,
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Realtek RTL8139",
            usbController = "UHCI",
            pointerMode = "Tablet",
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Compatibility",
            displayResolution = "Auto",
            diskSizeGb = 16,
            androidImageId = "android_x86_64_9"
        ),
        RedBoxOsPreset(
            id = "android9_pixel_style",
            title = "Pixel-style Phone • Android 9",
            subtitle = "Profile mô phỏng • 1080×2400 • 2 vCPU • 2 GB • 32 GB",
            osCategory = "Android",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "2 cores",
            cpuModel = "qemu64",
            tcgCache = "128 MB",
            multiThreadedTcg = true,
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Realtek RTL8139",
            usbController = "UHCI",
            pointerMode = "Tablet",
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Compatibility",
            displayResolution = "1080x2400",
            diskSizeGb = 32,
            androidImageId = "android_x86_64_9"
        ),
        RedBoxOsPreset(
            id = "android9_galaxy_style",
            title = "Galaxy-style Phone • Android 9",
            subtitle = "Profile mô phỏng • 1080×2340 • 2 vCPU • 2 GB • 32 GB",
            osCategory = "Android",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "2 cores",
            cpuModel = "qemu64",
            tcgCache = "128 MB",
            multiThreadedTcg = true,
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Realtek RTL8139",
            usbController = "UHCI",
            pointerMode = "Tablet",
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Compatibility",
            displayResolution = "1080x2340",
            diskSizeGb = 32,
            androidImageId = "android_x86_64_9"
        ),
        RedBoxOsPreset(
            id = "android9_tablet",
            title = "Android Tablet • Android 9",
            subtitle = "Profile máy tính bảng • 1920×1200 • 2 vCPU • 2 GB • 32 GB",
            osCategory = "Android",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "2 cores",
            cpuModel = "qemu64",
            tcgCache = "128 MB",
            multiThreadedTcg = true,
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Realtek RTL8139",
            usbController = "UHCI",
            pointerMode = "Tablet",
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Compatibility",
            displayResolution = "1920x1200",
            diskSizeGb = 32,
            androidImageId = "android_x86_64_9"
        ),

        // Bliss OS 16 is based on Android 13 and needs an x86_64-v2-capable guest CPU.
        // TCG-on-ARM64 compatibility and graphics performance are experimental in ORVEXA.
        RedBoxOsPreset(
            id = "bliss13_pixel_style",
            title = "Pixel-style Phone • Android 13",
            subtitle = "Bliss OS 16.9.7 • Experimental • 1080×2400 • Haswell",
            osCategory = "Android",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "2 cores",
            cpuModel = "Haswell",
            tcgCache = "128 MB",
            multiThreadedTcg = true,
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Realtek RTL8139",
            usbController = "UHCI",
            pointerMode = "Tablet",
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Compatibility",
            displayResolution = "1080x2400",
            diskSizeGb = 32,
            androidImageId = "bliss_16_9_7"
        ),
        RedBoxOsPreset(
            id = "bliss13_galaxy_style",
            title = "Galaxy-style Phone • Android 13",
            subtitle = "Bliss OS 16.9.7 • Experimental • 1080×2340 • Haswell",
            osCategory = "Android",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "2 cores",
            cpuModel = "Haswell",
            tcgCache = "128 MB",
            multiThreadedTcg = true,
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Realtek RTL8139",
            usbController = "UHCI",
            pointerMode = "Tablet",
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Compatibility",
            displayResolution = "1080x2340",
            diskSizeGb = 32,
            androidImageId = "bliss_16_9_7"
        ),
        RedBoxOsPreset(
            id = "bliss13_tablet",
            title = "Android Tablet • Android 13",
            subtitle = "Bliss OS 16.9.7 • Experimental • 1600×1200 • Haswell",
            osCategory = "Android",
            architecture = "x86_64",
            ram = "2048 MB",
            cpuCores = "2 cores",
            cpuModel = "Haswell",
            tcgCache = "128 MB",
            multiThreadedTcg = true,
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "Intel HDA",
            networkAdapter = "Realtek RTL8139",
            usbController = "UHCI",
            pointerMode = "Tablet",
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Compatibility",
            displayResolution = "1600x1200",
            diskSizeGb = 32,
            androidImageId = "bliss_16_9_7"
        ),
        RedBoxOsPreset(
            id = "dos_freedos",
            title = "MS-DOS / FreeDOS",
            subtitle = "Atom N270 • 1C • 128 MB • SB16 • Retro",
            osCategory = "Other",
            architecture = "x86",
            ram = "128 MB",
            cpuCores = "1 core",
            cpuModel = "n270",
            tcgCache = "128 MB",
            multiThreadedTcg = false,
            machineType = "pc",
            diskInterface = "IDE",
            displayAdapter = "Standard VGA",
            soundCard = "Sound Blaster 16",
            networkAdapter = "NE2000 (PCI)",
            usbController = "UHCI",
            pointerMode = "Mouse",
            disableHpet = true,
            virtioIoThread = false,
            bigCorePinning = true,
            performancePreset = "Compatibility"
        )
    )
}

/**
 * Official bootable Android guest images that ORVEXA can download by itself.
 * Checksums are pinned to the upstream download metadata; firmware is downloaded
 * into app-private storage and is never copied into the APK or Git repository.
 */
data class AndroidGuestImageSpec(
    val id: String,
    val title: String,
    val fileName: String,
    val downloadUrl: String,
    val sha256: String,
    val minimumBytes: Long,
    val estimatedBytes: Long,
    val experimental: Boolean
)

object AndroidGuestImageCatalog {
    private val images = listOf(
        AndroidGuestImageSpec(
            id = "android_x86_64_9",
            title = "Android-x86 9.0-r2",
            fileName = "android-x86_64-9.0-r2.iso",
            downloadUrl = "https://sourceforge.net/projects/android-x86/files/Release%209.0/android-x86_64-9.0-r2.iso/download",
            sha256 = "f7eb8fc56f29ad5432335dc054183acf086c539f3990f0b6e9ff58bd6df4604e",
            minimumBytes = 900_000_000L,
            estimatedBytes = 1_150_000_000L,
            experimental = false
        ),
        AndroidGuestImageSpec(
            id = "bliss_16_9_7",
            title = "Bliss OS 16.9.7 (Android 13)",
            fileName = "Bliss-v16.9.7-x86_64-OFFICIAL-foss-20241011.iso",
            downloadUrl = "https://sourceforge.net/projects/blissos-x86/files/Official/BlissOS16/FOSS/Generic/Bliss-v16.9.7-x86_64-OFFICIAL-foss-20241011.iso/download",
            sha256 = "735cb962ec6bd92b62eb82a812831a38d79a0dfdf12b7973d2d0f7ab001ba68e",
            minimumBytes = 2_000_000_000L,
            estimatedBytes = 2_600_000_000L,
            experimental = true
        )
    )

    val all: List<AndroidGuestImageSpec> = images.toList()

    fun find(id: String): AndroidGuestImageSpec? = images.firstOrNull { it.id == id }

    fun require(id: String): AndroidGuestImageSpec =
        find(id) ?: throw IllegalArgumentException("Bộ cài Android chưa được tích hợp: $id")
}

data class SafeVmMemoryBudget(
    val effectiveRamMb: Int,
    val effectiveTcgCacheMb: Int,
    val wasClamped: Boolean
)

/**
 * Protects isolated :qemu VMs from Android lmkd SIGKILL ("VM unexpectedly stopped")
 * and severe ZRAM swap lag by clamping guest RAM + TCG JIT cache to safe host headroom.
 */
object RedBoxMemoryGuard {
    fun computeSafeBudget(
        requestedRamMb: Int,
        requestedTcgCacheMb: Int,
        hostTotalRamMb: Int,
        hostAvailRamMb: Int
    ): SafeVmMemoryBudget {
        val safeReqRam = requestedRamMb.coerceAtLeast(128)
        val validReqTcg = when (requestedTcgCacheMb) {
            128, 256, 512, 1024, 2048 -> requestedTcgCacheMb
            else -> 256
        }
        if (hostTotalRamMb <= 0) {
            val cappedTcg = minOf(validReqTcg, 256)
            return SafeVmMemoryBudget(safeReqRam, cappedTcg, cappedTcg != validReqTcg)
        }

        val maxTcgMb = when {
            hostTotalRamMb <= 4600 -> 128
            hostTotalRamMb <= 9000 -> 256
            else -> 512
        }
        val effectiveTcg = minOf(validReqTcg, maxTcgMb)

        val maxProcessMb = maxOf(512, (hostTotalRamMb * 62) / 100)
        val availCeilingMb = if (hostAvailRamMb > 0) {
            maxOf(512, hostAvailRamMb + 768)
        } else {
            maxProcessMb
        }
        val safeTotalForVm = minOf(maxProcessMb, availCeilingMb)
        val maxGuestRamMb = maxOf(256, safeTotalForVm - effectiveTcg - 256)
        val effectiveRam = if (safeReqRam > maxGuestRamMb) {
            maxOf(256, (maxGuestRamMb / 128) * 128)
        } else {
            safeReqRam
        }
        val wasClamped = effectiveRam != safeReqRam || effectiveTcg != validReqTcg
        return SafeVmMemoryBudget(effectiveRam, effectiveTcg, wasClamped)
    }
}

object RedBoxPortForwardValidator {
    /**
     * Parses and validates comma-separated SLIRP port forwarding rules in the format:
     * "tcp:2222-22,udp:19132-19132" (host port must be 1024..65535 on Android non-root).
     */
    fun parseValidRules(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(",").mapNotNull { entry ->
            val clean = entry.trim().lowercase()
            val match = Regex("""^(tcp|udp):(\d{4,5})-(\d{1,5})$""").matchEntire(clean)
                ?: return@mapNotNull null
            val proto = match.groupValues[1]
            val hostPort = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            val guestPort = match.groupValues[3].toIntOrNull() ?: return@mapNotNull null
            if (hostPort in 1024..65535 && guestPort in 1..65535) {
                "$proto:$hostPort-$guestPort"
            } else {
                null
            }
        }
    }
}

object RedBoxCpuCatalog {
    val models: List<RedBoxCpuModelSpec> = listOf(
        RedBoxCpuModelSpec("Default", "Default", "Auto", "QEMU automatic selection"),
        RedBoxCpuModelSpec("n270", "Atom N270", "Legacy / Netbook", "Intel Atom N270 (x86 32-bit, SSE3/SSSE3)"),
        RedBoxCpuModelSpec("coreduo", "Core Duo", "Classic", "Intel Core Duo Yonah (x86 32-bit)"),
        RedBoxCpuModelSpec("core2duo", "Core 2 Duo", "Classic 64", "Intel Core 2 Duo (x86_64, broad XP/7 compat)"),
        RedBoxCpuModelSpec("Penryn", "Penryn", "Classic 64", "Intel Core 2 45nm (SSE4.1)"),
        RedBoxCpuModelSpec("Nehalem", "Nehalem", "Modern Intel", "Intel Core 1st Gen (SSE4.2, POPCNT)"),
        RedBoxCpuModelSpec("Westmere", "Westmere", "Modern Intel", "Intel Core 32nm (AES-NI)"),
        RedBoxCpuModelSpec("SandyBridge", "SandyBridge", "Modern Intel", "Intel Core 2nd Gen (AVX)"),
        RedBoxCpuModelSpec("IvyBridge", "IvyBridge", "Modern Intel", "Intel Core 3rd Gen (F16C, RDRAND)"),
        RedBoxCpuModelSpec("Haswell", "Haswell", "Modern Intel", "Intel Core 4th Gen (AVX2, FMA, BMI2)"),
        RedBoxCpuModelSpec("Broadwell", "Broadwell", "Modern Intel", "Intel Core 5th Gen (ADX, RDSEED)"),
        RedBoxCpuModelSpec("Skylake-Client", "Skylake", "High-End Intel", "Intel Core 6th Gen Desktop (Win 10/11)"),
        RedBoxCpuModelSpec("Skylake-Server", "Skylake-Srv", "High-End Intel", "Intel Xeon Scalable 1st Gen"),
        RedBoxCpuModelSpec("Cascadelake-Server", "Cascadelake", "High-End Intel", "Intel Xeon Scalable 2nd Gen"),
        RedBoxCpuModelSpec("Icelake-Server", "Icelake", "High-End Intel", "Intel Xeon Scalable 3rd Gen"),
        RedBoxCpuModelSpec("SapphireRapids", "SapphireRapids", "High-End Intel", "Intel Xeon Scalable 4th Gen"),
        RedBoxCpuModelSpec("EPYC", "AMD EPYC", "AMD Zen", "AMD EPYC 1st Gen (Zen 1)"),
        RedBoxCpuModelSpec("EPYC-Rome", "EPYC Rome", "AMD Zen", "AMD EPYC 2nd Gen (Zen 2)"),
        RedBoxCpuModelSpec("EPYC-Milan", "EPYC Milan", "AMD Zen", "AMD EPYC 3rd Gen (Zen 3)"),
        RedBoxCpuModelSpec("EPYC-Genoa", "EPYC Genoa", "AMD Zen", "AMD EPYC 4th Gen (Zen 4)"),
        RedBoxCpuModelSpec("qemu64", "qemu64", "Generic", "QEMU standard 64-bit virtual CPU"),
        RedBoxCpuModelSpec("max", "max", "Generic", "All TCG-supported x86_64 instructions")
    )

    val supportedIds: Set<String> = models.map { it.id }.toSet()

    fun isSupported(modelId: String): Boolean = modelId in supportedIds

    fun labelFor(modelId: String): String =
        models.firstOrNull { it.id == modelId }?.label ?: modelId

    fun recommendedTcgCacheMb(cores: Int, requestedCacheMb: Int): Int {
        val validRequested = when (requestedCacheMb) {
            128, 256, 512, 1024, 2048 -> requestedCacheMb
            else -> 256
        }
        return when {
            cores >= 8 && validRequested < 512 -> 512
            cores >= 6 && validRequested < 512 -> 512
            else -> validRequested
        }
    }
}
