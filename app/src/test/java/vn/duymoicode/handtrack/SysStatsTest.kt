package vn.duymoicode.handtrack

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.duymoicode.handtrack.debug.CrashGuard
import vn.duymoicode.handtrack.debug.PerfLog
import vn.duymoicode.handtrack.debug.SysStats

/**
 * Các bộ đọc số liệu máy phải **không bao giờ** làm app chết, kể cả khi ROM chặn file hệ thống
 * hay API nhiệt độ không có. Đây là test chịu lỗi, không phải test độ chính xác.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SysStatsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun samplingTwiceDoesNotThrowAndReadsRam() {
        val stats = SysStats(context)
        stats.sample()
        Thread.sleep(60)
        stats.sample()
        // Robolectric không mô phỏng PSS nên ramMb = 0 trong test; trên máy thật API này có số.
        // Điều cần khoá ở đây: đọc file hệ thống / thẻ nhớ nhiệt / API thermal đều không được ném lỗi.
        assertTrue("ramMb không được âm: ${stats.ramMb}", stats.ramMb >= 0)
        // GPU có thể là null trên ROM không cho đọc — chỉ cần không ném lỗi
        val summary = stats.summary()
        assertTrue("summary phải có đủ khoá: $summary", summary.contains("ram="))
        assertTrue("summary phải có nhiệt: $summary", summary.contains("pin="))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PerfLogTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun linesAreBufferedAndExposedForSharing() {
        val log = PerfLog(context)
        log.append("cam=30 ai=20 drop=1")
        log.append("cam=30 ai=21 drop=0")
        val text = log.text()
        assertTrue("log phải có tiêu đề", text.startsWith("# HandTrack"))
        assertTrue("phải giữ dòng 1: $text", text.contains("cam=30 ai=20 drop=1"))
        assertTrue("phải giữ dòng 2: $text", text.contains("cam=30 ai=21 drop=0"))
        assertTrue("mỗi dòng phải có mốc thời gian", text.contains("t="))
    }

    @Test
    fun braceOfCrashGuardStoresAndClearsReport() {
        CrashGuard.clear(context)
        CrashGuard.record(context, "thử", IllegalStateException("hỏng có chủ ý"))
        val report = CrashGuard.read(context) ?: error("phải đọc lại được báo cáo")
        assertTrue("báo cáo phải có chặng: $report", report.contains("thử"))
        assertTrue("báo cáo phải có thông điệp lỗi", report.contains("hỏng có chủ ý"))
        CrashGuard.clear(context)
        assertTrue("xoá xong phải rỗng", CrashGuard.read(context) == null)
    }
}
