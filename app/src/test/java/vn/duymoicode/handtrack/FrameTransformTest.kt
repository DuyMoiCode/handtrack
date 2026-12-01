package vn.duymoicode.handtrack

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.duymoicode.handtrack.camera.FrameTransform

/**
 * Phép xoay + thu nhỏ ảnh camera. Sai chiều xoay (90° ↔ 270°) sẽ làm khung xương lệch 180°
 * so với bàn tay, nên phải khoá bằng test chứ không nhìn bằng mắt.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FrameTransformTest {

    private val sourceWidth = 160
    private val sourceHeight = 90

    /** Ảnh thử: nửa trái đỏ, nửa phải xanh (để nhận ra chiều xoay). */
    private fun source(): Bitmap {
        val bitmap = Bitmap.createBitmap(sourceWidth, sourceHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLUE)
        canvas.drawRect(0f, 0f, sourceWidth / 2f, sourceHeight.toFloat(), Paint().apply { color = Color.RED })
        return bitmap
    }

    private fun render(rotation: Int, targetW: Int, targetH: Int): Bitmap {
        val src = source()
        val plan = FrameTransform.plan(sourceWidth, sourceHeight, rotation, targetW, targetH)
        val dst = Bitmap.createBitmap(plan.outWidth, plan.outHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(dst)
        canvas.drawColor(Color.BLACK)
        canvas.concat(FrameTransform.matrixFor(plan, sourceWidth, sourceHeight, Matrix()))
        canvas.drawBitmap(
            src,
            Rect(0, 0, sourceWidth, sourceHeight),
            RectF(0f, 0f, sourceWidth.toFloat(), sourceHeight.toFloat()),
            Paint()
        )
        return dst
    }

    private fun isRed(color: Int) = Color.red(color) > 200 && Color.green(color) < 60 && Color.blue(color) < 60
    private fun isBlue(color: Int) = Color.blue(color) > 200 && Color.red(color) < 60

    @Test
    fun planSwapsDimensionsForQuarterTurns() {
        val p90 = FrameTransform.plan(1280, 720, 90, 960, 540)
        assertEquals(540, p90.outWidth)
        assertEquals(960, p90.outHeight)
        assertEquals(0.75f, p90.scale, 1e-4f)

        val p180 = FrameTransform.plan(1280, 720, 180, 640, 360)
        assertEquals(640, p180.outWidth)
        assertEquals(360, p180.outHeight)
        assertEquals(0.5f, p180.scale, 1e-4f)

        val p0 = FrameTransform.plan(1280, 720, 0, 1280, 720)
        assertEquals(1280, p0.outWidth)
        assertEquals(720, p0.outHeight)
        assertEquals(1f, p0.scale, 1e-4f)
    }

    @Test
    fun ninetyDegreesRotatesClockwise() {
        // xoay CW: nửa trái (đỏ) của ảnh gốc phải nằm ở NỬA TRÊN của ảnh đích
        val out = render(rotation = 90, targetW = 96, targetH = 54)
        assertEquals(54, out.width)
        assertEquals(96, out.height)
        assertTrue("nửa trên phải là đỏ", isRed(out.getPixel(out.width / 4, out.height / 4)))
        assertTrue("nửa dưới phải là xanh", isBlue(out.getPixel(out.width / 4, out.height * 3 / 4)))
    }

    @Test
    fun twoHundredSeventyDegreesRotatesOppositeWay() {
        val out = render(rotation = 270, targetW = 96, targetH = 54)
        assertTrue("nửa trên phải là xanh", isBlue(out.getPixel(out.width / 4, out.height / 4)))
        assertTrue("nửa dưới phải là đỏ", isRed(out.getPixel(out.width / 4, out.height * 3 / 4)))
    }

    @Test
    fun oneHundredEightyDegreesFlipsBothAxes() {
        val out = render(rotation = 180, targetW = 160, targetH = 90)
        assertEquals(160, out.width)
        // quay 180°: nửa đỏ sang phải, nửa xanh sang trái (và lộn cả trên-dưới)
        assertTrue("góc trên-trái phải là xanh", isBlue(out.getPixel(4, 4)))
        assertTrue("góc dưới-trái phải là xanh", isBlue(out.getPixel(4, out.height - 5)))
        assertTrue("góc trên-phải phải là đỏ", isRed(out.getPixel(out.width - 5, 4)))
        assertTrue("góc dưới-phải phải là đỏ", isRed(out.getPixel(out.width - 5, out.height - 5)))
    }

    @Test
    fun downscaleKeepsWholeFrame() {
        // thu nhỏ chỉ đổi kích thước, không cắt: vẫn thấy cả hai nửa màu
        val out = render(rotation = 0, targetW = 64, targetH = 36)
        assertEquals(64, out.width)
        assertEquals(36, out.height)
        assertTrue(isRed(out.getPixel(8, 18)))
        assertTrue(isBlue(out.getPixel(56, 18)))
    }
}
