package vn.duymoicode.handtrack.vision

/** Đo số khung hình/giây thực tế trong một cửa sổ thời gian trượt. */
class FpsMeter(private val windowMs: Long = 1000L) {

    private val stamps = ArrayDeque<Long>()
    private var last = 0L

    @Synchronized
    fun tick(nowMs: Long = System.currentTimeMillis()): Float {
        last = nowMs
        stamps.addLast(nowMs)
        while (stamps.isNotEmpty() && nowMs - stamps.first() > windowMs) stamps.removeFirst()
        if (stamps.size < 2) return 0f
        val span = (stamps.last() - stamps.first()).coerceAtLeast(1L)
        return (stamps.size - 1) * 1000f / span
    }

    /** FPS gần nhất; tự về 0 nếu quá lâu không có khung mới (so với [nowMs]). */
    @Synchronized
    fun current(nowMs: Long = last): Float {
        if (last == 0L || nowMs - last > windowMs) return 0f
        if (stamps.size < 2) return 0f
        val span = (stamps.last() - stamps.first()).coerceAtLeast(1L)
        return (stamps.size - 1) * 1000f / span
    }

    @Synchronized
    fun reset() {
        stamps.clear()
        last = 0L
    }
}
