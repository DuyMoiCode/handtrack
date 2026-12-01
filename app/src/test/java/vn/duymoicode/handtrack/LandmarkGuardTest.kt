package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.vision.LandmarkGuard

/**
 * Bộ chặn "khớp nhảy cóc" — cơ chế chính chống cảnh ngón tay bị khuất rồi model gán nhầm sang
 * ngón bên cạnh. Sai ở đây thì hoặc là skeleton giật, hoặc là skeleton trễ như bị kéo lê.
 */
class LandmarkGuardTest {

    private val width = 720
    private val height = 1280

    /** Bàn tay giả: cổ tay (0.50, 0.80), gốc ngón giữa (0.50, 0.60) → lòng bàn tay 256 px. */
    private fun hand(tipDx: Float = 0f, tipDy: Float = 0f): FloatArray {
        val points = FloatArray(21 * 3)
        for (i in 0 until 21) {
            points[i * 3] = 0.50f
            points[i * 3 + 1] = 0.80f - i * 0.01f
            points[i * 3 + 2] = 0f
        }
        points[0] = 0.50f; points[1] = 0.80f
        points[9 * 3] = 0.50f; points[9 * 3 + 1] = 0.60f
        // đầu ngón giữa (12) — khớp hay bị gán nhầm
        points[12 * 3] = 0.50f + tipDx
        points[12 * 3 + 1] = 0.45f + tipDy
        return points
    }

    @Test
    fun firstFrameIsAlwaysAccepted() {
        val guard = LandmarkGuard()
        val out = guard.apply(hand(), width, height)
        assertEquals(0.45f, out[12 * 3 + 1], 0.0001f)
        assertEquals(0, guard.lastHeld)
    }

    @Test
    fun teleportIsRejectedAndPreviousPositionKept() {
        val guard = LandmarkGuard()
        guard.apply(hand(), width, height)
        // nhảy 0.3 chuẩn hoá theo y = 384 px, gấp 1.5 lần lòng bàn tay → phi lý
        val out = guard.apply(hand(tipDy = 0.30f), width, height)
        assertEquals("phải giữ vị trí cũ", 0.45f, out[12 * 3 + 1], 0.0001f)
        assertEquals(1, guard.lastHeld)
    }

    @Test
    fun normalFastMotionIsAccepted() {
        val guard = LandmarkGuard()
        guard.apply(hand(), width, height)
        // 0.1 chuẩn hoá theo y = 128 px = 0.5 lần lòng bàn tay → vẫn là chuyển động thật
        val out = guard.apply(hand(tipDy = 0.10f), width, height)
        assertEquals(0.55f, out[12 * 3 + 1], 0.0001f)
        assertEquals(0, guard.lastHeld)
    }

    @Test
    fun persistentJumpIsAcceptedAfterHoldLimit() {
        val guard = LandmarkGuard(maxHoldFrames = 3)
        guard.apply(hand(), width, height)
        val jumped = hand(tipDy = 0.30f)
        repeat(3) { guard.apply(jumped, width, height) }
        // lần thứ 4 phải chấp nhận: tay đổi tư thế thật thì không được giữ mãi
        val out = guard.apply(jumped, width, height)
        assertEquals(0.75f, out[12 * 3 + 1], 0.0001f)
        assertEquals(0, guard.lastHeld)
    }

    @Test
    fun guardResetForgetsHistory() {
        val guard = LandmarkGuard()
        guard.apply(hand(), width, height)
        guard.reset()
        // sau reset, khung đầu tiên luôn được chấp nhận dù nhảy xa
        val out = guard.apply(hand(tipDy = 0.30f), width, height)
        assertEquals(0.75f, out[12 * 3 + 1], 0.0001f)
        assertEquals(0, guard.lastHeld)
    }

    @Test
    fun degeneratePalmDoesNotBlockUpdates() {
        val guard = LandmarkGuard()
        // cổ tay trùng gốc ngón giữa → lòng bàn tay 0 px, không đủ tin cậy để phán xét
        val collapsed = FloatArray(21 * 3) { 0.5f }
        guard.apply(collapsed, width, height)
        val out = guard.apply(collapsed, width, height)
        assertTrue("không được giữ khớp nào khi lòng bàn tay suy biến", guard.lastHeld == 0)
        assertEquals(0.5f, out[12 * 3], 0.0001f)
    }
}
