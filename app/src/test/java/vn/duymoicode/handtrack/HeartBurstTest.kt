package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.ui.HeartBurst
import vn.duymoicode.handtrack.ui.HeartContact
import vn.duymoicode.handtrack.ui.HeartField
import kotlin.math.abs

/**
 * Hiệu ứng tim bay: quỹ đạo phải **tất định** (test lặp lại được) và nằm trong biên hợp lý
 * (không âm, không nhảy ra ngoài màn hình, tan dần rồi tắt).
 */
class HeartBurstTest {

    @Test
    fun fieldIsDeterministic() {
        // cùng seed + index → cùng giá trị, gọi bao nhiêu lần cũng vậy
        repeat(5) {
            assertEquals(
                HeartField.rise(0.5f, 3, 42),
                HeartField.rise(0.5f, 3, 42),
                0.0001f
            )
        }
        // seed khác → quỹ đạo khác
        assertTrue(
            "seed khác phải cho quỹ đạo khác",
            abs(HeartField.rise(0.5f, 3, 42) - HeartField.rise(0.5f, 3, 43)) > 0.5f
        )
        // unit() luôn trong [0,1]
        for (seed in 0..20) {
            for (index in 0 until HeartField.COUNT) {
                for (salt in 0..6) {
                    val v = HeartField.unit(seed, index, salt)
                    assertTrue("unit ngoài [0,1]: $v", v in 0f..1f)
                }
            }
        }
    }

    @Test
    fun heartsFlyUpwardsAndSlowDown() {
        // 0,35 s để mọi hạt đã qua độ trễ xuất phát (tối đa 0,28) → ai cũng đã nhích lên
        for (index in 0 until HeartField.COUNT) {
            val early = HeartField.rise(0.35f, index, 7)
            val mid = HeartField.rise(0.5f, index, 7)
            val end = HeartField.rise(1f, index, 7)
            assertTrue("tim phải bay lên (rise > 0): $early", early > 0f)
            assertTrue("rise phải tăng dần: $early → $mid → $end", early < mid && mid < end)
            assertEquals("hạt chưa tới giờ thì đứng yên", 0f, HeartField.rise(0f, index, 7), 0.001f)
            // chậm dần: nửa sau bay được ít hơn nửa đầu
            assertTrue("phải giảm tốc: ${end - mid} < $mid", (end - mid) < mid)
        }
    }

    @Test
    fun heartsFadeInThenOut() {
        assertEquals("bắt đầu trong suốt", 0f, HeartField.alpha(0f, 0, 5), 0.001f)
        assertEquals("kết thúc phải tắt hẳn", 0f, HeartField.alpha(1f, 0, 5), 0.001f)
        val peak = (1..9).map { HeartField.alpha(it / 10f, 0, 5) }.max()
        assertTrue("giữa đường phải rõ: $peak", peak > 0.5f)
        for (i in 0 until HeartField.COUNT) {
            for (step in 0..10) {
                val a = HeartField.alpha(step / 10f, i, 9)
                assertTrue("alpha ngoài [0,1]: $a", a in 0f..1f)
            }
        }
    }

    @Test
    fun scaleAndDriftStayBounded() {
        for (i in 0 until HeartField.COUNT) {
            for (step in 0..10) {
                val t = step / 10f
                val s = HeartField.scale(t, i, 3)
                assertTrue("scale quá nhỏ: $s", s >= 0f)
                assertTrue("scale quá lớn: $s", s <= 1.3f)
                val d = HeartField.drift(t, i, 3)
                assertTrue("drift quá xa: $d", abs(d) < 150f)
                val r = HeartField.rotation(t, i, 3)
                assertTrue("xoay quá nhiều: $r", abs(r) <= 25f)
            }
        }
    }

    @Test
    fun contactNeedsBothIndexFingersWithHysteresis() {
        val density = 2.75f
        // cách 20 dp → coi là chạm
        assertTrue(HeartContact.update(touching = false, distancePx = 20f * density, density = density))
        // cách 45 dp → chưa chạm (hai tay chỉ gần nhau, không được bắn tim)
        assertTrue(!HeartContact.update(touching = false, distancePx = 45f * density, density = density))
        // đang chạm mà xa 45 dp (dưới ngưỡng nhả 55 dp) → vẫn giữ, không nhấp nháy
        assertTrue(HeartContact.update(touching = true, distancePx = 45f * density, density = density))
        // xa hơn 55 dp → nhả
        assertTrue(!HeartContact.update(touching = true, distancePx = 60f * density, density = density))
        // chỉ một tay (khoảng cách vô cực) → không chạm
        assertTrue(!HeartContact.update(touching = false, distancePx = Float.MAX_VALUE, density = density))
    }

    @Test
    fun burstSpawnsContinuouslyWhileTouching() {
        assertTrue("đợt đầu phải phát ngay", HeartContact.shouldSpawn(nowMs = 5_000L, lastSpawnMs = 0L))
        assertTrue("chưa đủ nhịp thì chưa phát", !HeartContact.shouldSpawn(5_100L, 5_000L))
        assertTrue("đủ nhịp thì phát tiếp", HeartContact.shouldSpawn(5_260L, 5_000L))
    }

    @Test
    fun expiredBurstsArePruned() {
        val list = listOf(
            HeartBurst(1, 10f, 10f, 1_000L, 11),
            HeartBurst(2, 20f, 20f, 2_500L, 22),
            HeartBurst(3, 30f, 30f, 3_000L, 33)
        )
        // tại mốc 3 100 ms: đợt 1 (2 100 ms tuổi) đã tắt, hai đợt sau còn
        val kept = HeartField.prune(list, 3_100L)
        assertEquals(2, kept.size)
        assertEquals(listOf(2L, 3L), kept.map { it.id })
        // sau 4 800 ms thì sạch
        assertTrue(HeartField.prune(list, 4_800L).isEmpty())
        // tại 3 000 ms: đợt 1 đã quá 1,7 s nên bỏ, còn 2 đợt
        assertEquals(2, HeartField.prune(list, 3_000L).size)
        // đúng lúc vừa sinh thì còn nguyên
        assertEquals(3, HeartField.prune(list, 2_600L).size)
    }
}
