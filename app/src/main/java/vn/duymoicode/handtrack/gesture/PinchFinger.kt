package vn.duymoicode.handtrack.gesture

/**
 * Bốn ngón dùng để chạm với ngón cái.
 *
 * Đánh số bit để gom trạng thái của cả bốn ngón vào một số nguyên (mặt nạ) — rẻ và dễ so sánh.
 */
enum class PinchFinger(val tipIndex: Int, val dipIndex: Int, val pipIndex: Int, val label: String, val bit: Int) {
    INDEX(8, 7, 6, "Trỏ", 1 shl 0),
    MIDDLE(12, 11, 10, "Giữa", 1 shl 1),
    RING(16, 15, 14, "Áp út", 1 shl 2),
    PINKY(20, 19, 18, "Út", 1 shl 3);

    companion object {
        val ALL = entries.toTypedArray()
        const val MASK_ALL = 0b1111
        fun ofBit(bit: Int): PinchFinger? = ALL.firstOrNull { it.bit == bit }
    }
}
