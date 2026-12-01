package vn.duymoicode.handtrack.vision

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import vn.duymoicode.handtrack.camera.FrameConverter
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Bọc MediaPipe Hand Landmarker + pipeline **2 khe** (1 đang suy luận + 1 khung mới nhất chờ).
 *
 * Vì sao cần pipeline: nếu chỉ gửi khung khi model rảnh thì sau mỗi lần suy luận app phải **đợi
 * khung camera kế tiếp** rồi mới chuyển/xử lý → chu kỳ = suy luận + tới 33 ms chờ ≈ 80 ms ≈ 13 FPS.
 * Ở đây, trong lúc model chạy, khung kế tiếp đã được xoay + thu nhỏ sẵn vào khe thứ hai; model
 * vừa xong là gửi luôn khung đó.
 *
 * Ràng buộc (đúng yêu cầu tối ưu):
 * - **Mỗi landmarker chỉ có tối đa 1 lần suy luận đang chạy** — không gọi `detectAsync` chồng nhau.
 * - Tối đa **một** khung chờ, luôn là khung **mới nhất**; khung cũ bị bỏ, không xếp hàng.
 * - Không copy ảnh thừa: mỗi khung đúng **một** lần vẽ (xoay + thu nhỏ) vào bitmap tái dùng.
 * - Callback CameraX không bị chặn: chuyển ảnh xong là trả về ngay, suy luận chạy ở luồng của MediaPipe.
 * - Đóng model phải chờ khung đang bay xong ([retire]) — đóng lúc còn `detectAsync` là native crash.
 */
class HandLandmarkerManager(private val context: Context) {

    data class Output(
        val hands: List<RawHand>,
        val timestampMs: Long,
        /** Thời gian model chạy cho khung này (ms). */
        val inferenceMs: Long,
        /** Lúc camera giao khung vào app (uptimeMillis) — mốc tính độ trễ đầu-cuối. */
        val captureAtMs: Long,
        /** Từ lúc gán mốc thời gian cho khung tới lúc nhận kết quả (ms). */
        val delayMs: Long
    )

    private class Slot {
        val converter = FrameConverter()
        @Volatile var bitmap: Bitmap? = null
        @Volatile var pending = false
        @Volatile var pendingTs = 0L
        @Volatile var pendingCaptureAt = 0L
        @Volatile var inFlight = false
        @Volatile var inFlightTs = 0L
        @Volatile var inFlightCaptureAt = 0L
        @Volatile var submitAt = 0L
    }

    private val slots = Array(SLOT_COUNT) { Slot() }
    private val lock = Any()

    @Volatile
    private var landmarker: HandLandmarker? = null

    @Volatile
    var delegateLabel: String = "chưa khởi tạo"
        private set

    /** Mô tả trung thực backend: dựng được GPU hay phải lùi CPU, và vì sao. */
    @Volatile
    var delegateNote: String = "chưa khởi tạo"
        private set

    @Volatile
    var lastError: String? = null
        private set

    /** Thời gian xoay + thu nhỏ khung gần nhất (ms, có phần lẻ). */
    @Volatile
    var lastConvertMs: Float = 0f
        private set

    /**
     * Kích thước THẬT của ảnh đưa vào model (đã xoay thẳng). Landmark MediaPipe chuẩn hoá theo
     * đúng khung này nên lúc vẽ overlay phải dùng số ở đây, không đoán từ cấu hình.
     */
    @Volatile
    var lastFrameWidth: Int = 0
        private set

    @Volatile
    var lastFrameHeight: Int = 0
        private set

    /** Hướng xoay của khung gần nhất (0/90/180/270) — dùng để kiểm tra màn ngang. */
    @Volatile
    var lastRotationDegrees: Int = 0
        private set

    @Volatile
    var isLoading: Boolean = false
        private set

    var isReady: Boolean = false
        private set

    /** Số lần model báo lỗi lúc đang chạy (chỉ có ý nghĩa với GPU). */
    @Volatile
    var runtimeErrors: Int = 0
        private set

    /** Có khung đang suy luận hoặc đang chờ → app không cần đưa thêm khung. */
    val isBusy: Boolean
        get() = slots.any { it.inFlight || it.pending }

    private var lastTimestamp = 0L
    private var onOutput: ((Output) -> Unit)? = null
    private val rebuilding = AtomicBoolean(false)

    /**
     * Khởi tạo model. [forceCpu] = bỏ qua GPU; [confidence] áp cho cả 3 ngưỡng của MediaPipe.
     * @return true nếu dựng được landmarker.
     */
    fun init(
        onOutput: (Output) -> Unit,
        forceCpu: Boolean = false,
        numHands: Int = 1,
        confidence: Float = 0.5f
    ): Boolean {
        this.onOutput = onOutput
        isLoading = true
        isReady = if (forceCpu) {
            val ok = tryBuild(Delegate.CPU, numHands, confidence)
            delegateNote = if (ok) "CPU (chọn tay)" else "CPU lỗi: ${lastError ?: "?"}"
            ok
        } else {
            val gpu = tryBuild(Delegate.GPU, numHands, confidence)
            if (gpu) {
                delegateNote = "GPU dựng được"
                true
            } else {
                val reason = lastError ?: "không rõ"
                lastError = null
                val cpu = tryBuild(Delegate.CPU, numHands, confidence)
                delegateNote = if (cpu) "GPU lỗi → CPU ($reason)" else "GPU+CPU đều lỗi"
                cpu
            }
        }
        isLoading = false
        return isReady
    }

    /**
     * Đưa một khung camera vào pipeline: xoay + thu nhỏ rồi gửi model ngay nếu rảnh,
     * không thì giữ làm khung chờ. Trả về false khi cả hai khe đều bận (khung bị bỏ).
     */
    fun submitFrame(
        image: ImageProxy,
        targetWidth: Int,
        targetHeight: Int,
        captureAtMs: Long = SystemClock.uptimeMillis()
    ): Boolean {
        val instance = landmarker ?: return false
        val slot = synchronized(lock) { slots.firstOrNull { !it.inFlight && !it.pending } }
            ?: return false

        lastRotationDegrees = image.imageInfo.rotationDegrees
        val startedAt = System.nanoTime()
        val bitmap = slot.converter.convert(image, targetWidth, targetHeight)
        lastConvertMs = (System.nanoTime() - startedAt) / 1_000_000f
        lastFrameWidth = bitmap.width
        lastFrameHeight = bitmap.height
        slot.bitmap = bitmap

        synchronized(lock) {
            slot.pending = true
            slot.pendingTs = nextTimestamp()
            slot.pendingCaptureAt = captureAtMs
        }
        tryDispatch(instance)
        return true
    }

    /** Gửi khung đang chờ (nếu model rảnh). Gọi được từ thread bất kỳ. */
    private fun tryDispatch(instance: HandLandmarker) {
        val slot: Slot
        val timestamp: Long
        val captureAt: Long
        val bitmap: Bitmap
        synchronized(lock) {
            // Tối đa MỘT lần suy luận cho mỗi landmarker
            if (slots.any { it.inFlight }) return
            slot = slots.firstOrNull { it.pending } ?: return
            val frame = slot.bitmap ?: return
            slot.pending = false
            slot.inFlight = true
            slot.inFlightTs = slot.pendingTs
            slot.inFlightCaptureAt = slot.pendingCaptureAt
            slot.submitAt = SystemClock.uptimeMillis()
            timestamp = slot.pendingTs
            captureAt = slot.pendingCaptureAt
            bitmap = frame
        }
        val ok = runCatching {
            instance.detectAsync(BitmapImageBuilder(bitmap).build(), timestamp)
            true
        }.getOrElse { error ->
            lastError = "${error.javaClass.simpleName}: ${error.message}"
            synchronized(lock) { slot.inFlight = false }
            false
        }
        if (!ok) lastError = lastError ?: "không gửi được khung"
    }

    private fun nextTimestamp(): Long {
        val now = SystemClock.uptimeMillis()
        lastTimestamp = if (now > lastTimestamp) now else lastTimestamp + 1
        return lastTimestamp
    }

    /** Nếu model treo quá lâu (lỗi hiếm), mở khoá để app không ngừng nhận diện. */
    fun watchDog(nowMs: Long = SystemClock.uptimeMillis()): Boolean {
        var released = false
        synchronized(lock) {
            slots.filter { it.inFlight && nowMs - it.submitAt > STUCK_TIMEOUT_MS }.forEach {
                it.inFlight = false
                released = true
            }
        }
        if (released) {
            lastError = "model không trả kết quả trong ${STUCK_TIMEOUT_MS} ms — đã mở khoá"
            landmarker?.let { tryDispatch(it) }
        }
        return released
    }

    private fun tryBuild(delegate: Delegate, numHands: Int, confidence: Float): Boolean {
        val instance = buildLandmarker(delegate, numHands, confidence) ?: return false
        val previous = landmarker
        landmarker = instance
        delegateLabel = if (delegate == Delegate.GPU) "GPU" else "CPU"
        retire(previous)
        return true
    }

    private fun buildLandmarker(
        delegate: Delegate,
        numHands: Int,
        confidence: Float
    ): HandLandmarker? = runCatching {
        val base = BaseOptions.builder()
            .setModelAssetPath(MODEL_ASSET)
            .setDelegate(delegate)
            .build()
        val options = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(numHands)
            .setMinHandDetectionConfidence(confidence)
            .setMinHandPresenceConfidence(confidence)
            .setMinTrackingConfidence(confidence)
            .setResultListener { result, _ -> handleResult(result) }
            .setErrorListener { error ->
                lastError = error.message ?: "lỗi MediaPipe"
                synchronized(lock) { slots.forEach { it.inFlight = false } }
                maybeFallbackToCpu(numHands, confidence)
            }
            .build()
        HandLandmarker.createFromOptions(context, options)
    }.getOrElse { error ->
        lastError = "${error.javaClass.simpleName}: ${error.message}"
        null
    }

    /**
     * GPU delegate có thể chết lúc đang chạy (driver lạ). Sau vài lỗi thì dựng lại bằng CPU
     * trong luồng riêng: chỉ đóng bản GPU sau khi bản CPU đã tạo xong **và** hết khung đang bay.
     */
    private fun maybeFallbackToCpu(numHands: Int, confidence: Float) {
        runtimeErrors++
        if (delegateLabel != "GPU" || runtimeErrors < 3 || rebuilding.compareAndSet(false, true).not()) {
            return
        }
        thread(name = "hand-model-fallback", isDaemon = true) {
            runCatching {
                val cpu = buildLandmarker(Delegate.CPU, numHands, confidence)
                if (cpu != null) {
                    val old = landmarker
                    landmarker = cpu
                    delegateLabel = "CPU"
                    delegateNote = "GPU chết lúc chạy → CPU (sau $runtimeErrors lỗi)"
                    lastError = null
                    retire(old)
                }
            }
            rebuilding.set(false)
        }
    }

    private fun handleResult(result: HandLandmarkerResult) {
        runCatching { dispatchResult(result) }.onFailure { error ->
            lastError = "kết quả: ${error.javaClass.simpleName}: ${error.message}"
            synchronized(lock) { slots.forEach { it.inFlight = false } }
        }
        // Gửi ngay khung đã chuẩn bị trong lúc model chạy → không phải đợi camera ra khung mới
        landmarker?.let { tryDispatch(it) }
    }

    private fun dispatchResult(result: HandLandmarkerResult) {
        val timestamp = result.timestampMs()
        val nowMs = SystemClock.uptimeMillis()
        var inferenceMs = 0L
        var captureAtMs = 0L
        synchronized(lock) {
            val slot = slots.firstOrNull { it.inFlight && it.inFlightTs == timestamp }
                ?: slots.firstOrNull { it.inFlight }
            if (slot != null) {
                inferenceMs = nowMs - slot.submitAt
                captureAtMs = slot.inFlightCaptureAt
                slot.inFlight = false
            }
        }

        val hands = ArrayList<RawHand>(result.landmarks().size)
        val handedness = result.handednesses()
        val worldAll = runCatching { result.worldLandmarks() }.getOrDefault(emptyList())
        result.landmarks().forEachIndexed { index, points ->
            val category = handedness.getOrNull(index)?.firstOrNull()
            val array = FloatArray(21 * 3)
            for (i in 0 until minOf(21, points.size)) {
                val point = points[i]
                array[i * 3] = point.x()
                array[i * 3 + 1] = point.y()
                array[i * 3 + 2] = point.z()
            }
            val worldArray = FloatArray(21 * 3)
            val worldPoints = worldAll.getOrNull(index)
            if (worldPoints != null) {
                for (i in 0 until minOf(21, worldPoints.size)) {
                    val point = worldPoints[i]
                    worldArray[i * 3] = point.x()
                    worldArray[i * 3 + 1] = point.y()
                    worldArray[i * 3 + 2] = point.z()
                }
            }
            hands += RawHand(
                rawLabel = category?.categoryName(),
                score = category?.score() ?: 0f,
                points = array,
                world = worldArray
            )
        }
        onOutput?.invoke(
            Output(
                hands = hands,
                timestampMs = timestamp,
                inferenceMs = inferenceMs,
                captureAtMs = captureAtMs,
                delayMs = if (captureAtMs > 0) nowMs - captureAtMs else 0L
            )
        )
    }

    /**
     * Thay model đang chạy bằng bản khác mà **không** đóng bản cũ khi nó còn khung đang bay.
     * `HandLandmarker.close()` lúc `detectAsync` chưa trả kết quả là native crash (SIGSEGV,
     * không có stacktrace Java) — đúng lúc model đang chạy nặng nhất, tức lúc có bàn tay.
     */
    private fun retire(old: HandLandmarker?) {
        if (old == null) return
        thread(name = "hand-model-retire", isDaemon = true) {
            val deadline = SystemClock.uptimeMillis() + RETIRE_TIMEOUT_MS
            while (synchronized(lock) { slots.any { it.inFlight } } &&
                SystemClock.uptimeMillis() < deadline
            ) {
                Thread.sleep(20)
            }
            runCatching { old.close() }
        }
    }

    fun close() {
        val current = landmarker
        landmarker = null
        isReady = false
        // KHÔNG xoá cờ inFlight: cờ này tự hết khi kết quả cuối về, nhờ vậy retire biết lúc nào
        // được phép đóng model và recycle bitmap.
        synchronized(lock) { slots.forEach { it.pending = false } }
        if (current == null) {
            slots.forEach { runCatching { it.converter.release() } }
            return
        }
        thread(name = "hand-model-close", isDaemon = true) {
            val deadline = SystemClock.uptimeMillis() + RETIRE_TIMEOUT_MS
            while (synchronized(lock) { slots.any { it.inFlight } } &&
                SystemClock.uptimeMillis() < deadline
            ) {
                Thread.sleep(20)
            }
            runCatching { current.close() }
            // Bitmap của bộ chuyển chỉ được recycle khi chắc chắn không còn khung nào đọc nó
            slots.forEach { runCatching { it.converter.release() } }
        }
    }

    companion object {
        const val MODEL_ASSET = "hand_landmarker.task"
        const val MAX_HANDS = 2

        /** 1 khe đang suy luận + 1 khe chờ khung kế tiếp. */
        const val SLOT_COUNT = 2

        /** Không có kết quả trong 2 s → coi như model treo. */
        const val STUCK_TIMEOUT_MS = 2_000L

        /** Chờ tối đa 3 s cho khung đang bay trước khi đóng model cũ. */
        const val RETIRE_TIMEOUT_MS = 3_000L
    }
}
