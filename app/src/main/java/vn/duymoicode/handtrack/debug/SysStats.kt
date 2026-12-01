package vn.duymoicode.handtrack.debug

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import java.io.File

/**
 * Đọc các số "của máy": CPU, RAM, nhiệt độ pin, mức thermal, và thử đọc mức bận GPU.
 *
 * Không có API công khai cho %GPU → đọc trực tiếp file thống kê của driver Adreno
 * (`/sys/class/kgsl/kgsl-3d0/gpubusy`). Máy không cho đọc (phần lớn ROM thương mại) thì trả
 * `null` và báo cáo ghi rõ "n/a" — không đoán bừa.
 */
class SysStats(private val context: Context) {

    private var lastProcTicks = 0L
    private var lastProcAt = 0L
    private var lastTotalTicks = 0L
    private var lastIdleTicks = 0L
    private var lastCpuAt = 0L
    private val memoryInfo = Debug.MemoryInfo()
    private val activityManager =
        context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager

    /** %CPU của riêng app (100 % = một nhân chạy hết công suất). */
    var processCpuPercent: Int = 0
        private set

    /** %CPU toàn máy; **-1** khi ROM không cho đọc `/proc/stat`. */
    var systemCpuPercent: Int = -1
        private set

    var ramMb: Int = 0
        private set

    var batteryTempC: Float = 0f
        private set

    /** 0 = không nóng · 1..3 = bắt đầu hạ xung · 4..6 = hạ mạnh. */
    var thermalStatus: Int = -1
        private set

    /** %GPU nếu đọc được (Adreno), null nếu ROM chặn. */
    var gpuPercent: Int? = null
        private set

    fun sample() {
        val now = SystemClock.elapsedRealtime()
        sampleCpu(now)
        sampleSystemCpu(now)
        ramMb = runCatching {
            activityManager.getProcessMemoryInfo(intArrayOf(Process.myPid()))
            Debug.getMemoryInfo(memoryInfo)
            memoryInfo.totalPss / 1024
        }.getOrDefault(0)
        batteryTempC = readBatteryTemp()
        thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { powerManager.currentThermalStatus }.getOrDefault(-1)
        } else {
            -1
        }
        gpuPercent = readGpuBusy()
    }

    private fun sampleCpu(now: Long) {
        val ticks = runCatching {
            val text = File("/proc/self/stat").readText()
            val fields = text.substringAfterLast(')').trim().split(' ')
            // sau ')' thì field[0] là state; utime = field[11], stime = field[12]
            fields[11].toLong() + fields[12].toLong()
        }.getOrNull() ?: return
        if (lastProcAt != 0L) {
            val dt = (now - lastProcAt).coerceAtLeast(1L)
            val dTicks = (ticks - lastProcTicks).coerceAtLeast(0L)
            // 100 % = MỘT nhân chạy hết công suất (có thể vượt 100 khi model chạy nhiều luồng)
            processCpuPercent =
                ((dTicks * 100_000.0) / (dt * CLOCK_TICKS_PER_SECOND)).toInt().coerceIn(0, 800)
        }
        lastProcTicks = ticks
        lastProcAt = now
    }

    private fun sampleSystemCpu(now: Long) {
        val line = runCatching { File("/proc/stat").useLines { it.first() } }.getOrNull()
        if (line == null) {
            systemCpuPercent = -1
            return
        }
        val parts = line.trim().split(Regex("\\s+"))
        if (parts.size < 5) return
        val user = parts[1].toLongOrNull() ?: return
        val nice = parts[2].toLongOrNull() ?: 0
        val system = parts[3].toLongOrNull() ?: 0
        val idle = parts[4].toLongOrNull() ?: 0
        val iowait = parts.getOrNull(5)?.toLongOrNull() ?: 0
        val irq = parts.getOrNull(6)?.toLongOrNull() ?: 0
        val softirq = parts.getOrNull(7)?.toLongOrNull() ?: 0
        val total = user + nice + system + idle + iowait + irq + softirq
        if (lastCpuAt != 0L) {
            val dTotal = (total - lastTotalTicks).coerceAtLeast(1L)
            val dIdle = (idle + iowait - lastIdleTicks).coerceAtLeast(0L)
            systemCpuPercent = (((dTotal - dIdle) * 100) / dTotal).toInt().coerceIn(0, 100)
        }
        lastTotalTicks = total
        lastIdleTicks = idle + iowait
        lastCpuAt = now
    }

    private fun readBatteryTemp(): Float = runCatching {
        val intent: Intent? = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        tenths / 10f
    }.getOrDefault(0f)

    private fun readGpuBusy(): Int? = runCatching {
        val text = File("/sys/class/kgsl/kgsl-3d0/gpubusy").readText().trim()
        val parts = text.split(Regex("\\s+"))
        if (parts.size < 2) return null
        val busy = parts[0].toLong()
        val total = parts[1].toLong()
        if (total <= 0) return null
        ((busy * 100) / total).toInt()
    }.getOrNull()

    /** Vài dòng mô tả khi chia sẻ log, để đọc số có ngữ cảnh. */
    fun summary(): String = buildString {
        append("ram=${ramMb}MB cpu=${processCpuPercent}% ")
        append("sys=${if (systemCpuPercent < 0) "n/a" else "$systemCpuPercent%"} ")
        append("gpu=${gpuPercent?.let { "$it%" } ?: "n/a"} ")
        append("pin=${String.format("%.1f", batteryTempC)}C thermal=$thermalStatus")
    }

    companion object {
        private const val CLOCK_TICKS_PER_SECOND = 100.0f
    }
}
