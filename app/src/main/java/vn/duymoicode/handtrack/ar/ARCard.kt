package vn.duymoicode.handtrack.ar

/** Loại nội dung của một thẻ AR. */
enum class CardMedia { NONE, IMAGE, VIDEO }

/**
 * Nội dung một thẻ: URI do người dùng chọn qua hộp chọn tệp của hệ thống (SAF).
 *
 * Không cần quyền đọc bộ nhớ: quyền đọc được cấp theo từng URI và giữ lại qua các lần mở app
 * (`takePersistableUriPermission`). App vẫn không có quyền mạng.
 */
data class ARCard(
    val id: Int,
    val uri: String? = null,
    val media: CardMedia = CardMedia.NONE,
    /** Tỉ lệ rộng/cao thật của ảnh/video (0 = chưa biết → dùng khung 3:4). */
    val aspect: Float = 0f
) {
    val hasContent: Boolean get() = uri != null && media != CardMedia.NONE
}

/**
 * Tập thẻ AR đang hiển thị + phép tìm thẻ dưới điểm chạm.
 *
 * Thuần Kotlin (không Compose, không Android) để test được: thứ tự chọn thẻ, giới hạn số thẻ,
 * và việc **không** chọn thẻ khi điểm chạm nằm ngoài vùng kéo.
 */
object ARScene {

    const val MAX_CARDS = 4

    /** Thẻ được chọn khi chạm: thẻ **trên cùng** (cuối danh sách) có vùng kéo chứa điểm chạm. */
    fun hitTest(rects: List<FrameRect>, x: Float, y: Float): Int? {
        for (index in rects.indices.reversed()) {
            if (rects[index].allowsDragAt(x, y)) return index
        }
        return null
    }

    /** Thẻ nào chứa điểm (dùng cho chạm để đặt nội dung — chạm cả thẻ, không chỉ 1/3 dưới). */
    fun hitTestCard(rects: List<FrameRect>, x: Float, y: Float): Int? {
        for (index in rects.indices.reversed()) {
            if (rects[index].contains(x, y)) return index
        }
        return null
    }

    fun canAdd(count: Int): Boolean = count < MAX_CARDS

    /**
     * Khung thẻ **luôn 9:16 dọc** — ảnh/video được cắt (center-crop) cho vừa khung này.
     */
    const val ASPECT = 9f / 16f

    /**
     * Kích thước khung thẻ 9:16 (rộng = cao × 9/16), luôn nằm trong màn hình.
     *
     * Chặn theo cả hai chiều: chiều cao tối đa theo hướng màn hình (dọc 42 %, ngang 62 %), bề ngang
     * tối đa 55 % / 32 % — lấy cái nào nhỏ hơn để thẻ không tràn và không bịt camera.
     */
    fun frameSize(bounds: FrameRect): Pair<Float, Float> {
        if (bounds.width <= 0f || bounds.height <= 0f) return 0f to 0f
        val landscape = bounds.width > bounds.height
        val maxHeight = bounds.height * (if (landscape) 0.62f else 0.35f)
        val maxWidth = bounds.width * (if (landscape) 0.32f else 0.46f)
        var height = maxHeight
        var width = height * ASPECT
        if (width > maxWidth) {
            width = maxWidth
            height = width / ASPECT
        }
        return width.coerceAtLeast(90f) to height.coerceAtLeast(160f)
    }

    /**
     * Bề rộng thẻ theo **chiều màn hình**:
     * - màn dọc: chiếm ~52 % bề ngang, chừa chỗ cho bảng số đo ở trên;
     * - màn ngang: màn thấp nên phải tính theo **chiều cao** (~60 %), nếu tính theo bề ngang thì
     *   thẻ chỉ còn ~1/4 màn hình (lỗi thấy trên máy).
     */
    fun cardWidth(bounds: FrameRect): Float {
        if (bounds.width <= 0f || bounds.height <= 0f) return 0f
        val landscape = bounds.width > bounds.height
        val fromWidth = bounds.width * (if (landscape) 0.36f else 0.52f)
        val fromHeight = bounds.height * (if (landscape) 0.60f else 0.32f) * 3f / 4f
        return minOf(fromWidth, fromHeight).coerceAtLeast(120f)
    }

    /** Vị trí cho thẻ mới: so le xuống dưới-phải để không chồng khít thẻ trước. */
    fun placeNew(width: Float, height: Float, bounds: FrameRect, existingCount: Int): FrameRect {
        val base = FrameRect.centred(width, height, bounds)
        val step = minOf(bounds.width, bounds.height) * 0.06f
        val dx = step * existingCount
        val dy = step * existingCount
        return base.centredAt(base.centerX + dx, base.centerY + dy, bounds)
    }
}
