package vn.duymoicode.handtrack.vision

/**
 * Gom toàn bộ số đo hiệu năng của pipeline, tách rõ **ba loại FPS** (yêu cầu của báo cáo):
 *
 * - [cameraFps]  khung camera tới tay app (CameraX giao được bao nhiêu)
 * - [aiFps]      số lần model trả kết quả (nhận diện thật được bao nhiêu)
 * - [renderFps]  số lần lớp overlay vẽ lại (màn hình mượt tới đâu)
 *
 * và các chặng thời gian: chuyển ảnh → suy luận → trả kết quả → vẽ, cùng độ trễ đầu-cuối.
 * Mọi số đều có trung bình 5 s và 30 s.
 *
 * Ghi từ nhiều luồng (camera, MediaPipe, UI) nên mỗi hàm đều ngắn và có khoá riêng của nó.
 * Không hàm nào bị gọi từ đường vẽ mỗi khung ngoài [onRendered].
 */
class PerfMonitor {

    private val cameraFps = FpsMeter()
    private val aiFps = FpsMeter()
    private val renderFps = FpsMeter()

    private val convert = WindowedStat()
    private val inference = WindowedStat()
    private val callbackDelay = WindowedStat()
    private val endToEnd = WindowedStat()
    private val draw = WindowedStat()

    private val dropStamps = ArrayDeque<Long>()
    private var submitted = 0L
    private var dropped = 0L
    private var rendered = 0L

    @Volatile
    var delegateNote: String = "…"
        private set

    @Volatile
    var backendMs: Float = 0f
        private set

    /** Khung camera tới (kể cả khung bị bỏ vì trần FPS hoặc vì cả 2 khe bận). */
    fun onCameraFrame(nowMs: Long) {
        cameraFps.tick(nowMs)
    }

    fun onSubmit(nowMs: Long) {
        synchronized(this) { submitted++ }
    }

    /** Khung bị bỏ. [nowMs] để đếm số khung rơi trong 1 giây gần nhất. */
    fun onDrop(nowMs: Long) {
        synchronized(this) {
            dropped++
            dropStamps.addLast(nowMs)
            while (dropStamps.isNotEmpty() && nowMs - dropStamps.first() > 1_000L) {
                dropStamps.removeFirst()
            }
        }
    }

    fun onConvert(ms: Float, nowMs: Long) {
        convert.add(ms, nowMs)
    }

    /** [inferenceMs] thời gian model chạy; [delayMs] từ lúc gán mốc khung tới lúc nhận kết quả. */
    fun onResult(inferenceMs: Long, delayMs: Long, nowMs: Long) {
        aiFps.tick(nowMs)
        inference.add(inferenceMs.toFloat(), nowMs)
        callbackDelay.add(delayMs.toFloat(), nowMs)
    }

    /** Vẽ xong: độ trễ đầu-cuối tính từ lúc camera giao khung tới lúc hình đã vẽ. */
    fun onRendered(drawMs: Float, endToEndMs: Long, nowMs: Long) {
        renderFps.tick(nowMs)
        draw.add(drawMs, nowMs)
        endToEnd.add(endToEndMs.toFloat(), nowMs)
        synchronized(this) { rendered++ }
    }

    fun setDelegateNote(note: String) {
        delegateNote = note
    }

    fun snapshot(nowMs: Long): Snapshot {
        val drops = synchronized(this) {
            while (dropStamps.isNotEmpty() && nowMs - dropStamps.first() > 1_000L) {
                dropStamps.removeFirst()
            }
            Triple(dropStamps.size, submitted, dropped)
        }
        return Snapshot(
            cameraFps = cameraFps.current(nowMs),
            aiFps = aiFps.current(nowMs),
            renderFps = renderFps.current(nowMs),
            dropsPerSecond = drops.first,
            submittedTotal = drops.second,
            droppedTotal = drops.third,
            renderedTotal = synchronized(this) { rendered },
            convertMs = convert.shortMean(nowMs),
            inferenceShortMs = inference.shortMean(nowMs),
            inferenceLongMs = inference.longMean(nowMs),
            callbackDelayMs = callbackDelay.shortMean(nowMs),
            endToEndShortMs = endToEnd.shortMean(nowMs),
            endToEndLongMs = endToEnd.longMean(nowMs),
            drawMs = draw.shortMean(nowMs),
            inferenceSamples = inference.shortCount(nowMs),
            delegateNote = delegateNote
        )
    }

    fun reset() {
        cameraFps.reset()
        aiFps.reset()
        renderFps.reset()
        convert.reset()
        inference.reset()
        callbackDelay.reset()
        endToEnd.reset()
        draw.reset()
        synchronized(this) {
            dropStamps.clear()
            submitted = 0
            dropped = 0
            rendered = 0
        }
    }

    /** Ảnh chụp số đo tại một thời điểm — dữ liệu thuần, đọc ở UI không cần khoá. */
    data class Snapshot(
        val cameraFps: Float = 0f,
        val aiFps: Float = 0f,
        val renderFps: Float = 0f,
        val dropsPerSecond: Int = 0,
        val submittedTotal: Long = 0,
        val droppedTotal: Long = 0,
        val renderedTotal: Long = 0,
        val convertMs: Float = 0f,
        val inferenceShortMs: Float = 0f,
        val inferenceLongMs: Float = 0f,
        val callbackDelayMs: Float = 0f,
        val endToEndShortMs: Float = 0f,
        val endToEndLongMs: Float = 0f,
        val drawMs: Float = 0f,
        val inferenceSamples: Int = 0,
        val delegateNote: String = "…"
    )
}
