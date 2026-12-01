package vn.duymoicode.handtrack.debug

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ghi lỗi ra `filesDir/last-crash.txt` để lần mở sau hiện thẳng lên màn hình.
 *
 * Vì sao không gửi log lên mạng như Melody: app này cố ý **không có quyền INTERNET**
 * (không gửi ảnh camera đi đâu). Nên lỗi được lưu trong máy, lần sau hiện thành thẻ đỏ
 * có nút Sao chép / Gửi — người dùng tự gửi khi cần.
 */
object CrashGuard {

    private const val FILE_NAME = "last-crash.txt"
    private const val MAX_CHARS = 6000

    /** Bắt lỗi không xử lý được của toàn app (Java/Kotlin). */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, "chết app · luồng ${thread.name}", error) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Ghi lỗi đã bắt được ở một chặng cụ thể (không làm chết app). */
    fun record(context: Context, stage: String, error: Throwable) {
        runCatching { write(context.applicationContext, stage, error) }
    }

    fun read(context: Context): String? = runCatching {
        file(context).takeIf { it.exists() && it.length() > 0 }?.readText()?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }

    private fun write(context: Context, stage: String, error: Throwable) {
        val stack = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        val stamp = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date())
        val text = "$stage · $stamp\n$stack".take(MAX_CHARS)
        runCatching { file(context).writeText(text) }
    }

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)
}
