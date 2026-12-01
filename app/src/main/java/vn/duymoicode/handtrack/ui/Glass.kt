package vn.duymoicode.handtrack.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Hiệu ứng **kính lỏng**: nền bán trong suốt có gradient, viền sáng ở cạnh trên-trái (specular),
 * bóng mềm phía dưới và một lớp highlight rất nhạt.
 *
 * Nói thật: đây là *hiệu ứng hiển thị*, **không** phải blur thật của nội dung camera phía sau —
 * camera preview là một View riêng (SurfaceView/TextureView), không nằm trong cây vẽ của Compose
 * nên không thể blur bằng Compose. Lớp kính này cho cảm giác nổi và trong đúng kiểu "liquid glass"
 * với chi phí gần như bằng 0 (chỉ vài hình chữ nhật có gradient, không cấp phát bitmap).
 */
fun Modifier.glass(
    corner: Dp = 18.dp,
    tint: Color = Color(0xFF0B1620),
    tintAlpha: Float = 0.62f,
    borderAlpha: Float = 0.55f,
    elevation: Dp = 14.dp
): Modifier {
    val shape: Shape = RoundedCornerShape(corner)
    return this
        .shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = Color(0xFF4DE1FF).copy(alpha = 0.10f),
            spotColor = Color.Black.copy(alpha = 0.55f)
        )
        .clip(shape)
        .background(
            Brush.linearGradient(
                colors = listOf(
                    tint.copy(alpha = tintAlpha * 0.75f),
                    tint.copy(alpha = tintAlpha),
                    tint.copy(alpha = tintAlpha * 0.92f)
                )
            )
        )
        // lớp highlight chéo: mép trên-trái sáng, mép dưới-phải tối — dấu hiệu của mặt kính
        .background(
            Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.10f),
                0.35f to Color.White.copy(alpha = 0.02f),
                1f to Color.Black.copy(alpha = 0.10f)
            )
        )
        .border(
            width = 1.dp,
            brush = Brush.linearGradient(
                0f to Color.White.copy(alpha = borderAlpha),
                0.5f to Color.White.copy(alpha = borderAlpha * 0.18f),
                1f to Color.White.copy(alpha = borderAlpha * 0.5f)
            ),
            shape = shape
        )
}

/** Kính nhẹ hơn cho các chip nhỏ. */
fun Modifier.glassChip(corner: Dp = 10.dp): Modifier = glass(
    corner = corner,
    tintAlpha = 0.45f,
    borderAlpha = 0.35f,
    elevation = 4.dp
)
