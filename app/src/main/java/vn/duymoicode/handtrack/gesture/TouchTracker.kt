package vn.duymoicode.handtrack.gesture

import vn.duymoicode.handtrack.model.HandFrame

/**
 * Máy trạng thái phát hiện chạm, chạy theo **thời gian thật** (mili-giây) chứ không theo số khung.
 *
 * Vì sao: FPS trên máy dao động 20–30, có lúc tụt khi máy nóng. Nếu đếm khung thì "giữ 2 khung"
 * lúc 30 FPS là 66 ms nhưng lúc 20 FPS là 100 ms — cùng một thao tác lại cho kết quả khác nhau.
 *
 * Năm trạng thái cho mỗi ngón:
 *
 * ```
 * IDLE ──điểm≥approach──► APPROACHING ──điểm≥enter──► CANDIDATE ──giữ dwellMs──► TOUCHED
 *   ▲                          │                          │                        │
 *   └──────điểm xuống─────── RELEASING ◄──điểm≤release────┴────────────────────────┘
 * ```
 *
 * Quy tắc chống lỗi:
 * - **Độc quyền**: khi một ngón đang TOUCHED, ngón khác không thể lên TOUCHED — muốn đổi ngón
 *   phải nhả ngón cũ trước. Một khung nhiễu không thể làm nhảy ngón.
 * - **Chống lặp**: sự kiện chạm chỉ phát ở cạnh lên CANDIDATE→TOUCHED; giữ nguyên không phát lại.
 * - **Chống rung**: vùng trễ enter/release + dwell riêng cho cả hai chiều; đang RELEASING mà điểm
 *   vọt lên lại thì quay về TOUCHED, không phát sự kiện mới.
 * - **Mất landmark tạm thời**: tay biến mất < [TouchThresholds.handLossGraceMs] thì giữ nguyên
 *   trạng thái (không phát rời oan); lâu hơn mới coi là rời.
 */
class TouchTracker(
    private val thresholdsProvider: () -> TouchThresholds = { TouchThresholds() }
) {

    enum class State { IDLE, APPROACHING, CANDIDATE, TOUCHED, RELEASING }

    /** Chẩn đoán của một ngón trong khung gần nhất. */
    data class FingerDebug(
        val finger: PinchFinger,
        val state: State,
        val r2: Float,
        val r3: Float,
        val score: Float,
        val evidence: TouchFusion.Evidence?,
        val jitter: Float,
        val geometry: FingerGeometry?,
        val thresholds: FingerThresholds
    )

    data class Result(
        val touchedMask: Int = 0,
        val touchEvents: Int = 0,
        val releaseEvents: Int = 0,
        val debug: Map<PinchFinger, FingerDebug> = emptyMap(),
        val thumbUnreliable: Boolean = false,
        val using3d: Boolean = false,
        val handPresent: Boolean = false
    )

    private class Fsm {
        var state = State.IDLE
        var since = 0L
    }

    private val fsms = PinchFinger.ALL.associateWith { Fsm() }
    private val history = PinchFinger.ALL.associateWith { ArrayDeque<FloatArray>() }
    private var locked: PinchFinger? = null
    private var lostSince = 0L
    private var lastResult = Result()

    val current: Result get() = lastResult

    fun reset() {
        fsms.values.forEach { it.state = State.IDLE; it.since = 0L }
        history.values.forEach { it.clear() }
        locked = null
        lostSince = 0L
        lastResult = Result()
    }

    fun update(frame: HandFrame?, nowMs: Long): Result {
        val thresholds = thresholdsProvider()
        val hand = frame?.hands?.firstOrNull()

        if (frame == null || hand == null || hand.landmarks.size < TouchGeometry.LANDMARKS) {
            return handleLoss(nowMs, thresholds)
        }
        lostSince = 0L

        val w = frame.imageWidth.toFloat()
        val h = frame.imageHeight.toFloat()
        val scale2d = TouchGeometry.palmScale2d(hand.landmarks, w, h)
        if (scale2d <= 0f) return handleLoss(nowMs, thresholds)

        val using3d = hand.worldPoints.size >= TouchGeometry.LANDMARKS * 3
        val reach2d = TouchGeometry.thumbReach2d(hand.landmarks, scale2d, w, h)
        val reach3d = if (using3d) TouchGeometry.thumbReach3d(hand.worldPoints, TouchGeometry.palmScale3d(hand.worldPoints)) else 0f
        val reach = if (reach3d > 0f) reach3d else reach2d

        // Ngón cái không đáng tin (model gán vào trong lòng bàn tay) → không được phát chạm nào.
        val thumbUnreliable = reach < thresholds.minThumbReach
        if (thumbUnreliable) {
            val released = forceReleaseAll(nowMs)
            val debug = PinchFinger.ALL.associateWith { finger ->
                FingerDebug(finger, State.IDLE, 0f, 0f, 0f, null, 0f, null, thresholds.of(finger))
            }
            lastResult = Result(
                touchedMask = 0,
                releaseEvents = released,
                debug = debug,
                thumbUnreliable = true,
                using3d = using3d,
                handPresent = true
            )
            return lastResult
        }

        var touched = 0
        var touchEvents = 0
        var releaseEvents = 0
        val debug = HashMap<PinchFinger, FingerDebug>(4)

        for (finger in PinchFinger.ALL) {
            val ft = thresholds.of(finger)
            val jitter = updateJitter(finger, hand, scale2d, w, h)
            val stability = (1f - jitter / JITTER_SPAN).coerceIn(0f, 1f)
            val geometry = TouchGeometry.of(frame, hand, finger, stability)
                ?: continue

            val evidence = TouchFusion.fuse(geometry, ft, using3d)
            val score = if (TouchFusion.isHopeless(geometry, ft)) 0f else evidence.score

            val fsm = fsms.getValue(finger)
            val previous = fsm.state
            move(fsm, finger, score, ft, thresholds, nowMs, previous)
            if (fsm.state == State.TOUCHED) {
                if (previous != State.TOUCHED) touchEvents = touchEvents or finger.bit
                touched = touched or finger.bit
            }
            // Sự kiện RỜI chỉ phát khi đã xác nhận rời hẳn (RELEASING → IDLE), không phát ngay
            // lúc điểm tụt — nếu phát sớm thì một khung nhiễu sẽ tạo "rời" mà không có "chạm" bù.
            if (previous == State.RELEASING && fsm.state == State.IDLE) {
                releaseEvents = releaseEvents or finger.bit
            }
            if (fsm.state == State.TOUCHED && previous != State.TOUCHED) locked = finger
            if (fsm.state == State.IDLE && locked == finger) locked = null

            debug[finger] = FingerDebug(
                finger = finger,
                state = fsm.state,
                r2 = geometry.r2,
                r3 = geometry.r3,
                score = score,
                evidence = evidence,
                jitter = jitter,
                geometry = geometry,
                thresholds = ft
            )
        }

        lastResult = Result(
            touchedMask = touched,
            touchEvents = touchEvents,
            releaseEvents = releaseEvents,
            debug = debug,
            thumbUnreliable = false,
            using3d = using3d,
            handPresent = true
        )
        return lastResult
    }

    private fun move(
        fsm: Fsm,
        finger: PinchFinger,
        score: Float,
        thresholds: FingerThresholds,
        timing: TouchThresholds,
        nowMs: Long,
        previous: State
    ) {
        when (fsm.state) {
            State.IDLE -> {
                if (score >= thresholds.approachScore) enter(fsm, State.APPROACHING, nowMs)
            }

            State.APPROACHING -> {
                if (score >= thresholds.enterScore) {
                    // Đang có ngón khác giữ → không được chen ngang, chờ ngón kia nhả
                    if (locked == null || locked == finger) enter(fsm, State.CANDIDATE, nowMs)
                } else if (score < thresholds.approachScore * 0.8f) {
                    enter(fsm, State.IDLE, nowMs)
                }
            }

            State.CANDIDATE -> {
                if (score < thresholds.enterScore * 0.85f) {
                    enter(fsm, State.APPROACHING, nowMs)
                } else if (nowMs - fsm.since >= timing.candidateDwellMs && (locked == null || locked == finger)) {
                    enter(fsm, State.TOUCHED, nowMs)
                }
            }

            State.TOUCHED -> {
                if (score <= thresholds.releaseScore) enter(fsm, State.RELEASING, nowMs)
            }

            State.RELEASING -> {
                if (score > thresholds.enterScore * 0.9f) {
                    // Nhiễu một khung làm tụt điểm: quay lại, KHÔNG phát sự kiện mới
                    enter(fsm, State.TOUCHED, nowMs)
                } else if (nowMs - fsm.since >= timing.releaseDwellMs) {
                    enter(fsm, State.IDLE, nowMs)
                }
            }
        }
    }

    private fun enter(fsm: Fsm, state: State, nowMs: Long) {
        if (fsm.state != state) {
            fsm.state = state
            fsm.since = nowMs
        }
    }

    /** Mất tay: giữ trạng thái trong thời gian ân hạn rồi mới coi là rời. */
    private fun handleLoss(nowMs: Long, thresholds: TouchThresholds): Result {
        if (lostSince == 0L) lostSince = nowMs
        val lostFor = nowMs - lostSince
        if (lostFor <= thresholds.handLossGraceMs) {
            // giữ nguyên kết quả cũ, chỉ báo không có tay
            lastResult = lastResult.copy(handPresent = false)
            return lastResult
        }
        val released = forceReleaseAll(nowMs)
        lastResult = lastResult.copy(
            touchedMask = 0,
            touchEvents = 0,
            releaseEvents = released,
            handPresent = false
        )
        return lastResult
    }

    private fun forceReleaseAll(nowMs: Long): Int {
        var released = 0
        fsms.forEach { (finger, fsm) ->
            if (fsm.state == State.TOUCHED || fsm.state == State.CANDIDATE || fsm.state == State.RELEASING) {
                // cả TOUCHED và RELEASING đều cần phát sự kiện rời (rời chưa kịp xác nhận)
                if (fsm.state == State.TOUCHED || fsm.state == State.RELEASING) released = released or finger.bit
                fsm.state = State.IDLE
                fsm.since = nowMs
            }
        }
        locked = null
        return released
    }

    /** Dao động của đầu ngón cái và đầu ngón đích trong ~4 khung, đơn vị bề rộng lòng bàn tay. */
    private fun updateJitter(
        finger: PinchFinger,
        hand: vn.duymoicode.handtrack.model.TrackedHand,
        scale2d: Float,
        w: Float,
        h: Float
    ): Float {
        val landmarks = hand.landmarks
        val sample = floatArrayOf(
            landmarks[TouchGeometry.THUMB_TIP].x * w / scale2d,
            landmarks[TouchGeometry.THUMB_TIP].y * h / scale2d,
            landmarks[finger.tipIndex].x * w / scale2d,
            landmarks[finger.tipIndex].y * h / scale2d
        )
        val queue = history.getValue(finger)
        var jitter = 0f
        if (queue.isNotEmpty()) {
            val last = queue.last()
            jitter = (hypot4(last, sample)) / 2f
        }
        queue.addLast(sample)
        while (queue.size > JITTER_WINDOW) queue.removeFirst()
        return jitter
    }

    private fun hypot4(a: FloatArray, b: FloatArray): Float {
        val thumb = kotlin.math.hypot(a[0] - b[0], a[1] - b[1])
        val tip = kotlin.math.hypot(a[2] - b[2], a[3] - b[3])
        return thumb + tip
    }

    companion object {
        private const val JITTER_WINDOW = 4
        /** Dao động ~0,10 bề rộng lòng bàn tay mỗi khung thì coi như mất ổn định hoàn toàn. */
        private const val JITTER_SPAN = 0.10f
    }
}
