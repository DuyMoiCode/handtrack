package vn.duymoicode.handtrack.gesture

import kotlin.math.max

/**
 * Hiệu chỉnh cá nhân hoá, chạy **hoàn toàn trên máy** (không gửi ảnh, không dùng mạng).
 *
 * Quy trình: 5 tư thế, mỗi tư thế 0,5 s chuẩn bị + 2 s thu mẫu. Mỗi khung ghi lại **điểm tin cậy**
 * của từng ngón (đầu ra của [TouchFusion]), nên hiệu chỉnh học đúng cái mà bộ phát hiện dùng —
 * không cần lưu ảnh, không cần lưu landmark thô.
 *
 * Vì sao dùng thống kê bền vững (trung vị, p05, p95) chứ không lấy trung bình: vài khung bị lỗi
 * landmark (ngón khuất, tay lắc) sẽ kéo lệch trung bình; percentile bỏ qua đuôi nhiễu.
 *
 * **Không bao giờ báo "hiệu chỉnh thành công" khi hai phân bố chồng nhau**: nếu điểm của tư thế
 * KHÔNG chạm không tách được khỏi tư thế CHẠM (khoảng tách < [MIN_SEPARATION]) thì ngón đó bị
 * đánh dấu `accepted = false` và **giữ ngưỡng mặc định**.
 */
class TouchCalibration(
    private val settleMs: Long = 500L,
    private val collectMs: Long = 2_000L
) {

    enum class Pose(val label: String, val hint: String, val target: PinchFinger?) {
        OPEN("Xoè bàn tay", "Duỗi thẳng 5 ngón, không chạm gì", null),
        TOUCH_INDEX("Chạm ngón trỏ", "Đầu ngón cái chạm đầu ngón trỏ", PinchFinger.INDEX),
        TOUCH_MIDDLE("Chạm ngón giữa", "Đầu ngón cái chạm đầu ngón giữa", PinchFinger.MIDDLE),
        TOUCH_RING("Chạm ngón áp út", "Đầu ngón cái chạm đầu ngón áp út", PinchFinger.RING),
        TOUCH_PINKY("Chạm ngón út", "Đầu ngón cái chạm đầu ngón út", PinchFinger.PINKY);

        companion object {
            val ORDER = entries.toTypedArray()
        }
    }

    data class FingerCalibration(
        val finger: PinchFinger,
        val accepted: Boolean,
        val quality: Float,
        val enterScore: Float,
        val releaseScore: Float,
        val negatives: Int,
        val positives: Int,
        val negativeMedian: Float,
        val positiveMedian: Float,
        /** p05(điểm lúc chạm) − p95(điểm lúc không chạm); > 0 mới tách được. */
        val separation: Float,
        /** Ngón khác cũng cho điểm cao trong tư thế chạm ngón này → dễ nhầm. */
        val confusedWith: List<PinchFinger>
    )

    data class Report(
        val perFinger: Map<PinchFinger, FingerCalibration>,
        val thresholds: TouchThresholds,
        val notes: List<String>
    ) {
        val acceptedCount: Int get() = perFinger.count { it.value.accepted }
        val overallQuality: Float
            get() = if (perFinger.isEmpty()) 0f else perFinger.values.map { it.quality }.average().toFloat()
        val successful: Boolean get() = acceptedCount == PinchFinger.ALL.size
    }

    private val samples = HashMap<Pair<Pose, PinchFinger>, MutableList<Float>>()
    private var poseIndex = -1
    private var poseStartedAt = 0L
    private var running = false

    val isRunning: Boolean get() = running
    val pose: Pose? get() = Pose.ORDER.getOrNull(poseIndex)
    val poseCount: Int get() = Pose.ORDER.size

    @Synchronized
    fun start(nowMs: Long) {
        samples.clear()
        poseIndex = 0
        poseStartedAt = nowMs
        running = true
    }

    fun elapsed(nowMs: Long): Long = nowMs - poseStartedAt

    /** Đã chạy hết tư thế cuối và hết thời gian thu hay chưa. */
    fun isFinished(nowMs: Long): Boolean =
        running && poseIndex >= Pose.ORDER.lastIndex && elapsed(nowMs) >= settleMs + collectMs

    /** Người dùng huỷ giữa chừng. */
    @Synchronized
    fun cancel() {
        running = false
        samples.clear()
    }

    /** Đang trong cửa sổ thu mẫu (sau thời gian chuẩn bị). */
    fun collecting(nowMs: Long): Boolean = running && elapsed(nowMs) >= settleMs

    fun progress(nowMs: Long): Float {
        if (!running) return 0f
        val inPose = (elapsed(nowMs).toFloat() / (settleMs + collectMs)).coerceIn(0f, 1f)
        return (poseIndex + inPose) / Pose.ORDER.size
    }

    /** Chuyển tư thế nếu đã hết thời gian; trả về true khi vừa chuyển. */
    @Synchronized
    fun advanceIfDue(nowMs: Long): Boolean {
        if (!running) return false
        if (elapsed(nowMs) < settleMs + collectMs) return false
        if (poseIndex >= Pose.ORDER.lastIndex) return false
        poseIndex++
        poseStartedAt = nowMs
        return true
    }

    /** Ghi điểm của mọi ngón trong khung này vào tư thế hiện tại (chỉ khi đang thu). */
    @Synchronized
    fun sample(scores: Map<PinchFinger, Float>, nowMs: Long) {
        val current = pose ?: return
        if (!running || !collecting(nowMs)) return
        for ((finger, score) in scores) {
            if (!score.isFinite()) continue
            samples.getOrPut(current to finger) { ArrayList() }.add(score)
        }
    }

    @Synchronized
    fun finish(): Report {
        running = false
        val negatives = HashMap<PinchFinger, FloatArray>()
        for (finger in PinchFinger.ALL) {
            negatives[finger] = samples[Pose.OPEN to finger]?.toFloatArray() ?: FloatArray(0)
        }

        val notes = ArrayList<String>()
        val perFinger = LinkedHashMap<PinchFinger, FingerCalibration>()
        val thresholds = HashMap<PinchFinger, FingerThresholds>()

        for (finger in PinchFinger.ALL) {
            val poseFor = Pose.ORDER.first { it.target == finger }
            val positives = samples[poseFor to finger]?.toFloatArray() ?: FloatArray(0)
            val neg = negatives.getValue(finger)

            if (neg.size < MIN_SAMPLES || positives.size < MIN_SAMPLES) {
                notes += "${finger.label}: không đủ mẫu (${neg.size} âm / ${positives.size} dương)"
                perFinger[finger] = rejected(finger, neg.size, positives.size)
                continue
            }

            // Điểm CAO = đang chạm, nên phân bố "dương" phải NẰM TRÊN phân bố "âm".
            val p95Neg = percentile(neg, 0.95f)
            val p05Pos = percentile(positives, 0.05f)
            val separation = p05Pos - p95Neg
            val quality = ((separation - MIN_SEPARATION) / GOOD_SEPARATION).coerceIn(0f, 1f)
            val accepted = separation >= MIN_SEPARATION

            // Ngón khác có cho điểm cao trong tư thế chạm ngón này không?
            val confused = PinchFinger.ALL.filter { other ->
                other != finger && (samples[poseFor to other]?.toFloatArray()?.let { percentile(it, 0.95f) }
                    ?: 0f) > DEFAULT_ENTER
            }
            if (confused.isNotEmpty()) {
                notes += "${finger.label}: dễ nhầm với ${confused.joinToString(", ") { it.label }}"
            }

            if (!accepted) {
                notes += "${finger.label}: hai phân bố chồng nhau (tách ${
                    String.format(java.util.Locale.US, "%.2f", separation)
                }) → giữ ngưỡng mặc định"
                perFinger[finger] = FingerCalibration(
                    finger = finger,
                    accepted = false,
                    quality = 0f,
                    enterScore = FingerThresholds.DEFAULT_ENTER,
                    releaseScore = FingerThresholds.DEFAULT_RELEASE,
                    negatives = neg.size,
                    positives = positives.size,
                    negativeMedian = percentile(neg, 0.5f),
                    positiveMedian = percentile(positives, 0.5f),
                    separation = separation,
                    confusedWith = confused
                )
                continue
            }

            val enter = ((p95Neg + p05Pos) / 2f).coerceIn(0.30f, 0.92f)
            // Ngưỡng ra phải thấp hơn ngưỡng vào (vùng trễ) nhưng vẫn trên đuôi nhiễu của
            // tư thế không chạm, để run tay không bị tính là "vẫn đang giữ".
            val release = max(p95Neg + 0.02f, enter - RELEASE_GAP).coerceAtMost(enter - 0.05f)
            thresholds[finger] = FingerThresholds(
                enterScore = enter,
                releaseScore = release,
                approachScore = (release * 0.75f).coerceIn(0.10f, release),
                quality = quality,
                calibrated = true
            )
            perFinger[finger] = FingerCalibration(
                finger = finger,
                accepted = true,
                quality = quality,
                enterScore = enter,
                releaseScore = release,
                negatives = neg.size,
                positives = positives.size,
                negativeMedian = percentile(neg, 0.5f),
                positiveMedian = percentile(positives, 0.5f),
                separation = separation,
                confusedWith = confused
            )
        }

        if (perFinger.values.none { it.accepted }) {
            notes += "Không ngón nào đủ tách biệt — giữ toàn bộ ngưỡng mặc định"
        }
        return Report(
            perFinger = perFinger,
            thresholds = TouchThresholds(perFinger = thresholds),
            notes = notes
        )
    }

    private fun rejected(finger: PinchFinger, negatives: Int, positives: Int) = FingerCalibration(
        finger = finger,
        accepted = false,
        quality = 0f,
        enterScore = FingerThresholds.DEFAULT_ENTER,
        releaseScore = FingerThresholds.DEFAULT_RELEASE,
        negatives = negatives,
        positives = positives,
        negativeMedian = 0f,
        positiveMedian = 0f,
        separation = 0f,
        confusedWith = emptyList()
    )

    companion object {
        const val MIN_SAMPLES = 15
        /** Khoảng tách tối thiểu giữa p95 dương và p05 âm để coi là hiệu chỉnh được. */
        const val MIN_SEPARATION = 0.12f
        /** Khoảng tách để đạt chất lượng 100 %. */
        const val GOOD_SEPARATION = 0.40f
        const val RELEASE_GAP = 0.20f
        private val DEFAULT_ENTER = FingerThresholds.DEFAULT_ENTER

        /** Percentile trên mảng đã sắp xếp; nội suy tuyến tính. */
        fun percentile(values: FloatArray, fraction: Float): Float {
            if (values.isEmpty()) return 0f
            val sorted = values.clone()
            sorted.sort()
            if (sorted.size == 1) return sorted[0]
            val position = fraction.coerceIn(0f, 1f) * (sorted.size - 1)
            val low = position.toInt()
            val high = (low + 1).coerceAtMost(sorted.size - 1)
            val weight = position - low
            return sorted[low] * (1f - weight) + sorted[high] * weight
        }
    }
}
