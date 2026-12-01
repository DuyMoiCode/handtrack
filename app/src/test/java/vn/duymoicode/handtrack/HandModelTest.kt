package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.model.HandModel
import vn.duymoicode.handtrack.model.Handedness
import vn.duymoicode.handtrack.model.HandSide
import vn.duymoicode.handtrack.model.TipPalette

/** Cấu trúc bàn tay: 21 khớp, 21 xương, 5 đầu ngón có màu riêng. */
class HandModelTest {

    @Test
    fun has21LandmarksAnd5Tips() {
        assertEquals(21, HandModel.LANDMARK_COUNT)
        assertEquals(listOf(4, 8, 12, 16, 20), HandModel.TIP_INDICES.toList())
        HandModel.TIP_INDICES.forEach { assertTrue("khớp $it phải là đầu ngón", HandModel.isTip(it)) }
        assertFalse(HandModel.isTip(0))
        assertFalse(HandModel.isTip(5))
    }

    @Test
    fun connectionsMatchOfficialMediaPipeList() {
        // đúng 21 xương như HAND_CONNECTIONS của MediaPipe
        assertEquals(21, HandModel.CONNECTIONS.size)
        val edges = HandModel.CONNECTIONS.map { "${it[0]}-${it[1]}" }.toSet()
        assertEquals(21, edges.size) // không trùng cạnh
        HandModel.CONNECTIONS.forEach { edge ->
            assertEquals(2, edge.size)
            assertTrue("chỉ số khớp ngoài phạm vi: ${edge.toList()}", edge.all { it in 0..20 })
            assertTrue("không nối khớp với chính nó", edge[0] != edge[1])
        }
        // 3 đốt mỗi ngón (4 ngón dài) + 3 đốt ngón cái
        val expected = setOf(
            "0-1", "1-2", "2-3", "3-4",
            "0-5", "5-6", "6-7", "7-8",
            "5-9", "9-10", "10-11", "11-12",
            "9-13", "13-14", "14-15", "15-16",
            "13-17", "17-18", "18-19", "19-20",
            "0-17"
        )
        assertEquals(expected, edges)
    }

    @Test
    fun everyHandChainConnectsToWrist() {
        // mọi đầu ngón phải có đường liên tục về cổ tay (0)
        val adjacency = HashMap<Int, MutableSet<Int>>()
        HandModel.CONNECTIONS.forEach { (a, b) ->
            adjacency.getOrPut(a) { mutableSetOf() }.add(b)
            adjacency.getOrPut(b) { mutableSetOf() }.add(a)
        }
        fun reachable(from: Int, to: Int): Boolean {
            val seen = mutableSetOf(from)
            val queue = ArrayDeque(listOf(from))
            while (queue.isNotEmpty()) {
                val node = queue.removeFirst()
                if (node == to) return true
                adjacency[node].orEmpty().forEach { if (seen.add(it)) queue.addLast(it) }
            }
            return false
        }
        HandModel.TIP_INDICES.forEach { tip ->
            assertTrue("đầu ngón $tip không nối được về cổ tay", reachable(tip, HandModel.WRIST))
        }
    }

    @Test
    fun tipsHaveFiveDistinctColors() {
        val colors = HandModel.TIP_INDICES.map { TipPalette.colorOf(it) }
        assertEquals(5, colors.toSet().size)
        assertEquals(0xFFFF3B30.toInt(), TipPalette.colorOf(HandModel.THUMB_TIP))
        assertEquals(0xFF00E5FF.toInt(), TipPalette.colorOf(HandModel.INDEX_TIP))
        assertEquals(0xFFFFD400.toInt(), TipPalette.colorOf(HandModel.MIDDLE_TIP))
        assertEquals(0xFFB14BFF.toInt(), TipPalette.colorOf(HandModel.RING_TIP))
        assertEquals(0xFFFF6FB5.toInt(), TipPalette.colorOf(HandModel.PINKY_TIP))
    }

    @Test
    fun handednessMatchesModelOnUnmirroredCameraInput() {
        // Đo với model thật: ảnh chưa lật của tay phải → "Right"; lật gương → "Left".
        // ImageAnalysis không lật ảnh nên nhãn model đã đúng bên tay.
        assertEquals(HandSide.RIGHT, Handedness.resolve("Right", inputMirrored = false))
        assertEquals(HandSide.LEFT, Handedness.resolve("Left", inputMirrored = false))
        // Nếu ảnh đưa vào bị lật thì mới phải đảo lại
        assertEquals(HandSide.LEFT, Handedness.resolve("Right", inputMirrored = true))
        assertEquals(HandSide.RIGHT, Handedness.resolve("Left", inputMirrored = true))
        assertEquals(HandSide.UNKNOWN, Handedness.resolve(null, inputMirrored = false))
        assertEquals(HandSide.UNKNOWN, Handedness.resolve("", inputMirrored = true))
    }
}
