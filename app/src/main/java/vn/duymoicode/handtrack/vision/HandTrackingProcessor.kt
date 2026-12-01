package vn.duymoicode.handtrack.vision

import vn.duymoicode.handtrack.model.HandFrame
import vn.duymoicode.handtrack.model.HandSide
import vn.duymoicode.handtrack.model.Handedness
import vn.duymoicode.handtrack.model.Landmark
import vn.duymoicode.handtrack.model.TrackedHand

/** Kết quả thô từ model, đã tách khỏi kiểu của MediaPipe để test được trên JVM. */
data class RawHand(
    /** Nhãn gốc MediaPipe: "Left" / "Right" / null. */
    val rawLabel: String?,
    val score: Float,
    /** 21 × 3 (x, y, z) đã chuẩn hoá 0..1 trong ảnh đưa vào model. */
    val points: FloatArray,
    /**
     * 21 × 3 toạ độ **3D thật** (mét, gốc ở tâm bàn tay) do model trả kèm — mô hình tay 3 chiều
     * của MediaPipe. Rỗng nếu máy không trả. Dùng cho thao tác chạm: khoảng cách 3D không bị
     * co lại khi bàn tay nghiêng so với camera như khoảng cách 2D.
     */
    val world: FloatArray = FloatArray(0)
)

data class RawResult(val hands: List<RawHand>, val timestampMs: Long)

/**
 * Biến kết quả thô thành [HandFrame] để vẽ: chuẩn hoá bên tay, làm mượt toạ độ,
 * bỏ kết quả cũ, đo FPS và độ trễ.
 *
 * Không phụ thuộc Android/MediaPipe → test được toàn bộ logic trên JVM.
 */
class HandTrackingProcessor(
    private val minCutoff: Float = 2.0f,
    private val beta: Float = 4.0f,
    private val fpsMeter: FpsMeter = FpsMeter()
) {

    /** Khoá: `"TÊN_BÊN#lần_xuất_hiện"` — xem [onResult]. */
    private val filters = HashMap<String, OneEuroFilter>()
    private val guards = HashMap<String, LandmarkGuard>()
    private val filterInput = FloatArray(SMOOTHED_VALUES)
    private var lastTimestampMs = 0L
    private var lastFrameMs = 0L

    @Volatile
    var lastLatencyMs: Long = 0L
        private set

    val fps: Float get() = fpsMeter.current()

    fun reset() {
        filters.values.forEach { it.reset() }
        filters.clear()
        guards.values.forEach { it.reset() }
        guards.clear()
        lastTimestampMs = 0L
        lastFrameMs = 0L
        lastLatencyMs = 0L
        fpsMeter.reset()
    }

    /**
     * @param mirrored ảnh đưa vào model có bị lật gương không (luôn false với ImageAnalysis)
     * @param nowMs thời điểm nhận được kết quả
     * @return khung để vẽ, hoặc null nếu kết quả cũ hơn khung đã vẽ (bỏ qua cho khỏi giật lùi)
     */
    fun onResult(
        raw: RawResult,
        imageWidth: Int,
        imageHeight: Int,
        mirrored: Boolean,
        nowMs: Long,
        captureMs: Long = 0L,
        flippedY: Boolean = false,
        orientation: Int = 0,
        flipSide: Boolean = false
    ): HandFrame? {
        if (raw.timestampMs in 1..lastTimestampMs) return null
        lastTimestampMs = raw.timestampMs

        val dt = if (lastFrameMs == 0L) {
            1f / 30f
        } else {
            ((nowMs - lastFrameMs) / 1000f).coerceIn(1f / 240f, 1f / 5f)
        }
        lastFrameMs = nowMs
        fpsMeter.tick(nowMs)
        lastLatencyMs = (nowMs - raw.timestampMs).coerceAtLeast(0L)

        val hands = ArrayList<TrackedHand>(raw.hands.size)
        var heldLandmarks = 0
        // Khoá bộ lọc/chốt theo (bên tay + lần xuất hiện) để **hai tay không dùng chung** bộ lọc
        // khi model gán nhầm cùng một nhãn — dùng chung thì khung xương tay thứ hai bị kéo về tay đầu.
        val seenKeys = HashSet<String>()
        val usedSides = HashMap<HandSide, Int>()
        for (hand in raw.hands) {
            if (hand.points.size < 21 * 3) continue
            // Nhãn bên tay lấy thẳng từ model: khung đưa vào model **không bao giờ bị lật**
            // (CameraX ImageAnalysis không lật; `FrameConverter` chỉ xoay, mà xoay 180° không
            // đổi bên tay — đo lại bằng chính model: ảnh quay 180° vẫn ra "Left", chỉ khi lật
            // gương một trục mới thành "Right").
            // Lỗi đã gặp: truyền cờ lật của *preview* vào đây, nên bật "Gương" hoặc xoay ngang
            // là tay trái bị báo "Right".
            var side = Handedness.resolve(hand.rawLabel, inputMirrored = false)
            // Lối thoát thủ công trong ⚙ cho máy/model báo ngược (vd. khi đưa mu bàn tay).
            if (flipSide) {
                side = if (side == HandSide.LEFT) HandSide.RIGHT else HandSide.LEFT
            }
            // Chặn khớp "nhảy cóc" TRƯỚC khi làm mượt: khi ngón bị khuất, model hay gán nhầm
            // khớp sang ngón bên cạnh; bước nhảy phi lý bị giữ ở vị trí cũ.
            val occurrence = usedSides.merge(side, 1) { a, b -> a + b } ?: 1
            val key = side.name + "#" + occurrence
            seenKeys += key
            val guard = guards.getOrPut(key) { LandmarkGuard() }
            val guarded = guard.apply(hand.points, imageWidth, imageHeight)
            heldLandmarks += guard.lastHeld
            val smoothed = smooth(key, guarded, dt)
            val landmarks = ArrayList<Landmark>(21)
            for (i in 0 until 21) {
                landmarks += Landmark(
                    x = smoothed[i * 2],
                    y = smoothed[i * 2 + 1],
                    z = guarded[i * 3 + 2]
                )
            }
            hands += TrackedHand(
                side = side,
                score = hand.score,
                landmarks = landmarks,
                worldPoints = hand.world
            )
        }

        // Bàn tay biến mất → xoá bộ lọc để lần sau vào lại không bị kéo về vị trí cũ
        filters.keys.filter { it !in seenKeys }.forEach { filters.remove(it) }
        guards.keys.filter { it !in seenKeys }.forEach { guards.remove(it) }

        return HandFrame(
            hands = hands,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            mirrored = mirrored,
            timestampMs = raw.timestampMs,
            latencyMs = lastLatencyMs,
            captureMs = captureMs,
            heldLandmarks = heldLandmarks,
            flippedY = flippedY,
            orientation = orientation
        )
    }

    private fun smooth(key: String, points: FloatArray, dt: Float): FloatArray {
        val filter = filters.getOrPut(key) { OneEuroFilter(SMOOTHED_VALUES, minCutoff, beta) }
        for (i in 0 until 21) {
            filterInput[i * 2] = points[i * 3]
            filterInput[i * 2 + 1] = points[i * 3 + 1]
        }
        return filter.filter(filterInput, dt)
    }

    companion object {
        /** Chỉ lọc x và y (z chỉ dùng để chỉnh kích thước điểm cho có chiều sâu). */
        const val SMOOTHED_VALUES = 21 * 2
    }
}
