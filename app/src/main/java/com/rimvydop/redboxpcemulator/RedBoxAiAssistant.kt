package com.rimvydop.redboxpcemulator

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimvydop.redboxpcemulator.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class RedBoxAiProvider(
    val id: String,
    val displayName: String,
    val badge: String,
    val description: String
) {
    OFFLINE(
        id = "offline",
        displayName = "Trợ lý ORVEXA tích hợp",
        badge = "AI NGOẠI TUYẾN",
        description = "Miễn phí, chạy ngoại tuyến và kiểm tra máy ảo ngay trên thiết bị"
    ),
    GEMINI(
        id = "gemini",
        displayName = "API Google Gemini",
        badge = "GEMINI",
        description = "Kết nối bằng khóa API Gemini từ Google AI Studio"
    ),
    OPENAI_COMPAT(
        id = "openai",
        displayName = "API tương thích OpenAI",
        badge = "CLOUD AI",
        description = "Hỗ trợ OpenAI, Groq, OpenRouter, DeepSeek hoặc Ollama"
    );

    companion object {
        fun fromId(id: String?): RedBoxAiProvider =
            entries.firstOrNull { it.id == id } ?: OFFLINE
    }
}

data class RedBoxAiSettings(
    val provider: RedBoxAiProvider = RedBoxAiProvider.OFFLINE,
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-2.5-flash",
    val openAiBaseUrl: String = "https://api.openai.com/v1",
    val openAiApiKey: String = "",
    val openAiModel: String = "gpt-4o-mini"
)

data class RedBoxAiVmFixProposal(
    val targetVmIndex: Int,
    val originalVm: VMModel,
    val optimizedVm: VMModel,
    val changes: List<String>
)

data class RedBoxAiVmBlueprint(
    val title: String,
    val summary: String,
    val vm: VMModel
)

data class RedBoxAiRichReply(
    val text: String,
    val sourceLabel: String = "RedBox AI • Offline",
    val fixProposal: RedBoxAiVmFixProposal? = null,
    val vmBlueprint: RedBoxAiVmBlueprint? = null
)

data class RedBoxChatMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val sourceLabel: String = "RedBox AI",
    val timestamp: String = SimpleDateFormat("HH:mm", Locale.US).format(Date()),
    val fixProposal: RedBoxAiVmFixProposal? = null,
    val vmBlueprint: RedBoxAiVmBlueprint? = null
)

object RedBoxAiPrefs {
    private const val PREFS_NAME = "redbox_ai_assistant_prefs"

    fun load(context: Context): RedBoxAiSettings {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return RedBoxAiSettings(
            provider = RedBoxAiProvider.fromId(p.getString("provider", RedBoxAiProvider.OFFLINE.id)),
            geminiApiKey = p.getString("gemini_api_key", "").orEmpty(),
            geminiModel = p.getString("gemini_model", "gemini-2.5-flash").orEmpty().ifBlank { "gemini-2.5-flash" },
            openAiBaseUrl = p.getString("openai_base_url", "https://api.openai.com/v1").orEmpty().ifBlank { "https://api.openai.com/v1" },
            openAiApiKey = p.getString("openai_api_key", "").orEmpty(),
            openAiModel = p.getString("openai_model", "gpt-4o-mini").orEmpty().ifBlank { "gpt-4o-mini" }
        )
    }

    fun save(context: Context, settings: RedBoxAiSettings) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("provider", settings.provider.id)
            .putString("gemini_api_key", settings.geminiApiKey.trim())
            .putString("gemini_model", settings.geminiModel.trim().ifBlank { "gemini-2.5-flash" })
            .putString("openai_base_url", settings.openAiBaseUrl.trim().trimEnd('/').ifBlank { "https://api.openai.com/v1" })
            .putString("openai_api_key", settings.openAiApiKey.trim())
            .putString("openai_model", settings.openAiModel.trim().ifBlank { "gpt-4o-mini" })
            .apply()
    }
}

/**
 * Built-in VM-aware offline RedBox AI engine + cloud prompt builder.
 * Pure Kotlin so it is fast, deterministic, privacy-safe, and unit-testable.
 */
object RedBoxAiEngine {

    fun buildSystemContext(
        savedVMs: List<VMModel>,
        focusedVM: VMModel?,
        deviceSummary: String
    ): String = buildString {
        appendLine("Bạn là Trợ lý AI ORVEXA v2 tích hợp trong ứng dụng ORVEXA trên Android, sử dụng QEMU 11.1.1 để chạy máy ảo x86/x86_64.")
        appendLine("BẮT BUỘC trả lời toàn bộ nội dung bằng tiếng Việt tự nhiên, dễ hiểu. Giữ nguyên tên công nghệ, lệnh, mã lỗi và thông số kỹ thuật cần thiết nhưng phải giải thích bằng tiếng Việt.")
        appendLine("Không tự nhận máy đã được tạo, khởi động hoặc chạy thành công khi ứng dụng chưa xác nhận. Phân biệt bản cấu hình đề xuất với máy ảo đã được tạo và đang chạy.")
        appendLine("Hỗ trợ cấu hình máy ảo, tối ưu QEMU TCG, cài driver VirtIO và xử lý lỗi khởi động, màn hình xanh, treo/crash, mạng, âm thanh, chuột và bàn phím. Cảnh báo khi thay đổi có thể khiến hệ điều hành đã cài không khởi động.")
        appendLine("Các tính năng ORVEXA gồm RGE v2.2, EDID/VRAM tùy chỉnh, VMware SVGA-II, QXL VGA, âm thanh Intel HDA và VirtIO, bộ nhớ đệm ổ đĩa, LiveCD ISO, BIOS Boot Menu, VirtIO Memory Balloon, USB ảo, bộ lọc CRT, macro bàn phím, HUD FPS/nhiệt độ/thời gian chạy, Marketplace, Device Readiness Lab, sao lưu/khôi phục, cảm ứng trực tiếp, chuyển tiếp cổng SLIRP và thư mục chia sẻ hai chiều.") RGE v2.2 Adaptive Idle-Throttle + Thermal Auto-Pacing, Custom EDID Display Resolution & VRAM (16/32/64 MB), VMware SVGA-II & QXL VGA, Playback-Only Intel HDA (hda-output) & VirtIO Sound, Turbo (No-Flush) Disk Cache, ISO-Only LiveCD Boot, BIOS Boot Menu, VirtIO Memory Balloon, Virtual USB Flash Drive, Retro CRT Scanlines / Amber / Green Display Filter, Quick & Custom Keyboard Macros, Upgraded FPS Sparkline + Device Temp + Uptime HUD, Marketplace 2.0 (1-tap Mount, 1-tap LiveCD VM, built-in ZIP ISO extractor, TinyCorePure64, SliTaz Core64, ReactOS 0.4.15 LiveCD), Device Readiness Lab, VM Notes & Favorites, Full .redbox-backup.json Backup & Restore, Direct Touch, SLIRP Port Forwarding, Two-Way Shared Folder.")
        if (deviceSummary.isNotBlank()) {
            appendLine("Thiết bị chủ: $deviceSummary")
        }
        if (focusedVM != null) {
            appendLine("Máy ảo đang chọn: ${summarizeVm(focusedVM)}")
        }
        if (savedVMs.isNotEmpty()) {
            appendLine("User's saved VMs (${savedVMs.size}):")
            savedVMs.take(8).forEachIndexed { idx, vm ->
                appendLine("${idx + 1}. ${summarizeVm(vm)}")
            }
        } else {
            appendLine("Hiện chưa có máy ảo nào được lưu.")
        }
    }

    fun summarizeVm(vm: VMModel): String {
        return "${vm.name} [arch=${vm.architecture}, RAM=${vm.ram}, cores=${vm.cpuCores}, CPU=${vm.cpuModel}, machine=${vm.machineType}, diskBus=${vm.diskInterface}, cache=${vm.diskCacheMode}, display=${vm.displayAdapter} ${vm.displayResolution} ${vm.vramMb}MB, gfx=${vm.graphicsEngine}, sound=${vm.soundCard}, net=${vm.networkAdapter}, usb=${vm.usbController}, pointer=${vm.pointerMode}, hpetOff=${vm.disableHpet}, ioThread=${vm.virtioIoThread}, bigCore=${vm.bigCorePinning}, tcgCache=${vm.tcgCache}, mttcg=${vm.multiThreadedTcg}, bootMenu=${vm.bootMenu}, balloon=${vm.virtioBalloon}, disk='${vm.diskImageName.ifBlank { "none" }}', iso='${vm.isoImageName.ifBlank { "none" }}']"
    }

    /**
     * Audits a specific VMModel and returns concrete, prioritized recommendations + optimization score.
     */
    fun auditVm(vm: VMModel): String {
        val nameLower = vm.name.lowercase(Locale.US)
        val ramMb = vm.ram.filter { it.isDigit() }.toIntOrNull() ?: 1024
        val cores = vm.cpuCores.filter { it.isDigit() }.toIntOrNull() ?: 1
        val tcgMb = vm.tcgCache.substringBefore(" ").toIntOrNull() ?: 256

        val isWin10Or11 = "10" in nameLower || "11" in nameLower || "win10" in nameLower || "win11" in nameLower
        val isWin7 = ("win" in nameLower && "7" in nameLower) || "win7" in nameLower
        val isWinXp = "xp" in nameLower
        val isWin98OrDos = "98" in nameLower || "95" in nameLower || "dos" in nameLower
        val isLinux = "linux" in nameLower || "ubuntu" in nameLower || "alpine" in nameLower ||
            "debian" in nameLower || "tinycore" in nameLower || "slitaz" in nameLower ||
            "arch" in nameLower || "mint" in nameLower

        val findings = mutableListOf<String>()
        var score = 100

        // 1. Storage media check
        if (vm.diskImage.isBlank() && vm.isoImage.isBlank()) {
            findings.add("Chưa gắn ổ đĩa hoặc file ISO. Hãy gắn ổ đĩa (.qcow2/.img/.vhd) hoặc ISO LiveCD để khởi động hệ điều hành.")
            score -= 15
        }

        // 2. CPU check
        if ((isWin10Or11 || isLinux) && vm.cpuModel in listOf("n270", "coreduo", "Default")) {
            val targetCpu = if (isLinux) "Skylake-Client" else "Haswell"
            findings.add("CPU ${vm.cpuModel} có thể hạn chế hiệu năng hệ điều hành 64-bit mới. Có thể đổi sang ${targetCpu} nếu hệ điều hành tương thích tập lệnh cần thiết.")
            score -= 18
        }
        if (isWin98OrDos && cores > 1) {
            findings.add("Hệ điều hành cổ điển ${vm.name} thường ổn định hơn với 1 lõi CPU, tắt MTTCG và dùng Atom N270.")
            score -= 10
        }

        // 3. Disk bus check (advisory only for Windows — never auto-flipped to avoid BSOD 0x7B)
        if ((isWin10Or11 || isLinux) && vm.diskInterface.equals("IDE", ignoreCase = true)) {
            val recommendedBus = if (isLinux) "VirtIO SCSI" else "AHCI (or VirtIO SCSI after installing VirtIO drivers — don't switch on an already-installed Windows disk without drivers!)"
            findings.add("Chuẩn kết nối ổ đĩa đang là IDE cũ, có thể làm chậm khởi động. Đề xuất cho bản cài mới: $recommendedBus.")
            score -= 12
        }

        // 4. Machine type check
        if ((isWin10Or11 || isLinux) && vm.machineType == "pc") {
            findings.add("Loại máy đang là pc (i440FX). Windows 10/11 và Linux mới thường phù hợp hơn với q35 (chipset PCIe).")
            score -= 6
        }

        // 5. USB controller compatibility & performance
        if ((isWin7 || isWinXp || isWin98OrDos) && vm.usbController.equals("XHCI", ignoreCase = true)) {
            findings.add("Windows 7/XP/98 thường không có sẵn trình điều khiển USB 3.0 XHCI; chuột hoặc bàn phím có thể không hoạt động. Hãy dùng bộ điều khiển USB UHCI.")
            score -= 15
        } else if ((isWin10Or11 || isLinux) && vm.usbController.equals("UHCI", ignoreCase = true)) {
            findings.add("Bộ điều khiển USB đang là UHCI. Với Windows 10/11 hoặc Linux, có thể chuyển sang XHCI nếu hệ điều hành đã có trình điều khiển phù hợp.")
            score -= 10
        }

        // 6. RAM sizing
        if (isWin10Or11 && ramMb < 3072) {
            findings.add("RAM hiện tại là ${ramMb} MB. Windows 10/11 có thể thiếu bộ nhớ khi dưới 3 GB. Chỉ tăng RAM khi thiết bị chủ còn đủ bộ nhớ trống.")
            score -= 10
        }
        if (isWin98OrDos && ramMb > 512) {
            findings.add("Windows 98/DOS có thể gặp lỗi với hơn 512 MB RAM. Nên thử mức 128–256 MB.")
            score -= 12
        }

        // 7. TCG, Stability & v1.5.0 Hardware tuning
        if (cores >= 2 && !isWin98OrDos && !vm.multiThreadedTcg) {
            findings.add("MTTCG đang tắt dù máy có $cores lõi CPU. Có thể bật để mỗi vCPU chạy trên luồng riêng, nhưng cần kiểm tra độ ổn định trên thiết bị.")
            score -= 12
        }
        if (tcgMb >= 1024) {
            findings.add("TCG Cache đang ở mức ${tcgMb} MB. Mức này có thể chiếm nhiều RAM Android và khiến tiến trình bị dừng. Hãy cân nhắc mức 128–256 MB.")
            score -= 10
        } else if (cores >= 4 && tcgMb < 256) {
            findings.add("TCG Cache đang ở mức ${tcgMb} MB. Có thể tăng lên 256 MB để giảm số lần xóa mã JIT nếu thiết bị đủ RAM.")
            score -= 6
        }
        if ((isWin10Or11 || isWin7) && cores >= 2 && vm.disableHpet) {
            findings.add("Tùy chọn tắt HPET đang bật trên Windows nhiều lõi; điều này có thể gây lệch đồng hồ hoặc treo. Nên giữ HPET bật nếu gặp lỗi.")
            score -= 8
        } else if (isLinux && !vm.disableHpet) {
            findings.add("Trên Linux, bật tùy chọn tắt HPET có thể giảm chi phí mô phỏng bộ định thời; hãy thử và kiểm tra độ ổn định.")
            score -= 5
        }
        if (vm.virtioIoThread) {
            findings.add("VirtIO Disk IOThread có thể tăng tranh chấp luồng trên CPU ARM64 di động. Tắt tùy chọn này có thể giúp ổn định hơn.")
            score -= 5
        }
        if (vm.graphicsEngine != "RGE") {
            findings.add("Có thể chuyển bộ máy đồ họa sang RGE (RGE v2.2 Adaptive Idle-Throttle NEON) để thử cải thiện nhịp khung hình, nhiệt độ và theo dõi FPS.")
            score -= 10
        }
        if ((isWin10Or11 || isWin7 || isLinux) && vm.displayResolution == "Auto") {
            findings.add("Có thể đặt độ phân giải EDID thành 1280x720 và VRAM 32 MB để dùng màn hình HD rộng.")
            score -= 5
        }
        if (vm.vramMb < 32 && (isWin10Or11 || isWin7 || isLinux)) {
            findings.add("VRAM hiện tại là ${vm.vramMb} MB. Có thể tăng lên 32 MB để cải thiện hiển thị màn hình rộng nếu máy ảo hỗ trợ.")
            score -= 4
        }
        if ((isWin10Or11 || isWin7 || isWinXp) && vm.displayAdapter == "VirtIO VGA" && vm.threeDAcceleration) {
            findings.add("Tăng tốc 3D VirGL chỉ hỗ trợ khách Linux trong cấu hình hiện tại. Hãy tắt tăng tốc 3D trên Windows để tránh màn hình đen.")
            score -= 10
        }

        val clampedScore = score.coerceIn(20, 100)
        return buildString {
            appendLine("BÁO CÁO KIỂM TRA MÁY ẢO: ${vm.name}")
            appendLine("Điểm tối ưu: $clampedScore / 100")
            appendLine("Cấu hình: ${vm.architecture} • ${vm.ram} • ${vm.cpuCores} (${vm.cpuModel}) • ${vm.machineType.uppercase(Locale.US)} • ${vm.diskInterface} (${vm.diskCacheMode}) • ${vm.displayAdapter} ${vm.displayResolution} (${vm.vramMb}MB) • ${vm.usbController} • ${vm.graphicsEngine}")
            appendLine()
            if (findings.isEmpty()) {
                appendLine("Máy ảo hiện không phát hiện vấn đề cấu hình nổi bật. Lưu ý: Turbo (No-Flush) có thể tăng tốc cài đặt nhưng làm tăng nguy cơ mất dữ liệu khi tắt đột ngột; hãy sao lưu trước. Có thể chọn None nếu không cần âm thanh.")
            } else {
                appendLine("Đề xuất cải thiện:")
                findings.forEachIndexed { idx, tip ->
                    appendLine("${idx + 1}. $tip")
                }
            }
        }.trim()
    }

    /**
     * Builds a safe, non-breaking 1-tap optimization proposal for a saved VM.
     * Deliberately NEVER flips an existing Windows VM's IDE bus to AHCI/VirtIO
     * (which could trigger BSOD 0x7B INACCESSIBLE_BOOT_DEVICE on installed OSes).
     */
    fun buildOptimizationProposal(vm: VMModel, vmIndex: Int): RedBoxAiVmFixProposal? {
        if (vmIndex < 0) return null
        val nameLower = vm.name.lowercase(Locale.US)
        val cores = vm.cpuCores.filter { it.isDigit() }.toIntOrNull() ?: 1
        val tcgMb = vm.tcgCache.substringBefore(" ").toIntOrNull() ?: 256

        val isWin10Or11 = "10" in nameLower || "11" in nameLower || "win10" in nameLower || "win11" in nameLower
        val isWin7 = ("win" in nameLower && "7" in nameLower) || "win7" in nameLower
        val isWinXp = "xp" in nameLower
        val isWin98OrDos = "98" in nameLower || "95" in nameLower || "dos" in nameLower
        val isLinux = "linux" in nameLower || "ubuntu" in nameLower || "alpine" in nameLower ||
            "debian" in nameLower || "tinycore" in nameLower || "slitaz" in nameLower ||
            "arch" in nameLower || "mint" in nameLower

        var next = vm
        val changes = mutableListOf<String>()

        if (next.graphicsEngine != "RGE") {
            changes.add("Bộ máy đồ họa: ${next.graphicsEngine} → RGE (Adaptive NEON v2.2)")
            next = next.copy(graphicsEngine = "RGE")
        }

        if ((isWin10Or11 || isLinux) && next.cpuModel in listOf("n270", "coreduo", "Default")) {
            val targetCpu = if (isLinux) "Skylake-Client" else "Haswell"
            changes.add("Mẫu CPU: ${next.cpuModel} → $targetCpu")
            next = next.copy(cpuModel = targetCpu)
        }

        if ((isWin7 || isWinXp || isWin98OrDos) && next.usbController.equals("XHCI", ignoreCase = true)) {
            changes.add("Bộ điều khiển USB: XHCI → UHCI (tương thích Windows 7/XP/98)")
            next = next.copy(usbController = "UHCI")
        } else if ((isWin10Or11 || isLinux) && next.usbController.equals("UHCI", ignoreCase = true)) {
            changes.add("Bộ điều khiển USB: UHCI → XHCI (USB 3.0)")
            next = next.copy(usbController = "XHCI")
        }

        if (tcgMb >= 1024 || (cores >= 4 && tcgMb < 256)) {
            changes.add("TCG Cache: ${next.tcgCache} → 256 MB (cân bằng hiệu năng và RAM)")
            next = next.copy(tcgCache = "256 MB")
        }

        if (isWin98OrDos && next.multiThreadedTcg) {
            changes.add("MTTCG: bật → tắt (ổn định hệ điều hành cổ điển)")
            next = next.copy(multiThreadedTcg = false)
        } else if (!isWin98OrDos && cores >= 2 && !next.multiThreadedTcg) {
            changes.add("MTTCG: tắt → bật ($cores lõi CPU chạy song song)")
            next = next.copy(multiThreadedTcg = true)
        }

        if ((isWin10Or11 || isWin7) && cores >= 2 && next.disableHpet) {
            changes.add("Tắt HPET: bật → tắt (giảm nguy cơ treo Windows nhiều lõi)")
            next = next.copy(disableHpet = false)
        } else if (isLinux && !next.disableHpet) {
            changes.add("Tắt HPET: tắt → bật (thử tối ưu bộ định thời Linux)")
            next = next.copy(disableHpet = true)
        }

        if (next.virtioIoThread) {
            changes.add("VirtIO IOThread: bật → tắt (giảm tranh chấp luồng)")
            next = next.copy(virtioIoThread = false)
        }

        if ((isWin10Or11 || isWin7 || isWinXp) && next.threeDAcceleration) {
            changes.add("Tăng tốc 3D: bật → tắt (VirGL hiện chỉ dành cho Linux)")
            next = next.copy(threeDAcceleration = false)
        }

        if ((isWin10Or11 || isWin7 || isLinux) && next.displayResolution == "Auto") {
            changes.add("Độ phân giải: Auto → 1280x720 (EDID HD)")
            next = next.copy(displayResolution = "1280x720")
        }

        if ((isWin10Or11 || isWin7 || isLinux) && next.vramMb < 32) {
            changes.add("VRAM: ${next.vramMb} MB → 32 MB")
            next = next.copy(vramMb = 32)
        }

        if (!next.bigCorePinning) {
            changes.add("Tối ưu hiệu năng ADPF: tắt → bật")
            next = next.copy(bigCorePinning = true)
        }

        if (changes.isEmpty()) return null
        return RedBoxAiVmFixProposal(
            targetVmIndex = vmIndex,
            originalVm = vm,
            optimizedVm = next,
            changes = changes
        )
    }

    /**
     * Generates a ready-to-create VMModel blueprint when the user asks AI to create/build a PC.
     */
    fun buildVmFromPrompt(prompt: String): RedBoxAiVmBlueprint? {
        val lower = prompt.lowercase(Locale.US)
        val wantsCreate = containsAny(
            lower,
            "build a", "build me", "create a", "create me", "make a", "make me",
            "new vm", "generate vm", "setup a", "set up a", "design a", "tạo máy ảo", "tạo máy", "tạo vm", "dựng máy ảo", "khởi tạo máy ảo", "làm máy ảo"
        )
        if (!wantsCreate) return null

        return when {
            containsAny(lower, "android", "máy ảo android", "điện thoại android") -> RedBoxAiVmBlueprint(
                title = "Android-x86 9",
                summary = "Android 9 • x86_64 • RAM 1536 MB • 2 lõi CPU • ổ đĩa 16 GB • tự tải và xác minh bộ cài",
                vm = VMModel(
                    name = "ORVEXA Android 9",
                    architecture = "x86_64",
                    ram = "1536 MB",
                    cpuCores = "2 cores",
                    cpuModel = "qemu64",
                    machineType = "pc",
                    diskInterface = "IDE",
                    displayAdapter = "Standard VGA",
                    displayResolution = "Auto",
                    diskCapacityGb = 16,
                    vramMb = 32,
                    graphicsEngine = "RGE",
                    soundCard = "Intel HDA",
                    networkAdapter = "Realtek RTL8139",
                    usbController = "UHCI",
                    pointerMode = "Tablet",
                    bootPriority = "CD/DVD ISO First",
                    diskImage = "",
                    diskImageName = "",
                    isoImage = "",
                    isoImageName = "",
                    multiThreadedTcg = true,
                    tcgCache = "128 MB",
                    disableHpet = true,
                    virtioIoThread = false,
                    bigCorePinning = true,
                    notes = "Cấu hình Android-x86 9. ORVEXA sẽ tự tải bộ cài và xác minh SHA-256 trước khi khởi động."
                )
            )

containsAny(lower, "reactos", "react os") -> RedBoxAiVmBlueprint(
                title = "ReactOS 0.4.15 PC",
                summary = "x86 • 1024 MB • 1 Core • PC • IDE • Standard VGA 1024x768 • AC97 • RTL8139 • UHCI",
                vm = VMModel(
                    name = "ReactOS 0.4.15",
                    architecture = "x86",
                    ram = "1024 MB",
                    cpuCores = "1 Core",
                    cpuModel = "core2duo",
                    machineType = "pc",
                    diskInterface = "IDE",
                    displayAdapter = "Standard VGA",
                    displayResolution = "1024x768",
                    vramMb = 32,
                    graphicsEngine = "RGE",
                    soundCard = "AC97",
                    networkAdapter = "Realtek RTL8139",
                    usbController = "UHCI",
                    pointerMode = "Mouse",
                    bootPriority = "CD/DVD ISO First",
                    diskImage = "",
                    diskImageName = "",
                    isoImage = "",
                    isoImageName = "",
                    bootMenu = true,
                    multiThreadedTcg = false,
                    tcgCache = "256 MB",
                    disableHpet = false,
                    virtioIoThread = false,
                    bigCorePinning = true,
                    notes = "Built by ORVEXA AI v2 for ReactOS LiveCD/Install ISO."
                )
            )

            containsAny(lower, "windows 11", "win 11", "win11", "windows 10", "win 10", "win10") -> {
                val isWin11 = containsAny(lower, "11")
                val label = if (isWin11) "Windows 11 Turbo" else "Windows 10 Turbo"
                RedBoxAiVmBlueprint(
                    title = label,
                    summary = "x86_64 • 4096 MB • 4 Cores (Haswell) • Q35 • AHCI (Turbo Cache) • 1280x720 32MB • XHCI • E1000E",
                    vm = VMModel(
                        name = label,
                        architecture = "x86_64",
                        ram = "4096 MB",
                        cpuCores = "4 Cores",
                        cpuModel = "Haswell",
                        machineType = "q35",
                        diskInterface = "AHCI",
                        diskCacheMode = "Turbo (No-Flush)",
                        displayAdapter = "Standard VGA",
                        displayResolution = "1280x720",
                        vramMb = 32,
                        graphicsEngine = "RGE",
                        soundCard = "Intel HDA",
                        networkAdapter = "Intel E1000E",
                        usbController = "XHCI",
                        pointerMode = "Mouse",
                        bootPriority = "CD/DVD ISO First",
                    diskImage = "",
                    diskImageName = "",
                    isoImage = "",
                    isoImageName = "",
                        bootMenu = true,
                        multiThreadedTcg = true,
                        tcgCache = "256 MB",
                        disableHpet = false,
                        virtioIoThread = false,
                        bigCorePinning = true,
                        notes = "Built by ORVEXA AI v2. Tip: switch Disk Cache back to Writeback after OS setup if you want maximum crash-safety."
                    )
                )
            }

            containsAny(lower, "windows 7", "win 7", "win7") -> RedBoxAiVmBlueprint(
                title = "Windows 7 Fast",
                summary = "x86_64 • 2048 MB • 4 Cores (SandyBridge) • PC • AHCI • 1280x720 32MB • UHCI • E1000",
                vm = VMModel(
                    name = "Windows 7 Fast",
                    architecture = "x86_64",
                    ram = "2048 MB",
                    cpuCores = "4 Cores",
                    cpuModel = "SandyBridge",
                    machineType = "pc",
                    diskInterface = "AHCI",
                    diskCacheMode = "Turbo (No-Flush)",
                    displayAdapter = "Standard VGA",
                    displayResolution = "1280x720",
                    vramMb = 32,
                    graphicsEngine = "RGE",
                    soundCard = "Intel HDA",
                    networkAdapter = "Intel E1000",
                    usbController = "UHCI",
                    pointerMode = "Mouse",
                    bootPriority = "CD/DVD ISO First",
                    diskImage = "",
                    diskImageName = "",
                    isoImage = "",
                    isoImageName = "",
                    bootMenu = true,
                    multiThreadedTcg = true,
                    tcgCache = "256 MB",
                    disableHpet = false,
                    virtioIoThread = false,
                    bigCorePinning = true,
                    notes = "Built by ORVEXA AI v2 with UHCI for built-in Windows 7 mouse/keyboard support."
                )
            )

            containsAny(lower, "windows xp", "win xp", "winxp", "xp") -> RedBoxAiVmBlueprint(
                title = "Windows XP SP3 Retro",
                summary = "x86 • 1024 MB • 2 Cores (core2duo) • PC • IDE • 1024x768 32MB • AC97 • RTL8139 • UHCI",
                vm = VMModel(
                    name = "Windows XP SP3",
                    architecture = "x86",
                    ram = "1024 MB",
                    cpuCores = "2 Cores",
                    cpuModel = "core2duo",
                    machineType = "pc",
                    diskInterface = "IDE",
                    diskCacheMode = "Writeback",
                    displayAdapter = "Standard VGA",
                    displayResolution = "1024x768",
                    vramMb = 32,
                    graphicsEngine = "RGE",
                    soundCard = "AC97",
                    networkAdapter = "Realtek RTL8139",
                    usbController = "UHCI",
                    pointerMode = "Mouse",
                    bootPriority = "CD/DVD ISO First",
                    diskImage = "",
                    diskImageName = "",
                    isoImage = "",
                    isoImageName = "",
                    bootMenu = true,
                    multiThreadedTcg = true,
                    tcgCache = "256 MB",
                    disableHpet = false,
                    virtioIoThread = false,
                    bigCorePinning = true,
                    notes = "Built by ORVEXA AI v2 for Windows XP SP3 games & classic apps."
                )
            )

            containsAny(lower, "98", "95", "dos", "freedos", "retro") -> {
                val isDos = "dos" in lower && "98" !in lower
                RedBoxAiVmBlueprint(
                    title = if (isDos) "FreeDOS / MS-DOS Retro" else "Windows 98 SE Retro",
                    summary = if (isDos) {
                        "x86 • 128 MB • 1 Core (n270) • PC • IDE • 800x600 • SB16 • NE2000"
                    } else {
                        "x86 • 256 MB • 1 Core (n270) • PC • IDE • Cirrus VGA • SB16 • PCnet • Mouse"
                    },
                    vm = VMModel(
                        name = if (isDos) "FreeDOS Retro" else "Windows 98 SE",
                        architecture = "x86",
                        ram = if (isDos) "128 MB" else "256 MB",
                        cpuCores = "1 Core",
                        cpuModel = "n270",
                        machineType = "pc",
                        diskInterface = "IDE",
                        diskCacheMode = "Writeback",
                        displayAdapter = if (isDos) "Standard VGA" else "Cirrus VGA",
                        displayResolution = "800x600",
                        vramMb = 16,
                        graphicsEngine = "RGE",
                        soundCard = "Sound Blaster 16",
                        networkAdapter = if (isDos) "NE2000 (PCI)" else "AMD PCnet",
                        usbController = "UHCI",
                        pointerMode = "Mouse",
                        bootPriority = "CD/DVD ISO First",
                    diskImage = "",
                    diskImageName = "",
                    isoImage = "",
                    isoImageName = "",
                        bootMenu = true,
                        multiThreadedTcg = false,
                        tcgCache = "128 MB",
                        disableHpet = false,
                        virtioIoThread = false,
                        bigCorePinning = true,
                        notes = "Built by ORVEXA AI v2 for classic DOS / 9x software."
                    )
                )
            }

            containsAny(lower, "linux", "ubuntu", "alpine", "tinycore", "slitaz", "debian", "coding", "dev", "server") -> {
                val isLight = containsAny(lower, "tinycore", "slitaz", "alpine", "light", "fast")
                RedBoxAiVmBlueprint(
                    title = if (isLight) "Lightweight Linux Live" else "Linux Desktop Turbo",
                    summary = "x86_64 • ${if (isLight) "1024 MB • 2 Cores" else "2048 MB • 4 Cores"} (Skylake-Client) • Q35 • VirtIO SCSI • 1280x720 32MB • VirtIO Net & Sound • XHCI",
                    vm = VMModel(
                        name = if (isLight) "Linux Live Fast" else "Linux Desktop Turbo",
                        architecture = "x86_64",
                        ram = if (isLight) "1024 MB" else "2048 MB",
                        cpuCores = if (isLight) "2 Cores" else "4 Cores",
                        cpuModel = "Skylake-Client",
                        machineType = "q35",
                        diskInterface = "VirtIO SCSI",
                        diskCacheMode = "Turbo (No-Flush)",
                        displayAdapter = "Standard VGA",
                        displayResolution = "1280x720",
                        vramMb = 32,
                        graphicsEngine = "RGE",
                        soundCard = "VirtIO Sound",
                        networkAdapter = "VirtIO Network",
                        usbController = "XHCI",
                        pointerMode = "Mouse",
                        bootPriority = "CD/DVD ISO First",
                    diskImage = "",
                    diskImageName = "",
                    isoImage = "",
                    isoImageName = "",
                        bootMenu = true,
                        virtioBalloon = true,
                        multiThreadedTcg = true,
                        tcgCache = "256 MB",
                        disableHpet = true,
                        virtioIoThread = false,
                        bigCorePinning = true,
                        notes = "Built by ORVEXA AI v2. Ready for ISO-only LiveCD boot or QCOW2 installation!"
                    )
                )
            }

            else -> null
        }
    }

    /**
     * Crash & Log Doctor — analyzes RedBoxSupportLog output and pinpoints likely causes & fixes.
     */
    fun diagnoseSupportLog(reportText: String, savedVMs: List<VMModel>): String {
        val clean = reportText.trim()
        if (clean.isBlank()) {
            return """
                CHẨN ĐOÁN NHẬT KÝ MÁY ẢO

                Phiên này chưa có bản ghi chẩn đoán.
                1. Hãy thử khởi động máy ảo.
                2. Nếu máy dừng, chậm hoặc không khởi động, ORVEXA sẽ ghi lại một số sự kiện.
                3. Quay lại đây và chọn “Chẩn đoán lần chạy gần nhất”, hoặc mở Cài đặt → Nhật ký chẩn đoán.
            """.trimIndent()
        }

        val lower = clean.lowercase(Locale.US)
        val clues = mutableListOf<String>()

        if (containsAny(lower, "out of memory", "oom", "cannot allocate", "enomem", "memory guard", "clamped", "low memory")) {
            clues.add("Thiếu bộ nhớ: RAM máy ảo và TCG Cache có thể vượt quá bộ nhớ trống của Android. Hãy giảm RAM máy ảo, giảm TCG Cache về khoảng 128–256 MB và kiểm tra Device Readiness Lab.")
        }
        if (containsAny(lower, "died", "service disconnected", "killed", "sigkill", "sigsegv", "terminated unexpectedly")) {
            clues.add("Tiến trình máy ảo dừng bất ngờ: có thể Android đã dừng tiến trình QEMU do thiếu RAM hoặc driver khách không tương thích. Hãy kiểm tra giới hạn RAM, thử tắt tăng tốc 3D trên Windows và xem nhật ký đầy đủ.")
        }
        if (containsAny(lower, "eacces", "permission", "fd failed", "get_fd", "could not open", "no such file")) {
            clues.add("Lỗi quyền truy cập tệp: quyền đọc ổ đĩa hoặc ISO có thể đã hết hiệu lực, hoặc tệp đã bị di chuyển. Hãy chọn lại ổ đĩa/ISO trong phần Sửa máy.")
        }
        if (containsAny(lower, "no bootable", "boot failed", "cannot find boot")) {
            clues.add("Không tìm thấy thiết bị khởi động: kiểm tra đã gắn ISO hoặc ổ đĩa chưa. Khi cài hệ điều hành, đặt ưu tiên CD/DVD trước hoặc mở BIOS Boot Menu để chọn thiết bị.")
        }
        if (containsAny(lower, "thermal", "throttl", "severe", "critical")) {
            clues.add("Thiết bị quá nóng: hãy giảm FPS, độ phân giải hoặc số lõi CPU, đồng thời đóng các ứng dụng nặng khác.")
        }
        if (containsAny(lower, "audio", "aaudio", "opensl", "snd")) {
            clues.add("Vấn đề âm thanh: thử Intel HDA, VirtIO Sound nếu hệ điều hành đã có driver, hoặc tắt âm thanh nếu không cần.")
        }
        if (containsAny(lower, "xhci", "usb")) {
            clues.add("Bộ điều khiển USB: Windows 7 SP1, XP và 98 thường cần UHCI thay vì XHCI.")
        }

        val recentLines = clean.lines()
            .filter { it.isNotBlank() && !it.startsWith("===") && !it.startsWith("App:") && !it.startsWith("Device:") }
            .takeLast(6)

        return buildString {
            appendLine("BÁO CÁO CHẨN ĐOÁN")
            appendLine("Số máy ảo trong thư viện: " + savedVMs.size)
            appendLine()
            if (clues.isEmpty()) {
                appendLine("Chưa tìm thấy dấu hiệu lỗi nghiêm trọng trong phần nhật ký gần đây.")
                appendLine("Nếu máy ảo bị chậm hoặc treo, hãy yêu cầu “Tối ưu máy ảo” và kiểm tra Device Readiness Lab.")
                appendLine("Turbo (No-Flush) có thể tăng tốc nhưng rủi ro mất dữ liệu khi tắt đột ngột; hãy sao lưu trước.")
            } else {
                appendLine("VẤN ĐỀ CÓ THỂ GẶP VÀ CÁCH XỬ LÝ:")
                clues.forEachIndexed { i, clue ->
                    appendLine((i + 1).toString() + ". " + clue)
                }
            }
            if (recentLines.isNotEmpty()) {
                appendLine()
                appendLine("MỘT SỐ DÒNG NHẬT KÝ GẦN NHẤT:")
                recentLines.forEach { line ->
                    appendLine("• " + line.take(120))
                }
            }
        }.trim()
    }

    fun generateOfflineRichReply(
        prompt: String,
        savedVMs: List<VMModel>,
        focusedVM: VMModel? = null,
        focusedVmIndex: Int = -1,
        deviceSummary: String = "",
        supportLogReport: String = ""
    ): RedBoxAiRichReply {
        val q = prompt.trim()
        val lower = q.lowercase(Locale.US)

        // 1. Check for AI VM Builder ("Build a Windows XP VM", "Create a Linux VM", etc.)
        val blueprint = buildVmFromPrompt(q)
        if (blueprint != null) {
            return RedBoxAiRichReply(
                text = "I designed a tuned RedBox v1.5.0 blueprint for **${blueprint.title}**!\n\n${blueprint.summary}\n\nTap \"Create This VM\" below to add it directly to your Library (you can attach an ISO/disk or mount one in 1 tap from Market).",
                sourceLabel = "ORVEXA AI • Tạo máy",
                vmBlueprint = blueprint
            )
        }

        // 2. Check for Crash & Log Doctor
        if (containsAny(lower, "diagnose last", "log doctor", "why did", "last run", "last crash", "support log", "crash log", "stopped vm", "chẩn đoán", "nhật ký", "lỗi lần chạy", "máy bị dừng")) {
            return RedBoxAiRichReply(
                text = diagnoseSupportLog(supportLogReport, savedVMs),
                sourceLabel = "ORVEXA AI • Chẩn đoán lỗi"
            )
        }

        // Resolve target VM + its index in savedVMs
        val namedIdx = savedVMs.indexOfFirst { vm ->
            vm.name.length >= 3 && lower.contains(vm.name.lowercase(Locale.US))
        }
        val targetIdx = when {
            namedIdx >= 0 -> namedIdx
            focusedVmIndex in savedVMs.indices -> focusedVmIndex
            focusedVM != null -> savedVMs.indexOfFirst { it.name == focusedVM.name }
            savedVMs.isNotEmpty() -> 0
            else -> -1
        }
        val targetVm = if (targetIdx in savedVMs.indices) savedVMs[targetIdx] else (focusedVM ?: savedVMs.firstOrNull())

        // 3. Check for Audit / Auto-Optimize with 1-tap Fix Proposal
        if (containsAny(lower, "audit", "analy", "check my vm", "my vm", "my config", "review my", "inspect", "auto-optim", "auto optim", "fix my vm", "optimize ", "kiểm tra", "phân tích", "tối ưu", "xem cấu hình", "sửa máy ảo")) {
            if (targetVm != null) {
                val auditText = auditVm(targetVm)
                val proposal = if (targetIdx >= 0) buildOptimizationProposal(targetVm, targetIdx) else null
                val suffix = if (proposal != null) {
                    "\n\nI prepared ${proposal.changes.size} safe 1-tap fix${if (proposal.changes.size == 1) "" else "es"} below (your disk bus is left untouched so existing Windows installs stay bootable)."
                } else ""
                return RedBoxAiRichReply(
                    text = auditText + suffix,
                    sourceLabel = if (proposal != null) "ORVEXA AI v2 • Auto-Optimizer" else "ORVEXA AI v2 • VM Audit",
                    fixProposal = proposal
                )
            }
        }

        val plain = generateOfflineReply(
            prompt = q,
            savedVMs = savedVMs,
            focusedVM = targetVm,
            deviceSummary = deviceSummary
        )
        return RedBoxAiRichReply(text = plain, sourceLabel = "ORVEXA AI • Ngoại tuyến")
    }

    fun generateOfflineReply(
        prompt: String,
        savedVMs: List<VMModel>,
        focusedVM: VMModel? = null,
        deviceSummary: String = ""
    ): String {
        val lower = prompt.trim().lowercase(Locale.US)
        val namedVm = savedVMs.firstOrNull { vm ->
            vm.name.length >= 3 && lower.contains(vm.name.lowercase(Locale.US))
        }
        val targetVm = namedVm ?: focusedVM ?: savedVMs.firstOrNull()

        return when {
            containsAny(lower, "kiểm tra", "phân tích", "tối ưu", "xem cấu hình", "audit", "inspect", "auto-optimize", "auto optim") -> {
                if (targetVm != null) auditVm(targetVm)
                else "Bạn chưa có máy ảo nào. Hãy nhập “Tạo máy ảo Android” hoặc mở mục “Tạo máy” để chọn hệ điều hành và bộ cài."
            }

            containsAny(lower, "virtio", "driver", "trình điều khiển", "cài driver", "viostor", "vioscsi", "netkvm") -> """
                HƯỚNG DẪN CÀI TRÌNH ĐIỀU KHIỂN VIRTIO

                1. Mở Chợ ứng dụng → Trình điều khiển và tải bộ ISO VirtIO phù hợp với phiên bản Windows.
                2. Gắn ISO đó vào máy ảo bằng chức năng gắn ISO trình điều khiển.
                3. Trong Windows Setup, chọn “Load Driver”; hoặc mở Device Manager sau khi cài Windows.
                4. Chọn đúng thư mục trong ổ CD VirtIO:
                   • Ổ đĩa SCSI: vioscsi / <winver> / amd64
                   • Ổ đĩa Block: viostor / <winver> / amd64
                   • Mạng: NetKVM / <winver> / amd64
                   • Hiển thị: viogpu / <winver> / amd64
                   • Âm thanh: viosnd / <winver> / amd64
                5. Chỉ chuyển sang VirtIO sau khi đã cài đúng trình điều khiển. Không đổi bộ điều khiển ổ đĩa của Windows đang cài nếu chưa có driver tương ứng vì có thể gây lỗi 0x7B.
            """.trimIndent()

            containsAny(lower, "windows 11", "win 11", "win11", "windows 10", "win 10", "win10") -> {
                val auditNote = if (targetVm != null && ("10" in targetVm.name || "11" in targetVm.name)) {
                    "\n\n---\n" + auditVm(targetVm)
                } else ""
                """
                CẤU HÌNH GỢI Ý CHO WINDOWS 10 / 11

                • Kiến trúc: x86_64 • Loại máy: Q35
                • RAM: bắt đầu từ 2048–3072 MB; kiểm tra Device Readiness Lab trước khi tăng.
                • CPU: 2–4 lõi • Haswell • MTTCG bật • TCG Cache khoảng 256 MB nếu thiết bị đủ RAM.
                • Ổ đĩa: AHCI cho bản cài mới. Không đổi IDE/AHCI/VirtIO sau khi cài nếu chưa có driver.
                • USB: XHCI • Điều khiển con trỏ: Chuột/Trackpad; có thể dùng chuột và bàn phím vật lý.
                • Hiển thị: Standard VGA • 1280x720 • VRAM 32 MB • RGE; tắt tăng tốc 3D nếu gặp màn hình đen.
                • Mạng: Intel E1000E hoặc VirtIO Network sau khi cài driver.
                • Âm thanh: Intel HDA hoặc None nếu cần giảm tải.
                • Kiểm tra khả năng của điện thoại trước khi cấp nhiều RAM/lõi CPU.
                """.trimIndent() + auditNote
            }

            containsAny(lower, "windows 7", "win 7", "win7") -> """
                CẤU HÌNH GỢI Ý CHO WINDOWS 7 SP1

                • Kiến trúc: x86_64 hoặc x86 tùy file ISO.
                • RAM: khoảng 2048 MB • CPU: 2–4 lõi • SandyBridge • TCG Cache 256 MB.
                • Loại máy: PC (i440FX) • Ổ đĩa: AHCI cho bản cài mới.
                • USB: UHCI vì Windows 7 SP1 thường không có sẵn driver XHCI.
                • Hiển thị: Standard VGA • 1280x720 • VRAM 32 MB.
                • Mạng: Intel E1000 • Âm thanh: Intel HDA.
                • Muốn dùng VirtIO, hãy cài driver tương ứng trước khi đổi thiết bị.
            """.trimIndent()

            containsAny(lower, "windows xp", "win xp", "winxp", "windows 98", "win98", "win 98", "freedos", "ms-dos", "dos", "retro", "reactos", "crt") -> """
                CẤU HÌNH GỢI Ý CHO HỆ ĐIỀU HÀNH CỔ ĐIỂN

                • Windows XP SP3: x86 • RAM 1024 MB • 2 lõi • core2duo • PC • IDE • Standard VGA • AC97 • RTL8139 • UHCI.
                • Windows 98 SE: x86 • RAM 128–256 MB • 1 lõi • n270 • IDE • Cirrus VGA • Sound Blaster 16 • UHCI.
                • FreeDOS / ReactOS: cần file ISO/LiveCD hợp lệ để khởi động.
                • Có thể bật bộ lọc CRT, màu hổ phách hoặc xanh cổ điển trong menu Hiển thị.
            """.trimIndent()

            containsAny(lower, "linux", "ubuntu", "alpine", "tinycore", "slitaz", "debian", "arch", "mint") -> """
                CẤU HÌNH GỢI Ý CHO LINUX

                • Kiến trúc: x86_64 • Loại máy: Q35.
                • CPU: 2–4 lõi • Skylake-Client • MTTCG bật.
                • TCG Cache: khoảng 256 MB nếu thiết bị đủ RAM.
                • Ổ đĩa: VirtIO SCSI; chỉ dùng sau khi hệ điều hành có driver tương ứng.
                • Mạng: VirtIO Network • Âm thanh: VirtIO Sound • USB: XHCI.
                • Hiển thị: Standard VGA hoặc VirtIO VGA • 1280x720.
                • Muốn chạy LiveCD, hãy gắn ISO Linux hợp lệ và chọn khởi động từ CD/DVD.
            """.trimIndent()

            containsAny(lower, "bsod", "blue screen", "màn hình xanh", "black screen", "màn hình đen", "không khởi động", "no bootable", "kẹt", "đơ", "treo", "crash", "lỗi", "inaccessible") -> """
                CÁCH KIỂM TRA LỖI KHỞI ĐỘNG

                1. Báo “No bootable device”: kiểm tra đã gắn ổ đĩa hoặc ISO khởi động chưa; chọn CD/DVD First khi cài hệ điều hành.
                2. Windows báo lỗi 0x7B: đưa bộ điều khiển ổ đĩa về loại đã dùng lúc cài (IDE/AHCI/VirtIO). Không đổi tùy tiện khi chưa cài driver.
                3. Màn hình đen: thử Standard VGA, RGE và tắt tăng tốc 3D.
                4. Chuột/bàn phím không hoạt động trên Windows 7/XP: thử USB UHCI.
                5. Mở “Chẩn đoán lần chạy gần nhất” để AI đọc nhật ký. Gửi mã lỗi hoặc đoạn log để phân tích kỹ hơn.
            """.trimIndent()

            containsAny(lower, "fast", "speed", "fps", "lag", "chậm", "giật", "boost", "turbo", "optim", "hiệu năng", "nóng", "nhiệt", "pin") -> {
                val vmHint = if (targetVm != null) "\n\nMáy đang chọn: " + targetVm.name + ". Bạn có thể yêu cầu “Tối ưu máy ảo” để kiểm tra cấu hình cụ thể." else ""
                """
                CÁCH CẢI THIỆN HIỆU NĂNG VÀ GIẢM NHIỆT

                1. Dùng độ phân giải 1280x720 hoặc thấp hơn để giảm tải đồ họa.
                2. Giữ TCG Cache ở mức vừa phải; cấp RAM và lõi CPU theo khả năng thiết bị.
                3. Không bật Turbo (No-Flush) khi cần ưu tiên an toàn dữ liệu; hãy sao lưu trước.
                4. Dùng XHCI cho hệ điều hành có driver USB 3.0; dùng UHCI cho Windows cũ.
                5. Hạn chế chạy nhiều ứng dụng nặng cùng lúc và theo dõi nhiệt độ trong HUD.
                6. Khi máy nóng hoặc thiếu RAM, giảm FPS, RAM hoặc số lõi CPU.
                """.trimIndent() + vmHint
            }

            containsAny(lower, "touch", "cảm ứng", "mouse", "chuột", "cursor", "trackpad", "right click", "bàn phím", "keyboard", "ctrl", "alt", "del", "macro", "phím") -> """
                ĐIỀU KHIỂN MÁY ẢO

                • Android: dùng chế độ Direct Touch để chạm trực tiếp vào màn hình hệ điều hành khách.
                • Windows: dùng con trỏ chuột/Trackpad; chuột USB/Bluetooth và bàn phím vật lý có thể gửi thao tác vào máy ảo.
                • Thanh “PC Keys” có các phím Ctrl, Alt, Delete, phím Windows và F1–F12.
                • Chạm hai ngón để nhấn chuột phải; nút Mouse bật/tắt lớp điều khiển cảm ứng.
                • Nút Touch chuyển giữa Direct Touch và Trackpad.
            """.trimIndent()

            containsAny(lower, "network", "internet", "wifi", "dns", "port", "forward", "ssh", "rdp", "slirp", "mạng", "cổng") -> """
                HƯỚNG DẪN MẠNG VÀ CHUYỂN TIẾP CỔNG

                • Bật Network và chọn chế độ User (NAT) để máy ảo dùng kết nối mạng của Android.
                • Windows 10/11: Intel E1000E hoặc VirtIO Network sau khi cài driver.
                • Windows 7: Intel E1000 • Windows XP: Realtek RTL8139 • Windows 98: AMD PCnet • Linux: VirtIO Network.
                • Trong Tạo/Sửa máy → Port Forwarding, nhập quy tắc cách nhau bằng dấu phẩy.
                • Ví dụ: tcp:2222-22,tcp:8080-80 (cổng máy chủ Android không root thường phải từ 1024 trở lên).
            """.trimIndent()

            containsAny(lower, "shared", "folder", "transfer", "copy file", "export", "import", "json", "backup", "restore", "screenshot", "cdrom", "cd-rom", "iso", "usb drive", "flash drive", "sao lưu", "khôi phục", "thư mục chia sẻ", "chuyển file") -> """
                QUẢN LÝ TỆP, USB ẢO VÀ SAO LƯU

                • Thư mục chia sẻ: bật Shared Folder trong cấu hình máy, sau đó mở mục Files để quản lý tệp.
                • USB ảo: gắn ảnh đĩa .img/.raw/.qcow2 trong Tạo/Sửa máy để máy khách nhận ổ rời.
                • Sao lưu toàn bộ: vào Cài đặt → Ứng dụng & công cụ → Xuất bản sao lưu ORVEXA.
                • Khôi phục: chọn tệp sao lưu hợp lệ trong mục Khôi phục bản sao lưu.
                • Xuất/nhập từng máy: dùng Chi tiết máy ảo → Xuất cấu hình hoặc Thư viện → Nhập.
                • Khóa API AI không được đưa vào tệp sao lưu.
            """.trimIndent()

            containsAny(lower, "info", "about", "version", "redbox", "qemu", "donate", "support", "theme", "light mode", "dark mode", "cloud", "api key", "gemini", "readiness", "device", "thông tin", "giới thiệu", "phiên bản", "thiết bị") -> {
                val deviceLine = if (deviceSummary.isNotBlank()) "\n• Thiết bị: " + deviceSummary else ""
                val vmCount = "• Số máy ảo đã lưu: " + savedVMs.size + deviceLine
                """
                THÔNG TIN ORVEXA

                • Ứng dụng dùng QEMU để chạy máy ảo x86/x86_64 trên Android.
                • Có các công cụ quản lý máy ảo, cấu hình CPU/RAM/ổ đĩa, bộ điều khiển, hiển thị, Marketplace và chẩn đoán.
                • AI ngoại tuyến có thể kiểm tra cấu hình, đưa đề xuất tối ưu và đọc nhật ký lỗi.
                • Có thể kết nối Gemini hoặc API tương thích OpenAI trong Cài đặt AI.
                """.trimIndent() + "\n" + vmCount
            }

            containsAny(lower, "hi", "hello", "hey", "help", "what can you do", "menu", "start", "xin chào", "chào", "giúp", "bạn làm được gì") -> {
                val vmStatus = if (targetVm != null) {
                    "Mình thấy máy ảo " + targetVm.name + " (" + targetVm.ram + ", " + targetVm.cpuCores + ", " + targetVm.diskInterface + ")."
                } else {
                    "Bạn chưa có máy ảo nào. Hãy nhập “Tạo máy ảo Android” để bắt đầu."
                }
                """
                XIN CHÀO! MÌNH LÀ TRỢ LÝ AI ORVEXA v2.

                Mình có thể kiểm tra và đề xuất tối ưu máy ảo, chuẩn bị cấu hình máy mới, hoặc phân tích nhật ký lỗi.

                Mình hỗ trợ:
                • Tạo cấu hình Android, Windows, Linux và hệ điều hành cổ điển.
                • Chẩn đoán lỗi khởi động và giải thích mã lỗi.
                • Hướng dẫn cài VirtIO, thiết lập mạng, điều khiển chuột và bàn phím.

                """.trimIndent() + "\n" + vmStatus + "\n\nLưu ý: hệ điều hành cần ISO riêng thì phải chọn file ISO hợp lệ trước khi tạo máy."
            }

            else -> {
                val vmTip = if (targetVm != null) "\n\nMáy đang chọn: " + targetVm.name + ". Bạn có thể hỏi “Tối ưu máy ảo” hoặc “Chẩn đoán lần chạy gần nhất”." else ""
                """
                MÌNH ĐANG CHẠY Ở CHẾ ĐỘ TRỢ LÝ ORVEXA NGOẠI TUYẾN.

                Bạn có thể hỏi bằng tiếng Việt, ví dụ:
                • “Tạo máy ảo Android”
                • “Tạo máy ảo Windows 10”
                • “Kiểm tra máy ảo của tôi”
                • “Chẩn đoán lần chạy gần nhất”
                • “Cách cài VirtIO”
                • “Sửa lỗi không khởi động”
                • “Cách dùng chuột và bàn phím trong máy ảo”

                Với câu hỏi ngoài phạm vi ORVEXA, hãy kết nối Gemini hoặc API tương thích OpenAI trong Cài đặt AI.
                """.trimIndent() + vmTip
            }
        }
    }

    private fun containsAny(text: String, vararg needles: String): Boolean =
        needles.any { text.contains(it) }

    /**
     * Calls user-configured Google Gemini or OpenAI-compatible REST API.
     * Throws a readable Exception on error so caller can fall back cleanly to offline AI.
     */
    fun queryCloudAi(
        settings: RedBoxAiSettings,
        history: List<RedBoxChatMessage>,
        systemPrompt: String
    ): String {
        return when (settings.provider) {
            RedBoxAiProvider.GEMINI -> queryGemini(settings, history, systemPrompt)
            RedBoxAiProvider.OPENAI_COMPAT -> queryOpenAiCompatible(settings, history, systemPrompt)
            RedBoxAiProvider.OFFLINE -> throw IllegalStateException("Offline mode selected")
        }
    }

    private fun queryGemini(
        settings: RedBoxAiSettings,
        history: List<RedBoxChatMessage>,
        systemPrompt: String
    ): String {
        val apiKey = settings.geminiApiKey.trim()
        if (apiKey.isBlank()) throw IllegalStateException("Gemini API key is empty")
        val model = settings.geminiModel.trim().ifBlank { "gemini-2.5-flash" }
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"

        val contents = JSONArray()
        history.takeLast(12).forEach { msg ->
            contents.put(
                JSONObject().apply {
                    put("role", if (msg.isUser) "user" else "model")
                    put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", msg.text))
                    )
                }
            )
        }

        val body = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            )
            put("contents", contents)
        }

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 35_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }

        return try {
            conn.outputStream.use { RedBoxSafeIo.writeUtf8Streaming(it, body.toString()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.use {
                when (val res = RedBoxSafeIo.readUtf8Truncated(it, RedBoxSafeIo.MAX_HTTP_RESPONSE_BYTES)) {
                    is BoundedTextReadResult.Success -> res.text
                    else -> ""
                }
            }.orEmpty()
            if (code !in 200..299) {
                val errMsg = runCatching { JSONObject(raw).getJSONObject("error").optString("message") }.getOrNull()
                throw IllegalStateException(errMsg?.takeIf { it.isNotBlank() } ?: "Gemini HTTP $code")
            }
            val json = JSONObject(raw)
            val candidates = json.optJSONArray("candidates")
            val text = candidates
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.trim()
            if (text.isNullOrBlank()) throw IllegalStateException("Empty response from Gemini")
            text
        } finally {
            conn.disconnect()
        }
    }

    private fun queryOpenAiCompatible(
        settings: RedBoxAiSettings,
        history: List<RedBoxChatMessage>,
        systemPrompt: String
    ): String {
        val baseUrl = settings.openAiBaseUrl.trim().trimEnd('/').ifBlank { "https://api.openai.com/v1" }
        val endpoint = if (baseUrl.endsWith("/chat/completions")) baseUrl else "$baseUrl/chat/completions"
        val model = settings.openAiModel.trim().ifBlank { "gpt-4o-mini" }

        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            history.takeLast(12).forEach { msg ->
                put(
                    JSONObject()
                        .put("role", if (msg.isUser) "user" else "assistant")
                        .put("content", msg.text)
                )
            }
        }

        val body = JSONObject().apply {
            put("model", model)
            put("messages", messages)
        }

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 35_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            if (settings.openAiApiKey.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer ${settings.openAiApiKey.trim()}")
            }
        }

        return try {
            conn.outputStream.use { RedBoxSafeIo.writeUtf8Streaming(it, body.toString()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.use {
                when (val res = RedBoxSafeIo.readUtf8Truncated(it, RedBoxSafeIo.MAX_HTTP_RESPONSE_BYTES)) {
                    is BoundedTextReadResult.Success -> res.text
                    else -> ""
                }
            }.orEmpty()
            if (code !in 200..299) {
                val errMsg = runCatching { JSONObject(raw).getJSONObject("error").optString("message") }.getOrNull()
                throw IllegalStateException(errMsg?.takeIf { it.isNotBlank() } ?: "API HTTP $code")
            }
            val json = JSONObject(raw)
            val text = json.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.trim()
            if (text.isNullOrBlank()) throw IllegalStateException("Empty response from AI provider")
            text
        } finally {
            conn.disconnect()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RedBoxAiAssistantScreen(
    savedVMs: List<VMModel>,
    focusedVM: VMModel? = null,
    focusedVmIndex: Int = -1,
    autoAuditFocusedVm: Boolean = false,
    supportLogReport: String = "",
    onApplyVmFix: (Int, VMModel) -> Unit = { _, _ -> },
    onCreateVmFromAi: (VMModel) -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val deviceSummary = remember {
        "${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) • ${Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"}"
    }

    var settings by remember { mutableStateOf(RedBoxAiPrefs.load(context)) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }
    var isThinking by remember { mutableStateOf(false) }
    var nextId by remember { mutableLongStateOf(2L) }
    val appliedFixMessageIds = remember { mutableStateListOf<Long>() }
    val createdBlueprintMessageIds = remember { mutableStateListOf<Long>() }

    val resolvedFocusIndex = remember(focusedVmIndex, focusedVM, savedVMs) {
        when {
            focusedVmIndex in savedVMs.indices -> focusedVmIndex
            focusedVM != null -> savedVMs.indexOfFirst { it.name == focusedVM.name }
            else -> -1
        }
    }
    val liveFocusedVm = if (resolvedFocusIndex in savedVMs.indices) savedVMs[resolvedFocusIndex] else focusedVM

    val initialMessage = remember(liveFocusedVm?.name, savedVMs.size, autoAuditFocusedVm) {
        if (liveFocusedVm != null && autoAuditFocusedVm) {
            val proposal = if (resolvedFocusIndex >= 0) {
                RedBoxAiEngine.buildOptimizationProposal(liveFocusedVm, resolvedFocusIndex)
            } else null
            RedBoxChatMessage(
                id = 1L,
                isUser = false,
                text = RedBoxAiEngine.auditVm(liveFocusedVm),
                sourceLabel = if (proposal != null) "ORVEXA AI v2 • Auto-Optimizer" else "ORVEXA AI v2 • VM Audit",
                fixProposal = proposal
            )
        } else if (liveFocusedVm != null) {
            RedBoxChatMessage(
                id = 1L,
                isUser = false,
                text = "Xin chào! Mình đang hỗ trợ máy ảo \\"${liveFocusedVm.name}\\".\n\nBạn có thể yêu cầu tối ưu cấu hình, chẩn đoán nhật ký lỗi hoặc tạo một máy ảo mới.",
                sourceLabel = "ORVEXA AI v2"
            )
        } else {
            val vmLine = if (savedVMs.isNotEmpty()) {
                "Thư viện hiện có ${savedVMs.size} máy ảo đã lưu."
            } else {
                "Sẵn sàng giúp bạn tạo máy ảo đầu tiên!"
            }
            RedBoxChatMessage(
                id = 1L,
                isUser = false,
                text = "Xin chào! Mình là Trợ lý AI ORVEXA v2.\n$vmLine\n\nMình có thể kiểm tra và đề xuất tối ưu máy ảo, chuẩn bị cấu hình máy mới hoặc phân tích nhật ký lỗi. Chế độ ngoại tuyến miễn phí; bạn cũng có thể kết nối Gemini hoặc API tương thích OpenAI.",
                sourceLabel = "ORVEXA AI v2"
            )
        }
    }

    val messages = remember {
        mutableStateListOf(initialMessage)
    }

    val quickPrompts = remember(liveFocusedVm?.name, savedVMs.size) {
        buildList {
            if (liveFocusedVm != null) {
                add("Auto-optimize ${liveFocusedVm.name}")
            } else if (savedVMs.isNotEmpty()) {
                add("Auto-optimize my VM")
            }
            add("Chẩn đoán lần chạy gần nhất")
            add("Tạo máy ảo Linux")
            add("Tạo máy ảo Windows XP")
            add("Cài trình điều khiển VirtIO")
            add("Cấu hình Windows 10 tốt nhất")
            add("Sửa máy ảo chậm / giật lag")
            add("Thông tin ORVEXA")
        }
    }

    BackHandler { onBack() }

    LaunchedEffect(messages.size, isThinking) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    fun sendMessage(rawText: String) {
        val clean = rawText.trim()
        if (clean.isEmpty() || isThinking) return
        inputText = ""

        val userMsg = RedBoxChatMessage(
            id = nextId++,
            isUser = true,
            text = clean,
            sourceLabel = "Bạn"
        )
        messages.add(userMsg)
        isThinking = true

        val historySnapshot = messages.toList()
        val activeSettings = settings

        scope.launch {
            val richReply = if (activeSettings.provider == RedBoxAiProvider.OFFLINE) {
                delay(160L)
                RedBoxAiEngine.generateOfflineRichReply(
                    prompt = clean,
                    savedVMs = savedVMs,
                    focusedVM = liveFocusedVm,
                    focusedVmIndex = resolvedFocusIndex,
                    deviceSummary = deviceSummary,
                    supportLogReport = supportLogReport
                )
            } else {
                withContext(Dispatchers.IO) {
                    val localHelper = RedBoxAiEngine.generateOfflineRichReply(
                        prompt = clean,
                        savedVMs = savedVMs,
                        focusedVM = liveFocusedVm,
                        focusedVmIndex = resolvedFocusIndex,
                        deviceSummary = deviceSummary,
                        supportLogReport = supportLogReport
                    )
                    try {
                        val systemPrompt = RedBoxAiEngine.buildSystemContext(
                            savedVMs = savedVMs,
                            focusedVM = liveFocusedVm,
                            deviceSummary = deviceSummary
                        )
                        val cloud = RedBoxAiEngine.queryCloudAi(
                            settings = activeSettings,
                            history = historySnapshot,
                            systemPrompt = systemPrompt
                        )
                        RedBoxAiRichReply(
                            text = cloud,
                            sourceLabel = "ORVEXA AI v2 • ${activeSettings.provider.badge}",
                            fixProposal = localHelper.fixProposal,
                            vmBlueprint = localHelper.vmBlueprint
                        )
                    } catch (error: Exception) {
                        localHelper.copy(
                            text = "(Không kết nối được ${activeSettings.provider.displayName}: ${error.message ?: \"hãy kiểm tra khóa API hoặc Internet\"}. Đang dùng câu trả lời ngoại tuyến.)\\n\\n${localHelper.text}",
                            sourceLabel = "ORVEXA AI • Dự phòng ngoại tuyến"
                        )
                    }
                }
            }

            messages.add(
                RedBoxChatMessage(
                    id = nextId++,
                    isUser = false,
                    text = richReply.text,
                    sourceLabel = richReply.sourceLabel,
                    fixProposal = richReply.fixProposal,
                    vmBlueprint = richReply.vmBlueprint
                )
            )
            isThinking = false
        }
    }

    if (showSettingsDialog) {
        RedBoxAiSettingsDialog(
            current = settings,
            onDismiss = { showSettingsDialog = false },
            onSave = { updated ->
                settings = updated
                RedBoxAiPrefs.save(context, updated)
                showSettingsDialog = false
                Toast.makeText(
                    context,
                    "AI provider set to ${updated.provider.displayName}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    Scaffold(
        containerColor = RedBoxBackground,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(listOf(RedBoxCrimson, RedBoxCyan))
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Trợ lý AI ORVEXA v2",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = RedBoxTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (settings.provider == RedBoxAiProvider.OFFLINE) {
                                    RedBoxCyan.copy(alpha = 0.16f)
                                } else {
                                    RedBoxCrimson.copy(alpha = 0.16f)
                                }
                            ) {
                                Text(
                                    text = settings.provider.badge,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (settings.provider == RedBoxAiProvider.OFFLINE) RedBoxCyan else RedBoxCrimson
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay lại",
                            tint = RedBoxTextPrimary
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "Cài đặt trợ lý AI",
                            tint = RedBoxTextPrimary
                        )
                    }
                    IconButton(
                        onClick = {
                            messages.clear()
                            messages.add(
                                RedBoxChatMessage(
                                    id = nextId++,
                                    isUser = false,
                                    text = "Đã xóa cuộc trò chuyện! Bạn có thể yêu cầu tối ưu máy ảo, tạo máy mới hoặc chẩn đoán lần chạy gần nhất.",
                                    sourceLabel = "ORVEXA AI v2"
                                )
                            )
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = "Xóa cuộc trò chuyện",
                            tint = RedBoxTextSecondary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = RedBoxBackground)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            // Focused VM context bar
            if (liveFocusedVm != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = RedBoxCardBg,
                    border = BorderStroke(1.dp, RedBoxCardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Computer,
                            contentDescription = null,
                            tint = RedBoxCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Ngữ cảnh máy ảo: ${liveFocusedVm.name}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = RedBoxTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${liveFocusedVm.architecture} • ${liveFocusedVm.ram} • ${liveFocusedVm.cpuModel} • ${liveFocusedVm.diskInterface} • ${liveFocusedVm.displayResolution}",
                                fontSize = 10.sp,
                                color = RedBoxTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = { sendMessage("Auto-optimize ${liveFocusedVm.name}") },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Tối ưu", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = RedBoxCrimson)
                        }
                    }
                }
            }

            // Messages list
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    ChatMessageBubble(
                        message = msg,
                        fixAlreadyApplied = msg.id in appliedFixMessageIds,
                        blueprintAlreadyCreated = msg.id in createdBlueprintMessageIds,
                        onCopy = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("RedBox AI", msg.text))
                            Toast.makeText(context, "Đã sao chép", Toast.LENGTH_SHORT).show()
                        },
                        onApplyFix = { proposal ->
                            onApplyVmFix(proposal.targetVmIndex, proposal.optimizedVm)
                            if (msg.id !in appliedFixMessageIds) appliedFixMessageIds.add(msg.id)
                            Toast.makeText(
                                context,
                                "Đã áp dụng ${proposal.changes.size} đề xuất tối ưu cho ${proposal.optimizedVm.name}",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onCreateBlueprint = { blueprint ->
                            onCreateVmFromAi(blueprint.vm)
                            if (msg.id !in createdBlueprintMessageIds) createdBlueprintMessageIds.add(msg.id)
                            Toast.makeText(
                                context,
                                "Created \"${blueprint.vm.name}\" in your Library!",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    )
                }

                if (isThinking) {
                    item(key = "thinking_indicator") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = RedBoxCyan
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "AI ORVEXA đang xử lý...",
                                fontSize = 12.sp,
                                color = RedBoxTextSecondary
                            )
                        }
                    }
                }
            }

            // Quick suggestion chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickPrompts.forEach { prompt ->
                    Surface(
                        modifier = Modifier.clickable(enabled = !isThinking) { sendMessage(prompt) },
                        shape = RoundedCornerShape(20.dp),
                        color = RedBoxCardBg,
                        border = BorderStroke(1.dp, RedBoxCardBorder)
                    ) {
                        Text(
                            text = prompt,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = RedBoxTextPrimary
                        )
                    }
                }
            }

            // Input bar
            Surface(
                color = RedBoxSurface,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text(
                                text = "Hỏi về máy ảo, VirtIO, tốc độ hoặc lỗi...",
                                fontSize = 13.sp,
                                color = RedBoxTextSecondary
                            )
                        },
                        shape = RoundedCornerShape(22.dp),
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendMessage(inputText) })
                    )

                    Spacer(Modifier.width(8.dp))

                    Surface(
                        onClick = { sendMessage(inputText) },
                        enabled = inputText.isNotBlank() && !isThinking,
                        shape = CircleShape,
                        color = if (inputText.isNotBlank() && !isThinking) RedBoxCrimson else RedBoxCardBorder,
                        modifier = Modifier.size(46.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Gửi",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(
    message: RedBoxChatMessage,
    fixAlreadyApplied: Boolean = false,
    blueprintAlreadyCreated: Boolean = false,
    onCopy: () -> Unit,
    onApplyFix: (RedBoxAiVmFixProposal) -> Unit = {},
    onCreateBlueprint: (RedBoxAiVmBlueprint) -> Unit = {}
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 350.dp),
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (message.isUser) 18.dp else 4.dp,
                bottomEnd = if (message.isUser) 4.dp else 18.dp
            ),
            color = if (message.isUser) RedBoxCrimson else RedBoxCardBg,
            border = if (message.isUser) null else BorderStroke(1.dp, RedBoxCardBorder)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (!message.isUser) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = message.sourceLabel,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = RedBoxCyan
                        )
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Sao chép câu trả lời",
                            tint = RedBoxTextSecondary,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable(onClick = onCopy)
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                }

                Text(
                    text = message.text,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = if (message.isUser) Color.White else RedBoxTextPrimary
                )

                // Interactive 1-Tap Auto-Optimize Diff Card
                if (message.fixProposal != null) {
                    val proposal = message.fixProposal
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = RedBoxSurfaceElevated,
                        border = BorderStroke(1.dp, RedBoxCyan.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    tint = RedBoxCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Sửa lỗi an toàn (${proposal.changes.size})",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = RedBoxTextPrimary
                                )
                            }
                            proposal.changes.forEach { change ->
                                Text(
                                    text = "• $change",
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    color = RedBoxTextSecondary
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = { onApplyFix(proposal) },
                                enabled = !fixAlreadyApplied,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (fixAlreadyApplied) Color(0xFF22C55E) else RedBoxCyan,
                                    disabledContainerColor = Color(0xFF22C55E).copy(alpha = 0.25f),
                                    contentColor = Color.Black,
                                    disabledContentColor = Color(0xFF22C55E)
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = if (fixAlreadyApplied) Icons.Default.CheckCircle else Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (fixAlreadyApplied) "Applied to ${proposal.optimizedVm.name}" else "Áp dụng đề xuất sửa lỗi",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Interactive AI VM Builder Blueprint Card
                if (message.vmBlueprint != null) {
                    val blueprint = message.vmBlueprint
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = RedBoxSurfaceElevated,
                        border = BorderStroke(1.dp, RedBoxCrimson.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Computer,
                                    contentDescription = null,
                                    tint = RedBoxCrimson,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = blueprint.title,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = RedBoxTextPrimary
                                )
                            }
                            Text(
                                text = blueprint.summary,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = RedBoxTextSecondary
                            )
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = { onCreateBlueprint(blueprint) },
                                enabled = !blueprintAlreadyCreated,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = RedBoxCrimson,
                                    disabledContainerColor = Color(0xFF22C55E).copy(alpha = 0.25f),
                                    contentColor = Color.White,
                                    disabledContentColor = Color(0xFF22C55E)
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = if (blueprintAlreadyCreated) Icons.Default.CheckCircle else Icons.Default.AddCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (blueprintAlreadyCreated) "Đã chuyển sang trình tạo máy" else "Tiếp tục tạo máy thật",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                Text(
                    text = message.timestamp,
                    fontSize = 9.sp,
                    color = if (message.isUser) Color.White.copy(alpha = 0.72f) else RedBoxTextSecondary,
                    modifier = Modifier.align(Alignment.End)
                )
            }
        }
    }
}

@Composable
private fun RedBoxAiSettingsDialog(
    current: RedBoxAiSettings,
    onDismiss: () -> Unit,
    onSave: (RedBoxAiSettings) -> Unit
) {
    var provider by remember { mutableStateOf(current.provider) }
    var geminiKey by remember { mutableStateOf(current.geminiApiKey) }
    var geminiModel by remember { mutableStateOf(current.geminiModel) }
    var openAiUrl by remember { mutableStateOf(current.openAiBaseUrl) }
    var openAiKey by remember { mutableStateOf(current.openAiApiKey) }
    var openAiModel by remember { mutableStateOf(current.openAiModel) }
    var showKeys by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = RedBoxCrimson)
                Spacer(Modifier.width(8.dp))
                Text("Nhà cung cấp AI ORVEXA")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "AI ORVEXA tích hợp hoạt động ngoại tuyến miễn phí. Bạn có thể kết nối khóa API đám mây riêng để trò chuyện.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                RedBoxAiProvider.entries.forEach { option ->
                    val selected = provider == option
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { provider = option },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) RedBoxCrimson.copy(alpha = 0.14f) else RedBoxSurfaceElevated,
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) RedBoxCrimson else RedBoxCardBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = option.displayName,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = RedBoxTextPrimary
                                )
                                Text(
                                    text = option.description,
                                    fontSize = 11.sp,
                                    color = RedBoxTextSecondary
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = RedBoxCrimson,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                if (provider == RedBoxAiProvider.GEMINI) {
                    OutlinedTextField(
                        value = geminiKey,
                        onValueChange = { geminiKey = it },
                        label = { Text("Khóa API Gemini") },
                        singleLine = true,
                        visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = geminiModel,
                        onValueChange = { geminiModel = it },
                        label = { Text("Mô hình Gemini") },
                        placeholder = { Text("gemini-2.5-flash") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (provider == RedBoxAiProvider.OPENAI_COMPAT) {
                    OutlinedTextField(
                        value = openAiUrl,
                        onValueChange = { openAiUrl = it },
                        label = { Text("URL API gốc") },
                        placeholder = { Text("https://api.openai.com/v1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = openAiKey,
                        onValueChange = { openAiKey = it },
                        label = { Text("Khóa API") },
                        singleLine = true,
                        visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = openAiModel,
                        onValueChange = { openAiModel = it },
                        label = { Text("Mã mô hình") },
                        placeholder = { Text("gpt-4o-mini") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (provider != RedBoxAiProvider.OFFLINE) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = showKeys, onCheckedChange = { showKeys = it })
                        Text("Hiện khóa API", fontSize = 12.sp)
                    }
                    Text(
                        text = "Khóa API chỉ được lưu trên thiết bị này và gửi trực tiếp đến nhà cung cấp bạn chọn.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        RedBoxAiSettings(
                            provider = provider,
                            geminiApiKey = geminiKey,
                            geminiModel = geminiModel,
                            openAiBaseUrl = openAiUrl,
                            openAiApiKey = openAiKey,
                            openAiModel = openAiModel
                        )
                    )
                }
            ) {
                Text("Lưu")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}
