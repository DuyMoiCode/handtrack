package vn.duymoicode.handtrack.ar

import kotlin.math.hypot
import kotlin.math.min

/** Kết quả một lần cập nhật, đủ để giao diện vẽ và để ghi log. */
data class DragUpdate(
    val status: DragStatus = DragStatus.IDLE,
    val newRect: FrameRect? = null,
    val pinchPoint: Pair<Float, Float>? = null,
    val insideZone: Boolean = false,
    val distancePx: Float = 0f,
    val distanceRatio: Float = 0f,
    val stable: Boolean = false,
    val started: Boolean = false,
    val ended: Boolean = false,
    val cancelled: Boolean = false,
    /** Kéo quá ngắn/không di chuyển → coi là kích hoạt nhầm, để đếm và ghi log. */
    val falseActivation: Boolean = false,
    /** Thẻ đang bị kéo (null khi không kéo thẻ nào). */
    val cardId: Int? = null
)

/**
 * Máy trạng thái kéo khung AR bằng thao tác chạm ngón cái – ngón trỏ.
 *
 * ```
 * IDLE ──chạm + trung điểm NẰM TRONG 1/3 dưới──► PINCH_CANDIDATE ──ổn định đủ lâu──► DRAGGING
 *  ▲                                                  │                              │
 *  └────────── hết hoạt ảnh nhả ◄── RELEASING ◄────────┴──── nhả chạm / mất tay ──────┘
 * ```
 *
 * Nguyên tắc quan trọng:
 * - **Chỉ kiểm tra vùng kích hoạt một lần**, tại thời điểm bắt đầu. Đã kéo thì kéo được khắp
 *   màn hình; rời khỏi 1/3 dưới không làm mất kéo.
 * - **Không nhảy khung**: lúc bắt đầu lưu `grabOffset = tâm khung − điểm chạm`; khi mất dấu tay
 *   rồi có lại, **neo lại** offset theo vị trí mới nên khung đứng yên thay vì nhảy theo tay.
 * - **Không kích hoạt lặp**: chỉ phát `started` ở cạnh lên của DRAGGING, và phải nhả hẳn rồi mới
 *   kích hoạt lần nữa.
 * - Chỉ dùng **ngón cái (4) và ngón trỏ (8)**; ngón giữa/áp út/út không tham gia.
 */
class DragInteractionController(
    var config: Config = Config()
) {

    data class Config(
        /** tỉ lệ khoảng cách 2 đầu ngón / bề rộng lòng bàn tay để coi là bắt đầu chạm. */
        val enterRatio: Float = 0.32f,
        /** ngưỡng nhả — lớn hơn ngưỡng vào để không rung. */
        val releaseRatio: Float = 0.55f,
        /** số khung hợp lệ liên tiếp tối thiểu trong vùng kéo. */
        val confirmFrames: Int = 2,
        /** thời gian tối thiểu giữ chạm trước khi kéo (ms). */
        val candidateMs: Long = 90L,
        /** mất dấu tay ngắn hơn mức này thì giữ nguyên trạng thái kéo. */
        val graceMs: Long = 180L,
        /** hiệu ứng nhả trước khi về IDLE (ms). */
        val releaseMs: Long = 200L,
        /** hệ số làm mượt khi gần như đứng yên (nhỏ = mượt hơn). */
        val smoothingSlow: Float = 0.28f,
        /** hệ số làm mượt khi tay di chuyển nhanh (lớn = bám sát hơn). */
        val smoothingFast: Float = 0.85f,
        /** tốc độ (px/khung) để đạt hệ số làm mượt lớn nhất. */
        val speedForFullAlpha: Float = 55f,
        /** dao động (px/khung) mà trên mức này coi là không ổn định. */
        val jitterLimitPx: Float = 26f,
        /** kéo ngắn hơn mức này + gần như không di chuyển → tính là kích hoạt nhầm. */
        val minRealDragMs: Long = 250L,
        val minRealDragPx: Float = 8f
    )

    var status: DragStatus = DragStatus.IDLE
        private set

    /** Số lần kéo thật đã bắt đầu. */
    var starts: Int = 0
        private set

    /** Số lần kích hoạt nhầm (kéo quá ngắn) — dùng để chỉnh ngưỡng. */
    var falseActivations: Int = 0
        private set

    private var stateSince = 0L
    private var candidateFrames = 0
    private var pinching = false
    private var grabOffsetX = 0f
    private var grabOffsetY = 0f
    private var smoothedX = 0f
    private var smoothedY = 0f
    private var hasSmoothed = false
    private var dragStartedAt = 0L
    private var dragStartCenterX = 0f
    private var dragStartCenterY = 0f
    private var lastCenterX = 0f
    private var lastCenterY = 0f
    private var lostSince = 0L
    private val history = ArrayDeque<Pair<Float, Float>>()

    fun reset() {
        status = DragStatus.IDLE
        stateSince = 0L
        candidateFrames = 0
        pinching = false
        hasSmoothed = false
        lostSince = 0L
        history.clear()
    }

    fun update(
        sample: DragCoordinateMapper.PinchSample?,
        nowMs: Long,
        rect: FrameRect,
        bounds: FrameRect
    ): DragUpdate {
        // ---- mất dấu tay
        if (sample == null) {
            if (status == DragStatus.DRAGGING || status == DragStatus.PINCH_CANDIDATE) {
                if (lostSince == 0L) lostSince = nowMs
                if (nowMs - lostSince <= config.graceMs) {
                    // giữ nguyên: một hai khung rơi không được làm rơi khung AR
                    return DragUpdate(
                        status = status,
                        insideZone = rect.allowsDragAt(smoothedX, smoothedY)
                    )
                }
                val wasDragging = status == DragStatus.DRAGGING
                val falseActivation = wasDragging && isFalseActivation(nowMs)
                status = DragStatus.RELEASING
                stateSince = nowMs
                lostSince = 0L
                candidateFrames = 0
                return DragUpdate(
                    status = status,
                    ended = wasDragging,
                    cancelled = wasDragging,
                    falseActivation = falseActivation
                )
            }
            if (status == DragStatus.RELEASING) {
                if (nowMs - stateSince >= config.releaseMs) {
                    status = DragStatus.IDLE
                }
                return DragUpdate(status = status)
            }
            return DragUpdate(status = DragStatus.IDLE)
        }

        // ---- có mẫu: cập nhật trạng thái chạm (trễ Schmitt)
        val wasPinching = pinching
        pinching = if (pinching) sample.distanceRatio < config.releaseRatio else sample.distanceRatio < config.enterRatio

        val stability = stabilityOf(sample.midpointX, sample.midpointY)
        val smooth = smooth(sample.midpointX, sample.midpointY)
        val insideZone = rect.allowsDragAt(smooth.first, smooth.second)

        // Có lại dấu tay sau khi mất: neo lại để khung KHÔNG nhảy
        if (lostSince != 0L) {
            lostSince = 0L
            if (status == DragStatus.DRAGGING) {
                grabOffsetX = rect.centerX - smooth.first
                grabOffsetY = rect.centerY - smooth.second
            }
        }

        var started = false
        var endedNow = false
        var falseActivation = false
        var newRect: FrameRect? = null

        when (status) {
            DragStatus.IDLE -> {
                // Chỉ vào ứng viên khi trung điểm NẰM TRONG 1/3 dưới của khung.
                // Chạm ngoài vùng thì không làm gì cả (và không nhấp nháy trạng thái).
                if (pinching && insideZone) {
                    status = DragStatus.PINCH_CANDIDATE
                    stateSince = nowMs
                    candidateFrames = 1
                }
            }

            DragStatus.PINCH_CANDIDATE -> {
                if (!pinching) {
                    status = DragStatus.IDLE
                    candidateFrames = 0
                } else if (insideZone) {
                    candidateFrames++
                    val ready = candidateFrames >= config.confirmFrames &&
                        nowMs - stateSince >= config.candidateMs &&
                        stability >= MIN_STABILITY
                    if (ready) {
                        status = DragStatus.DRAGGING
                        stateSince = nowMs
                        dragStartedAt = nowMs
                        dragStartCenterX = rect.centerX
                        dragStartCenterY = rect.centerY
                        // giữ đúng điểm đang chạm, không nhảy về tâm
                        grabOffsetX = rect.centerX - smooth.first
                        grabOffsetY = rect.centerY - smooth.second
                        lastCenterX = rect.centerX
                        lastCenterY = rect.centerY
                        starts++
                        started = true
                        // khung KHÔNG dời ở khung đầu tiên — nhờ grabOffset nên vị trí giữ nguyên
                        newRect = rect
                    }
                } else {
                    // trượt ra khỏi vùng trước khi đủ điều kiện → huỷ, không kéo
                    status = DragStatus.IDLE
                    candidateFrames = 0
                }
            }

            DragStatus.DRAGGING -> {
                if (!pinching) {
                    endedNow = true
                    falseActivation = isFalseActivation(nowMs)
                    status = DragStatus.RELEASING
                    stateSince = nowMs
                } else {
                    val moved = rect.centredAt(
                        smooth.first + grabOffsetX,
                        smooth.second + grabOffsetY,
                        bounds
                    )
                    lastCenterX = moved.centerX
                    lastCenterY = moved.centerY
                    newRect = moved
                }
            }

            DragStatus.RELEASING -> {
                if (nowMs - stateSince >= config.releaseMs) {
                    status = DragStatus.IDLE
                }
            }
        }

        return DragUpdate(
            status = status,
            newRect = newRect,
            pinchPoint = smooth,
            insideZone = insideZone,
            distancePx = sample.distancePx,
            distanceRatio = sample.distanceRatio,
            stable = stability >= MIN_STABILITY,
            started = started,
            ended = endedNow,
            falseActivation = falseActivation
        )
    }

    /** Quãng đường khung đã đi từ lúc bắt đầu kéo (chẩn đoán). */
    val lastMovedPx: Float
        get() = hypot(
            (lastCenterX - dragStartCenterX).toDouble(),
            (lastCenterY - dragStartCenterY).toDouble()
        ).toFloat()

    /**
     * Kéo quá ngắn và gần như không di chuyển ⇒ gần như chắc chắn là kích hoạt nhầm.
     * Đếm lại để người dùng thấy mà chỉnh ngưỡng, không âm thầm bỏ qua.
     */
    private fun isFalseActivation(nowMs: Long): Boolean {
        if (nowMs - dragStartedAt >= config.minRealDragMs) return false
        if (lastMovedPx >= config.minRealDragPx) return false
        falseActivations++
        return true
    }

    /** Làm mượt thích nghi: đứng yên thì mượt mạnh, đi nhanh thì gần như không lọc. */
    private fun smooth(x: Float, y: Float): Pair<Float, Float> {
        if (!hasSmoothed) {
            smoothedX = x
            smoothedY = y
            hasSmoothed = true
            return x to y
        }
        val speed = hypot((x - smoothedX).toDouble(), (y - smoothedY).toDouble()).toFloat()
        val t = (speed / config.speedForFullAlpha).coerceIn(0f, 1f)
        val alpha = config.smoothingSlow + (config.smoothingFast - config.smoothingSlow) * t
        smoothedX += (x - smoothedX) * alpha
        smoothedY += (y - smoothedY) * alpha
        return smoothedX to smoothedY
    }

    /** Độ ổn định 0..1 từ dao động của trung điểm trong vài khung gần nhất. */
    private fun stabilityOf(x: Float, y: Float): Float {
        var jitter = 0f
        if (history.isNotEmpty()) {
            val last = history.last()
            jitter = hypot((x - last.first).toDouble(), (y - last.second).toDouble()).toFloat()
        }
        history.addLast(x to y)
        while (history.size > JITTER_WINDOW) history.removeFirst()
        return (1f - jitter / config.jitterLimitPx).coerceIn(0f, 1f)
    }

    companion object {
        private const val JITTER_WINDOW = 3
        private const val MIN_STABILITY = 0.25f
        /** Ngưỡng mặc định lấy từ đo thật trên tay: chạm hẳn cho tỉ lệ ~0,10–0,30; ngón xa ≥ 1,0. */
        val DEFAULT = Config()
    }
}
