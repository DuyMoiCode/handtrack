package vn.duymoicode.handtrack.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Một dòng trong bảng cài đặt: nhãn bên trái, giá trị bấm được bên phải. */
data class SettingsRow(
    val label: String,
    val value: String,
    val highlight: Boolean = false,
    val danger: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit = {}
)

/** Một nhóm cài đặt. */
data class SettingsSection(
    val title: String,
    val rows: List<SettingsRow>,
    val note: String? = null
)

private val Cyan = Color(0xFF4DE1FF)
private val Panel = Color(0xF2070D14)
private val Dim = Color(0xFF9FB3C8)
private val Danger = Color(0xFFFF8A80)

/**
 * Bảng cài đặt gom mọi thứ vào một chỗ: cấu hình nhận diện, thẻ AR, hiệu chỉnh, log.
 *
 * Màn hình chính nhờ vậy chỉ còn đúng hai dòng số đo + trạng thái tay + nút ⚙.
 */
@Composable
fun SettingsSheet(
    sections: List<SettingsSection>,
    onClose: () -> Unit,
    title: String = "Cài đặt"
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xD9000000)),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Panel)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = Color.White)
                Spacer(Modifier.width(8.dp))
                Spacer(Modifier.weight(1f))
                Text(
                    "Đóng",
                    style = MaterialTheme.typography.labelLarge,
                    color = Cyan,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onClose)
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 16.dp)
            ) {
                sections.forEach { section ->
                    Spacer(Modifier.size(6.dp))
                    Text(
                        section.title.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Dim
                    )
                    Spacer(Modifier.size(4.dp))
                    section.rows.forEach { row -> SettingRowView(row) }
                    section.note?.let { note ->
                        Text(
                            note,
                            style = MaterialTheme.typography.labelSmall,
                            color = Dim,
                            modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                        )
                    }
                    Spacer(Modifier.size(6.dp))
                }
            }
        }
    }
}

@Composable
private fun SettingRowView(row: SettingsRow) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x1AFFFFFF))
            .clickable(enabled = row.enabled, onClick = row.onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            row.label,
            style = MaterialTheme.typography.bodySmall,
            color = if (row.enabled) Color(0xFFE6F4FF) else Dim.copy(alpha = 0.5f)
        )
        Text(
            row.value,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                row.danger -> Danger
                row.highlight -> Cyan
                row.enabled -> Cyan.copy(alpha = 0.85f)
                else -> Dim.copy(alpha = 0.5f)
            }
        )
    }
}
