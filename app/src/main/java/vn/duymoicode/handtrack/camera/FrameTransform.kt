package vn.duymoicode.handtrack.camera

import android.graphics.Matrix

/**
 * Phép biến đổi ảnh camera: xoay theo cảm biến **và** thu nhỏ về cỡ xử lý.
 *
 * Tách riêng để test được trên JVM: nếu chiều xoay sai (90° thay vì 270°) thì khung xương sẽ
 * lệch 180° so với bàn tay — đúng loại lỗi rất khó thấy bằng mắt trên máy.
 */
object FrameTransform {

    data class Plan(
        /** Kích thước ảnh sau khi xoay (đã thu nhỏ). */
        val outWidth: Int,
        val outHeight: Int,
        /** Tỉ lệ dùng chung cho hai chiều (ảnh và đích đều cùng tỉ lệ khung). */
        val scale: Float,
        val rotation: Int
    )

    fun plan(
        sourceWidth: Int,
        sourceHeight: Int,
        rotationDegrees: Int,
        targetWidth: Int,
        targetHeight: Int
    ): Plan {
        val rotation = ((rotationDegrees % 360) + 360) % 360
        val swapped = rotation % 180 != 0
        val outWidth = if (swapped) targetHeight else targetWidth
        val outHeight = if (swapped) targetWidth else targetHeight
        val sourceRotatedWidth = if (swapped) sourceHeight else sourceWidth
        val sourceRotatedHeight = if (swapped) sourceWidth else sourceHeight
        val scale = minOf(
            outWidth.toFloat() / sourceRotatedWidth,
            outHeight.toFloat() / sourceRotatedHeight
        )
        return Plan(outWidth, outHeight, scale, rotation)
    }

    /**
     * Ma trận vẽ: thu nhỏ trước, rồi xoay theo chiều kim đồng hồ [Plan.rotation] độ,
     * cuối cùng dời về góc (0,0) của ảnh đích.
     */
    fun matrixFor(plan: Plan, sourceWidth: Int, sourceHeight: Int, out: Matrix = Matrix()): Matrix {
        out.reset()
        out.postScale(plan.scale, plan.scale)
        when (plan.rotation) {
            90 -> {
                out.postRotate(90f)
                out.postTranslate(sourceHeight * plan.scale, 0f)
            }
            180 -> {
                out.postRotate(180f)
                out.postTranslate(sourceWidth * plan.scale, sourceHeight * plan.scale)
            }
            270 -> {
                out.postRotate(270f)
                out.postTranslate(0f, sourceWidth * plan.scale)
            }
        }
        return out
    }
}
