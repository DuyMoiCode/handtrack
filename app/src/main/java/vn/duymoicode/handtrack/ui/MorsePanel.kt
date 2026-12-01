package vn.duymoicode.handtrack.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.duymoicode.handtrack.gesture.PinchFinger
import vn.duymoicode.handtrack.morse.MorseCode

private val TextDim = Color(0xFF9FB3C8)
private val MorseBlue = Color(0xFF3D8BFF)
private val PinkyPink = Color(0xFFFF6FB5)

/** Ký tự bị loại (không khớp nhóm đang đánh) — tối đi để mắt bỏ qua. */
private val DimmedChar = Color(0xFF3B444D)
private val DimmedCode = Color(0xFF2E363E)

/** 4 cột × 9 hàng = đủ 36 ký tự (A–Z, 0–9) trong một khung cố định, không cuộn. */
private const val COLUMNS = 4
private const val ROWS = 9

/** Chiều cao một hàng trong bảng tra — cố định để khung không co giãn. */
private val RowHeight = 16.dp

/**
 * Bảng Morse: **4 ô báo chạm nằm ngang** ở trên, bảng tra ký hiệu ở dưới.
 *
 * Bảng tra chỉ có **A–Z và 0–9 (36 ký tự)**, xếp 4 cột × 9 hàng vừa khít khung — **không cuộn**,
 * kích thước bảng cố định nên bố cục không nhảy khi đánh mã.
 *
 * Đặt ở **bên phải khi máy nằm ngang**, **dưới màn hình khi dọc** — do [HandTrackScreen] quyết định
 * vị trí, bảng này chỉ lo nội dung.
 */
@Composable
fun MorsePanel(
    pinchMask: Int,
    landscape: Boolean,
    modifier: Modifier = Modifier,
    /** Nhóm đang đánh, dạng "." "-": ký tự nào không khớp tiền tố sẽ bị làm tối. */
    pending: String = ""
) {
    Column(
        modifier
            .glass(corner = 18.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PinchFinger.ALL.forEach { finger ->
                TouchBox(
                    finger = finger,
                    active = pinchMask and finger.bit != 0,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(Modifier.size(8.dp))
        Text("MORSE", style = MaterialTheme.typography.labelSmall, color = MorseBlue)
        Spacer(Modifier.size(4.dp))

        val entries = MorseCode.referenceEntries()
        entries.chunked(COLUMNS).forEach { chunk ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(RowHeight),
                verticalAlignment = Alignment.CenterVertically
            ) {
                chunk.forEach { (char, code) ->
                    // Loại trừ: nhóm đang đánh không khớp tiền tố → làm tối ký tự đó.
                    val possible = MorseCode.stillPossible(code, pending)
                    Row(
                        Modifier
                            .weight(1f)
                            .padding(vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            char.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (possible) Color.White else DimmedChar,
                            modifier = Modifier.width(12.dp)
                        )
                        Text(
                            MorseCode.pretty(code),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (possible) TextDim else DimmedCode,
                            maxLines = 1
                        )
                    }
                }
                // giữ cột đều khi hàng cuối thiếu phần tử
                repeat(COLUMNS - chunk.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * Một ô báo chạm. Ba ngón Morse màu xanh dương, ngón út hồng (chức năng xoá).
 *
 * Chỉ hiện ký hiệu: `•`, `−`, `␣`, `⌫` — không dùng tên ngón.
 */
@Composable
private fun TouchBox(finger: PinchFinger, active: Boolean, modifier: Modifier = Modifier) {
    val symbol = when (finger) {
        PinchFinger.INDEX -> "•"
        PinchFinger.MIDDLE -> "−"
        PinchFinger.RING -> "␣"
        PinchFinger.PINKY -> "⌫"
    }
    val accent = if (finger == PinchFinger.PINKY) PinkyPink else MorseBlue
    Box(
        modifier
            .testTag("chip-${finger.name}")
            .heightIn(min = 30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (active) accent else Color(0x33FFFFFF))
            .clickable(enabled = false) {},
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            style = MaterialTheme.typography.labelLarge,
            fontSize = 15.sp,
            color = if (active) Color(0xFF07121A) else accent.copy(alpha = 0.95f),
            maxLines = 1,
            softWrap = false
        )
    }
}
