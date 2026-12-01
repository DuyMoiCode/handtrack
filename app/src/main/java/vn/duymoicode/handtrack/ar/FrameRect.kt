package vn.duymoicode.handtrack.ar

/**
 * Hình chữ nhật trong **toạ độ pixel của lớp overlay** (cùng hệ với khung xương).
 *
 * Thuần toán học, không phụ thuộc Android → test được toàn bộ phần tính vị trí/kéo thả.
 */
data class FrameRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    /** Vùng kéo: đúng **1/3 dưới** của khung (từ 2/3 chiều cao tới đáy). */
    fun dragZone(): FrameRect = FrameRect(left, top + height * 2f / 3f, right, bottom)

    /** Vùng kéo + điểm có nằm trong cả khung theo chiều ngang không. */
    fun allowsDragAt(x: Float, y: Float): Boolean {
        val zone = dragZone()
        return x in left..right && y in zone.top..zone.bottom
    }

    fun center(): Pair<Float, Float> = centerX to centerY

    /** Dời khung sao cho tâm ở ([x], [y]) nhưng **luôn nằm trọn** trong [bounds]. */
    fun centredAt(x: Float, y: Float, bounds: FrameRect): FrameRect {
        val clampedX = clamp(x, bounds.left + width / 2f, bounds.right - width / 2f)
        val clampedY = clamp(y, bounds.top + height / 2f, bounds.bottom - height / 2f)
        return FrameRect(
            left = clampedX - width / 2f,
            top = clampedY - height / 2f,
            right = clampedX + width / 2f,
            bottom = clampedY + height / 2f
        )
    }

    /** Dời khung theo vector, sau đó ép vào [bounds]. */
    fun translated(dx: Float, dy: Float, bounds: FrameRect): FrameRect =
        centredAt(centerX + dx, centerY + dy, bounds)

    companion object {
        fun centred(width: Float, height: Float, bounds: FrameRect): FrameRect = FrameRect(
            left = bounds.centerX - width / 2f,
            top = bounds.centerY - height / 2f,
            right = bounds.centerX + width / 2f,
            bottom = bounds.centerY + height / 2f
        )

        private fun clamp(value: Float, min: Float, max: Float): Float =
            if (min > max) (min + max) / 2f else value.coerceIn(min, max)
    }
}
