package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.render.ViewMapper
import java.io.File
import java.util.Locale

/**
 * Dùng landmark THẬT (model hand_landmarker.task chạy trên ảnh chụp bàn tay) để kiểm tra
 * phép quy đổi toạ độ với màn hình thật 1080×2400.
 *
 * Xuất thêm CSV toạ độ pixel để script Python dựng lại "màn hình điện thoại" và đối chiếu
 * bằng mắt: skeleton phải nằm đúng trên bàn tay.
 */
class MappingProbeTest {

    private data class HandPoint(val index: Int, val x: Float, val y: Float)

    private fun loadCsv(name: String): List<HandPoint> {
        val stream = javaClass.classLoader!!.getResourceAsStream("handdata/$name")
            ?: error("thiếu resource handdata/$name")
        val lines = stream.bufferedReader().readLines().drop(1)
        return lines.filter { it.isNotBlank() }.map { line ->
            val cells = line.split(",")
            HandPoint(cells[1].toInt(), cells[2].toFloat(), cells[3].toFloat())
        }
    }

    /** Ghi toạ độ pixel ra build/mapdump; trả về số khớp nằm trong khung hình. */
    private fun dump(name: String, points: List<HandPoint>, layout: ViewMapper.Layout): Int {
        val outDir = File("build/mapdump").apply { mkdirs() }
        val out = File(outDir, name)
        var inside = 0
        out.printWriter().use { writer ->
            writer.println("index,x_px,y_px")
            points.forEach { point ->
                val x = ViewMapper.viewX(layout, point.x, mirror = true)
                val y = ViewMapper.viewY(layout, point.y)
                writer.println(
                    "${point.index}," +
                        "%.3f".format(Locale.US, x) + "," +
                        "%.3f".format(Locale.US, y)
                )
                if (x in 0f..layout.viewWidth && y in 0f..layout.viewHeight) inside++
            }
        }
        assertTrue("không ghi được CSV", out.length() > 0)
        println("mapping dump: ${out.absolutePath} · trong khung: $inside/${points.size}")
        return inside
    }

    @Test
    fun realLandmarksMapOn16by9AnalysisStream() {
        // Luồng phân tích 1280×720 dựng dọc → ảnh đưa vào model 720×1280; view 1080×2400, camera trước
        val points = loadCsv("open_left_916_landmarks.csv")
        assertEquals("phải đủ 21 khớp", 21, points.size)

        val layout = ViewMapper.layout(
            imageWidth = 720, imageHeight = 1280, viewWidth = 1080f, viewHeight = 2400f
        )
        // FILL_CENTER: phóng theo chiều cao, chỉ cắt 10% mỗi bên
        assertEquals(1.875f, layout.scale, 1e-3f)
        assertEquals(1350f, layout.displayedWidth, 0.01f)
        assertEquals(-135f, layout.offsetX, 0.01f)
        assertEquals(0f, layout.offsetY, 0.01f)

        val inside = dump("open_left_916_view.csv", points, layout)
        // Ảnh mẫu chụp sát bàn tay nên vài đầu ngón nằm ngoài rìa — preview cũng cắt đúng như vậy.
        // Điều cần chặn là LỆCH HỆ TRỤC: nếu sai scale/offset thì điểm sẽ văng rất xa khung.
        val overshoot = points.maxOf { point ->
            val x = ViewMapper.viewX(layout, point.x, mirror = true)
            maxOf(0f, -x, x - 1080f)
        }
        assertTrue("quá nhiều khớp bị cắt khỏi màn hình: còn $inside/21", inside >= 15)
        assertTrue("toạ độ lệch hệ trục (văng ${overshoot}px khỏi khung)", overshoot < 250f)
    }

    @Test
    fun realLandmarksMapOn4by3AnalysisStream() {
        // Trường hợp máy chỉ có 4:3 cho luồng phân tích → cắt hai bên nhiều hơn
        val points = loadCsv("open_left_portrait_landmarks.csv")
        assertEquals(21, points.size)

        val layout = ViewMapper.layout(
            imageWidth = 720, imageHeight = 960, viewWidth = 1080f, viewHeight = 2400f
        )
        assertEquals(2.5f, layout.scale, 1e-3f)
        assertEquals(-360f, layout.offsetX, 0.01f)

        val inside = dump("open_left_portrait_view.csv", points, layout)
        assertTrue("quá nhiều khớp bị cắt khỏi màn hình: còn $inside/21", inside >= 15)
    }

    @Test
    fun mirrorKeepsLandmarksSymmetric() {
        val layout = ViewMapper.layout(720, 1280, 1080f, 2400f)
        val points = loadCsv("open_left_916_landmarks.csv")
        points.take(6).forEach { point ->
            val plain = ViewMapper.viewX(layout, point.x, mirror = false)
            val mirrored = ViewMapper.viewX(layout, point.x, mirror = true)
            assertEquals("khớp ${point.index} không đối xứng", 1080f, plain + mirrored, 0.01f)
        }
    }
}
