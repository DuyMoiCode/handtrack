package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.gesture.FingerThresholds
import vn.duymoicode.handtrack.gesture.PinchFinger
import vn.duymoicode.handtrack.gesture.TouchCalibration
import vn.duymoicode.handtrack.gesture.TouchFusion
import vn.duymoicode.handtrack.gesture.TouchGeometry
import vn.duymoicode.handtrack.gesture.TouchTestRun
import vn.duymoicode.handtrack.gesture.TouchThresholds
import vn.duymoicode.handtrack.gesture.TouchTracker
import vn.duymoicode.handtrack.model.HandFrame
import vn.duymoicode.handtrack.model.HandSide
import vn.duymoicode.handtrack.model.Landmark
import vn.duymoicode.handtrack.model.TrackedHand

/**
 * Khung bàn tay dựng theo tham số, để mỗi test điều khiển đúng **một** đại lượng.
 *
 * Hình học: bề rộng lòng bàn tay (khớp 5 ↔ 17) = 180 px = 0,25 theo trục x (ảnh 720×1280).
 * Đầu ngón cái ở (0,50 · 0,50); đầu ngón đích đặt cách nó `r2` lần bề rộng lòng bàn tay.
 * Độ với ngón cái đặt qua vị trí cổ tay (mặc định 2,4 lần — tay bình thường là 1,56–2,39).
 */
object HandFrames {
    const val W = 720
    const val H = 1280
    const val PALM_PX = 180f
    const val PALM_M = 0.08f

    fun frame(
        r2: Float,
        r3: Float? = null,
        flexed: Boolean = false,
        reach: Float = 2.4f,
        finger: PinchFinger = PinchFinger.INDEX,
        alsoTouching: PinchFinger? = null,
        thumbsUp: Boolean = true
    ): HandFrame {
        val landmarks = MutableList(21) { Landmark(0.5f, 0.5f, 0f) }
        val palmNorm = PALM_PX / W

        landmarks[5] = Landmark(0.40f, 0.60f, 0f)
        landmarks[17] = Landmark(0.40f + palmNorm, 0.60f, 0f)
        landmarks[9] = Landmark(0.55f, 0.60f, 0f)
        landmarks[0] = Landmark(0.50f, 0.50f + reach * PALM_PX / H, 0f)

        // ngón cái: đầu ngón ở tâm, khớp IP và MCP phía dưới (gập nếu flexed)
        landmarks[4] = Landmark(0.50f, 0.50f, 0f)
        landmarks[3] = Landmark(0.50f, 0.54f, 0f)
        landmarks[2] = if (flexed) Landmark(0.54f, 0.57f, 0f) else Landmark(0.50f, 0.58f, 0f)
        landmarks[1] = Landmark(0.58f, 0.62f, 0f)

        // ba ngón KHÔNG xét đặt ở xa (1,5 lần bề rộng lòng bàn tay) để không lẫn vào kết quả
        for (other in PinchFinger.ALL) {
            if (other == finger || other == alsoTouching) continue
            val farX = 0.50f - 1.5f * palmNorm
            landmarks[other.tipIndex] = Landmark(farX, 0.50f, 0f)
            landmarks[other.dipIndex] = Landmark(farX, 0.54f, 0f)
            landmarks[other.pipIndex] = Landmark(farX, 0.58f, 0f)
        }

        // ngón đích: đầu ngón cách đầu ngón cái r2 × bề rộng lòng bàn tay theo trục x
        val tipX = 0.50f + r2 * palmNorm
        if (alsoTouching != null) {
            landmarks[alsoTouching.tipIndex] = Landmark(tipX, 0.52f, 0f)
            landmarks[alsoTouching.dipIndex] = Landmark(tipX, 0.56f, 0f)
            landmarks[alsoTouching.pipIndex] = Landmark(tipX + 0.04f, 0.59f, 0f)
        }
        landmarks[finger.tipIndex] = Landmark(tipX, 0.50f, 0f)
        landmarks[finger.dipIndex] = Landmark(tipX, 0.54f, 0f)
        landmarks[finger.pipIndex] =
            if (flexed) Landmark(tipX + 0.04f, 0.57f, 0f) else Landmark(tipX, 0.58f, 0f)

        val world = if (r3 == null) FloatArray(0) else FloatArray(21 * 3).also { points ->
            points[0 * 3 + 1] = -reach * PALM_M       // cổ tay
            points[5 * 3] = 0f
            points[17 * 3] = PALM_M                    // bề rộng lòng bàn tay 3D
            points[4 * 3 + 1] = 0.05f                  // đầu ngón cái
            points[finger.tipIndex * 3] = r3 * PALM_M  // đầu ngón đích, lệch theo trục x
            points[finger.tipIndex * 3 + 1] = 0.05f
        }

        return HandFrame(
            hands = listOf(TrackedHand(HandSide.RIGHT, 0.9f, landmarks, world)),
            imageWidth = W,
            imageHeight = H,
            mirrored = false,
            timestampMs = 0L,
            latencyMs = 0L
        )
    }

    fun empty(): HandFrame = HandFrame(
        hands = emptyList(),
        imageWidth = W,
        imageHeight = H,
        mirrored = false,
        timestampMs = 0L,
        latencyMs = 0L
    )
}

class TouchGeometryTest {

    @Test
    fun palmScaleUsesPalmWidth() {
        val frame = HandFrames.frame(r2 = 1.0f)
        val scale = TouchGeometry.palmScale2d(frame.hands[0].landmarks, 720f, 1280f)
        assertEquals(HandFrames.PALM_PX, scale, 1f)
    }

    @Test
    fun worldPalmScaleUsesSameLandmarks() {
        val frame = HandFrames.frame(r2 = 1.0f, r3 = 1.0f)
        val scale = TouchGeometry.palmScale3d(frame.hands[0].worldPoints)
        assertEquals(HandFrames.PALM_M, scale, 1e-4f)
    }

    @Test
    fun distancesAreNormalisedByPalmWidth() {
        val frame = HandFrames.frame(r2 = 0.50f)
        val geometry = TouchGeometry.of(frame, frame.hands[0], PinchFinger.INDEX, 1f)!!
        assertEquals(0.50f, geometry.r2, 0.02f)
        // không có world landmarks → r3 lấy bằng r2, không bịa số 0
        assertEquals(geometry.r2, geometry.r3, 1e-4f)
    }

    @Test
    fun threeDimensionalDistanceUsesWorldScale() {
        val frame = HandFrames.frame(r2 = 0.20f, r3 = 0.70f)
        val geometry = TouchGeometry.of(frame, frame.hands[0], PinchFinger.INDEX, 1f)!!
        assertEquals(0.20f, geometry.r2, 0.03f)
        assertEquals(0.70f, geometry.r3, 0.03f)
    }

    @Test
    fun thumbReachIsMeasuredAgainstPalmWidth() {
        val frame = HandFrames.frame(r2 = 1.0f, reach = 2.4f)
        val scale = TouchGeometry.palmScale2d(frame.hands[0].landmarks, 720f, 1280f)
        val reach = TouchGeometry.thumbReach2d(frame.hands[0].landmarks, scale, 720f, 1280f)
        assertEquals(2.4f, reach, 0.05f)
    }

    @Test
    fun straightFingerHasOpenAngleAndBentFingerHasFlexedAngle() {
        val straight = HandFrames.frame(r2 = 0.2f, flexed = false)
        val bent = HandFrames.frame(r2 = 0.2f, flexed = true)
        val gStraight = TouchGeometry.of(straight, straight.hands[0], PinchFinger.INDEX, 1f)!!
        val gBent = TouchGeometry.of(bent, bent.hands[0], PinchFinger.INDEX, 1f)!!
        assertTrue("ngón duỗi phải ~180°, nhận ${gStraight.fingerFlex}", gStraight.fingerFlex > 170f)
        assertTrue("ngón gập phải dưới 150°, nhận ${gBent.fingerFlex}", gBent.fingerFlex < 150f)
    }

    @Test
    fun degeneratePalmReturnsZeroScaleInsteadOfGarbage() {
        val frame = HandFrames.frame(r2 = 1f)
        val collapsed = frame.hands[0].landmarks.map { Landmark(0.5f, 0.5f, 0f) }
        assertEquals(0f, TouchGeometry.palmScale2d(collapsed, 720f, 1280f), 1e-6f)
        // và geometry phải trả null chứ không chia cho 0
        val bad = TrackedHand(HandSide.RIGHT, 0.9f, collapsed)
        assertEquals(null, TouchGeometry.of(frame.copy(hands = listOf(bad)), bad, PinchFinger.INDEX, 1f))
    }
}

class TouchFusionTest {

    private val thresholds = FingerThresholds()

    @Test
    fun closenessIsOneAtNearAndZeroAtFar() {
        assertEquals(1f, TouchFusion.closeness(0.25f, thresholds), 1e-4f)
        assertEquals(0f, TouchFusion.closeness(0.95f, thresholds), 1e-4f)
        assertEquals(0.5f, TouchFusion.closeness(0.60f, thresholds), 0.02f)
    }

    @Test
    fun straightFingersGiveNoGeometryEvidence() {
        // đo thật: ngón xoè có DIP ≥ 172°, ngón cái IP ≥ 155°
        assertEquals(0f, TouchFusion.flexEvidence(thumbFlex = 176f, fingerFlex = 178f), 0.05f)
    }

    @Test
    fun flexedFingersGiveGeometryEvidence() {
        assertTrue(TouchFusion.flexEvidence(thumbFlex = 135f, fingerFlex = 135f) > 0.8f)
    }

    @Test
    fun nearButStraightFingersStayBelowEnterThreshold() {
        // trường hợp báo chạm sai thật: bàn tay xoay làm 2D co lại, nhưng ngón vẫn duỗi thẳng
        val frame = HandFrames.frame(r2 = 0.55f, flexed = false)
        val geometry = TouchGeometry.of(frame, frame.hands[0], PinchFinger.INDEX, 1f)!!
        val evidence = TouchFusion.fuse(geometry, thresholds, using3d = false)
        assertTrue(
            "điểm ${evidence.score} phải dưới ngưỡng vào ${thresholds.enterScore}",
            evidence.score < thresholds.enterScore
        )
    }

    @Test
    fun touchingFingersWithFlexionExceedEnterThreshold() {
        val frame = HandFrames.frame(r2 = 0.15f, flexed = true)
        val geometry = TouchGeometry.of(frame, frame.hands[0], PinchFinger.INDEX, 1f)!!
        val evidence = TouchFusion.fuse(geometry, thresholds, using3d = false)
        assertTrue("điểm ${evidence.score} phải trên ngưỡng vào", evidence.score >= thresholds.enterScore)
    }

    @Test
    fun contradictionBetween2dAnd3dLowersTheScore() {
        // 2D nhìn như chạm, 3D nói rất xa
        val frame = HandFrames.frame(r2 = 0.15f, r3 = 1.40f, flexed = true)
        val geometry = TouchGeometry.of(frame, frame.hands[0], PinchFinger.INDEX, 1f)!!
        val evidence = TouchFusion.fuse(geometry, thresholds, using3d = true)
        assertTrue("mâu thuẫn 2D/3D phải bị hạ điểm (${evidence.score})", evidence.score < thresholds.enterScore)
    }

    @Test
    fun hopelessDistanceIsRecognised() {
        val frame = HandFrames.frame(r2 = 1.30f, r3 = 1.30f)
        val geometry = TouchGeometry.of(frame, frame.hands[0], PinchFinger.INDEX, 1f)!!
        assertTrue(TouchFusion.isHopeless(geometry, thresholds))
    }

    @Test
    fun displayedHysteresisComesFromTheRealThresholds() {
        // Lỗi tài liệu cũ: hiển thị 0,45–0,75 trong khi logic chạy 0,45/0,60
        assertEquals("0.38–0.62", thresholds.hysteresis)
        val custom = FingerThresholds(enterScore = 0.70f, releaseScore = 0.40f)
        assertEquals("0.40–0.70", custom.hysteresis)
    }
}

class TouchTrackerTest {

    private fun tracker(thresholds: TouchThresholds = TouchThresholds()) = TouchTracker { thresholds }

    @Test
    fun openHandNeverTriggers() {
        val tracker = tracker()
        var now = 0L
        repeat(60) {
            val result = tracker.update(HandFrames.frame(r2 = 1.10f, flexed = false), now)
            assertEquals(0, result.touchEvents)
            assertEquals(0, result.touchedMask)
            now += 33
        }
    }

    @Test
    fun touchFiresOnceThenStaysTouched() {
        val tracker = tracker()
        var now = 0L
        var events = 0
        var touchedFrames = 0
        repeat(30) { index ->
            val result = tracker.update(HandFrames.frame(r2 = 0.15f, flexed = true), now)
            if (result.touchEvents != 0) events++
            if (result.touchedMask == PinchFinger.INDEX.bit) touchedFrames++
            else if (index > 5) error("sau khi chốt phải giữ TOUCHED, khung $index mask=${result.touchedMask}")
            now += 33
        }
        assertEquals("sự kiện chạm phải phát đúng 1 lần", 1, events)
        assertTrue("phải giữ trạng thái chạm", touchedFrames > 20)
    }

    @Test
    fun releaseIsASeparateEventAfterDwell() {
        val tracker = tracker()
        var now = 0L
        repeat(10) {
            tracker.update(HandFrames.frame(r2 = 0.15f, flexed = true), now)
            now += 33
        }
        var releaseAt = -1L
        repeat(20) {
            val result = tracker.update(HandFrames.frame(r2 = 1.10f, flexed = false), now)
            if (result.releaseEvents != 0) releaseAt = now
            now += 33
        }
        assertTrue("phải có sự kiện rời", releaseAt > 0)
    }

    @Test
    fun holdingDoesNotEmitRepeatedEventsEvenWithNoise() {
        val tracker = tracker()
        var now = 0L
        repeat(10) {
            tracker.update(HandFrames.frame(r2 = 0.15f, flexed = true), now)
            now += 33
        }
        var events = 0
        repeat(40) { index ->
            // nhiễu nhẹ quanh ngưỡng nhưng vẫn là chạm
            val r = if (index % 3 == 0) 0.30f else 0.16f
            val result = tracker.update(HandFrames.frame(r2 = r, flexed = true), now)
            if (result.touchEvents != 0) events++
            now += 33
        }
        assertEquals("đang giữ thì không được phát lại", 0, events)
    }

    @Test
    fun cannotSwitchFingerWhileOneIsHeld() {
        val tracker = tracker()
        var now = 0L
        repeat(10) {
            tracker.update(HandFrames.frame(r2 = 0.15f, flexed = true, finger = PinchFinger.INDEX), now)
            now += 33
        }
        // Trỏ VẪN đang chạm, đồng thời ngón giữa cũng chạm → không được nhảy sang giữa
        var middleEvents = 0
        repeat(15) {
            val result = tracker.update(
                HandFrames.frame(
                    r2 = 0.15f,
                    flexed = true,
                    finger = PinchFinger.INDEX,
                    alsoTouching = PinchFinger.MIDDLE
                ),
                now
            )
            if (result.touchEvents and PinchFinger.MIDDLE.bit != 0) middleEvents++
            assertEquals(PinchFinger.INDEX.bit, result.touchedMask)
            now += 33
        }
        assertEquals("không được nhảy ngón khi ngón trỏ còn đang giữ", 0, middleEvents)

        // nhả trỏ ra, chỉ còn giữa → lúc này mới được phép chuyển
        var switched = false
        repeat(15) {
            val result = tracker.update(
                HandFrames.frame(r2 = 0.15f, flexed = true, finger = PinchFinger.MIDDLE), now
            )
            if (result.touchEvents and PinchFinger.MIDDLE.bit != 0) switched = true
            now += 33
        }
        assertTrue("sau khi nhả ngón trỏ thì ngón giữa phải chạm được", switched)
    }

    @Test
    fun briefLandmarkLossKeepsTheTouchAlive() {
        val tracker = tracker()
        var now = 0L
        repeat(10) {
            tracker.update(HandFrames.frame(r2 = 0.15f, flexed = true), now)
            now += 33
        }
        // mất tay 120 ms < ân hạn 250 ms → vẫn giữ, không phát rời
        val lost = tracker.update(HandFrames.empty(), now)
        assertEquals(0, lost.releaseEvents)
        assertEquals(PinchFinger.INDEX.bit, lost.touchedMask)
        now += 400
        val released = tracker.update(HandFrames.empty(), now)
        assertEquals(PinchFinger.INDEX.bit, released.releaseEvents)
        assertEquals(0, released.touchedMask)
    }

    @Test
    fun collapsedThumbBlocksEveryEvent() {
        val tracker = tracker()
        var now = 0L
        repeat(20) {
            val result = tracker.update(
                HandFrames.frame(r2 = 0.10f, flexed = true, reach = 0.60f), now
            )
            assertTrue(result.thumbUnreliable)
            assertEquals(0, result.touchEvents)
            assertEquals(0, result.touchedMask)
            now += 33
        }
    }

    @Test
    fun dwellUsesRealTimeNotFrameCount() {
        // 3 khung nhưng mỗi khung cách 5 ms = 15 ms < dwell 40 ms → chưa được chốt
        val fast = tracker()
        var now = 0L
        repeat(3) {
            fast.update(HandFrames.frame(r2 = 0.15f, flexed = true), now)
            now += 5
        }
        assertEquals("15 ms chưa đủ dwell", 0, fast.current.touchedMask)

        // cùng số khung nhưng cách 40 ms → đủ
        val slow = tracker()
        var slowNow = 0L
        repeat(3) {
            slow.update(HandFrames.frame(r2 = 0.15f, flexed = true), slowNow)
            slowNow += 40
        }
        assertEquals(PinchFinger.INDEX.bit, slow.current.touchedMask)
    }

    @Test
    fun debugCarriesEverythingThePanelNeeds() {
        val tracker = tracker()
        val result = tracker.update(HandFrames.frame(r2 = 0.20f, flexed = true), 0)
        val debug = result.debug[PinchFinger.INDEX]!!
        assertTrue(debug.r2 > 0f)
        assertTrue(debug.score > 0f)
        assertTrue(debug.geometry != null)
        assertTrue(debug.thresholds.enterScore > 0f)
    }
}

class TouchCalibrationTest {

    /** Nạp mẫu cho một tư thế: mọi ngón cùng một điểm, hoặc riêng ngón đích cao. */
    private fun TouchCalibration.feed(
        pose: TouchCalibration.Pose,
        openScore: Float,
        touchScore: Float,
        samples: Int = 40
    ) {
        var now = 0L
        while (this.pose != pose) {
            advanceIfDue(now)
            now += 100
        }
        now += 600      // qua thời gian chuẩn bị
        repeat(samples) {
            val scores = PinchFinger.ALL.associateWith { finger ->
                if (pose.target == finger) touchScore else openScore
            }
            sample(scores, now)
            now += 20
        }
    }

    @Test
    fun separatesCleanDistributionsAndComputesThresholds() {
        val calibration = TouchCalibration()
        calibration.start(0)
        calibration.feed(TouchCalibration.Pose.OPEN, openScore = 0.10f, touchScore = 0.10f)
        calibration.feed(TouchCalibration.Pose.TOUCH_INDEX, openScore = 0.10f, touchScore = 0.85f)
        calibration.feed(TouchCalibration.Pose.TOUCH_MIDDLE, openScore = 0.10f, touchScore = 0.85f)
        calibration.feed(TouchCalibration.Pose.TOUCH_RING, openScore = 0.10f, touchScore = 0.85f)
        calibration.feed(TouchCalibration.Pose.TOUCH_PINKY, openScore = 0.10f, touchScore = 0.85f)

        val report = calibration.finish()
        assertTrue("phải hiệu chỉnh được cả 4 ngón", report.successful)
        assertEquals(4, report.acceptedCount)
        for (finger in PinchFinger.ALL) {
            val item = report.perFinger.getValue(finger)
            assertTrue("ngưỡng vào phải nằm giữa hai phân bố", item.enterScore in 0.10f..0.85f)
            assertTrue(item.releaseScore < item.enterScore)
            assertTrue(item.quality > 0.9f)
        }
        assertEquals(4, report.thresholds.calibratedCount)
    }

    @Test
    fun overlappingDistributionsAreRejectedInsteadOfFaked() {
        val calibration = TouchCalibration()
        calibration.start(0)
        calibration.feed(TouchCalibration.Pose.OPEN, openScore = 0.60f, touchScore = 0.60f)
        // tư thế chạm cho điểm thấp hơn cả tư thế không chạm → không thể tách
        calibration.feed(TouchCalibration.Pose.TOUCH_INDEX, openScore = 0.60f, touchScore = 0.55f)
        calibration.feed(TouchCalibration.Pose.TOUCH_MIDDLE, openScore = 0.60f, touchScore = 0.55f)
        calibration.feed(TouchCalibration.Pose.TOUCH_RING, openScore = 0.60f, touchScore = 0.55f)
        calibration.feed(TouchCalibration.Pose.TOUCH_PINKY, openScore = 0.60f, touchScore = 0.55f)

        val report = calibration.finish()
        assertFalse("không được báo thành công", report.successful)
        assertEquals(0, report.acceptedCount)
        assertTrue("phải có ghi chú giải thích", report.notes.isNotEmpty())
        assertTrue("phải giữ ngưỡng mặc định", report.thresholds.perFinger.isEmpty())
    }

    @Test
    fun tooFewSamplesIsRejected() {
        val calibration = TouchCalibration()
        calibration.start(0)
        repeat(2) {
            calibration.advanceIfDue(it * 10_000L)
        }
        val report = calibration.finish()
        assertEquals(0, report.acceptedCount)
        assertTrue(report.notes.any { it.contains("không đủ mẫu") })
    }

    @Test
    fun percentileIsRobustToOutliers() {
        val values = FloatArray(100) { 0.1f } + floatArrayOf(0.99f)
        assertEquals(0.1f, TouchCalibration.percentile(values, 0.05f), 0.01f)
        assertEquals(0.1f, TouchCalibration.percentile(values, 0.95f), 0.02f)
    }
}

class TouchTestRunTest {

    private val phases = listOf(
        TouchTestRun.Phase("xoè", "không chạm", null, 1_000),
        TouchTestRun.Phase("chạm trỏ", "chạm trỏ", PinchFinger.INDEX, 1_000),
        TouchTestRun.Phase("xoè", "không chạm", null, 1_000)
    )

    @Test
    fun perfectDetectionGivesFullPrecisionAndRecall() {
        val run = TouchTestRun(phases)
        run.start(0)
        var now = 0L
        while (run.isRunning) {
            val phase = run.phase!!
            val mask = phase.target?.bit ?: 0
            run.sample(mask, 0, 0, now)
            now += 250
            run.advanceIfDue(now)
        }
        val report = run.report()
        assertEquals(1f, report.perFinger.getValue(PinchFinger.INDEX).precision, 1e-3f)
        assertEquals(1f, report.perFinger.getValue(PinchFinger.INDEX).recall, 1e-3f)
        assertEquals(0f, report.perFinger.getValue(PinchFinger.INDEX).falsePositiveRate, 1e-3f)
    }

    @Test
    fun falsePositivesAndMissesAreCounted() {
        val run = TouchTestRun(phases)
        run.start(0)
        var now = 0L
        var step = 0
        while (run.isRunning) {
            val phase = run.phase!!
            // cố tình: bỏ một nửa số mẫu của pha chạm trỏ, và báo chạm sai ở pha xoè đầu
            val mask = when {
                phase.target == PinchFinger.INDEX && step % 2 == 0 -> 0
                phase.target == null && step < 3 -> PinchFinger.INDEX.bit
                else -> phase.target?.bit ?: 0
            }
            run.sample(mask, 0, 0, now)
            step++
            now += 250
            run.advanceIfDue(now)
        }
        val score = run.report().perFinger.getValue(PinchFinger.INDEX)
        assertTrue("phải có false positive", score.falsePositive > 0)
        assertTrue("phải có false negative", score.falseNegative > 0)
        assertTrue("recall phải dưới 1", score.recall < 1f)
        assertTrue("precision phải dưới 1", score.precision < 1f)
    }

    @Test
    fun repeatedEventsAreDetected() {
        val run = TouchTestRun(phases)
        run.start(0)
        var now = 0L
        while (run.isRunning) {
            val phase = run.phase!!
            val mask = phase.target?.bit ?: 0
            // mỗi mẫu đều báo "vừa chạm" → mô phỏng lỗi phát lặp khi đang giữ
            run.sample(mask, mask, 0, now)
            now += 250
            run.advanceIfDue(now)
        }
        val report = run.report()
        assertTrue(report.repeatedEvents)
    }
}
