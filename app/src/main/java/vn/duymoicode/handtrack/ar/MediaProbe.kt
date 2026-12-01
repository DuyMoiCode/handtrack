package vn.duymoicode.handtrack.ar

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri

/**
 * Đọc **tỉ lệ khung** của ảnh/video người dùng chọn, để thẻ AR tự khớp đúng hình.
 *
 * Không giải mã cả ảnh: chỉ đọc kích thước (`inJustDecodeBounds`) + hướng EXIF, nên rất nhẹ.
 * Video đọc qua `MediaMetadataRetriever` (có cả góc quay — video quay dọc trên điện thoại thường
 * lưu 1920×1080 kèm rotation 90, nếu bỏ qua sẽ ra thẻ nằm ngang trong khi hình là dọc).
 */
object MediaProbe {

    /** @return tỉ lệ rộng/cao đã tính hướng, hoặc null nếu không đọc được. */
    fun aspect(context: Context, uri: String, media: CardMedia): Float? = runCatching {
        when (media) {
            CardMedia.IMAGE -> imageAspect(context, uri)
            CardMedia.VIDEO -> videoAspect(context, uri)
            CardMedia.NONE -> null
        }
    }.getOrNull()

    /**
     * Số độ cần xoay ảnh để đúng chiều (EXIF). `BitmapFactory` **không** tự áp dụng EXIF, nên ảnh
     * chụp dọc bằng điện thoại sẽ nằm ngang nếu bỏ qua bước này.
     */
    fun imageRotation(context: Context, uri: String): Int = runCatching {
        val orientation = context.contentResolver.openInputStream(Uri.parse(uri))?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)

    private fun imageAspect(context: Context, uri: String): Float? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(Uri.parse(uri))?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null
        val w = options.outWidth
        val h = options.outHeight
        if (w <= 0 || h <= 0) return null

        val orientation = runCatching {
            context.contentResolver.openInputStream(Uri.parse(uri))?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull()
        // ảnh chụp dọc bằng điện thoại: pixel lưu ngang + cờ xoay 90/270 → phải đổi chỗ
        val rotated = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE
        return if (rotated) h.toFloat() / w else w.toFloat() / h
    }

    private fun videoAspect(context: Context, uri: String): Float? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(uri))
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: return null
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: return null
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            if (w <= 0 || h <= 0) return null
            if (rotation == 90 || rotation == 270) h.toFloat() / w else w.toFloat() / h
        } finally {
            runCatching { retriever.release() }
        }
    }
}
