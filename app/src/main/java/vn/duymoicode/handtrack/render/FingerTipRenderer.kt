package vn.duymoicode.handtrack.render

import android.graphics.Canvas
import android.graphics.Paint
import vn.duymoicode.handtrack.model.HandFrame
import vn.duymoicode.handtrack.model.HandModel
import vn.duymoicode.handtrack.model.TipPalette

/**
 * Đánh dấu 5 đầu ngón: Thumb đỏ · Index cyan · Middle vàng · Ring tím · Pinky hồng.
 *
 * Mỗi marker gồm quầng sáng 3 lớp (bán kính giảm dần, đậm dần), một vòng viền trắng mảnh
 * và tâm màu đặc — nhìn rõ trên cả nền sáng lẫn nền tối, không cần BlurMaskFilter.
 */
class FingerTipRenderer(density: Float) {

    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.1f * density
        color = 0x99FFFFFF.toInt()
    }
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val outerRadius = 15f * density
    private val midRadius = 9.5f * density
    private val bodyRadius = 6.2f * density
    private val coreRadius = 2.4f * density

    fun draw(canvas: Canvas, frame: HandFrame, layout: ViewMapper.Layout) {
        if (frame.hands.isEmpty()) return
        for (hand in frame.hands) {
            for (tip in HandModel.TIP_INDICES) {
                val point = hand.landmarks[tip]
                val (ox, oy) = ViewMapper.orient(point.x, point.y, frame.orientation)
                val x = ViewMapper.viewX(layout, ox, frame.mirrored)
                val y = ViewMapper.viewY(layout, oy, frame.flippedY)
                val color = TipPalette.colorOf(tip)
                val depth = (1f - point.z * 0.35f).coerceIn(0.8f, 1.3f)

                // quầng ngoài
                halo.color = withAlpha(color, 0x1E)
                canvas.drawCircle(x, y, outerRadius * depth, halo)
                // quầng giữa
                halo.color = withAlpha(color, 0x4D)
                canvas.drawCircle(x, y, midRadius * depth, halo)
                // thân marker
                core.color = color
                canvas.drawCircle(x, y, bodyRadius * depth, core)
                // viền trắng
                canvas.drawCircle(x, y, bodyRadius * depth, ring)
                // tâm trắng
                core.color = 0xFFFFFFFF.toInt()
                canvas.drawCircle(x, y, coreRadius * depth, core)
            }
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha shl 24)
}
