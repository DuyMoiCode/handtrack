package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.model.HandSide
import vn.duymoicode.handtrack.vision.HandTrackingProcessor
import vn.duymoicode.handtrack.vision.RawHand
import vn.duymoicode.handtrack.vision.RawResult

/**
 * Logic sau model: bỏ kết quả cũ, làm mượt, chuẩn hoá bên tay, tính độ trễ.
 * Đây là phần quyết định skeleton có "trôi" hay không khi tay di chuyển nhanh.
 */
class HandTrackingProcessorTest {

    /** Bàn tay tổng hợp: 21 điểm nằm gọn trong [0,1]. */
    private fun hand(offsetX: Float = 0.5f, offsetY: Float = 0.5f, label: String? = "Right"): RawHand {
        val points = FloatArray(21 * 3)
        for (i in 0 until 21) {
            points[i * 3] = offsetX + i * 0.005f
            points[i * 3 + 1] = offsetY + i * 0.004f
            points[i * 3 + 2] = -0.01f * i
        }
        return RawHand(rawLabel = label, score = 0.95f, points = points)
    }

    @Test
    fun resultBecomesFrameWith21Landmarks() {
        val processor = HandTrackingProcessor()
        val frame = processor.onResult(
            raw = RawResult(listOf(hand()), 1_000L),
            imageWidth = 480, imageHeight = 640, mirrored = false, nowMs = 1_040L
        )
        assertNotNull(frame)
        assertEquals(1, frame!!.hands.size)
        assertEquals(21, frame.hands[0].landmarks.size)
        assertEquals(480, frame.imageWidth)
        assertEquals(640, frame.imageHeight)
        assertEquals(40L, frame.latencyMs)
        // nhãn MediaPipe "Right" + ảnh không lật → tay phải của người dùng
        assertEquals(HandSide.RIGHT, frame.hands[0].side)
    }

    /**
     * Lỗi đã gặp trên máy: bật "Gương" hoặc xoay ngang thì tay TRÁI bị báo "Right".
     *
     * Nguyên nhân: cờ lật của *preview* bị truyền vào bước quy đổi bên tay, trong khi ảnh đưa
     * vào model không hề bị lật. Đo lại bằng chính model trong APK: ảnh quay 180° vẫn giữ nhãn,
     * chỉ lật gương một trục mới đảo nhãn — nên nhãn model là bên tay thật.
     */
    @Test
    fun handSideDoesNotDependOnPreviewMirroring() {
        for (mirroredPreview in listOf(false, true)) {
            val processor = HandTrackingProcessor()
            val frame = processor.onResult(
                raw = RawResult(listOf(hand(label = "Left")), 2_000L),
                imageWidth = 480, imageHeight = 640,
                mirrored = mirroredPreview, nowMs = 2_020L
            )
            assertNotNull(frame)
            assertEquals(
                "lật preview = $mirroredPreview không được đổi bên tay",
                HandSide.LEFT, frame!!.hands[0].side
            )
        }
    }

    @Test
    fun manualSideFlipReversesLabel() {
        val processor = HandTrackingProcessor()
        val frame = processor.onResult(
            raw = RawResult(listOf(hand(label = "Left")), 3_000L),
            imageWidth = 480, imageHeight = 640, mirrored = false, nowMs = 3_020L,
            flipSide = true
        )
        assertNotNull(frame)
        assertEquals(HandSide.RIGHT, frame!!.hands[0].side)
    }

    @Test
    fun staleResultIsDropped() {
        val processor = HandTrackingProcessor()
        val first = processor.onResult(RawResult(listOf(hand()), 5_000L), 480, 640, false, 5_010L)
        assertNotNull(first)
        // kết quả cũ hơn khung vừa vẽ → bỏ, không để skeleton giật lùi
        assertNull(processor.onResult(RawResult(listOf(hand()), 4_900L), 480, 640, false, 5_020L))
        // cùng timestamp cũng bỏ
        assertNull(processor.onResult(RawResult(listOf(hand()), 5_000L), 480, 640, false, 5_030L))
        // khung mới hơn thì nhận
        assertNotNull(processor.onResult(RawResult(listOf(hand()), 5_100L), 480, 640, false, 5_040L))
    }

    @Test
    fun emptyResultProducesEmptyFrame() {
        val processor = HandTrackingProcessor()
        val frame = processor.onResult(RawResult(emptyList(), 10L), 480, 640, false, 30L)
        assertNotNull(frame)
        assertTrue(frame!!.hands.isEmpty())
    }

    @Test
    fun malformedHandIsIgnored() {
        val processor = HandTrackingProcessor()
        val broken = RawHand(rawLabel = "Left", score = 0.9f, points = FloatArray(10))
        val frame = processor.onResult(RawResult(listOf(broken), 10L), 480, 640, false, 30L)
        assertNotNull(frame)
        assertTrue(frame!!.hands.isEmpty())
    }

    @Test
    fun twoHandsAreBothReported() {
        val processor = HandTrackingProcessor()
        val frame = processor.onResult(
            raw = RawResult(listOf(hand(0.3f, 0.4f, "Left"), hand(0.7f, 0.6f, "Right")), 20L),
            imageWidth = 480, imageHeight = 640, mirrored = false, nowMs = 50L
        )
        assertNotNull(frame)
        assertEquals(2, frame!!.hands.size)
        assertEquals(setOf(HandSide.RIGHT, HandSide.LEFT), frame.hands.map { it.side }.toSet())
    }

    @Test
    fun smoothingKeepsStaticLandmarksStable() {
        val processor = HandTrackingProcessor()
        var last = processor.onResult(RawResult(listOf(hand(0.5f, 0.5f)), 1L), 480, 640, false, 30L)
        // rung ±0.004 quanh vị trí cũ
        for (i in 0 until 10) {
            val jitter = if (i % 2 == 0) 0.004f else -0.004f
            last = processor.onResult(
                RawResult(listOf(hand(0.5f + jitter, 0.5f - jitter)), 100L + i * 33L),
                480, 640, false, 40L + i * 33L
            )
        }
        val wrist = last!!.hands[0].landmarks[0]
        // đã lọc: lệch khỏi vị trí thật ít hơn biên độ rung
        assertTrue("rung còn ${kotlin.math.abs(wrist.x - 0.5f)}", kotlin.math.abs(wrist.x - 0.5f) < 0.004f)
    }

    @Test
    fun fpsIsMeasuredFromResults() {
        val processor = HandTrackingProcessor()
        var ts = 1_000L
        repeat(10) { i ->
            processor.onResult(RawResult(listOf(hand()), ts), 480, 640, false, ts + 5)
            ts += 33L
        }
        assertTrue("fps = ${processor.fps}", processor.fps in 20f..40f)
    }

    @Test
    fun resetClearsState() {
        val processor = HandTrackingProcessor()
        processor.onResult(RawResult(listOf(hand()), 500L), 480, 640, false, 520L)
        processor.reset()
        assertEquals(0f, processor.fps, 0.001f)
        // sau reset, timestamp nhỏ hơn vẫn được nhận lại
        assertNotNull(processor.onResult(RawResult(listOf(hand()), 10L), 480, 640, false, 30L))
    }
}
