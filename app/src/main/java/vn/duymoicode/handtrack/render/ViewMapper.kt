package vn.duymoicode.handtrack.render

/**
 * Quy đổi toạ độ chuẩn hoá của landmark (0..1 trong ảnh đã xoay thẳng, chưa lật gương)
 * sang pixel trên View — khớp đúng cách `PreviewView` hiển thị với `FILL_CENTER`:
 * phóng to đều hai chiều, cắt phần thừa ở giữa, không bóp méo.
 *
 * Toàn bộ phần tính toán ở đây là toán học thuần (không phụ thuộc Android) để test được
 * trên JVM — skeleton lệch vài pixel là hỏng mục đích của app.
 */
object ViewMapper {

    /** Kết quả tính một lần cho mỗi khung hình, dùng lại cho cả 21 điểm × 2 bàn tay. */
    data class Layout(
        val imageWidth: Int,
        val imageHeight: Int,
        val viewWidth: Float,
        val viewHeight: Float,
        val scale: Float,
        val offsetX: Float,
        val offsetY: Float
    ) {
        /** Bề rộng ảnh sau khi phóng lên view (lớn hơn viewWidth nếu bị cắt hai bên). */
        val displayedWidth: Float get() = imageWidth * scale

        /** Bề cao ảnh sau khi phóng lên view (lớn hơn viewHeight nếu bị cắt trên dưới). */
        val displayedHeight: Float get() = imageHeight * scale
    }

    fun layout(imageWidth: Int, imageHeight: Int, viewWidth: Float, viewHeight: Float): Layout {
        require(imageWidth > 0 && imageHeight > 0) { "kích thước ảnh không hợp lệ" }
        require(viewWidth > 0f && viewHeight > 0f) { "kích thước view không hợp lệ" }
        val scale = maxOf(viewWidth / imageWidth, viewHeight / imageHeight)
        return Layout(
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            viewWidth = viewWidth,
            viewHeight = viewHeight,
            scale = scale,
            offsetX = (viewWidth - imageWidth * scale) / 2f,
            offsetY = (viewHeight - imageHeight * scale) / 2f
        )
    }

    /**
     * Xoay điểm chuẩn hoá theo số phần tư vòng (0..3) TRƯỚC khi chiếu lên view.
     *
     * Dùng khi ROM xoay ảnh khác với preview: chỉ cần chỉnh một số, khung xương và điểm chạm cùng
     * xoay nên vẫn khớp nhau. 90°/270° phải hoán đổi cả chiều rộng/cao của ảnh.
     */
    fun orient(x: Float, y: Float, quarters: Int): Pair<Float, Float> = when (quarters.mod(4)) {
        1 -> (1f - y) to x
        2 -> (1f - x) to (1f - y)
        3 -> y to (1f - x)
        else -> x to y
    }

    /** Kích thước ảnh sau khi xoay (90°/270° thì hoán đổi). */
    fun orientedSize(width: Int, height: Int, quarters: Int): Pair<Int, Int> =
        if (quarters.mod(4) % 2 == 0) width to height else height to width

    /** X (pixel) trên view; [mirror] = camera trước (preview của CameraX bị lật gương). */
    fun viewX(layout: Layout, normalizedX: Float, mirror: Boolean): Float {
        val x = layout.offsetX + normalizedX * layout.displayedWidth
        return if (mirror) layout.viewWidth - x else x
    }

    /**
     * Y (pixel) trên view. [flip] = preview đang bị lật dọc (một số ROM xoay sai khi để ngang),
     * khi đó lật ngược trục y để khung xương vẫn khớp hình.
     */
    fun viewY(layout: Layout, normalizedY: Float, flip: Boolean = false): Float {
        val y = layout.offsetY + normalizedY * layout.displayedHeight
        return if (flip) layout.viewHeight - y else y
    }
}
