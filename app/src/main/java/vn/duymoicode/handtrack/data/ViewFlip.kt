package vn.duymoicode.handtrack.data

/**
 * Hệ số lật cho **preview** (scaleX/scaleY của PreviewView).
 *
 * Vì sao cần cả hai trục: khi ROM làm preview lộn ngược ở màn ngang, sai số là một phép **quay
 * 180°** — tức lật **cả x lẫn y**. Chỉ lật y (một trục) sẽ biến ảnh thành ảnh *soi gương*, nên
 * khung xương (vẽ đúng) trông như bị lật sang bên kia. Đây đúng là lỗi đã gặp.
 *
 * Bốn tổ hợp = bốn phép: giữ nguyên · soi gương · quay 180° · quay 180° + soi gương.
 * Overlay **không** áp các hệ số này — landmark đã ở đúng hệ toạ độ màn hình.
 */
object ViewFlip {

    fun scaleSigns(mirrored: Boolean, flip180: Boolean): Pair<Float, Float> {
        val x = if (mirrored != flip180) -1f else 1f
        val y = if (flip180) -1f else 1f
        return x to y
    }
}
