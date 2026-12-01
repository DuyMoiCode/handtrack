package vn.duymoicode.handtrack.gesture

import android.content.Context
import org.json.JSONObject

/**
 * Lưu kết quả hiệu chỉnh trong máy (SharedPreferences). Không gửi đi đâu — app không có quyền mạng.
 *
 * Chỉ lưu **ngưỡng** (vài số thực) chứ không lưu landmark hay ảnh: nhẹ, riêng tư, và đủ để dựng lại
 * đúng hành vi.
 */
class TouchCalibrationStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("handtrack.touch", Context.MODE_PRIVATE)

    fun load(): TouchThresholds? {
        val raw = prefs.getString(KEY, null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            val perFinger = HashMap<PinchFinger, FingerThresholds>()
            val fingers = root.optJSONObject("fingers") ?: return null
            for (finger in PinchFinger.ALL) {
                val item = fingers.optJSONObject(finger.name) ?: continue
                perFinger[finger] = FingerThresholds(
                    enterScore = item.getDouble("enter").toFloat(),
                    releaseScore = item.getDouble("release").toFloat(),
                    approachScore = item.getDouble("approach").toFloat(),
                    quality = item.getDouble("quality").toFloat(),
                    calibrated = true
                )
            }
            TouchThresholds(perFinger = perFinger)
        }.getOrNull()
    }

    fun save(report: TouchCalibration.Report) {
        val fingers = JSONObject()
        for ((finger, calibration) in report.perFinger) {
            if (!calibration.accepted) continue
            fingers.put(
                finger.name,
                JSONObject()
                    .put("enter", calibration.enterScore.toDouble())
                    .put("release", calibration.releaseScore.toDouble())
                    .put("approach", (calibration.releaseScore * 0.75f).toDouble())
                    .put("quality", calibration.quality.toDouble())
            )
        }
        val root = JSONObject()
            .put("savedAt", System.currentTimeMillis())
            .put("fingers", fingers)
        prefs.edit().putString(KEY, root.toString()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    fun savedAt(): Long = runCatching {
        JSONObject(prefs.getString(KEY, null) ?: return 0L).optLong("savedAt", 0L)
    }.getOrDefault(0L)

    private companion object {
        const val KEY = "calibration"
    }
}
