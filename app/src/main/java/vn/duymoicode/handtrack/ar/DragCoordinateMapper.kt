package vn.duymoicode.handtrack.ar

import vn.duymoicode.handtrack.gesture.TouchGeometry
import vn.duymoicode.handtrack.model.HandFrame
import vn.duymoicode.handtrack.render.ViewMapper
import kotlin.math.hypot

/**
 * Đổi landmark MediaPipe sang **đúng hệ pixel mà lớp overlay đang vẽ**.
 *
 * Dùng lại **chính** [ViewMapper] mà khung xương đang dùng, với cờ `mirrored` của khung đó:
 * - xoay: `HandFrame.imageWidth/Height` đã là ảnh **đã xoay thẳng** (FrameConverter lo), nên
 *   không xoay lần nữa;
 * - crop/tỉ lệ: `ViewMapper.layout` tính FILL_CENTER y như `PreviewView` đang hiển thị;
 * - gương: cùng một cờ `frame.mirrored` — **không lật thêm lần thứ hai**.
 *
 * Nhờ vậy điểm chạm nhìn thấy trên màn hình và điểm dùng để kéo là **một**.
 */
object DragCoordinateMapper {

    data class PinchSample(
        /** trung điểm đầu ngón cái ↔ đầu ngón trỏ, pixel overlay. */
        val midpointX: Float,
        val midpointY: Float,
        val thumbX: Float,
        val thumbY: Float,
        val indexX: Float,
        val indexY: Float,
        /** khoảng cách hai đầu ngón chia bề rộng lòng bàn tay (đơn vị không đổi theo khoảng cách). */
        val distanceRatio: Float,
        /** khoảng cách hai đầu ngón tính bằng pixel overlay — chỉ để hiển thị. */
        val distancePx: Float
    )

    fun sample(frame: HandFrame?, viewWidth: Float, viewHeight: Float): PinchSample? {
        if (frame == null || viewWidth <= 0f || viewHeight <= 0f) return null
        val hand = frame.hands.firstOrNull() ?: return null
        val landmarks = hand.landmarks
        if (landmarks.size < TouchGeometry.LANDMARKS) return null
        if (frame.imageWidth <= 0 || frame.imageHeight <= 0) return null

        val scale = TouchGeometry.palmScale2d(
            landmarks,
            frame.imageWidth.toFloat(),
            frame.imageHeight.toFloat()
        )
        if (scale <= 0f) return null

        val (orientedWidth, orientedHeight) = ViewMapper.orientedSize(
            frame.imageWidth, frame.imageHeight, frame.orientation
        )
        val layout = ViewMapper.layout(
            imageWidth = orientedWidth,
            imageHeight = orientedHeight,
            viewWidth = viewWidth,
            viewHeight = viewHeight
        )
        val thumb = landmarks[TouchGeometry.THUMB_TIP]
        val index = landmarks[PinchFingerIndex.TIP]

        val (thumbOx, thumbOy) = ViewMapper.orient(thumb.x, thumb.y, frame.orientation)
        val (indexOx, indexOy) = ViewMapper.orient(index.x, index.y, frame.orientation)
        val thumbX = ViewMapper.viewX(layout, thumbOx, frame.mirrored)
        val thumbY = ViewMapper.viewY(layout, thumbOy, frame.flippedY)
        val indexX = ViewMapper.viewX(layout, indexOx, frame.mirrored)
        val indexY = ViewMapper.viewY(layout, indexOy, frame.flippedY)

        val distancePx = hypot(indexX - thumbX, indexY - thumbY)
        // tỉ lệ tính trên ảnh (không phải trên màn hình) để ngưỡng không phụ thuộc màn hình
        val imageScale = hypot(
            (index.x - thumb.x) * frame.imageWidth,
            (index.y - thumb.y) * frame.imageHeight
        ) / scale

        return PinchSample(
            midpointX = (thumbX + indexX) / 2f,
            midpointY = (thumbY + indexY) / 2f,
            thumbX = thumbX,
            thumbY = thumbY,
            indexX = indexX,
            indexY = indexY,
            distanceRatio = imageScale,
            distancePx = distancePx
        )
    }

    /**
     * Đầu ngón trỏ (khớp 8) của **tất cả** bàn tay đang thấy, đổi sang pixel overlay.
     *
     * Dùng cho hiệu ứng tim: cần so hai đầu ngón trỏ của **hai tay** với nhau nên không thể dùng
     * [sample] (hàm đó chỉ lấy tay đầu tiên). Cùng công thức [ViewMapper] nên toạ độ khớp với
     * khung xương đang vẽ.
     */
    fun indexTips(frame: HandFrame?, viewWidth: Float, viewHeight: Float): List<Pair<Float, Float>> {
        if (frame == null || viewWidth <= 0f || viewHeight <= 0f) return emptyList()
        if (frame.imageWidth <= 0 || frame.imageHeight <= 0) return emptyList()
        val (orientedWidth, orientedHeight) = ViewMapper.orientedSize(
            frame.imageWidth, frame.imageHeight, frame.orientation
        )
        val layout = ViewMapper.layout(
            imageWidth = orientedWidth,
            imageHeight = orientedHeight,
            viewWidth = viewWidth,
            viewHeight = viewHeight
        )
        return frame.hands.mapNotNull { hand ->
            val tip = hand.landmarks.getOrNull(PinchFingerIndex.TIP) ?: return@mapNotNull null
            val (ox, oy) = ViewMapper.orient(tip.x, tip.y, frame.orientation)
            ViewMapper.viewX(layout, ox, frame.mirrored) to ViewMapper.viewY(layout, oy, frame.flippedY)
        }
    }

    /** Khớp 8 = đầu ngón trỏ. Chỉ ngón trỏ được dùng cho thao tác kéo. */
    object PinchFingerIndex {
        const val TIP = 8
    }
}
