package vn.duymoicode.handtrack.vision

/**
 * Thống kê trượt theo cửa sổ thời gian (5 s / 30 s) cho các số đo dạng mili-giây.
 *
 * Dùng cho chặng suy luận và độ trễ đầu-cuối: FPS tức thời nhảy loạn, còn trung bình 5 s cho
 * biết "bây giờ", trung bình 30 s cho biết "máy đang bị nóng hay không". Không cấp phát trong
 * đường nóng: mảng đệm cố định, ghi vòng.
 */
class RollingStats(
    private val windowMs: Long,
    private val capacity: Int = 512
) {

    private val stamps = LongArray(capacity)
    private val values = FloatArray(capacity)
    private var head = 0
    private var size = 0
    private var sum = 0.0

    @Synchronized
    fun add(value: Float, nowMs: Long) {
        if (size == capacity) {
            // ghi đè phần tử cũ nhất
            sum -= values[head]
            stamps[head] = nowMs
            values[head] = value
            sum += value
            head = (head + 1) % capacity
            return
        }
        val index = (head + size) % capacity
        stamps[index] = nowMs
        values[index] = value
        sum += value
        size++
        dropExpired(nowMs)
    }

    @Synchronized
    fun mean(nowMs: Long): Float {
        dropExpired(nowMs)
        return if (size == 0) 0f else (sum / size).toFloat()
    }

    /** Số mẫu còn trong cửa sổ — dùng để biết số đo đã đủ tin cậy chưa. */
    @Synchronized
    fun count(nowMs: Long): Int {
        dropExpired(nowMs)
        return size
    }

    @Synchronized
    fun reset() {
        head = 0
        size = 0
        sum = 0.0
    }

    /** Bỏ các mẫu cũ hơn cửa sổ. Chỉ chạm phần đầu nên rẻ. */
    private fun dropExpired(nowMs: Long) {
        while (size > 0 && nowMs - stamps[head] > windowMs) {
            sum -= values[head]
            head = (head + 1) % capacity
            size--
            if (size == 0) {
                head = 0
                sum = 0.0
            }
        }
    }
}

/**
 * Một bộ đôi cửa sổ 5 s + 30 s, dùng chung một hàm [add].
 */
class WindowedStat(
    private val shortWindowMs: Long = 5_000L,
    private val longWindowMs: Long = 30_000L,
    capacity: Int = 1_024
) {
    private val short = RollingStats(shortWindowMs, capacity)
    private val long = RollingStats(longWindowMs, capacity)

    fun add(value: Float, nowMs: Long) {
        short.add(value, nowMs)
        long.add(value, nowMs)
    }

    fun shortMean(nowMs: Long): Float = short.mean(nowMs)

    fun longMean(nowMs: Long): Float = long.mean(nowMs)

    fun shortCount(nowMs: Long): Int = short.count(nowMs)

    fun reset() {
        short.reset()
        long.reset()
    }
}
