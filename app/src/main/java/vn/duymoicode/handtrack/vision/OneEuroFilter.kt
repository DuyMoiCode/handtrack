package vn.duymoicode.handtrack.vision

/**
 * Bộ lọc One Euro (Casiez et al.) cho toạ độ landmark.
 *
 * Vì sao không dùng EMA cố định: EMA làm mượt thì tăng độ trễ, mà tay di chuyển nhanh lại
 * đúng lúc cần bám chính xác. One Euro tự nới ngưỡng theo tốc độ: đứng yên → lọc mạnh
 * (hết rung), di chuyển nhanh → gần như không lọc (không trễ).
 *
 * Toàn bộ là toán học thuần, test được trên JVM.
 */
class OneEuroFilter(
    private val size: Int,
    private val minCutoff: Float = 2.0f,
    private val beta: Float = 4.0f,
    private val derivativeCutoff: Float = 1.0f
) {

    private val previous = FloatArray(size) { Float.NaN }
    private val derivative = FloatArray(size)
    private val output = FloatArray(size)

    fun reset() {
        previous.fill(Float.NaN)
        derivative.fill(0f)
        output.fill(0f)
    }

    /** @param dtSeconds thời gian thực giữa hai khung (giây). */
    fun filter(input: FloatArray, dtSeconds: Float): FloatArray {
        require(input.size == size) { "cần ${size} giá trị, nhận ${input.size}" }
        val dt = dtSeconds.coerceIn(1f / 240f, 1f / 5f)
        val dAlpha = smoothingFactor(derivativeCutoff, dt)
        for (i in 0 until size) {
            val x = input[i]
            val prev = previous[i]
            if (prev.isNaN()) {
                previous[i] = x
                derivative[i] = 0f
                output[i] = x
                continue
            }
            val rawDerivative = (x - prev) / dt
            val filteredDerivative = derivative[i] + dAlpha * (rawDerivative - derivative[i])
            derivative[i] = filteredDerivative
            val cutoff = minCutoff + beta * kotlin.math.abs(filteredDerivative)
            val alpha = smoothingFactor(cutoff, dt)
            val y = prev + alpha * (x - prev)
            previous[i] = y
            output[i] = y
        }
        return output
    }

    private fun smoothingFactor(cutoff: Float, dt: Float): Float {
        val tau = 1f / (2f * Math.PI.toFloat() * cutoff)
        return 1f / (1f + tau / dt)
    }
}
