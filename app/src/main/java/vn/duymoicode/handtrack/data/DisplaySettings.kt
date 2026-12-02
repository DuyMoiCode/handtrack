package vn.duymoicode.handtrack.data

import android.content.Context
import android.util.Size

/**
 * Cấu hình hiển thị/tốc độ, lưu trong SharedPreferences để nhớ giữa các lần mở app.
 *
 * - Camera trước hiển thị **kiểu gương** theo cài đặt `previewMirror` (mặc định bật; Sony Xperia cần tắt).
 * - [analysisSize] là đòn bẩy chính của FPS: 640×360 nhẹ nhất, 1280×720 nét nhất. Cỡ này do
 *   app tự thu nhỏ (CameraX không có các cỡ đó cho luồng 16:9).
 * - FPS cố định [TARGET_FPS] = 30, không chỉnh trong cài đặt.
 */
class DisplaySettings(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("handtrack.settings", Context.MODE_PRIVATE)

    /**
     * Xoay hệ toạ độ của **khung xương + điểm chạm** (0/1/2/3 = 0°/90°/180°/270°).
     *
     * Có mặt vì một số ROM xoay ảnh đưa vào model khác với cách preview hiển thị; chỉnh số này
     * (mỗi lần 90°) là khung xương khớp lại hình mà không phải đoán transform của ROM.
     */
    var skeletonRotation: Int
        get() = prefs.getInt(KEY_SKEL_ROT, 0).coerceIn(0, 3)
        set(value) = prefs.edit().putInt(KEY_SKEL_ROT, value.coerceIn(0, 3)).apply()

    fun cycleSkeletonRotation(): Int {
        skeletonRotation = (skeletonRotation + 1) % 4
        return skeletonRotation
    }

    fun skeletonRotationLabel(): String = "${skeletonRotation * 90}°"

    /**
     * Lật gương preview camera trước (như soi gương).
     *
     * Mặc định bật. Một số máy (Sony Xperia) hiển thị camera trước **không** gương → hình bị "lật
     * kiểu gương" so với tay thật, nên cần tắt được ngay trong app.
     */
    var previewMirror: Boolean
        get() = prefs.getBoolean(KEY_MIRROR, true)
        set(value) = prefs.edit().putBoolean(KEY_MIRROR, value).apply()

    /**
     * Lật ngang **khung xương** thêm một lần so với hình (dùng khi máy cho hình gương nhưng xương
     * không khớp, hoặc ngược lại). Mặc định tắt — bình thường xương đi theo hình.
     */
    var skeletonFlipX: Boolean
        get() = prefs.getBoolean(KEY_SKEL_FLIP_X, false)
        set(value) = prefs.edit().putBoolean(KEY_SKEL_FLIP_X, value).apply()

    fun toggleSkeletonFlipX(): Boolean {
        skeletonFlipX = !skeletonFlipX
        return skeletonFlipX
    }

    fun skeletonFlipXLabel(): String = if (skeletonFlipX) "lật" else "khớp hình"

    fun togglePreviewMirror(): Boolean {
        previewMirror = !previewMirror
        return previewMirror
    }

    fun previewMirrorLabel(): String = if (previewMirror) "bật" else "tắt"

    /** Số bàn tay cho model: 1 (mặc định) hoặc 2. Chỉ tốn thêm khi thật sự có 2 tay trong khung. */
    /** Gõ tiếng Việt kiểu Telex (aa=â, aw=ă, as=á…). Mặc định bật. */
    var telex: Boolean
        get() = prefs.getBoolean(KEY_TELEX, true)
        set(value) = prefs.edit().putBoolean(KEY_TELEX, value).apply()

    fun toggleTelex(): Boolean {
        telex = !telex
        return telex
    }

    var numHands: Int
        get() = prefs.getInt(KEY_HANDS, 1).coerceIn(1, 2)
        set(value) = prefs.edit().putInt(KEY_HANDS, value.coerceIn(1, 2)).apply()

    fun cycleNumHands(): Int {
        numHands = if (numHands == 2) 1 else 2
        return numHands
    }

    /**
     * true = chạy CPU (XNNPACK), false = thử GPU trước rồi mới lùi CPU.
     *
     * Mặc định **CPU** từ 0.1.5: đo trên máy thật cho 48 ms/khung với GPU, trong khi cùng model
     * chạy CPU trên VPS (EPYC 2017, chậm hơn Snapdragon 8 Elite nhiều) chỉ 24-26 ms ở chế độ
     * nhận diện đầy đủ. Chênh lệch đó là chi phí upload ảnh + đồng bộ GL mỗi khung của GPU
     * delegate, không phải phép tính. Vẫn đổi được bằng chip Engine để so trực tiếp trên máy.
     */
    var forceCpu: Boolean
        get() = prefs.getBoolean(KEY_CPU, true)
        set(value) = prefs.edit().putBoolean(KEY_CPU, value).apply()

    /** Ngưỡng tin cậy chung cho phát hiện / hiện diện / bám tay (0.4 · 0.5 · 0.6). */
    var confidence: Float
        get() {
            val stored = prefs.getFloat(KEY_CONF, DEFAULT_CONF)
            return CONFIDENCE_CHOICES.minByOrNull { kotlin.math.abs(it - stored) } ?: DEFAULT_CONF
        }
        set(value) {
            val snapped = CONFIDENCE_CHOICES.minByOrNull { kotlin.math.abs(it - value) } ?: DEFAULT_CONF
            prefs.edit().putFloat(KEY_CONF, snapped).apply()
        }

    fun cycleConfidence(): Float {
        val current = confidence
        val index = CONFIDENCE_CHOICES.indexOfFirst { it == current }
        val next = CONFIDENCE_CHOICES[(index + 1).mod(CONFIDENCE_CHOICES.size)]
        confidence = next
        return next
    }

    /**
     * Ngưỡng chạm ngón cái–ngón trỏ để bắt đầu kéo khung AR (tỉ lệ so với bề rộng lòng bàn tay).
     * Để chỉnh được vì bộ phát hiện chạm chưa hoàn hảo: 0,24 (chặt) · 0,32 (mặc định) · 0,40 (dễ).
     */
    var pinchEnter: Float
        get() = PINCH_CHOICES.minByOrNull { kotlin.math.abs(it - prefs.getFloat(KEY_PINCH, DEFAULT_PINCH)) }
            ?: DEFAULT_PINCH
        set(value) {
            val snapped = PINCH_CHOICES.minByOrNull { kotlin.math.abs(it - value) } ?: DEFAULT_PINCH
            prefs.edit().putFloat(KEY_PINCH, snapped).apply()
        }

    fun cyclePinchEnter(): Float {
        val index = PINCH_CHOICES.indexOfFirst { it == pinchEnter }
        val next = PINCH_CHOICES[(index + 1).mod(PINCH_CHOICES.size)]
        pinchEnter = next
        return next
    }

    var previewSize: Size
        get() = Size(
            prefs.getInt(KEY_PREVIEW_W, PREVIEW_SIZES[1].width),
            prefs.getInt(KEY_PREVIEW_H, PREVIEW_SIZES[1].height)
        )
        set(value) = prefs.edit()
            .putInt(KEY_PREVIEW_W, value.width)
            .putInt(KEY_PREVIEW_H, value.height)
            .apply()

    var analysisSize: Size
        get() = Size(
            prefs.getInt(KEY_ANALYSIS_W, ANALYSIS_SIZES[1].width),
            prefs.getInt(KEY_ANALYSIS_H, ANALYSIS_SIZES[1].height)
        )
        set(value) = prefs.edit()
            .putInt(KEY_ANALYSIS_W, value.width)
            .putInt(KEY_ANALYSIS_H, value.height)
            .apply()

    fun cycleAnalysisSize(): Size {
        val current = analysisSize
        val index = ANALYSIS_SIZES.indexOfFirst { it.width == current.width && it.height == current.height }
        val next = ANALYSIS_SIZES[(index + 1).mod(ANALYSIS_SIZES.size)]
        analysisSize = next
        return next
    }

    fun cyclePreviewSize(): Size {
        val current = previewSize
        val index = PREVIEW_SIZES.indexOfFirst { it.width == current.width && it.height == current.height }
        val next = PREVIEW_SIZES[(index + 1).mod(PREVIEW_SIZES.size)]
        previewSize = next
        return next
    }

    companion object {

        /** FPS cố định — không còn chỉnh trong cài đặt. */
        const val TARGET_FPS = 30

        /** Camera trước luôn hiển thị kiểu gương (selfie). */
        const val MIRROR_PREVIEW = true

        /** Preview quay 180° khi máy nằm ngang (ROM của máy này hiển thị ngược ở màn ngang). */
        const val PREVIEW_FLIP_IN_LANDSCAPE = true
        private const val KEY_CPU = "forceCpu"
        private const val KEY_HANDS = "numHands"
        private const val KEY_CONF = "confidence"
        private const val KEY_PINCH = "pinchEnter"
        private const val KEY_SKEL_ROT = "skeletonRotation"
        private const val KEY_MIRROR = "previewMirror"
        private const val KEY_SKEL_FLIP_X = "skeletonFlipX"
        private const val KEY_PREVIEW_W = "previewW"
        private const val KEY_PREVIEW_H = "previewH"
        private const val KEY_TELEX = "telex"
        private const val KEY_ANALYSIS_W = "analysisW"
        private const val KEY_ANALYSIS_H = "analysisH"

        const val DEFAULT_FPS = 30
        val CONFIDENCE_CHOICES = listOf(0.4f, 0.5f, 0.6f)
        const val DEFAULT_CONF = 0.5f
        const val FLIP_OFF = 0
        const val FLIP_ALWAYS = 1
        const val FLIP_LANDSCAPE = 2

        val PINCH_CHOICES = listOf(0.24f, 0.32f, 0.40f)
        const val DEFAULT_PINCH = 0.32f

        /** Tất cả đều 16:9 để preview và luồng AI có cùng vùng nhìn. */
        val ANALYSIS_SIZES = listOf(
            Size(640, 360),   // nhẹ nhất — FPS cao nhất
            Size(960, 540),   // MẶC ĐỊNH: đo thật nhanh nhất (25,0 ms) mà độ chính xác như 1280×720
            Size(1280, 720)   // nét nhất — chọn khi cần khung xương chi tiết hơn
        )

        val PREVIEW_SIZES = listOf(
            Size(1280, 720),
            Size(1920, 1080)
        )
    }
}
