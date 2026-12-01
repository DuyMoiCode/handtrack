package vn.duymoicode.handtrack.gesture

/**
 * Bộ đo trên máy thật: chạy theo kịch bản có **nhãn biết trước**, ghi lại mọi lần phát hiện, rồi
 * tự tính ma trận nhầm lẫn cho từng ngón.
 *
 * Đây là cách duy nhất để có số liệu thật: unit test chỉ chứng minh logic đúng với dữ liệu giả,
 * không chứng minh được model trên tay người thật ở điều kiện thật.
 */
class TouchTestRun(private val phases: List<Phase> = defaultPhases()) {

    data class Phase(val label: String, val hint: String, val target: PinchFinger?, val durationMs: Long)

    data class FingerScore(
        val finger: PinchFinger,
        val truePositive: Int,
        val falsePositive: Int,
        val falseNegative: Int,
        val trueNegative: Int,
        /** số sự kiện chạm phát ra (để phát hiện phát lặp khi đang giữ) */
        val touchEvents: Int,
        val releaseEvents: Int
    ) {
        val precision: Float get() = ratio(truePositive, truePositive + falsePositive)
        val recall: Float get() = ratio(truePositive, truePositive + falseNegative)
        val falsePositiveRate: Float get() = ratio(falsePositive, falsePositive + trueNegative)
        val falseNegativeRate: Float get() = 1f - recall

        private fun ratio(a: Int, b: Int): Float = if (b == 0) 0f else a.toFloat() / b
    }

    data class Report(val perFinger: Map<PinchFinger, FingerScore>, val samples: Int, val durationMs: Long) {
        val averagePrecision: Float
            get() = if (perFinger.isEmpty()) 0f else perFinger.values.map { it.precision }.average().toFloat()
        val averageRecall: Float
            get() = if (perFinger.isEmpty()) 0f else perFinger.values.map { it.recall }.average().toFloat()
        /**
         * Mỗi ngón chỉ có **một** pha chạm trong kịch bản, nên quá 2 sự kiện là dấu hiệu phát lặp
         * khi đang giữ (một lần chạm + tối đa một lần chạm lại do người dùng nhấc tay thật).
         */
        val repeatedEvents: Boolean get() = perFinger.values.any { it.touchEvents > MAX_TOUCHES_PER_FINGER }

        private companion object {
            const val MAX_TOUCHES_PER_FINGER = 2
        }
    }

    private class Counters {
        var tp = 0
        var fp = 0
        var fn = 0
        var tn = 0
        var touchEvents = 0
        var releaseEvents = 0
    }

    private val counters = PinchFinger.ALL.associateWith { Counters() }
    private var phaseIndex = -1
    private var phaseStartedAt = 0L
    private var running = false
    private var startedAt = 0L

    val isRunning: Boolean get() = running
    val phase: Phase? get() = phases.getOrNull(phaseIndex)
    val phaseCount: Int get() = phases.size
    var sampleCount: Int = 0
        private set

    @Synchronized
    fun start(nowMs: Long) {
        counters.values.forEach {
            it.tp = 0; it.fp = 0; it.fn = 0; it.tn = 0; it.touchEvents = 0; it.releaseEvents = 0
        }
        phaseIndex = 0
        phaseStartedAt = nowMs
        startedAt = nowMs
        sampleCount = 0
        running = true
    }

    fun elapsed(nowMs: Long): Long = nowMs - phaseStartedAt

    @Synchronized
    fun cancel() {
        running = false
        phaseIndex = -1
    }

    fun progress(nowMs: Long): Float {
        if (!running) return 0f
        val current = phase ?: return 1f
        val inPhase = (elapsed(nowMs).toFloat() / current.durationMs).coerceIn(0f, 1f)
        return (phaseIndex + inPhase) / phases.size
    }

    /** Trả về true khi đã chạy hết kịch bản. */
    @Synchronized
    fun advanceIfDue(nowMs: Long): Boolean {
        if (!running) return false
        val current = phase ?: return true
        if (elapsed(nowMs) < current.durationMs) return false
        if (phaseIndex >= phases.lastIndex) {
            running = false
            return true
        }
        phaseIndex++
        phaseStartedAt = nowMs
        return false
    }

    /**
     * Ghi một mẫu. Bỏ 25 % thời gian đầu của mỗi pha để người dùng kịp đổi tư thế.
     */
    @Synchronized
    fun sample(touchedMask: Int, touchEvents: Int, releaseEvents: Int, nowMs: Long) {
        val current = phase ?: return
        if (!running) return
        if (elapsed(nowMs) < current.durationMs / 4) return
        sampleCount++
        for (finger in PinchFinger.ALL) {
            val detected = touchedMask and finger.bit != 0
            val expected = current.target == finger
            val c = counters.getValue(finger)
            when {
                expected && detected -> c.tp++
                expected && !detected -> c.fn++
                !expected && detected -> c.fp++
                else -> c.tn++
            }
            if (touchEvents and finger.bit != 0) c.touchEvents++
            if (releaseEvents and finger.bit != 0) c.releaseEvents++
        }
    }

    @Synchronized
    fun report(): Report = Report(
        perFinger = counters.mapValues { (finger, c) ->
            FingerScore(
                finger = finger,
                truePositive = c.tp,
                falsePositive = c.fp,
                falseNegative = c.fn,
                trueNegative = c.tn,
                touchEvents = c.touchEvents,
                releaseEvents = c.releaseEvents
            )
        },
        samples = sampleCount,
        durationMs = 0L
    )

    companion object {
        /**
         * Kịch bản 6 pha × 4 s = 24 s. "Xoè" ở đầu và cuối để bắt cả false positive lúc nghỉ.
         */
        fun defaultPhases(): List<Phase> = listOf(
            Phase("Xoè tay", "Duỗi thẳng 5 ngón, không chạm", null, 4_000),
            Phase("Chạm trỏ", "Ngón cái chạm đầu ngón trỏ, giữ 2–3 s", PinchFinger.INDEX, 4_000),
            Phase("Chạm giữa", "Ngón cái chạm đầu ngón giữa", PinchFinger.MIDDLE, 4_000),
            Phase("Chạm áp út", "Ngón cái chạm đầu ngón áp út", PinchFinger.RING, 4_000),
            Phase("Chạm út", "Ngón cái chạm đầu ngón út", PinchFinger.PINKY, 4_000),
            Phase("Xoè tay", "Thả lỏng, duỗi thẳng 5 ngón", null, 4_000)
        )
    }
}
