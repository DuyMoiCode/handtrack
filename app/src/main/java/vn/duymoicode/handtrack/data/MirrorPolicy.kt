package vn.duymoicode.handtrack.data

/**
 * Luật lật gương — một chỗ duy nhất, dùng cho **cả** preview lẫn khung xương.
 *
 * Lỗi đã gặp trên máy thật: preview không được CameraX lật (máy không hỗ trợ transform) nhưng
 * overlay vẫn lật theo cài đặt "camera trước" → khung xương ngược tay, ngón cái nằm sai phía.
 * Vì vậy mặc định tắt, và overlay chỉ lật khi preview thật sự đang lật.
 */
object MirrorPolicy {

    /** Preview/overlay có lật không: chỉ camera trước và chỉ khi người dùng bật. */
    fun mirrored(mirrorEnabled: Boolean, frontCamera: Boolean): Boolean =
        mirrorEnabled && frontCamera
}
