package vn.duymoicode.handtrack.gesture

import vn.duymoicode.handtrack.model.HandFrame
import vn.duymoicode.handtrack.model.Landmark
import vn.duymoicode.handtrack.model.TrackedHand
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Các đại lượng hình học dùng cho việc phát hiện chạm, **tất cả đều chuẩn hoá**.
 *
 * Chuẩn hoá bằng **bề rộng lòng bàn tay** (khớp 5 ↔ 17). Vì sao không dùng chiều dài (0 ↔ 9):
 * khớp cổ tay 0 là khớp model hay đặt lệch nhất khi cổ tay bị khuất/áo che, còn hai gốc ngón trỏ
 * và út nằm trong cùng một mặt phẳng lòng bàn tay nên khoảng cách giữa chúng ổn định hơn nhiều.
 * Đo trên 10 ảnh thật: tỉ lệ dài/rộng lòng bàn tay chỉ dao động 1,14–1,56.
 *
 * `worldLandmarks` **không phải** số đo độ sâu thật — đó là toạ độ 3D do model suy luận từ ảnh.
 * Vì vậy nó chỉ là **một nguồn bằng chứng**, không phải chân lý, và luôn bị đối chiếu với 2D.
 */
data class FingerGeometry(
    /** khoảng cách 2D đầu ngón cái ↔ đầu ngón, chia bề rộng lòng bàn tay. */
    val r2: Float,
    /** như trên nhưng ở toạ độ 3D; bằng [r2] khi model không trả world landmarks. */
    val r3: Float,
    /** góc gập khớp IP của ngón cái (độ). Ngón xoè: 155–177°. */
    val thumbFlex: Float,
    /** góc gập khớp DIP của ngón đích (độ). Ngón xoè: 172–180°. */
    val fingerFlex: Float,
    /** cos góc giữa hướng ngón cái (1→4) và hướng tới đầu ngón đích. Chỉ để chẩn đoán. */
    val direction: Float,
    /** độ ổn định 0..1 (1 = đứng yên) tính từ dao động vài khung gần nhất. */
    val stability: Float
)

object TouchGeometry {

    const val THUMB_TIP = 4
    const val THUMB_MCP = 2
    const val THUMB_IP = 3
    const val THUMB_CMC = 1
    const val WRIST = 0
    const val INDEX_MCP = 5
    const val MIDDLE_MCP = 9
    const val PINKY_MCP = 17
    const val LANDMARKS = 21

    /** Bề rộng lòng bàn tay 2D (px); lùi về chiều dài lòng bàn tay nếu suy biến. */
    fun palmScale2d(landmarks: List<Landmark>, imageWidth: Float, imageHeight: Float): Float {
        if (landmarks.size < LANDMARKS || imageWidth <= 0f || imageHeight <= 0f) return 0f
        val width = distance2d(landmarks[INDEX_MCP], landmarks[PINKY_MCP], imageWidth, imageHeight)
        if (width > MIN_SCALE_PX) return width
        val length = distance2d(landmarks[WRIST], landmarks[MIDDLE_MCP], imageWidth, imageHeight)
        return if (length > MIN_SCALE_PX) length * PALM_LENGTH_TO_WIDTH else 0f
    }

    /** Bề rộng lòng bàn tay 3D (mét); 0 nếu không có dữ liệu. */
    fun palmScale3d(world: FloatArray): Float {
        if (world.size < LANDMARKS * 3) return 0f
        val width = distance3d(world, INDEX_MCP, PINKY_MCP)
        if (width > MIN_SCALE_M) return width
        val length = distance3d(world, WRIST, MIDDLE_MCP)
        return if (length > MIN_SCALE_M) length * PALM_LENGTH_TO_WIDTH else 0f
    }

    /** Độ với của ngón cái (đầu ngón 4 → cổ tay) chia bề rộng lòng bàn tay 2D. */
    fun thumbReach2d(landmarks: List<Landmark>, scale: Float, w: Float, h: Float): Float =
        if (scale <= 0f) 0f else distance2d(landmarks[THUMB_TIP], landmarks[WRIST], w, h) / scale

    /** Như trên ở toạ độ 3D. */
    fun thumbReach3d(world: FloatArray, scale: Float): Float =
        if (scale <= 0f || world.size < LANDMARKS * 3) 0f else distance3d(world, THUMB_TIP, WRIST) / scale

    /** Góc tại [b] (độ) của ba điểm; NaN khi suy biến. */
    fun angleAt(a: Landmark, b: Landmark, c: Landmark, w: Float, h: Float): Float {
        val ax = (a.x - b.x) * w
        val ay = (a.y - b.y) * h
        val cx = (c.x - b.x) * w
        val cy = (c.y - b.y) * h
        val na = hypot(ax, ay)
        val nc = hypot(cx, cy)
        if (na < 1e-3f || nc < 1e-3f) return Float.NaN
        val cosValue = ((ax * cx + ay * cy) / (na * nc)).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cosValue).toDouble()).toFloat()
    }

    /**
     * Hình học của một ngón so với ngón cái. Trả null khi dữ liệu không dùng được
     * (thiếu khớp, bàn tay suy biến) — bên gọi phải bỏ qua khung đó chứ không đoán.
     */
    fun of(
        frame: HandFrame,
        hand: TrackedHand,
        finger: PinchFinger,
        stability: Float
    ): FingerGeometry? {
        val landmarks = hand.landmarks
        if (landmarks.size < LANDMARKS) return null
        val w = frame.imageWidth.toFloat()
        val h = frame.imageHeight.toFloat()
        val scale2d = palmScale2d(landmarks, w, h)
        if (scale2d <= 0f) return null

        val r2 = distance2d(landmarks[finger.tipIndex], landmarks[THUMB_TIP], w, h) / scale2d
        val world = hand.worldPoints
        val scale3d = palmScale3d(world)
        val r3 = if (scale3d > 0f) distance3d(world, finger.tipIndex, THUMB_TIP) / scale3d else r2
        if (!r2.isFinite() || !r3.isFinite()) return null

        val thumbFlex = angleAt(landmarks[THUMB_MCP], landmarks[THUMB_IP], landmarks[THUMB_TIP], w, h)
        val fingerFlex = angleAt(landmarks[finger.pipIndex], landmarks[finger.dipIndex], landmarks[finger.tipIndex], w, h)

        val dirX = (landmarks[THUMB_TIP].x - landmarks[THUMB_CMC].x) * w
        val dirY = (landmarks[THUMB_TIP].y - landmarks[THUMB_CMC].y) * h
        val toX = (landmarks[finger.tipIndex].x - landmarks[THUMB_TIP].x) * w
        val toY = (landmarks[finger.tipIndex].y - landmarks[THUMB_TIP].y) * h
        val n1 = hypot(dirX, dirY)
        val n2 = hypot(toX, toY)
        val direction = if (n1 > 1e-3f && n2 > 1e-3f) ((dirX * toX + dirY * toY) / (n1 * n2)).coerceIn(-1f, 1f) else 0f

        return FingerGeometry(
            r2 = r2,
            r3 = r3,
            thumbFlex = if (thumbFlex.isNaN()) 180f else thumbFlex,
            fingerFlex = if (fingerFlex.isNaN()) 180f else fingerFlex,
            direction = direction,
            stability = stability.coerceIn(0f, 1f)
        )
    }

    fun distance2d(a: Landmark, b: Landmark, w: Float, h: Float): Float =
        hypot((a.x - b.x) * w, (a.y - b.y) * h)

    fun distance3d(points: FloatArray, a: Int, b: Int): Float {
        val dx = points[a * 3] - points[b * 3]
        val dy = points[a * 3 + 1] - points[b * 3 + 1]
        val dz = points[a * 3 + 2] - points[b * 3 + 2]
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private const val MIN_SCALE_PX = 6f
    private const val MIN_SCALE_M = 1e-4f

    /** Đo thật: dài/rộng lòng bàn tay trung vị 1,39 → dùng để suy bề rộng khi chỉ đo được chiều dài. */
    private const val PALM_LENGTH_TO_WIDTH = 1.39f
}
