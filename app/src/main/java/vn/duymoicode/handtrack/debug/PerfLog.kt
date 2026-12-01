package vn.duymoicode.handtrack.debug

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ghi số đo hiệu năng ra file trong máy, mỗi giây một dòng, để gửi đi khi cần.
 *
 * Vì sao không tự gửi lên mạng như Melody: app này cố ý **không có quyền INTERNET**. Người dùng
 * bấm **Gửi log** → app mở hộp chia sẻ của hệ thống với nội dung log, chọn Telegram là xong.
 *
 * Ghi file theo lô 10 giây/lần (không đụng đĩa mỗi giây) và tự cắt bớt để không phình.
 */
class PerfLog(private val context: Context) {

    private val buffer = ArrayDeque<String>()
    private val startedAt = System.currentTimeMillis()
    private var lastFlushAt = 0L

    @Synchronized
    fun append(line: String) {
        val stamp = String.format(Locale.US, "%.1f", (System.currentTimeMillis() - startedAt) / 1000f)
        buffer.addLast("t=$stamp $line")
        while (buffer.size > MAX_LINES) buffer.removeFirst()

        val now = System.currentTimeMillis()
        if (now - lastFlushAt > FLUSH_INTERVAL_MS) {
            lastFlushAt = now
            flushLocked()
        }
    }

    /** Toàn bộ log hiện có (dùng khi chia sẻ). */
    @Synchronized
    fun text(): String = buildString {
        append("# HandTrack · log hiệu năng · ")
        append(SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date()))
        append('\n')
        buffer.forEach { append(it).append('\n') }
    }

    @Synchronized
    fun lineCount(): Int = buffer.size

    @Synchronized
    fun clear() {
        buffer.clear()
        runCatching { file().delete() }
    }

    private fun flushLocked() {
        runCatching {
            val target = file()
            if (target.exists() && target.length() > MAX_FILE_BYTES) {
                // giữ nửa sau của file cũ
                val kept = target.readLines().takeLast(MAX_LINES / 2)
                target.writeText(kept.joinToString("\n", postfix = "\n"))
            }
            target.appendText(buffer.takeLast(FLUSH_LINES).joinToString("\n", postfix = "\n"))
        }
    }

    private fun file(): File = File(context.filesDir, FILE_NAME)

    companion object {
        private const val FILE_NAME = "perf-log.txt"
        private const val MAX_LINES = 1_500        // ~25 phút ở 1 dòng/giây
        private const val FLUSH_LINES = 40
        private const val FLUSH_INTERVAL_MS = 10_000L
        private const val MAX_FILE_BYTES = 1_500_000L
    }
}
