package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.data.FrameThrottle

/**
 * Lỗi thật: FPS tụt 30 → ~20 vì ngưỡng chặn đúng 33 ms trong khi nguồn 30 fps trả khung cách
 * 33,3 ms; chỉ cần lệch 1 ms là khung bị loại và nhịp rơi xuống cách quãng.
 */
class FrameThrottleTest {

    @Test
    fun thirtyFpsStreamIsNotDropped() {
        // Khung cách nhau 33,3 ms ở 30 fps — phải được nhận đủ.
        assertTrue(FrameThrottle.shouldAccept(captureAtMs = 1_033, lastSubmitAtMs = 1_000, targetFps = 30))
        assertTrue(FrameThrottle.shouldAccept(captureAtMs = 1_030, lastSubmitAtMs = 1_000, targetFps = 30))
    }

    @Test
    fun sixtyFpsStreamIsLimitedToThirty() {
        assertFalse(FrameThrottle.shouldAccept(captureAtMs = 1_016, lastSubmitAtMs = 1_000, targetFps = 30))
    }

    @Test
    fun firstFrameAlwaysAccepted() {
        assertTrue(FrameThrottle.shouldAccept(captureAtMs = 5, lastSubmitAtMs = 0, targetFps = 30))
    }

    @Test
    fun intervalHasTolerance() {
        assertEquals(27L, FrameThrottle.minIntervalMs(30))
        assertEquals(44L, FrameThrottle.minIntervalMs(20))
    }

    @Test
    fun invalidFpsIsClamped() {
        assertTrue(FrameThrottle.minIntervalMs(0) > 0)
        assertEquals("120 fps → ~2 ms", 2L, FrameThrottle.minIntervalMs(1000))
    }
}
