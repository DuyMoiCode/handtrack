package vn.duymoicode.handtrack.model

/** Bên bàn tay theo giải phẫu (không phải bên trên ảnh). */
enum class HandSide(val label: String) {
    LEFT("Left"),
    RIGHT("Right"),
    UNKNOWN("?")
}

/** Một khớp: toạ độ chuẩn hoá 0..1 trong ảnh đã xoay thẳng, chưa lật gương. */
data class Landmark(val x: Float, val y: Float, val z: Float)

/** 21 landmarks của một bàn tay. */
data class TrackedHand(
    val side: HandSide,
    val score: Float,
    val landmarks: List<Landmark>,
    /** 21 × 3 toạ độ 3D thật (mét) của cùng khung; rỗng nếu model không trả. */
    val worldPoints: FloatArray = FloatArray(0)
)

/** Một khung kết quả nhận diện, kèm kích thước ảnh đưa vào model (đã xoay thẳng). */
data class HandFrame(
    val hands: List<TrackedHand>,
    val imageWidth: Int,
    val imageHeight: Int,
    val mirrored: Boolean,
    val timestampMs: Long,
    val latencyMs: Long,
    /** Lúc camera giao khung (uptimeMillis) — dùng để đo độ trễ đầu-cuối tới lúc vẽ xong. */
    val captureMs: Long = 0L,
    /** Số khớp bị giữ ở vị trí cũ vì bước nhảy không hợp lý (chẩn đoán độ chính xác). */
    val heldLandmarks: Int = 0,
    /** Preview đang bị lật dọc (scaleY = −1) → overlay phải lật y hệt. */
    val flippedY: Boolean = false,
    /** Xoay thêm hệ toạ độ overlay (0..3 phần tư) để khớp preview trên ROM lạ. */
    val orientation: Int = 0
)

/**
 * Cấu trúc bàn tay 21 điểm chuẩn của MediaPipe.
 *
 * 0 cổ tay · 1-4 ngón cái · 5-8 trỏ · 9-12 giữa · 13-16 áp út · 17-20 út
 */
object HandModel {

    const val LANDMARK_COUNT = 21
    const val WRIST = 0

    /** Đầu 5 ngón — nơi đặt marker màu. */
    const val THUMB_TIP = 4
    const val INDEX_TIP = 8
    const val MIDDLE_TIP = 12
    const val RING_TIP = 16
    const val PINKY_TIP = 20

    val TIP_INDICES = intArrayOf(THUMB_TIP, INDEX_TIP, MIDDLE_TIP, RING_TIP, PINKY_TIP)

    /** Xương nối các khớp — đúng danh sách HAND_CONNECTIONS chính thức của MediaPipe. */
    val CONNECTIONS: Array<IntArray> = arrayOf(
        // ngón cái
        intArrayOf(0, 1), intArrayOf(1, 2), intArrayOf(2, 3), intArrayOf(3, 4),
        // ngón trỏ
        intArrayOf(0, 5), intArrayOf(5, 6), intArrayOf(6, 7), intArrayOf(7, 8),
        // ngón giữa
        intArrayOf(5, 9), intArrayOf(9, 10), intArrayOf(10, 11), intArrayOf(11, 12),
        // ngón áp út
        intArrayOf(9, 13), intArrayOf(13, 14), intArrayOf(14, 15), intArrayOf(15, 16),
        // ngón út
        intArrayOf(13, 17), intArrayOf(17, 18), intArrayOf(18, 19), intArrayOf(19, 20),
        // cung lòng bàn tay
        intArrayOf(0, 17)
    )

    fun isTip(index: Int): Boolean = index == THUMB_TIP || index == INDEX_TIP ||
        index == MIDDLE_TIP || index == RING_TIP || index == PINKY_TIP

    /** Tên ngón của một đầu ngón (dùng cho nhãn/ghi chú). */
    fun fingerName(tipIndex: Int): String = when (tipIndex) {
        THUMB_TIP -> "Thumb"
        INDEX_TIP -> "Index"
        MIDDLE_TIP -> "Middle"
        RING_TIP -> "Ring"
        PINKY_TIP -> "Pinky"
        else -> "?"
    }
}

/** Màu marker từng đầu ngón (ARGB). */
object TipPalette {
    const val THUMB = 0xFFFF3B30.toInt()   // đỏ
    const val INDEX = 0xFF00E5FF.toInt()   // cyan
    const val MIDDLE = 0xFFFFD400.toInt()  // vàng
    const val RING = 0xFFB14BFF.toInt()    // tím
    const val PINKY = 0xFFFF6FB5.toInt()   // hồng

    fun colorOf(tipIndex: Int): Int = when (tipIndex) {
        HandModel.THUMB_TIP -> THUMB
        HandModel.INDEX_TIP -> INDEX
        HandModel.MIDDLE_TIP -> MIDDLE
        HandModel.RING_TIP -> RING
        HandModel.PINKY_TIP -> PINKY
        else -> 0xFFFFFFFF.toInt()
    }
}
