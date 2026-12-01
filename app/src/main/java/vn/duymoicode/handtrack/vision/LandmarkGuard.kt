package vn.duymoicode.handtrack.vision

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Chặn toạ độ "nhảy cóc" của landmark.
 *
 * Vì sao cần: model không nhìn thấy ngón bị khuất sau lòng bàn tay, nên đôi khi nó **gán nhầm**
 * khớp sang ngón bên cạnh hoặc nhảy sang một vị trí khác hẳn trong một khung. Nhìn trên màn hình
 * là một ngón "bắn" đi rồi bắn về — sai rõ rệt dù chỉ 1-2 khung.
 *
 * Cách chặn: đo bước nhảy của từng khớp theo đơn vị **kích thước lòng bàn tay** (khoảng cách cổ
 * tay → gốc ngón giữa), nên không phụ thuộc người đứng gần hay xa. Bước nhảy lớn hơn
 * [maxJumpRatio] lần lòng bàn tay trong một khung bị coi là không hợp lý → giữ vị trí cũ.
 *
 * Không giữ mãi: sau [maxHoldFrames] khung liên tiếp vẫn "không hợp lý" thì chấp nhận vị trí mới
 * (tay đổi tư thế thật, hoặc khớp bị khuất lâu). Nhờ vậy bộ lọc không bao giờ bám vào một vị trí
 * sai và cũng không cản chuyển động nhanh thật.
 */
class LandmarkGuard(
    private val maxJumpRatio: Float = 0.6f,
    private val maxHoldFrames: Int = 3
) {

    private var previous = FloatArray(LANDMARKS * 3)
    private var hasPrevious = false
    private val rejects = IntArray(LANDMARKS)

    /** Số khớp đang bị giữ ở vị trí cũ trong khung gần nhất (để chẩn đoán). */
    var lastHeld: Int = 0
        private set

    fun reset() {
        hasPrevious = false
        rejects.fill(0)
        lastHeld = 0
    }

    /**
     * @param points 21 × 3 toạ độ chuẩn hoá (x, y, z) của khung hiện tại
     * @param imageWidth chiều rộng ảnh để quy đổi x sang pixel (x và y chuẩn hoá khác tỉ lệ)
     * @param imageHeight chiều cao ảnh
     * @return mảng 21 × 3 đã sửa (khớp bị giữ sẽ mang giá trị của khung trước)
     */
    fun apply(points: FloatArray, imageWidth: Int, imageHeight: Int): FloatArray {
        if (points.size < LANDMARKS * 3 || imageWidth <= 0 || imageHeight <= 0) return points
        if (!hasPrevious) {
            points.copyInto(previous)
            hasPrevious = true
            lastHeld = 0
            return points
        }

        val palm = palmSize(previous, imageWidth, imageHeight)
        if (palm <= 1f) {
            // lòng bàn tay suy biến (model đang khởi động) → không đủ tin cậy để phán xét
            points.copyInto(previous)
            lastHeld = 0
            return points
        }
        val limit = palm * maxJumpRatio
        val output = FloatArray(LANDMARKS * 3)
        var held = 0

        for (i in 0 until LANDMARKS) {
            val dx = (points[i * 3] - previous[i * 3]) * imageWidth
            val dy = (points[i * 3 + 1] - previous[i * 3 + 1]) * imageHeight
            val jump = hypot(dx, dy)
            val keep = jump > limit && rejects[i] < maxHoldFrames
            if (keep) {
                output[i * 3] = previous[i * 3]
                output[i * 3 + 1] = previous[i * 3 + 1]
                output[i * 3 + 2] = previous[i * 3 + 2]
                rejects[i]++
                held++
            } else {
                output[i * 3] = points[i * 3]
                output[i * 3 + 1] = points[i * 3 + 1]
                output[i * 3 + 2] = points[i * 3 + 2]
                rejects[i] = 0
            }
        }

        output.copyInto(previous)
        lastHeld = held
        return output
    }

    private fun palmSize(points: FloatArray, imageWidth: Int, imageHeight: Int): Float {
        val ax = points[WRIST * 3] * imageWidth
        val ay = points[WRIST * 3 + 1] * imageHeight
        val bx = points[MIDDLE_MCP * 3] * imageWidth
        val by = points[MIDDLE_MCP * 3 + 1] * imageHeight
        return hypot(abs(bx - ax), abs(by - ay))
    }

    companion object {
        const val LANDMARKS = 21

        /** 0 cổ tay · 9 gốc ngón giữa — hai mốc ổn định nhất của bàn tay. */
        const val WRIST = 0
        const val MIDDLE_MCP = 9
    }
}
