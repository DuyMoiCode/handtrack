package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Test
import vn.duymoicode.handtrack.render.ViewMapper

/**
 * Quy đổi toạ độ landmark → pixel trên view phải khớp đúng cách PreviewView hiển thị
 * với FILL_CENTER (phóng đều, cắt giữa). Lệch ở đây là skeleton trôi khỏi tay.
 */
class ViewMapperTest {

    private val eps = 0.01f

    @Test
    fun centreOfImageLandsInCentreOfView() {
        val layout = ViewMapper.layout(
            imageWidth = 480, imageHeight = 640, viewWidth = 1080f, viewHeight = 2400f
        )
        assertEquals(540f, ViewMapper.viewX(layout, 0.5f, mirror = false), eps)
        assertEquals(1200f, ViewMapper.viewY(layout, 0.5f), eps)
        // tâm thì lật gương vẫn ở tâm
        assertEquals(540f, ViewMapper.viewX(layout, 0.5f, mirror = true), eps)
    }

    @Test
    fun portraitViewCropsSidesOfFourThreeStream() {
        // 480×640 dựng thẳng từ luồng 4:3; view 1080×2400 (20:9) → phải cắt hai bên
        val layout = ViewMapper.layout(480, 640, 1080f, 2400f)
        assertEquals(3.75f, layout.scale, eps)
        assertEquals(1800f, layout.displayedWidth, eps)   // rộng hơn view → bị cắt
        assertEquals(2400f, layout.displayedHeight, eps)
        assertEquals(-360f, layout.offsetX, eps)
        assertEquals(0f, layout.offsetY, eps)

        // mép trái ảnh nằm ngoài màn hình
        assertEquals(-360f, ViewMapper.viewX(layout, 0f, mirror = false), eps)
        assertEquals(1440f, ViewMapper.viewX(layout, 1f, mirror = false), eps)
    }

    @Test
    fun mirrorFlipsHorizontallyAroundViewCentre() {
        val layout = ViewMapper.layout(480, 640, 1080f, 2400f)
        val plain = ViewMapper.viewX(layout, 0.2f, mirror = false)
        val mirrored = ViewMapper.viewX(layout, 0.2f, mirror = true)
        assertEquals(1080f, plain + mirrored, eps)        // đối xứng qua trục giữa
        assertEquals(-0f, ViewMapper.viewX(layout, 0f, mirror = false) + 360f, eps)
    }

    @Test
    fun yIsNeverMirrored() {
        val layout = ViewMapper.layout(480, 640, 1080f, 2400f)
        assertEquals(ViewMapper.viewY(layout, 0.25f), ViewMapper.viewY(layout, 0.25f), 0f)
        assertEquals(600f, ViewMapper.viewY(layout, 0.25f), eps)
    }

    @Test
    fun wideViewCropsTopAndBottom() {
        // view vuông 1080×1080 với ảnh 4:3 dựng thẳng 480×640
        val layout = ViewMapper.layout(480, 640, 1080f, 1080f)
        assertEquals(2.25f, layout.scale, eps)
        assertEquals(1440f, layout.displayedHeight, eps)
        assertEquals(-180f, layout.offsetY, eps)
        assertEquals(0f, layout.offsetX, eps)
    }

    @Test
    fun landscapeStreamMapsCorrectly() {
        // ảnh 640×480 (không xoay) trên view 1080×2400: phóng theo chiều cao rồi cắt hai bên
        val layout = ViewMapper.layout(640, 480, 1080f, 2400f)
        assertEquals(5f, layout.scale, eps)
        assertEquals(3200f, layout.displayedWidth, eps)
        assertEquals(-1060f, layout.offsetX, eps)
        assertEquals(0f, layout.offsetY, eps)
    }

    @Test
    fun squareViewSquareImageIsIdentity() {
        val layout = ViewMapper.layout(100, 100, 500f, 500f)
        assertEquals(5f, layout.scale, eps)
        assertEquals(0f, layout.offsetX, eps)
        assertEquals(0f, layout.offsetY, eps)
        assertEquals(250f, ViewMapper.viewX(layout, 0.5f, mirror = false), eps)
        assertEquals(500f, ViewMapper.viewX(layout, 1f, mirror = false), eps)
    }
}
