package vn.duymoicode.handtrack.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Một lần bùng tim: chạm ngón trỏ ở toạ độ màn hình ([x], [y]) tại thời điểm [startMs]. */
data class HeartBurst(
    val id: Long,
    val x: Float,
    val y: Float,
    val startMs: Long,
    val seed: Int
)

/**
 * Toán học của hiệu ứng tim bay — tách khỏi phần vẽ để test được trên JVM.
 *
 * Mỗi hạt có quỹ đạo riêng nhưng **tất định** theo `(seed, index)`: cùng đầu vào luôn ra cùng
 * đường bay, nên test so sánh được và không có `Random` cấp phát trong lúc vẽ.
 */
object HeartField {

    /** Thời gian sống của một đợt tim (ms). */
    const val DURATION_MS = 1700L

    /** Số trái tim mỗi lần chạm. */
    const val COUNT = 14

    /**
     * Số giả ngẫu nhiên 0..1, tất định: băm `(seed, index, salt)`.
     * Không dùng `Random` để không cấp phát và để test lặp lại được.
     */
    fun unit(seed: Int, index: Int, salt: Int): Float {
        var h = seed * 374761393 + index * 668265263 + salt * 2147483647
        h = (h xor (h shr 13)) * 1274126177
        h = h xor (h shr 16)
        return ((h ushr 8) and 0xFFFF) / 65535f
    }

    /** Hạt thứ [index] xuất phát chậm hơn một chút → đợt tim không bật ra cùng lúc. */
    fun delay(index: Int, seed: Int): Float = unit(seed, index, 1) * 0.28f

    /** Tiến độ 0..1 của hạt (đã tính cả độ trễ). */
    fun progress(t: Float, index: Int, seed: Int): Float {
        val d = delay(index, seed)
        return ((t - d) / (1f - d)).coerceIn(0f, 1f)
    }

    /** Độ cao bay lên (px) — nhanh lúc đầu rồi chậm dần. */
    fun rise(t: Float, index: Int, seed: Int): Float {
        val p = progress(t, index, seed)
        val distance = 80f + 150f * unit(seed, index, 2)
        val ease = 1f - (1f - p) * (1f - p)
        return distance * ease
    }

    /** Lệch ngang (px): toả ra rồi lắc nhẹ theo hình sin. */
    fun drift(t: Float, index: Int, seed: Int): Float {
        val p = progress(t, index, seed)
        val spread = (unit(seed, index, 3) - 0.5f) * 210f
        val sway = sin(p * PI.toFloat() * 2.4f + unit(seed, index, 4) * 6.28f) * 14f
        return spread * sqrt(p) + sway * p
    }

    /** Kích thước tương đối: nở ra rồi teo lại. */
    fun scale(t: Float, index: Int, seed: Int): Float {
        val p = progress(t, index, seed)
        val base = 0.75f + 0.45f * unit(seed, index, 5)
        val grow = sin(PI.toFloat() * p.coerceIn(0f, 1f))
        return base * (0.35f + 0.75f * grow)
    }

    /** Góc xoay (độ). */
    fun rotation(t: Float, index: Int, seed: Int): Float {
        val p = progress(t, index, seed)
        return (unit(seed, index, 6) - 0.5f) * 44f * p
    }

    /** Độ mờ: hiện nhanh, giữ rồi tan dần. */
    fun alpha(t: Float, index: Int, seed: Int): Float {
        val p = progress(t, index, seed)
        if (p <= 0f) return 0f
        val fadeIn = (p / 0.12f).coerceAtMost(1f)
        val fadeOut = ((1f - p) / 0.45f).coerceIn(0f, 1f)
        return fadeIn * fadeOut
    }

    /** Bỏ những đợt đã tắt hẳn. */
    fun prune(bursts: List<HeartBurst>, nowMs: Long): List<HeartBurst> =
        bursts.filter { nowMs - it.startMs < DURATION_MS }
}

/**
 * Luật bật/tắt hiệu ứng: **hai đầu ngón trỏ của hai tay chạm vào nhau**.
 *
 * Có trễ (hysteresis) để tim không nhấp nháy khi hai đầu ngón lởn vởn quanh ngưỡng:
 * vào khi ≤ [ENTER_DP], chỉ nhả khi > [RELEASE_DP].
 *
 * Chừng nào còn chạm thì còn phát tim, mỗi [SPAWN_MS] một đợt → hiệu ứng chạy liên tục tới khi bỏ ra.
 */
object HeartContact {

    /**
     * Hai đầu ngón trỏ coi là "chạm" khi cách nhau ≤ 34 dp (~1,2 cm trên máy thật).
     *
     * Đo trên chính ảnh của người dùng bằng model trong APK: hai đầu ngón chạm nhau chỉ cách
     * ~24 px trên khung 1280 → ~20 px trên màn hình, tức rất sát; để 34 dp là thoải mái mà hai
     * tay chỉ gần nhau (4–5 cm) vẫn không kích hoạt nhầm.
     */
    const val ENTER_DP = 34f

    /** Nhả khi xa hơn 55 dp (rộng hơn ngưỡng vào để chống nhấp nháy). */
    const val RELEASE_DP = 55f

    /** Nhịp phát tim khi đang chạm — 260 ms/đợt, ngắn hơn thời gian sống 1,7 s nên tim nối nhau. */
    const val SPAWN_MS = 260L

    /** Trạng thái mới sau khi đo khoảng cách (px) với mật độ màn hình [density]. */
    fun update(touching: Boolean, distancePx: Float, density: Float): Boolean {
        val enter = ENTER_DP * density
        val release = RELEASE_DP * density
        return if (touching) distancePx <= release else distancePx <= enter
    }

    /** Đã tới nhịp phát đợt tim tiếp theo chưa. */
    fun shouldSpawn(nowMs: Long, lastSpawnMs: Long): Boolean =
        lastSpawnMs == 0L || nowMs - lastSpawnMs >= SPAWN_MS
}

/**
 * Lớp vẽ tim bay. Chỉ chạy vòng khung hình khi **đang có** đợt tim còn sống, nên lúc bình thường
 * không tốn gì.
 *
 * Đây là hiệu ứng vector thật (Path + Canvas), không dùng ảnh, không dùng blur → không ảnh hưởng
 * FPS camera.
 */
@Composable
fun HeartBurstLayer(bursts: List<HeartBurst>, modifier: Modifier = Modifier) {
    if (bursts.isEmpty()) return
    var nowMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(bursts) {
        while (true) {
            withFrameNanos { nowMs = it / 1_000_000L }
        }
    }
    Canvas(modifier.testTag("heart-layer")) {
        val heart = HeartPath.unit
        // Số của HeartField tính theo **dp** → nhân mật độ để ra pixel, đúng cỡ trên mọi máy.
        val k = density
        for (burst in bursts) {
            val age = (nowMs - burst.startMs).coerceAtLeast(0L)
            if (age > HeartField.DURATION_MS) continue
            val t = (age.toFloat() / HeartField.DURATION_MS).coerceIn(0f, 1f)
            // Vòng sáng loang ra ngay tại điểm chạm (chỉ ~0,4 s đầu).
            if (t < 0.26f) {
                val ringT = t / 0.26f
                drawCircle(
                    color = Color(0xFFFF8FA8).copy(alpha = 0.35f * (1f - ringT)),
                    radius = (14f + 52f * ringT) * k,
                    center = Offset(burst.x, burst.y),
                    style = Stroke(width = (2.5f + 2f * (1f - ringT)) * k)
                )
            }
            for (i in 0 until HeartField.COUNT) {
                val a = HeartField.alpha(t, i, burst.seed)
                if (a <= 0.01f) continue
                val px = burst.x + HeartField.drift(t, i, burst.seed) * k
                val py = burst.y - HeartField.rise(t, i, burst.seed) * k
                val s = HeartField.scale(t, i, burst.seed)
                drawHeart(
                    path = heart,
                    center = Offset(px, py),
                    size = 26f * s * k,
                    rotation = HeartField.rotation(t, i, burst.seed),
                    alpha = a,
                    tint = if (i % 3 == 0) Color(0xFFFF8FA8) else Color(0xFFFF6F91)
                )
            }
        }
    }
}

private fun DrawScope.drawHeart(
    path: Path,
    center: Offset,
    size: Float,
    rotation: Float,
    alpha: Float,
    tint: Color
) {
    translate(left = center.x, top = center.y) {
        rotate(degrees = rotation, pivot = Offset.Zero) {
            // Quầng sáng mềm: cùng hình tim, to hơn, mờ hơn.
            heartAt(path, size * 1.45f, alpha * 0.16f, 0f, 0f, Color(0xFFFF4A72))
            // Hai tông hồng xen kẽ cho có chiều sâu (không vẽ thêm hình lệch → không bị "bóng ma").
            heartAt(path, size, alpha, 0f, 0f, tint)
            // Chấm sáng nhỏ ở thuỷ tinh thể trên-trái: cho trái tim có khối, không thành "bóng ma".
            drawCircle(
                color = Color(0xFFFFEFF4).copy(alpha = alpha * 0.22f),
                radius = size * 0.09f,
                center = Offset(-size * 0.14f, -size * 0.12f)
            )
        }
    }
}

private fun DrawScope.heartAt(
    path: Path,
    size: Float,
    alpha: Float,
    dx: Float,
    dy: Float,
    color: Color
) {
    translate(left = dx, top = dy) {
        // Path đơn vị nằm trong [-1,1] → nhân nửa cạnh.
        scale(scaleX = size / 2f, scaleY = size / 2f, pivot = Offset.Zero) {
            drawPath(path = path, color = color, alpha = alpha.coerceIn(0f, 1f))
        }
    }
}

/** Hình tim đơn vị, dựng một lần từ đường cong tham số cổ điển. */
object HeartPath {
    val unit: Path by lazy {
        val path = Path()
        val steps = 96
        for (i in 0..steps) {
            val a = 2.0 * PI * i / steps
            val x = 16.0 * sin(a) * sin(a) * sin(a)
            val y = 13.0 * cos(a) - 5.0 * cos(2 * a) - 2.0 * cos(3 * a) - cos(4 * a)
            val nx = (x / 17.0).toFloat()
            val ny = (-y / 17.0).toFloat()
            if (i == 0) path.moveTo(nx, ny) else path.lineTo(nx, ny)
        }
        path.close()
        path
    }
}
