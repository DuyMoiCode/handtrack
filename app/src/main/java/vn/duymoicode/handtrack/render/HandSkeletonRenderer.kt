package vn.duymoicode.handtrack.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import vn.duymoicode.handtrack.model.HandFrame
import vn.duymoicode.handtrack.model.HandModel

/**
 * Vẽ khung xương 21 khớp.
 *
 * Hiệu ứng phát sáng làm bằng 3 lớp nét chồng lên nhau (rộng mờ → hẹp sáng) thay vì
 * BlurMaskFilter: BlurMaskFilter bị bỏ qua trên canvas tăng tốc phần cứng ở nhiều máy,
 * còn cách này luôn đều và không cấp phát thêm bộ nhớ mỗi khung.
 */
class HandSkeletonRenderer(density: Float) {

    private val glowWide = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 9f * density
        color = (0xFF39D8FF.toInt() and 0x00FFFFFF) or (0x22 shl 24)
    }

    private val glowClose = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 4.5f * density
        color = (0xFF39D8FF.toInt() and 0x00FFFFFF) or (0x55 shl 24)
    }

    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.8f * density
        color = 0xFFE9FDFF.toInt()
    }

    private val jointGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = (0x00FFFFFF) or (0x33 shl 24)
    }

    private val jointCore = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFFFFFF.toInt()
    }

    private val bonePath = Path()
    private val jointPath = Path()
    private val xy = FloatArray(HandModel.LANDMARK_COUNT * 2)
    private val jointRadius = 2.1f * density
    private val jointGlowRadius = 4.4f * density

    fun draw(canvas: Canvas, frame: HandFrame, layout: ViewMapper.Layout) {
        if (frame.hands.isEmpty()) return
        bonePath.reset()
        jointPath.reset()

        for (hand in frame.hands) {
            project(hand.landmarks, layout, frame.mirrored, frame.flippedY, frame.orientation)
            for (connection in HandModel.CONNECTIONS) {
                val a = connection[0] * 2
                val b = connection[1] * 2
                bonePath.moveTo(xy[a], xy[a + 1])
                bonePath.lineTo(xy[b], xy[b + 1])
            }
            for (i in 0 until HandModel.LANDMARK_COUNT) {
                val radius = jointRadius * depthScale(hand.landmarks[i].z)
                jointPath.addCircle(xy[i * 2], xy[i * 2 + 1], radius, Path.Direction.CW)
            }
        }

        canvas.drawPath(bonePath, glowWide)
        canvas.drawPath(bonePath, glowClose)
        canvas.drawPath(bonePath, core)
        drawJoints(canvas)
    }

    private fun drawJoints(canvas: Canvas) {
        // Quầng sáng quanh khớp: vẽ cùng đường tròn với nét dày hơn
        val previousStyle = jointGlow.style
        val previousWidth = jointGlow.strokeWidth
        jointGlow.style = Paint.Style.STROKE
        jointGlow.strokeWidth = jointGlowRadius - jointRadius
        canvas.drawPath(jointPath, jointGlow)
        jointGlow.style = previousStyle
        jointGlow.strokeWidth = previousWidth
        canvas.drawPath(jointPath, jointCore)
    }

    private fun project(
        landmarks: List<vn.duymoicode.handtrack.model.Landmark>,
        layout: ViewMapper.Layout,
        mirrored: Boolean,
        flipY: Boolean,
        orientation: Int
    ) {
        for (i in 0 until HandModel.LANDMARK_COUNT) {
            val point = landmarks[i]
            val (ox, oy) = ViewMapper.orient(point.x, point.y, orientation)
            xy[i * 2] = ViewMapper.viewX(layout, ox, mirrored)
            xy[i * 2 + 1] = ViewMapper.viewY(layout, oy, flipY)
        }
    }

    /** z âm = gần camera → điểm hơi to hơn, tạo cảm giác chiều sâu. */
    private fun depthScale(z: Float): Float = (1f - z * 0.35f).coerceIn(0.75f, 1.35f)

    fun brightness(alpha: Int): Int = Color.argb(alpha, 255, 255, 255)
}
