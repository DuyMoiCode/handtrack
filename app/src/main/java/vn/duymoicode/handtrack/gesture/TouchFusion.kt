package vn.duymoicode.handtrack.gesture

import kotlin.math.max
import kotlin.math.min

/**
 * Gộp nhiều nguồn bằng chứng thành **một điểm tin cậy 0..1**, thay cho kiểu "AND cứng" trước đây.
 *
 * Vì sao bỏ AND cứng: nếu 2D và 3D phải cùng đồng ý thì chỉ cần một bên sai tạm thời (bàn tay
 * nghiêng, cổ tay bị khuất) là **mất một lần chạm thật**. Ngược lại, chỉ dùng một bên thì lại báo
 * chạm sai. Gộp có trọng số cho phép một nguồn yếu đi mà không giết cả quyết định.
 *
 * Trọng số (cố định, giải thích được):
 * - 2D 0,35 — tin cậy nhất về mặt *nhìn thấy*, nhưng bị co khi bàn tay nghiêng.
 * - 3D 0,35 — không bị co theo góc nhìn, nhưng là **suy luận** của model nên có sai số.
 * - Hình học 0,20 — ngón chạm thật thì cả ngón cái và ngón đích đều **gập lại**; ngón xoè thẳng
 *   mà "chạm" là dấu hiệu của ảo giác hình học.
 * - Ổn định 0,10 — chạm thật thì landmark đứng yên; landmark nhảy loạn là dấu hiệu nhiễu.
 */
object TouchFusion {

    const val W_2D = 0.35f
    const val W_3D = 0.35f
    const val W_GEOMETRY = 0.20f
    const val W_STABILITY = 0.10f

    /** Điểm bằng chứng từng thành phần (0..1) + điểm cuối. */
    data class Evidence(
        val e2: Float,
        val e3: Float,
        val eGeometry: Float,
        val eStability: Float,
        val score: Float
    )

    fun fuse(
        geometry: FingerGeometry,
        thresholds: FingerThresholds,
        using3d: Boolean
    ): Evidence {
        val e2 = closeness(geometry.r2, thresholds)
        val e3 = if (using3d) closeness(geometry.r3, thresholds) else e2
        val eGeometry = flexEvidence(geometry.thumbFlex, geometry.fingerFlex)
        val eStability = geometry.stability.coerceIn(0f, 1f)
        val score = (W_2D * e2 + W_3D * e3 + W_GEOMETRY * eGeometry + W_STABILITY * eStability)
            .coerceIn(0f, 1f)
        return Evidence(e2, e3, eGeometry, eStability, score)
    }

    /** 1.0 khi khoảng cách ≤ rNear, 0.0 khi ≥ rFar, tuyến tính ở giữa. */
    fun closeness(ratio: Float, thresholds: FingerThresholds): Float {
        val span = thresholds.rFar - thresholds.rNear
        if (span <= 1e-4f) return 0f
        return ((thresholds.rFar - ratio) / span).coerceIn(0f, 1f)
    }

    /**
     * Cả ngón cái (khớp IP) và ngón đích (khớp DIP) phải gập lại thì mới có điểm.
     * Mốc lấy từ đo thật: ngón xoè có IP ≥ 155° và DIP ≥ 172°.
     */
    fun flexEvidence(thumbFlex: Float, fingerFlex: Float): Float {
        val finger = ((FINGER_STRAIGHT - fingerFlex) / FLEX_SPAN).coerceIn(0f, 1f)
        val thumb = ((THUMB_STRAIGHT - thumbFlex) / FLEX_SPAN).coerceIn(0f, 1f)
        return (finger + thumb) / 2f
    }

    /** Điểm phải vượt xa ngưỡng "xa" thì mới chắc chắn không chạm — chặn ảo giác rõ ràng. */
    fun isHopeless(geometry: FingerGeometry, thresholds: FingerThresholds): Boolean {
        val far = thresholds.rFar * 1.3f
        return min(geometry.r2, geometry.r3) > far
    }

    private const val THUMB_STRAIGHT = 172f
    private const val FINGER_STRAIGHT = 178f
    private const val FLEX_SPAN = 40f

    /** Khoảng cách nhỏ nhất trong hai hệ — dùng cho chẩn đoán. */
    fun nearest(geometry: FingerGeometry): Float = min(geometry.r2, geometry.r3)

    /** Khoảng cách lớn nhất — dùng cho chẩn đoán. */
    fun farthest(geometry: FingerGeometry): Float = max(geometry.r2, geometry.r3)
}
