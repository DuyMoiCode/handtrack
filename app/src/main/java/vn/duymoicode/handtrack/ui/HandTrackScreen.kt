package vn.duymoicode.handtrack.ui

import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import java.util.Locale

/**
 * Trạng thái hiển thị trên màn hình (đọc từ engine, cập nhật 4 lần/giây).
 *
 * Ba loại FPS được tách rõ vì chúng khác nhau và dễ nhầm:
 * - [camFps]    khung camera tới app
 * - [aiFps]     số lần model trả kết quả
 * - [renderFps] số lần lớp khung xương vẽ lại
 */
data class UiStatus(
    val cameraReady: Boolean = false,
    val cameraError: String? = null,
    val delegate: String = "…",
    val delegateNote: String = "…",
    val modelError: String? = null,
    val hands: Int = 0,
    val sides: List<String> = emptyList(),
    val camFps: Float = 0f,
    val aiFps: Float = 0f,
    val renderFps: Float = 0f,
    val dropsPerSecond: Int = 0,
    val convertMs: Float = 0f,
    val inferenceMs: Float = 0f,
    val inferenceLongMs: Float = 0f,
    val endToEndMs: Float = 0f,
    val endToEndLongMs: Float = 0f,
    val callbackDelayMs: Float = 0f,
    val drawMs: Float = 0f,
    val heldLandmarks: Int = 0,
    val pinchRatio: Float = 0f,
    val pinchUsing3d: Boolean = false,
    val analysisResolution: String = "?",
    val previewResolution: String = "?",
    val aspectMismatch: Boolean = false,
    val ramMb: Int = 0,
    val cpuPercent: Int = 0,
    /** -1 = ROM không cho đọc /proc/stat. */
    val systemCpuPercent: Int = -1,
    val gpuPercent: Int? = null,
    val thumbUnreliable: Boolean = false,
    val temperatureC: Float = 0f,
    val thermalStatus: Int = -1,
    val mirrored: Boolean = false,
    val targetFps: Int = 30,
    val numHands: Int = 1,
    val confidence: Float = 0.5f,
    val pinchEnter: Float = 0.32f,
    val rotationDegrees: Int = 0,
    /** Bit 4 ngón đang sáng (xem [vn.duymoicode.handtrack.gesture.PinchFinger]). */
    val pinchMask: Int = 0
)

private val Cyan = Color(0xFF4DE1FF)
private val PanelBg = Color(0xC9070D14)
private val TextDim = Color(0xFF9FB3C8)
private val Warn = Color(0xFFFFB74D)
private val Bad = Color(0xFFFF8A80)
private val MorseBlue = Color(0xFF3D8BFF)

private fun n0(value: Float): String = String.format(Locale.US, "%.0f", value)
private fun n1(value: Float): String = String.format(Locale.US, "%.1f", value)
private fun n2(value: Float): String = String.format(Locale.US, "%.2f", value)

/**
 * Màn hình chính: **chỉ** bảng số đo gọn + trạng thái tay + nút ⚙.
 *
 * Mọi thứ khác (cấu hình nhận diện, thẻ AR, hiệu chỉnh, test, log, gương, đổi camera) đã gom vào
 * bảng [SettingsSheet] để không che camera.
 */
@Composable
fun HandTrackScreen(
    status: UiStatus,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit = {},
    debugEnabled: Boolean = false,
    debugRows: List<TouchRow> = emptyList(),
    settingsSections: List<SettingsSection>? = null,
    onCloseSettings: () -> Unit = {},
    morseText: String = "",
    morsePending: String = "",
    /** Nhóm đang đánh dạng "." "-" để bảng ký hiệu làm tối những ký tự không còn khả năng. */
    morsePendingRaw: String = "",
    onMorseBackspace: () -> Unit = {},
    onMorseClear: () -> Unit = {},
    sheet: TouchSheet? = null,
    onSheetPrimary: () -> Unit = {},
    onSheetSecondary: () -> Unit = {},
    crashReport: String? = null,
    onDismissCrash: () -> Unit = {},
    /** Các đợt tim đang bay (chạm ngón trỏ). */
    hearts: List<HeartBurst> = emptyList()
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Box(Modifier.fillMaxSize()) {

        // Bảng thông tin: một cột dọc gọn, dán mép trái.
        Column(
            Modifier
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.Start
        ) {
            StatusPanel(status = status, landscape = landscape, onOpenSettings = onOpenSettings)
            if (debugEnabled) {
                Spacer(Modifier.size(4.dp))
                TouchDebugBlock(rows = debugRows, modifier = Modifier.widthIn(max = 340.dp))
            }
        }

        // Ngang: bảng ký hiệu ở mép PHẢI, thanh chữ sát đáy và căn giữa.
        // Dọc: thanh chữ rồi bảng ở dưới, cùng căn giữa.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val landscape = maxWidth > maxHeight
            if (landscape) {
                MorseTextCard(
                    text = morseText,
                    pending = morsePending,
                    onBackspace = onMorseBackspace,
                    onClear = onMorseClear,
                    modifier = Modifier
                        .testTag("morse-card")
                        .align(Alignment.BottomCenter)
                        .widthIn(max = 460.dp)
                        .navigationBarsPadding()
                        .padding(horizontal = 10.dp)
                        .padding(bottom = 10.dp)
                )
                // Khung cố định: 4 cột × 9 hàng, không cuộn, kích thước không đổi.
                // Khoảng cách đặt ở lớp bọc, không đặt lên bảng — để kích thước bảng đúng 236 × 216.
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(top = 60.dp, end = 10.dp, bottom = 78.dp)
                ) {
                    MorsePanel(
                        pinchMask = status.pinchMask,
                        landscape = true,
                        pending = morsePendingRaw,
                        modifier = Modifier.testTag("morse-panel").width(236.dp)
                    )
                }
            } else {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 10.dp)
                        .padding(bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    MorseTextCard(
                        text = morseText,
                        pending = morsePending,
                        onBackspace = onMorseBackspace,
                        onClear = onMorseClear,
                        modifier = Modifier.testTag("morse-card")
                    )
                    MorsePanel(
                        pinchMask = status.pinchMask,
                        landscape = false,
                        pending = morsePendingRaw,
                        modifier = Modifier.testTag("morse-panel").fillMaxWidth()
                    )
                }
            }
        }

        // Tim bay tại điểm chạm ngón trỏ — nằm trên camera/khung xương, dưới bảng cài đặt.
        HeartBurstLayer(bursts = hearts, modifier = Modifier.fillMaxSize())

        if (settingsSections != null) {
            SettingsSheet(sections = settingsSections, onClose = onCloseSettings)
        }

        if (sheet != null) {
            TouchOverlay(sheet = sheet, onPrimary = onSheetPrimary, onSecondary = onSheetSecondary)
        }

        if (crashReport != null) {
            CrashCard(report = crashReport, onDismiss = onDismissCrash)
        }

        if (!hasPermission) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xD9000000)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    Modifier
                        .padding(24.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(PanelBg)
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Cần quyền camera", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Spacer(Modifier.size(5.dp))
                    Text(
                        "Ứng dụng xử lý hoàn toàn trên máy, không gửi hình ảnh đi đâu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextDim
                    )
                    Spacer(Modifier.size(12.dp))
                    Button(
                        onClick = onRequestPermission,
                        colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Color.Black)
                    ) { Text("Cấp quyền") }
                }
            }
        }
    }
}

@Composable
private fun StatusPanel(status: UiStatus, landscape: Boolean, onOpenSettings: () -> Unit) {
    Column(
        Modifier
            // Màn ngang: cột gọn 162 dp. Màn dọc: rộng hết mực (trừ lề 8 dp của khung ngoài).
            .then(if (landscape) Modifier.width(162.dp) else Modifier.fillMaxWidth())
            .glass(corner = 16.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        // Dòng đầu: trạng thái tay ở bên trái, FPS và nút ⚙ ở bên phải (dọc) hoặc xuống dòng (ngang).
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(active = status.hands > 0)
            Spacer(Modifier.width(6.dp))
            Text(
                "${status.hands} tay",
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                maxLines = 1
            )
            if (status.sides.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                Text(
                    status.sides.joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    color = Cyan,
                    maxLines = 1
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = "${n0(status.aiFps)} FPS",
                style = MaterialTheme.typography.labelLarge,
                color = Cyan,
                maxLines = 1
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "⚙",
                style = MaterialTheme.typography.titleSmall,
                color = Cyan,
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0x330E1A22))
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 7.dp, vertical = 1.dp)
            )
        }

        Spacer(Modifier.size(6.dp))

        if (landscape) {
            // Ngang: một cột — chiều rộng hẹp, không đủ cho hai cột.
            MetricLine("cam ${n0(status.camFps)} · ai ${n0(status.aiFps)}")
            MetricLine("vẽ ${n0(status.renderFps)} · rơi ${status.dropsPerSecond}/s")
            MetricLine("suy luận ${n1(status.inferenceMs)} (${n1(status.inferenceLongMs)})")
            MetricLine("chuyển ${n1(status.convertMs)} · trễ ${n0(status.endToEndMs)} ms")
            MetricLine("điểm ${n2(status.pinchRatio)}")
        } else {
            // Dọc: hai cột cho gọn chiều cao, tận dụng chiều rộng vừa mở.
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    MetricLine("cam ${n0(status.camFps)} · ai ${n0(status.aiFps)}")
                    MetricLine("suy luận ${n1(status.inferenceMs)} (${n1(status.inferenceLongMs)})")
                    MetricLine("điểm ${n2(status.pinchRatio)}")
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    MetricLine("vẽ ${n0(status.renderFps)} · rơi ${status.dropsPerSecond}/s")
                    MetricLine("chuyển ${n1(status.convertMs)} · trễ ${n0(status.endToEndMs)} ms")
                }
            }
        }

        val error = status.cameraError ?: status.modelError
        if (error != null) {
            Spacer(Modifier.size(3.dp))
            Text(error, style = MaterialTheme.typography.labelSmall, color = Bad)
        }
    }
}

@Composable
private fun MetricLine(text: String, color: Color = TextDim) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 2)
}

/**
 * Thẻ báo lỗi của lần chạy trước. App không có quyền mạng nên lỗi nằm trong máy;
 * người dùng bấm **Gửi** để chia sẻ qua ứng dụng khác, hoặc **Sao chép** rồi dán đi.
 */
@Composable
private fun CrashCard(report: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC000000)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .padding(16.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xF21A0B0B))
                .padding(16.dp)
        ) {
            Text("Lần chạy trước bị lỗi", style = MaterialTheme.typography.titleSmall, color = Bad)
            Spacer(Modifier.size(7.dp))
            Text(
                report,
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFE6D5D5),
                maxLines = 20,
                modifier = Modifier
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState())
            )
            Spacer(Modifier.size(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                SmallButton("Sao chép", true, true) { clipboard.setText(AnnotatedString(report)) }
                SmallButton("Gửi", true, true) {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, report)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(Intent.createChooser(intent, "Gửi báo lỗi")) }
                }
                SmallButton("Đã hiểu", false, true, onDismiss)
            }
        }
    }
}

/**
 * Thẻ hiện chữ đánh ra từ Morse: nhóm đang đánh (• −) + toàn bộ chữ + hai nút xoá.
 * Ở màn ngang thẻ nằm sát đáy và căn giữa; ở màn dọc nằm ngay trên bảng ký hiệu.
 */
@Composable
private fun MorseTextCard(
    text: String,
    pending: String,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.glass(corner = 14.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Chữ đã đánh màu trắng, rồi mã đang đánh nối ngay **sau** chữ (màu xanh).
            val body = androidx.compose.ui.text.buildAnnotatedString {
                append(text)
                if (pending.isNotEmpty()) {
                    if (text.isNotEmpty()) append(' ')
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = MorseBlue))
                    append(pending)
                    pop()
                }
                if (length == 0) append("—")
            }
            Text(
                text = body,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                maxLines = 2,
                modifier = Modifier.weight(1f)
            )
            Text(
                "⌫",
                style = MaterialTheme.typography.titleSmall,
                color = TextDim,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onBackspace)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
            Text(
                "✕",
                style = MaterialTheme.typography.labelLarge,
                color = Bad,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onClear)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun Dot(active: Boolean) {
    Box(
        Modifier
            .size(7.dp)
            .clip(CircleShape)
            .background(if (active) Cyan else Color(0xFF3A4753))
    )
}

@Composable
private fun SmallButton(
    text: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = if (enabled) Cyan else TextDim,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) Color(0xFF12303A) else PanelBg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp)
    )
}
