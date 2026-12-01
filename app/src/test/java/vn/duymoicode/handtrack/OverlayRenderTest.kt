package vn.duymoicode.handtrack

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.duymoicode.handtrack.model.HandFrame
import vn.duymoicode.handtrack.model.HandSide
import vn.duymoicode.handtrack.model.Landmark
import vn.duymoicode.handtrack.model.TipPalette
import vn.duymoicode.handtrack.model.TrackedHand
import vn.duymoicode.handtrack.ui.HandOverlayView

/**
 * Vẽ THẬT lớp overlay lên một Bitmap (Robolectric dùng Skia native) rồi kiểm tra điểm ảnh:
 * marker phải nằm đúng toạ độ đã tính, đúng màu của từng ngón.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OverlayRenderTest {

    private val viewWidth = 1080
    private val viewHeight = 2400
    private val imageWidth = 720
    private val imageHeight = 1280

    /** Bàn tay giả: mỗi khớp đặt theo công thức để biết trước toạ độ pixel. */
    private fun handFrame(mirror: Boolean = false): HandFrame {
        val landmarks = (0 until 21).map { index ->
            // x tăng dần theo khớp, y theo hàng để dễ nhìn
            Landmark(x = 0.20f + index * 0.025f, y = 0.90f - index * 0.03f, z = 0f)
        }
        return HandFrame(
            hands = listOf(TrackedHand(HandSide.RIGHT, 0.9f, landmarks)),
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            mirrored = mirror,
            timestampMs = 0L,
            latencyMs = 10L
        )
    }

    /**
     * TỰ KIỂM TRA cho màn NGANG: ảnh 1280×720 (máy nằm ngang, rotationDegrees = 0), view 2400×1080,
     * giữ nguyên hệ toạ độ overlay (flippedY = false, orientation = 0) — đúng cấu hình đang ship.
     * Marker phải nằm đúng pixel mà công thức FILL_CENTER cho ra, không lệch 180°.
     */
    @Test
    fun landscapeMarkerLandsAtTheComputedPixel() {
        val viewW = 2400
        val viewH = 1080
        val imgW = 1280
        val imgH = 720
        val scale = maxOf(viewW / imgW.toFloat(), viewH / imgH.toFloat())   // 1,875
        val offsetX = (viewW - imgW * scale) / 2f                           // 0
        val offsetY = (viewH - imgH * scale) / 2f                           // −135

        // đầu ngón trỏ ở (0,30 · 0,40) trong ảnh ngang
        val tipX = 0.30f
        val tipY = 0.40f
        val landmarks = (0 until 21).map { Landmark(0.5f, 0.5f, 0f) }.toMutableList()
        landmarks[8] = Landmark(tipX, tipY, 0f)
        landmarks[4] = Landmark(0.5f, 0.9f, 0f)
        val frame = HandFrame(
            hands = listOf(TrackedHand(HandSide.RIGHT, 0.9f, landmarks)),
            imageWidth = imgW,
            imageHeight = imgH,
            mirrored = false,
            timestampMs = 0L,
            latencyMs = 0L,
            flippedY = false,
            orientation = 0
        )

        val context: Context = ApplicationProvider.getApplicationContext()
        val view = HandOverlayView(context)
        view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(viewW, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(viewH, android.view.View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, viewW, viewH)
        view.submit(frame)
        val bitmap = Bitmap.createBitmap(viewW, viewH, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))

        val expectedX = (offsetX + tipX * imgW * scale).toInt()
        val expectedY = (offsetY + tipY * imgH * scale).toInt()
        var found = false
        for (dx in -12..12) for (dy in -12..12) {
            val px = (expectedX + dx).coerceIn(0, viewW - 1)
            val py = (expectedY + dy).coerceIn(0, viewH - 1)
            if (closeTo(bitmap.getPixel(px, py), TipPalette.INDEX)) found = true
        }
        assertTrue("không thấy marker ngón trỏ ở ($expectedX,$expectedY) trong khung ngang", found)
    }

    private fun render(frame: HandFrame): Bitmap {
        val context: Context = ApplicationProvider.getApplicationContext()
        val view = HandOverlayView(context)
        view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(viewWidth, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(viewHeight, android.view.View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, viewWidth, viewHeight)
        view.submit(frame)
        val bitmap = Bitmap.createBitmap(viewWidth, viewHeight, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return bitmap
    }

    /** Toạ độ pixel giống ViewMapper: scale 1.875, offsetX −135, offsetY 0. */
    private fun pixelOf(x: Float, y: Float, mirror: Boolean): Pair<Int, Int> {
        val displayW = imageWidth * 1.875f
        val px = -135f + x * displayW
        val mirrored = if (mirror) viewWidth - px else px
        return mirrored.toInt() to (y * imageHeight * 1.875f).toInt()
    }

    @Test
    fun indexTipMarkerIsCyanAtExpectedPixel() {
        val frame = handFrame()
        val bitmap = render(frame)
        val (x, y) = pixelOf(0.20f + 8 * 0.025f, 0.90f - 8 * 0.03f, mirror = false)
        val color = bitmap.getPixel(x, y)
        val expected = TipPalette.INDEX
        // tâm marker có thể là chấm trắng nhỏ → lấy vòng quanh
        val samples = (-8..8).flatMap { dx -> (-8..8).map { dy -> bitmap.getPixel(x + dx, y + dy) } }
        assertTrue(
            "không thấy marker cyan tại ($x,$y); màu tại tâm = ${Integer.toHexString(color)}",
            samples.any { closeTo(it, expected) }
        )
    }

    @Test
    fun thumbMarkerIsRedAndPinkyIsPink() {
        val frame = handFrame()
        val bitmap = render(frame)
        val thumb = pixelOf(0.20f + 4 * 0.025f, 0.90f - 4 * 0.03f, false)
        val pinky = pixelOf(0.20f + 20 * 0.025f, 0.90f - 20 * 0.03f, false)
        val thumbSamples = (-8..8).flatMap { dx -> (-8..8).map { dy -> bitmap.getPixel(thumb.first + dx, thumb.second + dy) } }
        val pinkySamples = (-8..8).flatMap { dx -> (-8..8).map { dy -> bitmap.getPixel(pinky.first + dx, pinky.second + dy) } }
        assertTrue("thiếu marker đỏ ở ngón cái", thumbSamples.any { closeTo(it, TipPalette.THUMB) })
        assertTrue("thiếu marker hồng ở ngón út", pinkySamples.any { closeTo(it, TipPalette.PINKY) })
    }

    @Test
    fun skeletonIsDrawnBetweenWristAndFingertip() {
        val frame = handFrame()
        val bitmap = render(frame)
        // điểm giữa khớp 0 và khớp 5 phải có nét sáng (không còn là nền đen)
        val a = pixelOf(0.20f, 0.90f, false)
        val b = pixelOf(0.20f + 5 * 0.025f, 0.90f - 5 * 0.03f, false)
        val midX = (a.first + b.first) / 2
        val midY = (a.second + b.second) / 2
        var brightest = 0
        for (dx in -6..6) for (dy in -6..6) {
            val pixel = bitmap.getPixel(midX + dx, midY + dy)
            brightest = maxOf(brightest, Color.red(pixel) + Color.green(pixel) + Color.blue(pixel))
        }
        assertTrue("không thấy nét xương giữa cổ tay và ngón trỏ (sáng=$brightest)", brightest > 300)
    }

    @Test
    fun mirroredFrameDrawsSkeletonOnOppositeSide() {
        val plain = render(handFrame(mirror = false))
        val mirrored = render(handFrame(mirror = true))
        val (x, y) = pixelOf(0.20f + 8 * 0.025f, 0.90f - 8 * 0.03f, mirror = false)
        val mirroredX = viewWidth - x
        assertTrue("bản không gương phải có marker cyan", hasCyanNear(plain, x, y))
        assertTrue("bản gương phải có marker cyan ở phía đối diện", hasCyanNear(mirrored, mirroredX, y))
    }

    /**
     * Hồi quy cho lỗi crash bản 0.1.3: cỡ ảnh 0 (biến kích thước chưa được gán) làm
     * `ViewMapper.layout` ném `IllegalArgumentException` ngay khi có bàn tay đầu tiên.
     * Giờ khung đó bị bỏ qua, app không được chết.
     */
    @Test
    fun frameWithZeroImageSizeIsIgnoredInsteadOfCrashing() {
        val bitmap = render(handFrame().copy(imageWidth = 0, imageHeight = 0))
        var nonBlack = 0
        for (x in 0 until viewWidth step 40) for (y in 0 until viewHeight step 40) {
            if (bitmap.getPixel(x, y) != 0) nonBlack++
        }
        assertTrue("không được vẽ gì khi chưa biết cỡ ảnh, nhưng có $nonBlack điểm", nonBlack == 0)
    }

    @Test
    fun emptyFrameDrawsNothing() {
        val bitmap = render(handFrame().copy(hands = emptyList()))
        var nonBlack = 0
        for (x in 0 until viewWidth step 40) for (y in 0 until viewHeight step 40) {
            if (bitmap.getPixel(x, y) != 0) nonBlack++
        }
        assertTrue("khung rỗng không được vẽ gì, nhưng có $nonBlack điểm", nonBlack == 0)
    }

    /**
     * Xuất ảnh PNG do CHÍNH lớp overlay của app vẽ, dùng landmark thật của model.
     * Ảnh này được script Python ghép lên khung camera để đối chiếu bằng mắt.
     */
    @Test
    fun dumpOverlayWithRealLandmarks() {
        val stream = javaClass.classLoader!!.getResourceAsStream("handdata/open_left_916_landmarks.csv")
            ?: error("thiếu landmark thật")
        val landmarks = stream.bufferedReader().readLines().drop(1)
            .filter { it.isNotBlank() }
            .map { line ->
                val cells = line.split(",")
                Landmark(cells[2].toFloat(), cells[3].toFloat(), cells[4].toFloat())
            }
        assertTrue("phải đủ 21 khớp", landmarks.size == 21)

        val frame = HandFrame(
            hands = listOf(TrackedHand(HandSide.LEFT, 0.9f, landmarks)),
            imageWidth = 720,
            imageHeight = 1280,
            mirrored = true,
            timestampMs = 0L,
            latencyMs = 12L
        )
        val bitmap = render(frame)
        val outDir = java.io.File("build/mapdump").apply { mkdirs() }
        val out = java.io.File(outDir, "overlay_real.png")
        out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("không ghi được ảnh overlay", out.length() > 0)
        println("overlay dump: ${out.absolutePath}")
    }

    private fun hasCyanNear(bitmap: Bitmap, x: Int, y: Int): Boolean {
        for (dx in -10..10) for (dy in -10..10) {
            val px = (x + dx).coerceIn(0, viewWidth - 1)
            val py = (y + dy).coerceIn(0, viewHeight - 1)
            if (closeTo(bitmap.getPixel(px, py), TipPalette.INDEX)) return true
        }
        return false
    }

    private fun closeTo(color: Int, expected: Int): Boolean {
        val dr = kotlin.math.abs(Color.red(color) - Color.red(expected))
        val dg = kotlin.math.abs(Color.green(color) - Color.green(expected))
        val db = kotlin.math.abs(Color.blue(color) - Color.blue(expected))
        return dr + dg + db < 90
    }
}
