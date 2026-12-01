package vn.duymoicode.handtrack.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.camera.core.ImageProxy

/**
 * Đổi khung hình CameraX (RGBA_8888) thành Bitmap **đã xoay thẳng và thu nhỏ** đúng cỡ muốn
 * đưa vào MediaPipe.
 *
 * Vì sao tự thu nhỏ: CameraX chỉ trả về vài cỡ cố định (640×480, 1280×720, 1920×1080…), nên
 * "chọn 640×360" bằng ResolutionStrategy thực chất vẫn ra 1280×720 — đúng lỗi người dùng gặp.
 * Ở đây luồng camera cố định 1280×720, còn cỡ xử lý do app tự quyết: ảnh nhỏ hơn = copy ít hơn,
 * upload lên GPU ít hơn, model chạy nhanh hơn.
 *
 * Bitmap được tái dùng; xoay và thu nhỏ làm trong **một** lần vẽ.
 */
class FrameConverter {

    private var source: Bitmap? = null
    private var upright: Bitmap? = null
    private var sourceWidth = 0
    private var sourceHeight = 0

    private val matrix = Matrix()
    // Xoay 90/270 là bước nguyên khối → không cần nội suy, tắt lọc cho nhanh
    private val paint = Paint()
    private val srcRect = Rect()
    private val dstRect = RectF()

    /**
     * @return bitmap đã xoay thẳng, kích thước đúng [targetWidth]×[targetHeight] (hệ ngang);
     *         hợp lệ cho tới lần gọi [convert] tiếp theo.
     */
    fun convert(image: ImageProxy, targetWidth: Int, targetHeight: Int): Bitmap {
        val width = image.width
        val height = image.height
        val usable = image.format == android.graphics.PixelFormat.RGBA_8888

        val src: Bitmap
        if (usable) {
            val plane = image.planes[0]
            val rowStride = plane.rowStride
            val paddedWidth = if (rowStride >= width * 4 && rowStride % 4 == 0) rowStride / 4 else width
            val reusable = ensureSource(paddedWidth, height)
            val buffer = plane.buffer
            buffer.rewind()
            if (paddedWidth == width) {
                reusable.copyPixelsFromBuffer(buffer)
            } else {
                copyRows(buffer, reusable, width, height, rowStride)
            }
            src = reusable
        } else {
            // Máy hiếm không hỗ trợ RGBA: dùng đường chậm nhưng vẫn đúng
            src = image.toBitmap()
        }

        val plan = FrameTransform.plan(
            sourceWidth = width,
            sourceHeight = height,
            rotationDegrees = image.imageInfo.rotationDegrees,
            targetWidth = targetWidth,
            targetHeight = targetHeight
        )

        val dst = ensureUpright(plan.outWidth, plan.outHeight)
        val canvas = Canvas(dst)
        if (src !== upright && src !== source) canvas.drawColor(Color.BLACK)

        canvas.concat(FrameTransform.matrixFor(plan, width, height, matrix))
        srcRect.set(0, 0, width, height)
        dstRect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(src, srcRect, dstRect, paint)

        if (src !== source && src !== upright) src.recycle()
        return dst
    }

    private fun ensureSource(width: Int, height: Int): Bitmap {
        val existing = source
        if (existing != null && sourceWidth == width && sourceHeight == height && !existing.isRecycled) {
            return existing
        }
        existing?.recycle()
        sourceWidth = width
        sourceHeight = height
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { source = it }
    }

    private fun ensureUpright(width: Int, height: Int): Bitmap {
        val existing = upright
        if (existing != null && existing.width == width && existing.height == height && !existing.isRecycled) {
            return existing
        }
        existing?.recycle()
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { upright = it }
    }

    /** Hàng có padding: copy từng hàng vào mảng int rồi đẩy vào bitmap. */
    private fun copyRows(
        buffer: java.nio.ByteBuffer,
        dst: Bitmap,
        width: Int,
        height: Int,
        rowStride: Int
    ) {
        val rowInts = rowStride / 4
        val sourceInts = buffer.asIntBuffer()
        val row = IntArray(rowInts)
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            sourceInts.position(y * rowInts)
            sourceInts.get(row, 0, minOf(width, rowInts))
            System.arraycopy(row, 0, pixels, y * width, width)
        }
        dst.setPixels(pixels, 0, width, 0, 0, width, height)
    }

    fun release() {
        source?.recycle()
        upright?.recycle()
        source = null
        upright = null
        sourceWidth = 0
        sourceHeight = 0
    }
}
