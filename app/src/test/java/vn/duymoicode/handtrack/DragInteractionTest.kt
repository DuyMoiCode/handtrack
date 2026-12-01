package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.ar.ARSceneState
import vn.duymoicode.handtrack.ar.DragCoordinateMapper
import vn.duymoicode.handtrack.ar.DragInteractionController
import vn.duymoicode.handtrack.ar.DragStatus
import vn.duymoicode.handtrack.ar.FrameRect
import vn.duymoicode.handtrack.gesture.PinchFinger

/** Khung AR + vùng kéo 1/3 dưới: phần dễ sai nhất là mốc chia vùng và việc ép khung vào màn hình. */
class FrameRectTest {

    private val frame = FrameRect(left = 100f, top = 200f, right = 500f, bottom = 800f)

    @Test
    fun dragZoneIsExactlyTheBottomThird() {
        val zone = frame.dragZone()
        assertEquals(200f + 600f * 2f / 3f, zone.top, 0.01f)   // 600
        assertEquals(800f, zone.bottom, 0.01f)
        assertEquals(frame.left, zone.left, 0.01f)
        assertEquals(frame.right, zone.right, 0.01f)
    }

    @Test
    fun upperTwoThirdsAreNotDraggable() {
        assertFalse("đỉnh khung không được kéo", frame.allowsDragAt(300f, 210f))
        assertFalse("giữa khung không được kéo", frame.allowsDragAt(300f, 500f))
        assertFalse("ngay trên mốc 2/3 không được kéo", frame.allowsDragAt(300f, 599f))
    }

    @Test
    fun bottomThirdIsDraggable() {
        assertTrue(frame.allowsDragAt(300f, 601f))
        assertTrue(frame.allowsDragAt(300f, 790f))
    }

    @Test
    fun outsideHorizontallyIsNotDraggable() {
        assertFalse("bên trái khung", frame.allowsDragAt(90f, 700f))
        assertFalse("bên phải khung", frame.allowsDragAt(510f, 700f))
    }

    @Test
    fun centringKeepsFrameInsideBounds() {
        val bounds = FrameRect(0f, 0f, 1080f, 2400f)
        // đòi đặt tâm ở góc trên-trái → phải bị ép vào trong
        val clamped = frame.centredAt(0f, 0f, bounds)
        assertEquals(0f, clamped.left, 0.01f)
        assertEquals(0f, clamped.top, 0.01f)
        assertTrue(clamped.right <= bounds.right)
        assertTrue(clamped.bottom <= bounds.bottom)
    }
}

/**
 * Quy đổi landmark → pixel overlay. Toạ độ vàng: ảnh 720×1280, view 1080×2400
 * (FILL_CENTER ⇒ scale 1,875 · offsetX −135 · offsetY 0).
 */
class DragCoordinateMapperTest {

    private fun frameWithIndex(offsetX: Float, mirrored: Boolean = false, landscapeImage: Boolean = false): vn.duymoicode.handtrack.model.HandFrame {
        val base = HandFrames.frame(r2 = offsetX)
        return if (landscapeImage) {
            base.copy(imageWidth = 1280, imageHeight = 720, mirrored = mirrored)
        } else {
            base.copy(mirrored = mirrored)
        }
    }

    @Test
    fun midpointMatchesTheOverlayTransform() {
        val sample = DragCoordinateMapper.sample(frameWithIndex(0.10f), 1080f, 2400f)!!
        // đầu ngón cái ở x=0,50; ngón trỏ ở 0,50 + 0,10*0,25 = 0,525 → trung điểm 0,5125
        val expectedX = -135f + 0.5125f * (720 * 1.875f)
        assertEquals(expectedX, sample.midpointX, 0.5f)
        assertEquals(0.5f * 2400f, sample.midpointY, 0.5f)
    }

    @Test
    fun mirrorFlipsAroundTheViewCentre() {
        val plain = DragCoordinateMapper.sample(frameWithIndex(0.10f, mirrored = false), 1080f, 2400f)!!
        val mirrored = DragCoordinateMapper.sample(frameWithIndex(0.10f, mirrored = true), 1080f, 2400f)!!
        assertEquals(1080f - plain.midpointX, mirrored.midpointX, 0.5f)
        assertEquals(plain.midpointY, mirrored.midpointY, 0.5f)
    }

    @Test
    fun landscapeImageUsesTheSameMapping() {
        // ảnh đã xoay thành 1280×720 (máy nằm ngang), view 2400×1080
        val sample = DragCoordinateMapper.sample(
            frameWithIndex(0.10f, landscapeImage = true), 2400f, 1080f
        )!!
        val scale = maxOf(2400f / 1280f, 1080f / 720f)   // 1,875
        val offsetX = (2400f - 1280f * scale) / 2f
        val offsetY = (1080f - 720f * scale) / 2f         // −135 (cắt trên dưới)
        assertEquals(offsetX + 0.5125f * (1280f * scale), sample.midpointX, 1f)
        assertEquals(offsetY + 0.5f * 720f * scale, sample.midpointY, 1f)
    }

    @Test
    fun missingHandGivesNullSample() {
        assertNull(DragCoordinateMapper.sample(null, 1080f, 2400f))
        val empty = HandFrames.empty()
        assertNull(DragCoordinateMapper.sample(empty, 1080f, 2400f))
    }

    @Test
    fun distanceRatioIsScaleFree() {
        // cùng một bàn tay nhưng view khác kích thước → tỉ lệ không đổi
        val phone = DragCoordinateMapper.sample(frameWithIndex(0.30f), 1080f, 2400f)!!
        val tablet = DragCoordinateMapper.sample(frameWithIndex(0.30f), 1600f, 2560f)!!
        assertEquals(phone.distanceRatio, tablet.distanceRatio, 0.01f)
    }
}

/**
 * Máy trạng thái kéo: 12 tình huống trong yêu cầu, mỗi tình huống một test.
 * Khung 400×400 ở (400, 900)–(800, 1300) ⇒ vùng kéo y ∈ [1166,7 … 1300], x ∈ [400 … 800].
 */
class DragInteractionControllerTest {

    private val bounds = FrameRect(0f, 0f, 1080f, 2400f)
    private val initial = FrameRect(400f, 900f, 800f, 1300f)   // tâm (600, 1100)

    private fun sample(x: Float, y: Float, ratio: Float = 0.15f) =
        DragCoordinateMapper.PinchSample(
            midpointX = x,
            midpointY = y,
            thumbX = x - 8f,
            thumbY = y,
            indexX = x + 8f,
            indexY = y,
            distanceRatio = ratio,
            distancePx = 16f
        )

    private fun controller() = DragInteractionController()

    private fun DragInteractionController.pinchAt(x: Float, y: Float, now: Long): vn.duymoicode.handtrack.ar.DragUpdate =
        update(sample(x, y), now, initial, bounds)

    @Test
    fun pinchOutsideTheFrameNeverDrags() {
        val controller = controller()
        var update = controller.pinchAt(100f, 1200f, 0)
        repeat(10) { update = controller.pinchAt(100f, 1200f, 50L * (it + 1)) }
        assertEquals(DragStatus.IDLE, update.status)
        assertEquals(0, controller.starts)
    }

    @Test
    fun pinchInUpperTwoThirdsNeverDrags() {
        val controller = controller()
        var update = controller.pinchAt(600f, 1000f, 0)
        repeat(10) { update = controller.pinchAt(600f, 1000f, 50L * (it + 1)) }
        assertEquals(DragStatus.IDLE, update.status)
        assertEquals(0, controller.starts)
        assertFalse(update.insideZone)
    }

    @Test
    fun pinchInBottomThirdStartsDragging() {
        val controller = controller()
        controller.pinchAt(600f, 1240f, 0)
        controller.pinchAt(600f, 1240f, 50)
        val update = controller.pinchAt(600f, 1240f, 120)
        assertEquals(DragStatus.DRAGGING, update.status)
        assertTrue(update.started)
        assertEquals(1, controller.starts)
        assertNotNull(update.newRect)
    }

    @Test
    fun holdingDoesNotStartTwice() {
        val controller = controller()
        var now = 0L
        repeat(30) {
            controller.update(sample(600f, 1240f), now, initial, bounds)
            now += 50
        }
        assertEquals(1, controller.starts)
    }

    @Test
    fun draggingLeftMovesFrameLeft() {
        val controller = controller()
        var now = 0L
        repeat(3) { controller.update(sample(600f, 1240f), now, initial, bounds); now += 50 }
        val update = controller.update(sample(440f, 1240f), now, initial, bounds)
        assertTrue("tâm khung phải sang trái", update.newRect!!.centerX < initial.centerX - 80f)
        // còn dư một chút do làm mượt thích nghi (đi nhanh thì bám sát, nhưng không tuyệt đối)
        assertEquals(440f, update.newRect!!.centerX, 40f)
    }

    @Test
    fun draggingRightMovesFrameRight() {
        val controller = controller()
        var now = 0L
        repeat(3) { controller.update(sample(600f, 1240f), now, initial, bounds); now += 50 }
        val update = controller.update(sample(760f, 1240f), now, initial, bounds)
        assertTrue(update.newRect!!.centerX > initial.centerX)
    }

    @Test
    fun draggingUpMovesFrameUp() {
        val controller = controller()
        var now = 0L
        repeat(3) { controller.update(sample(600f, 1240f), now, initial, bounds); now += 50 }
        val update = controller.update(sample(600f, 900f), now, initial, bounds)
        assertTrue("kéo lên thì khung phải lên", update.newRect!!.centerY < initial.centerY)
    }

    @Test
    fun releaseStopsDraggingAndKeepsPosition() {
        val controller = controller()
        var now = 0L
        repeat(3) { controller.update(sample(600f, 1240f), now, initial, bounds); now += 50 }
        val moved = controller.update(sample(700f, 1240f), now, initial, bounds).newRect!!
        now += 50
        // nhả: tỉ lệ vượt ngưỡng ra
        val released = controller.update(sample(700f, 1240f, ratio = 0.90f), now, moved, bounds)
        assertEquals(DragStatus.RELEASING, released.status)
        assertTrue(released.ended)
        assertNull("nhả rồi thì không được đổi vị trí nữa", released.newRect)

        // sau thời gian hoạt ảnh thì về IDLE, khung giữ nguyên
        val after = controller.update(null, now + 400, moved, bounds)
        assertEquals(DragStatus.IDLE, after.status)
        assertNull(after.newRect)
    }

    @Test
    fun briefTrackingLossDoesNotJumpTheFrame() {
        val controller = controller()
        var now = 0L
        repeat(3) { controller.update(sample(600f, 1240f), now, initial, bounds); now += 50 }
        val held = controller.update(sample(650f, 1240f), now, initial, bounds).newRect!!
        now += 40
        // mất dấu 1 khung (trong thời gian ân hạn)
        val lost = controller.update(null, now, held, bounds)
        assertEquals(DragStatus.DRAGGING, lost.status)
        // có lại ở chỗ khác hẳn → phải NEO LẠI, không nhảy
        now += 40
        val back = controller.update(sample(500f, 900f), now, held, bounds)
        val jumped = kotlin.math.abs(back.newRect!!.centerX - held.centerX) +
            kotlin.math.abs(back.newRect!!.centerY - held.centerY)
        assertTrue("khung không được nhảy theo tay sau khi mất dấu (nhảy $jumped px)", jumped < 4f)
    }

    @Test
    fun prolongedLossReleasesSafely() {
        val controller = controller()
        var now = 0L
        repeat(3) { controller.update(sample(600f, 1240f), now, initial, bounds); now += 50 }
        val held = controller.update(sample(620f, 1240f), now, initial, bounds).newRect!!
        now += 50
        controller.update(null, now, held, bounds)      // bắt đầu mất dấu
        val gone = controller.update(null, now + 500, held, bounds)  // quá ân hạn
        assertEquals(DragStatus.RELEASING, gone.status)
        assertTrue(gone.ended)
        assertTrue(gone.cancelled)
        assertNull(gone.newRect)
    }

    @Test
    fun frameStaysInsideScreenAtEdges() {
        val controller = controller()
        var now = 0L
        repeat(3) { controller.update(sample(600f, 1240f), now, initial, bounds); now += 50 }
        // kéo thật mạnh ra ngoài góc dưới-phải
        var update = controller.update(sample(5000f, 5000f), now, initial, bounds)
        var rect = update.newRect!!
        assertTrue(rect.right <= bounds.right + 0.01f)
        assertTrue(rect.bottom <= bounds.bottom + 0.01f)

        now += 50
        update = controller.update(sample(-5000f, -5000f), now, rect, bounds)
        rect = update.newRect!!
        assertTrue(rect.left >= bounds.left - 0.01f)
        assertTrue(rect.top >= bounds.top - 0.01f)
    }

    @Test
    fun rotatingKeepsFrameVisibleAndCentredProportionally() {
        val state = ARSceneState()
        state.updateBounds(1080f, 2400f)
        state.addCard()
        val portrait = state.cards.first().rect
        assertTrue("khung phải nằm trong màn hình dọc", portrait.right <= 1080f)
        // xoay ngang
        state.updateBounds(2400f, 1080f)
        val landscape = state.cards.first().rect
        assertTrue("khung phải nằm trong màn hình ngang", landscape.right <= 2400f)
        assertTrue(landscape.bottom <= 1080f)
        assertTrue(landscape.left >= 0f)
        assertTrue(landscape.top >= 0f)
        // cả hai đều là khung 9:16 dọc (yêu cầu: khung cố định 9:16, ảnh/video cắt cho vừa)
        assertEquals("dọc vẫn 9:16", 9f / 16f, portrait.width / portrait.height, 0.02f)
        assertEquals("ngang vẫn 9:16", 9f / 16f, landscape.width / landscape.height, 0.02f)
        assertTrue("thẻ không được cao quá 70% màn hình", portrait.height <= 2400f * 0.7f)
        assertTrue("thẻ không được cao quá 70% màn hình ngang", landscape.height <= 1080f * 0.7f)
    }

    @Test
    fun shortAccidentalPinchIsCountedAsFalseActivation() {
        val controller = controller()
        controller.update(sample(600f, 1240f), 0, initial, bounds)
        controller.update(sample(600f, 1240f), 50, initial, bounds)
        controller.update(sample(600f, 1240f), 120, initial, bounds)   // bắt đầu kéo
        // nhả ngay, không di chuyển
        val update = controller.update(sample(600f, 1240f, ratio = 0.90f), 160, initial, bounds)
        assertTrue("phải đếm là kích hoạt nhầm", update.falseActivation)
        assertEquals(1, controller.falseActivations)
    }

    @Test
    fun quickPinchInTheUpperPartIsStillRejected() {
        val controller = controller()
        var now = 0L
        // chạm ở 1/3 giữa rồi kéo lên — không được kéo khung
        repeat(20) {
            val update = controller.update(sample(600f, 1000f), now, initial, bounds)
            assertEquals(DragStatus.IDLE, update.status)
            now += 50
        }
        assertEquals(0, controller.starts)
    }
}
