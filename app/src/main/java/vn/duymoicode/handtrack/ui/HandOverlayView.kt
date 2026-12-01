package vn.duymoicode.handtrack.ui

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import vn.duymoicode.handtrack.model.HandFrame
import vn.duymoicode.handtrack.render.FingerTipRenderer
import vn.duymoicode.handtrack.render.HandSkeletonRenderer
import vn.duymoicode.handtrack.render.ViewMapper

/**
 * Lớp vẽ trong suốt nằm trên camera preview.
 *
 * Dùng View thường (không phải Compose Canvas) để mỗi khung hình chỉ là một lần `invalidate`
 * — không recomposition, không cấp phát state, giữ được 30-60 FPS.
 */
class HandOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val skeleton = HandSkeletonRenderer(density)
    private val tips = FingerTipRenderer(density)

    @Volatile
    private var frame: HandFrame? = null

    /** Gọi sau mỗi lần vẽ xong: (thời gian vẽ ms, độ trễ đầu-cuối ms). */
    @Volatile
    var onDrawn: ((drawMs: Float, endToEndMs: Long) -> Unit)? = null

    /** Gọi được từ thread bất kỳ (kết quả MediaPipe không ở main thread). */
    fun submit(newFrame: HandFrame?) {
        frame = newFrame
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val current = frame ?: return
        if (current.hands.isEmpty() || width == 0 || height == 0) return
        // Cỡ ảnh 0 thì chưa biết landmark nằm ở đâu — bỏ khung này thay vì ném lỗi trong onDraw
        // (lỗi ở đây làm chết cả app, đúng như bản 0.1.3).
        if (current.imageWidth <= 0 || current.imageHeight <= 0) return
        val started = SystemClock.uptimeMillis()
        runCatching {
            val (orientedWidth, orientedHeight) = ViewMapper.orientedSize(
                current.imageWidth, current.imageHeight, current.orientation
            )
            val layout = ViewMapper.layout(
                imageWidth = orientedWidth,
                imageHeight = orientedHeight,
                viewWidth = width.toFloat(),
                viewHeight = height.toFloat()
            )
            skeleton.draw(canvas, current, layout)
            tips.draw(canvas, current, layout)
        }
        val now = SystemClock.uptimeMillis()
        onDrawn?.invoke((now - started).toFloat(), if (current.captureMs > 0) now - current.captureMs else 0L)
    }
}
