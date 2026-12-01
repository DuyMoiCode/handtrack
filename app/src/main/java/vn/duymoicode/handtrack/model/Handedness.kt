package vn.duymoicode.handtrack.model

/**
 * Quy đổi nhãn Left/Right của MediaPipe sang bên bàn tay thật.
 *
 * Đo thực tế với chính file `hand_landmarker.task` trong APK (ảnh chưa lật):
 * - ảnh bàn tay TRÁI  → model trả "Left"
 * - ảnh bàn tay PHẢI  → model trả "Right"
 * - lật gương ảnh bàn tay PHẢI → model trả "Left"
 *
 * Đo thêm trên chính model trong APK (`/root/handtest/rot_label_test.py`):
 * - quay 180°  → nhãn **giữ nguyên** (Left vẫn Left)
 * - lật ngang hoặc lật dọc → nhãn **đảo**
 *
 * Tức là nhãn bám theo *chiều* (chirality) của ảnh, không bám theo hướng. `ImageAnalysis` của
 * CameraX không lật gương và `FrameConverter` chỉ xoay, nên nhãn model chính là bên tay thật →
 * **không đảo**. Chỉ đảo khi nào ảnh đưa vào model thật sự bị lật gương ([inputMirrored]).
 */
object Handedness {

    fun resolve(rawLabel: String?, inputMirrored: Boolean): HandSide {
        val base = when (rawLabel?.lowercase()) {
            "left" -> HandSide.LEFT
            "right" -> HandSide.RIGHT
            else -> return HandSide.UNKNOWN
        }
        if (!inputMirrored) return base
        return if (base == HandSide.LEFT) HandSide.RIGHT else HandSide.LEFT
    }
}
