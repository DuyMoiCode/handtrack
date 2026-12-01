package vn.duymoicode.handtrack.ar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Trạng thái thao tác kéo — chỉ lớp AR đọc, nên không làm recompose camera. */
enum class DragStatus { IDLE, PINCH_CANDIDATE, DRAGGING, RELEASING }

/** Một thẻ AR đang hiển thị: vị trí trên màn hình + nội dung người dùng đặt. */
data class ARCardState(
    val id: Int,
    val rect: FrameRect,
    val card: ARCard = ARCard(id)
)

/**
 * Toàn bộ sân khấu AR: danh sách thẻ, vùng dùng được, trạng thái kéo và điểm chạm.
 *
 * Chỉ những thành phần đọc các state này mới recompose (lớp AR), camera preview và lớp xương
 * là View riêng nên không bị ảnh hưởng.
 *
 * Mọi thay đổi vị trí đều đi qua [FrameRect.centredAt] nên **không thẻ nào ra khỏi màn hình**.
 */
class ARSceneState {

    var cards by mutableStateOf<List<ARCardState>>(emptyList())
        private set

    var bounds by mutableStateOf(FrameRect(0f, 0f, 0f, 0f))
        private set

    var viewWidth: Float = 0f
        private set
    var viewHeight: Float = 0f
        private set

    var status by mutableStateOf(DragStatus.IDLE)
        private set
    var activeId by mutableStateOf<Int?>(null)
        private set
    var pinchPoint by mutableStateOf<Pair<Float, Float>?>(null)
        private set
    var insideZone by mutableStateOf(false)
        private set
    var pinchDistance by mutableStateOf(0f)
        private set
    var pinchRatio by mutableStateOf(0f)
        private set

    private var nextId = 1
    private var initialized = false

    /** Kích thước vùng vẽ (lần đầu hoặc khi xoay máy). */
    fun updateBounds(viewWidth: Float, viewHeight: Float, margin: Float = 12f) {
        if (viewWidth <= 0f || viewHeight <= 0f) return
        this.viewWidth = viewWidth
        this.viewHeight = viewHeight
        val previous = bounds
        val newBounds = FrameRect(margin, margin, viewWidth - margin, viewHeight - margin)
        bounds = newBounds

        if (!initialized) {
            // Mặc định KHÔNG có thẻ nào; người dùng tự thêm bằng "Thêm thẻ".
            initialized = true
            return
        }
        if (cards.isEmpty()) return
        // xoay máy: giữ vị trí TƯƠNG ĐỐI rồi ép lại, đổi cả kích thước thẻ theo khung mới
        cards = cards.map { state ->
            val relX = if (previous.width > 0f) (state.rect.centerX - previous.left) / previous.width else 0.5f
            val relY = if (previous.height > 0f) (state.rect.centerY - previous.top) / previous.height else 0.5f
            val (width, height) = sizeFor(state.card)
            val resized = FrameRect(0f, 0f, width, height).centredAt(
                newBounds.left + relX * newBounds.width,
                newBounds.top + relY * newBounds.height,
                newBounds
            )
            state.copy(rect = resized)
        }
    }

    /** Thêm thẻ mới (so le xuống dưới-phải). Trả về id, hoặc null nếu đã đủ [ARScene.MAX_CARDS]. */
    fun addCard(): Int? {
        if (!ARScene.canAdd(cards.size) || bounds.width <= 0f) return null
        val (w, h) = sizeFor(null)
        val rect = ARScene.placeNew(w, h, bounds, cards.size)
        val id = nextId++
        cards = cards + ARCardState(id, rect)
        return id
    }

    /** Xoá thẻ. Luôn giữ lại ít nhất một thẻ để màn hình không trống. */
    fun removeCard(id: Int): Boolean {
        if (cards.isEmpty()) return false
        val filtered = cards.filterNot { it.id == id }
        if (filtered.size == cards.size) return false
        cards = filtered
        if (activeId == id) {
            activeId = null
            status = DragStatus.IDLE
        }
        return true
    }

    fun cardAt(id: Int): ARCardState? = cards.firstOrNull { it.id == id }

    /**
     * Đặt nội dung cho thẻ **và cho khung thẻ khớp tỉ lệ ảnh/video** ([aspect] đọc từ [MediaProbe]).
     *
     * Giữ nguyên tâm thẻ, chỉ đổi kích thước; [FrameRect.centredAt] lo việc ép thẻ nằm trong màn hình.
     */
    fun setContent(id: Int, uri: String?, media: CardMedia, aspect: Float = 0f) {
        cards = cards.map { state ->
            if (state.id != id) {
                state
            } else {
                val card = state.card.copy(uri = uri, media = media, aspect = aspect)
                val (w, h) = sizeFor(card)
                state.copy(
                    card = card,
                    rect = FrameRect(0f, 0f, w, h).centredAt(state.rect.centerX, state.rect.centerY, bounds)
                )
            }
        }
    }

    /** Đưa vị trí các thẻ về giữa màn hình (nút "xếp lại"). */
    fun resetLayout() {
        if (bounds.width <= 0f) return
        cards = cards.mapIndexed { index, state ->
            val (w, h) = sizeFor(state.card)
            state.copy(rect = ARScene.placeNew(w, h, bounds, index))
        }
    }

    fun rects(): List<FrameRect> = cards.map { it.rect }

    /** Áp kết quả một lần cập nhật kéo: cập nhật trạng thái và dời đúng thẻ đang kéo. */
    fun applyDrag(update: DragUpdate, cardId: Int?) {
        status = update.status
        pinchPoint = update.pinchPoint
        insideZone = update.insideZone
        pinchDistance = update.distancePx
        pinchRatio = update.distanceRatio
        activeId = if (update.status == DragStatus.DRAGGING) cardId else update.cardId
        val newRect = update.newRect
        if (newRect != null && cardId != null) {
            cards = cards.map { state -> if (state.id == cardId) state.copy(rect = newRect) else state }
        }
    }

    fun clearInteraction() {
        status = DragStatus.IDLE
        activeId = null
        pinchPoint = null
        insideZone = false
    }

    /** Khung thẻ luôn **16:9** (xem [ARScene.frameSize]); ảnh/video được cắt cho vừa khung. */
    private fun sizeFor(card: ARCard?): Pair<Float, Float> = ARScene.frameSize(bounds)
}
