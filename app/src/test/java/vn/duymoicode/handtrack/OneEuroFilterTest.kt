package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.vision.FpsMeter
import vn.duymoicode.handtrack.vision.OneEuroFilter

/** Bộ lọc phải giảm rung khi tay đứng yên nhưng KHÔNG được trễ khi tay di chuyển nhanh. */
class OneEuroFilterTest {

    private fun std(values: List<Float>): Float {
        val mean = values.average().toFloat()
        return kotlin.math.sqrt(values.map { (it - mean) * (it - mean) }.average()).toFloat()
    }

    @Test
    fun reducesJitterOnStaticSignal() {
        val filter = OneEuroFilter(1)
        val dt = 1f / 30f
        val raw = ArrayList<Float>()
        val filtered = ArrayList<Float>()
        // dao động ±0.01 quanh 0.5, đúng kiểu landmark rung khi tay đứng yên
        for (i in 0 until 90) {
            val input = 0.5f + if (i % 2 == 0) 0.01f else -0.01f
            raw += input
            filtered += filter.filter(floatArrayOf(input), dt)[0]
        }
        val rawStd = std(raw.drop(5))
        val filteredStd = std(filtered.drop(5))
        println("rung gốc=$rawStd · sau lọc=$filteredStd")
        assertTrue("bộ lọc phải giảm rung: $rawStd -> $filteredStd", filteredStd < rawStd * 0.7f)
    }

    @Test
    fun followsFastMotionWithoutLag() {
        val filter = OneEuroFilter(1)
        val dt = 1f / 30f
        var output = 0f
        var input = 0f
        // tay quét ngang 0.06 mỗi khung (1.8 đơn vị/giây — rất nhanh)
        for (i in 0 until 40) {
            input = 0.1f + i * 0.02f
            output = filter.filter(floatArrayOf(input), dt)[0]
            if (i > 3) {
                val lag = input - output
                assertTrue("trễ quá nhiều ở khung $i: input=$input output=$output", lag < 0.06f)
            }
        }
        assertEquals(input, output, 0.06f)
    }

    @Test
    fun firstValuePassesThrough() {
        val filter = OneEuroFilter(2)
        val out = filter.filter(floatArrayOf(0.25f, 0.75f), 1f / 30f)
        assertEquals(0.25f, out[0], 1e-4f)
        assertEquals(0.75f, out[1], 1e-4f)
    }

    @Test
    fun resetForgetsHistory() {
        val filter = OneEuroFilter(1)
        filter.filter(floatArrayOf(0.2f), 1f / 30f)
        filter.filter(floatArrayOf(0.9f), 1f / 30f)
        filter.reset()
        // sau reset, giá trị mới phải đi qua nguyên vẹn (không bị kéo về 0.9)
        assertEquals(0.1f, filter.filter(floatArrayOf(0.1f), 1f / 30f)[0], 1e-4f)
    }

    @Test
    fun fpsMeterCountsFramesPerSecond() {
        val meter = FpsMeter(windowMs = 1000)
        var t = 0L
        repeat(31) {
            meter.tick(t)
            t += 33L
        }
        val fps = meter.current(t - 33L)
        assertTrue("fps = $fps", fps in 28f..32f)
    }

    @Test
    fun fpsMeterDropsToZeroWhenIdle() {
        val meter = FpsMeter(windowMs = 1000)
        meter.tick(0)
        meter.tick(33)
        assertEquals(0f, meter.current(5_000), 0.001f)
    }
}
