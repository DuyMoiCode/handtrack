package vn.duymoicode.handtrack.gesture

/**
 * Ngưỡng của bộ phát hiện chạm — **một nguồn duy nhất**, dùng cho cả logic, giao diện và log.
 *
 * Bản trước hiển thị "vùng trễ 0,45–0,75" trong khi logic dùng 0,45/0,60: đó là lỗi tài liệu do
 * ngưỡng vào của 3D bị ghép với ngưỡng ra của 2D. Từ bản này, giao diện **đọc đúng các hằng số
 * đang chạy**, không viết lại bằng tay.
 *
 * Ý nghĩa các ngưỡng điểm (0..1):
 * - [approachScore]  bắt đầu coi là đang đưa ngón cái tới
 * - [enterScore]     đủ tin để tính là chạm (phải giữ [candidateDwellMs])
 * - [releaseScore]   rời hẳn (phải giữ [releaseDwellMs]) — luôn nhỏ hơn [enterScore] để có vùng trễ
 */
data class FingerThresholds(
    /** điểm để coi là chạm */
    val enterScore: Float = DEFAULT_ENTER,
    /** điểm để coi là rời */
    val releaseScore: Float = DEFAULT_RELEASE,
    /** điểm bắt đầu "đang đưa tới" */
    val approachScore: Float = DEFAULT_APPROACH,
    /** khoảng cách (đơn vị bề rộng lòng bàn tay) ứng với điểm 1.0 */
    val rNear: Float = DEFAULT_R_NEAR,
    /** khoảng cách ứng với điểm 0.0 */
    val rFar: Float = DEFAULT_R_FAR,
    /** 0..1 — chất lượng hiệu chỉnh; 0 = đang dùng mặc định */
    val quality: Float = 0f,
    /** true nếu bộ ngưỡng này đến từ hiệu chỉnh cá nhân */
    val calibrated: Boolean = false
) {
    init {
        require(enterScore > releaseScore) { "ngưỡng vào phải lớn hơn ngưỡng ra" }
        require(rFar > rNear) { "rFar phải lớn hơn rNear" }
    }

    /** Vùng trễ để hiển thị — luôn lấy từ chính hai ngưỡng đang chạy. */
    val hysteresis: String get() = String.format(java.util.Locale.US, "%.2f–%.2f", releaseScore, enterScore)

    companion object {
        // Đo trên 10 ảnh bàn tay xoè: r2 nhỏ nhất 1,02 · r3 nhỏ nhất 1,08 → đặt "xa" ở 0,95.
        const val DEFAULT_R_NEAR = 0.25f
        const val DEFAULT_R_FAR = 0.95f
        const val DEFAULT_ENTER = 0.62f
        const val DEFAULT_RELEASE = 0.38f
        const val DEFAULT_APPROACH = 0.30f
    }
}

/**
 * Bộ ngưỡng đầy đủ: mặc định dùng chung + ghi đè riêng cho từng ngón sau hiệu chỉnh.
 */
data class TouchThresholds(
    val fallback: FingerThresholds = FingerThresholds(),
    val perFinger: Map<PinchFinger, FingerThresholds> = emptyMap(),
    /**
     * Độ với tối thiểu của ngón cái (chia bề rộng lòng bàn tay). Đo thật trên tay xoè: nhỏ nhất
     * 1,56. Dưới 1,25 nghĩa là model đang gán đầu ngón cái nằm trong lòng bàn tay → dữ liệu rác,
     * phải khoá nhận thao tác thay vì báo chạm loạn.
     */
    val minThumbReach: Float = 1.25f,
    /** phải giữ điểm cao bao lâu mới chốt chạm */
    val candidateDwellMs: Long = 40L,
    /** phải giữ điểm thấp bao lâu mới chốt rời */
    val releaseDwellMs: Long = 80L,
    /** mất tay ngắn hơn mức này thì giữ nguyên trạng thái (không phát rời) */
    val handLossGraceMs: Long = 250L
) {
    fun of(finger: PinchFinger): FingerThresholds = perFinger[finger] ?: fallback

    /** Số ngón đã được hiệu chỉnh đạt chuẩn. */
    val calibratedCount: Int get() = perFinger.count { it.value.calibrated }
}
