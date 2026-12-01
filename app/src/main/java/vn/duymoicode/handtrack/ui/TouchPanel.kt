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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Một dòng trong bảng hiệu chỉnh / kết quả test. */
data class TouchRow(val label: String, val value: String, val status: Status = Status.NEUTRAL) {
    enum class Status { NEUTRAL, GOOD, WARN, BAD }
}

/**
 * Nội dung một "tờ" phủ trên camera: hướng dẫn hiệu chỉnh, kết quả hiệu chỉnh, hoặc kết quả test.
 * Không tự quyết định gì — chỉ hiển thị đúng những gì engine đưa vào.
 */
data class TouchSheet(
    val title: String,
    val body: String,
    val progress: Float? = null,
    val rows: List<TouchRow> = emptyList(),
    val primaryLabel: String? = null,
    val secondaryLabel: String? = null,
    val step: String? = null
)

private val Cyan = Color(0xFF4DE1FF)
private val PanelBg = Color(0xF2070D14)
private val TextDim = Color(0xFF9FB3C8)
private val Good = Color(0xFF6EE7A8)
private val Warn = Color(0xFFFFB74D)
private val Bad = Color(0xFFFF8A80)

@Composable
fun TouchOverlay(
    sheet: TouchSheet,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xC4000000)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .padding(16.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(PanelBg)
                .padding(18.dp)
        ) {
            if (sheet.step != null) {
                Text(sheet.step, style = MaterialTheme.typography.labelSmall, color = TextDim)
                Spacer(Modifier.size(4.dp))
            }
            Text(sheet.title, style = MaterialTheme.typography.titleSmall, color = Color.White)
            Spacer(Modifier.size(6.dp))
            Text(sheet.body, style = MaterialTheme.typography.bodySmall, color = TextDim)

            if (sheet.progress != null) {
                Spacer(Modifier.size(10.dp))
                LinearProgressIndicator(
                    progress = { sheet.progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp)),
                    color = Cyan,
                    trackColor = Color(0x33FFFFFF)
                )
            }

            if (sheet.rows.isNotEmpty()) {
                Spacer(Modifier.size(10.dp))
                Column(
                    Modifier
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    sheet.rows.forEach { row -> TouchRowView(row) }
                }
            }

            Spacer(Modifier.size(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sheet.secondaryLabel?.let { label ->
                    SheetButton(label, accent = false, onClick = onSecondary)
                }
                sheet.primaryLabel?.let { label ->
                    SheetButton(label, accent = true, onClick = onPrimary)
                }
            }
        }
    }
}

@Composable
private fun TouchRowView(row: TouchRow) {
    val color = when (row.status) {
        TouchRow.Status.GOOD -> Good
        TouchRow.Status.WARN -> Warn
        TouchRow.Status.BAD -> Bad
        TouchRow.Status.NEUTRAL -> TextDim
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(row.label, style = MaterialTheme.typography.labelSmall, color = color)
        Spacer(Modifier.weight(1f))
        Text(row.value, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun SheetButton(text: String, accent: Boolean, onClick: () -> Unit) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = if (accent) Color(0xFF07121A) else TextDim,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (accent) Cyan else Color(0x33FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    )
}

/**
 * Khối debug: mỗi ngón một dòng với đủ số đo thô để đối chiếu với ngưỡng đang chạy.
 * Bật/tắt bằng chip **Debug**.
 */
@Composable
fun TouchDebugBlock(rows: List<TouchRow>, modifier: Modifier = Modifier) {
    if (rows.isEmpty()) return
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xC9070D14))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        rows.forEach { TouchRowView(it) }
    }
}
