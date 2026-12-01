package vn.duymoicode.handtrack.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.VideoView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.duymoicode.handtrack.ar.ARCard
import vn.duymoicode.handtrack.ar.ARCardState
import vn.duymoicode.handtrack.ar.ARSceneState
import vn.duymoicode.handtrack.ar.CardMedia
import vn.duymoicode.handtrack.ar.DragStatus
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Lớp AR: nằm **trên** camera preview và **dưới** khung xương bàn tay.
 *
 * Có thể có nhiều thẻ (tối đa [vn.duymoicode.handtrack.ar.ARScene.MAX_CARDS]); chạm vào thẻ để đặt
 * ảnh/video, kéo thẻ bằng thao tác chạm ngón cái – ngón trỏ ở 1/3 dưới của chính thẻ đó.
 *
 * Chỉ lớp này đọc state của sân khấu AR nên mỗi khung kéo chỉ recompose phần này — camera preview
 * và lớp xương là View riêng, không bị đụng tới.
 */
@Composable
fun ARSceneOverlay(
    scene: ARSceneState,
    debugEnabled: Boolean,
    onSizeChanged: (Int, Int) -> Unit,
    onCardTap: (Int) -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { onSizeChanged(it.width, it.height) }
    ) {
        scene.cards.forEach { card ->
            key(card.id) {
                ARCardView(
                    state = card,
                    dragging = scene.status == DragStatus.DRAGGING && scene.activeId == card.id,
                    active = scene.activeId == card.id && scene.status != DragStatus.IDLE,
                    candidate = scene.status == DragStatus.PINCH_CANDIDATE && scene.activeId == card.id,
                    insideZone = scene.insideZone,
                    onTap = { onCardTap(card.id) }
                )
            }
        }

        // điểm chạm + đường nối ngón cái – ngón trỏ
        val pinch = scene.pinchPoint
        if (pinch != null) {
            Canvas(Modifier.fillMaxSize()) {
                val (x, y) = pinch
                val active = scene.status == DragStatus.DRAGGING
                val color = if (active) Color(0xFF7FF3FF) else Color(0x994DE1FF)
                drawCircle(color.copy(alpha = 0.22f), 16.dp.toPx(), Offset(x, y))
                drawCircle(color, 5.dp.toPx(), Offset(x, y), style = Stroke(1.6.dp.toPx()))
                drawLine(color.copy(alpha = 0.6f), Offset(x - 9.dp.toPx(), y), Offset(x + 9.dp.toPx(), y), 1.dp.toPx())
                drawLine(color.copy(alpha = 0.6f), Offset(x, y - 9.dp.toPx()), Offset(x, y + 9.dp.toPx()), 1.dp.toPx())
            }
        }

        if (debugEnabled) {
            val active = scene.cards.firstOrNull { it.id == scene.activeId }
            val rows = listOf(
                "kéo: ${scene.status.name} · thẻ ${scene.activeId ?: "—"}",
                "chạm: ${String.format(Locale.US, "%.0f", scene.pinchDistance)} px · " +
                    "tỉ lệ ${String.format(Locale.US, "%.2f", scene.pinchRatio)}",
                "trung điểm: ${pinch?.let { "${it.first.roundToInt()}, ${it.second.roundToInt()}" } ?: "—"}",
                "trong vùng: ${if (scene.insideZone) "có" else "không"}",
                "thẻ: ${active?.rect?.let { "${it.centerX.roundToInt()}, ${it.centerY.roundToInt()}" } ?: "—"}" +
                    " · ${scene.cards.size} thẻ"
            )
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 64.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xC9070D14))
                    .padding(horizontal = 9.dp, vertical = 6.dp)
            ) {
                rows.forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = Color(0xFF9FB3C8)) }
            }
        }
    }
}

@Composable
private fun ARCardView(
    state: ARCardState,
    dragging: Boolean,
    active: Boolean,
    candidate: Boolean,
    insideZone: Boolean,
    onTap: () -> Unit
) {
    val rect = state.rect
    if (rect.width <= 0f || rect.height <= 0f) return
    val density = LocalDensity.current
    val widthDp = with(density) { rect.width.toDp() }
    val heightDp = with(density) { rect.height.toDp() }
    val scale by animateFloatAsState(if (dragging) 1.03f else 1f, label = "ar-card-scale")
    // Bo góc nhẹ thôi (8 dp); viền mờ do bóng phát sáng lo, không vẽ đường cứng.
    val shape = RoundedCornerShape(8.dp)

    Box(
        Modifier
            .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .size(widthDp, heightDp)
            .shadow(
                elevation = if (dragging) 30.dp else 20.dp,
                shape = shape,
                ambientColor = Color(0xFF4DE1FF).copy(alpha = 0.55f),
                spotColor = Color(0xFF4DE1FF).copy(alpha = 0.45f)
            )
            .clip(shape)
            .background(Color(0x1FFFFFFF))
            .pointerInput(state.card.uri, state.id) {
                detectTapGestures(onTap = { onTap() })
            }
    ) {
        CardMediaContent(card = state.card, modifier = Modifier.fillMaxSize())

        Canvas(Modifier.fillMaxSize()) {
            drawARChrome(
                dragging = dragging,
                candidate = candidate,
                insideZone = insideZone && active
            )
        }

        if (!state.card.hasContent) {
            Text(
                text = "chạm để đặt ảnh / video",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFEAF9FF),
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x99071018))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

/** Ảnh tĩnh giải mã ở luồng nền; video lặp bằng VideoView của hệ thống (không thêm thư viện). */
@Composable
private fun CardMediaContent(card: ARCard, modifier: Modifier) {
    val context = LocalContext.current
    when (card.media) {
        CardMedia.IMAGE -> {
            val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, card.uri) {
                value = withContext(Dispatchers.IO) {
                    runCatching {
                        val decoded = context.contentResolver.openInputStream(Uri.parse(card.uri!!))?.use {
                            BitmapFactory.decodeStream(it)
                        }
                        // Ảnh chụp dọc: pixel lưu ngang + cờ EXIF → phải xoay tay, không thì nằm ngang.
                        val degrees = vn.duymoicode.handtrack.ar.MediaProbe.imageRotation(
                            context, card.uri!!
                        )
                        val oriented = if (decoded != null && degrees != 0) {
                            android.graphics.Bitmap.createBitmap(
                                decoded, 0, 0, decoded.width, decoded.height,
                                android.graphics.Matrix().apply { postRotate(degrees.toFloat()) },
                                true
                            )
                        } else {
                            decoded
                        }
                        oriented?.asImageBitmap()
                    }.getOrNull()
                }
            }
            val image = bitmap
            if (image != null) {
                // Khung cố định 16:9 → ảnh cắt giữa cho vừa khung.
                androidx.compose.foundation.Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = modifier
                )
            } else {
                CardPlaceholder(modifier)
            }
        }

        CardMedia.VIDEO -> {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoURI(Uri.parse(card.uri))
                        setOnPreparedListener { player ->
                            player.isLooping = true
                            start()
                        }
                    }
                },
                modifier = modifier
            )
            DisposableEffect(card.uri) {
                onDispose { /* VideoView tự dừng khi bị gỡ khỏi cây view */ }
            }
        }

        CardMedia.NONE -> CardPlaceholder(modifier)
    }
}

@Composable
private fun CardPlaceholder(modifier: Modifier) {
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(id = vn.duymoicode.handtrack.R.drawable.ar_frame_placeholder),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alpha = 0.92f,
        modifier = modifier
    )
}

/**
 * Viền **mờ** của khung 16:9: nhiều vòng mảnh chồng nhau, alpha giảm dần ra ngoài nên mắt thấy
 * một quầng mềm chứ không phải đường kẻ cứng. **Không** vẽ vùng kéo 1/3 dưới, không vẽ góc ngoặc.
 */
private fun DrawScope.drawARChrome(dragging: Boolean, candidate: Boolean, insideZone: Boolean) {
    val radius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
    val glow = if (dragging) Color(0xFF7FF3FF) else Color(0xFF4DE1FF)
    // 4 lớp: rộng + rất nhạt ở ngoài, hẹp + đậm dần vào trong
    val layers = listOf(
        9.dp to 0.05f,
        5.dp to 0.09f,
        2.5.dp to 0.16f,
        1.dp to if (candidate || dragging) 0.75f else 0.45f
    )
    for ((width, alpha) in layers) {
        drawRoundRect(
            color = glow.copy(alpha = alpha),
            cornerRadius = radius,
            style = Stroke(width.toPx())
        )
    }
}
