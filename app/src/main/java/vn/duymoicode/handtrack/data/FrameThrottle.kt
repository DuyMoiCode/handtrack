package vn.duymoicode.handtrack.data

/**
 * Giới hạn số khung đưa vào model theo FPS mục tiêu.
 *
 * Vì sao có dung sai: camera trả khung cách nhau ~33,3 ms khi chạy 30 fps, còn ngưỡng chặn là
 * `1000/30 = 33 ms`. Chỉ cần lệch 1 ms (rất thường) là khung bị **loại**, và vì khung bị loại lại
 * đẩy mốc thời gian, nhịp rơi xuống cách quãng → FPS thực tế tụt còn ~20 dù máy vẫn đủ sức.
 * Dung sai nhỏ dưới đây khử đúng hiện tượng đó mà vẫn chặn được nguồn 60 fps.
 */
object FrameThrottle {

    /** Dung sai (ms) cho phép khung đến sớm hơn ngưỡng một chút vẫn được nhận. */
    const val TOLERANCE_MS = 6L

    fun minIntervalMs(targetFps: Int): Long {
        val fps = targetFps.coerceIn(1, 120)
        return (1000L / fps) - TOLERANCE_MS
    }

    fun shouldAccept(captureAtMs: Long, lastSubmitAtMs: Long, targetFps: Int): Boolean {
        if (lastSubmitAtMs <= 0L) return true
        return captureAtMs - lastSubmitAtMs >= minIntervalMs(targetFps)
    }
}
