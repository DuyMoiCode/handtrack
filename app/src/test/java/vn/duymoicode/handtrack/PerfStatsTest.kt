package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.vision.PerfMonitor
import vn.duymoicode.handtrack.vision.RollingStats
import vn.duymoicode.handtrack.vision.WindowedStat

/**
 * Thống kê trượt là nền của mọi con số trong báo cáo — sai ở đây thì mọi kết luận về FPS đều sai.
 */
class RollingStatsTest {

    @Test
    fun meanUsesOnlySamplesInsideWindow() {
        val stats = RollingStats(windowMs = 5_000)
        stats.add(10f, 0)
        stats.add(20f, 1_000)
        stats.add(30f, 2_000)
        // thời gian chỉ đi tới: hỏi tại 3 s trước (còn đủ ba mẫu)
        assertEquals(20f, stats.mean(3_000), 0.001f)
        // rồi tại 6 s: mẫu ở 0 s đã ra khỏi cửa sổ 5 s → còn 20 và 30
        assertEquals(25f, stats.mean(6_000), 0.001f)
    }

    @Test
    fun emptyWindowReturnsZero() {
        val stats = RollingStats(windowMs = 1_000)
        assertEquals(0f, stats.mean(0), 0.001f)
        assertEquals(0, stats.count(0))
        stats.add(50f, 0)
        // quá lâu không có mẫu mới → cửa sổ rỗng, không giữ số cũ
        assertEquals(0f, stats.mean(10_000), 0.001f)
    }

    @Test
    fun capacityKeepsNewestSamples() {
        val stats = RollingStats(windowMs = 60_000, capacity = 4)
        var now = 0L
        repeat(10) { index ->
            stats.add(index.toFloat(), now)
            now += 100
        }
        // chỉ giữ 4 mẫu mới nhất: 6,7,8,9 → trung bình 7.5
        assertEquals(7.5f, stats.mean(now), 0.001f)
        assertEquals(4, stats.count(now))
    }

    @Test
    fun windowedStatSeparatesShortAndLongTerm() {
        val stat = WindowedStat(shortWindowMs = 5_000, longWindowMs = 30_000)
        var now = 0L
        // 20 mẫu "chậm" 100 ms trong 20 s đầu
        repeat(20) {
            stat.add(100f, now)
            now += 1_000
        }
        // 3 mẫu "nhanh" 10 ms ở 3 giây cuối
        repeat(3) {
            stat.add(10f, now)
            now += 500
        }
        val shortMean = stat.shortMean(now)
        val longMean = stat.longMean(now)
        assertTrue("trung bình 5 s phải phản ánh các mẫu nhanh ($shortMean)", shortMean < 60f)
        assertTrue("trung bình 30 s phải còn pha chậm ($longMean)", longMean > 40f)
    }
}

/**
 * Ba loại FPS phải đo riêng — lỗi hay gặp là báo "FPS" bằng số khung camera tới app trong khi
 * model chỉ trả kết quả 13 lần/giây.
 */
class PerfMonitorTest {

    @Test
    fun cameraAiAndRenderFpsAreIndependent() {
        val perf = PerfMonitor()
        var now = 0L
        // camera 60 khung/giây
        repeat(120) {
            perf.onCameraFrame(now)
            now += 16
        }
        // nhưng model chỉ trả 15 kết quả/giây
        var aiNow = 0L
        repeat(30) {
            perf.onResult(inferenceMs = 48, delayMs = 55, nowMs = aiNow)
            aiNow += 66
        }
        // và overlay chỉ vẽ 15 lần/giây
        var drawNow = 0L
        repeat(30) {
            perf.onRendered(drawMs = 2f, endToEndMs = 70, nowMs = drawNow)
            drawNow += 66
        }

        val snapshot = perf.snapshot(2_000)
        assertTrue("camera phải ~60 (${snapshot.cameraFps})", snapshot.cameraFps in 50f..70f)
        assertTrue("AI phải ~15 (${snapshot.aiFps})", snapshot.aiFps in 12f..18f)
        assertTrue("vẽ phải ~15 (${snapshot.renderFps})", snapshot.renderFps in 12f..18f)
    }

    @Test
    fun dropsAreCountedPerSecondThenForgotten() {
        val perf = PerfMonitor()
        repeat(5) { perf.onDrop(1_000L) }
        assertEquals(5, perf.snapshot(1_500).dropsPerSecond)
        // sau hơn 1 giây không có khung rơi mới, bộ đếm phải về 0
        assertEquals(0, perf.snapshot(3_000).dropsPerSecond)
    }

    @Test
    fun stageAveragesKeepLongWindowForThermalTrend() {
        val perf = PerfMonitor()
        var now = 0L
        // 1 s đầu: 20 ms/khung
        repeat(20) {
            perf.onResult(inferenceMs = 20, delayMs = 25, nowMs = now)
            now += 100
        }
        // sau đó 40 ms/khung (máy nóng)
        var hot = 6_000L
        repeat(30) {
            perf.onResult(inferenceMs = 40, delayMs = 45, nowMs = hot)
            hot += 200
        }
        val snapshot = perf.snapshot(hot)
        assertEquals("trung bình 5 s phải là 40 ms", 40f, snapshot.inferenceShortMs, 0.5f)
        assertTrue(
            "trung bình 30 s phải cao hơn 20 để thấy xu hướng nóng (${snapshot.inferenceLongMs})",
            snapshot.inferenceLongMs > 20f
        )
    }

    @Test
    fun convertAndDrawTimesAreTracked() {
        val perf = PerfMonitor()
        perf.onConvert(4f, 0)
        perf.onConvert(6f, 100)
        perf.onRendered(drawMs = 3f, endToEndMs = 60, nowMs = 100)
        val snapshot = perf.snapshot(200)
        assertEquals(5f, snapshot.convertMs, 0.001f)
        assertEquals(3f, snapshot.drawMs, 0.001f)
    }
}
