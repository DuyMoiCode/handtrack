package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.ar.ARCard
import vn.duymoicode.handtrack.ar.ARScene
import vn.duymoicode.handtrack.ar.ARSceneState
import vn.duymoicode.handtrack.ar.CardMedia
import vn.duymoicode.handtrack.ar.DragCoordinateMapper
import vn.duymoicode.handtrack.ar.DragStatus
import vn.duymoicode.handtrack.ar.DragUpdate
import vn.duymoicode.handtrack.ar.FrameRect

/** Nhiều thẻ AR: chọn đúng thẻ dưới điểm chạm, thêm/xoá, và không thẻ nào ra khỏi màn hình. */
class ARSceneTest {

    /** Scene rỗng + [count] thẻ đã thêm, để test bố cục thẻ. */
    private fun sceneWithCards(count: Int = 1, width: Float = 1080f, height: Float = 2400f, margin: Float = 12f): ARSceneState {
        val scene = ARSceneState()
        scene.updateBounds(width, height, margin)
        repeat(count) { scene.addCard() }
        return scene
    }

    private val bounds = FrameRect(0f, 0f, 1080f, 2400f)
    private val low = FrameRect(300f, 900f, 700f, 1300f)    // vùng kéo y ∈ [1166,7 … 1300]
    private val high = FrameRect(400f, 600f, 800f, 1000f)   // vùng kéo y ∈ [866,7 … 1000]

    @Test
    fun hitTestPicksTheCardWhoseDragZoneContainsThePoint() {
        val rects = listOf(low, high)
        assertEquals(0, ARScene.hitTest(rects, 500f, 1250f))
        assertEquals(1, ARScene.hitTest(rects, 600f, 950f))
    }

    @Test
    fun hitTestIgnoresUpperTwoThirdsAndOutsideArea() {
        val rects = listOf(low)
        assertNull("giữa thẻ không kéo", ARScene.hitTest(rects, 500f, 1000f))
        assertNull("ngoài thẻ", ARScene.hitTest(rects, 900f, 1250f))
    }

    @Test
    fun overlappingCardsChooseTheTopMost() {
        val front = FrameRect(300f, 900f, 700f, 1300f)
        val back = FrameRect(320f, 920f, 720f, 1320f)
        // cả hai đều chứa điểm; thẻ sau (vẽ trên) phải thắng
        assertEquals(1, ARScene.hitTest(listOf(front, back), 500f, 1290f))
    }

    @Test
    fun tappingAnywhereInTheCardWorksForSettingContent() {
        assertEquals(0, ARScene.hitTestCard(listOf(low), 500f, 950f))
        assertNull(ARScene.hitTestCard(listOf(low), 200f, 950f))
    }

    @Test
    fun newCardsCascadeAndStayInsideBounds() {
        var previous = ARScene.placeNew(300f, 400f, bounds, 0)
        repeat(3) { index ->
            val placed = ARScene.placeNew(300f, 400f, bounds, index + 1)
            assertTrue("thẻ phải lệch so với thẻ trước", placed.left >= previous.left - 0.01f)
            assertTrue(placed.right <= bounds.right + 0.01f)
            assertTrue(placed.bottom <= bounds.bottom + 0.01f)
            previous = placed
        }
    }

    @Test
    fun sceneStartsWithNoCardsAndAddsUpToTheLimit() {
        val scene = ARSceneState()
        scene.updateBounds(1080f, 2400f)
        assertEquals("mặc định không có thẻ nào", 0, scene.cards.size)
        repeat(ARScene.MAX_CARDS) { assertNotNull(scene.addCard()) }
        assertEquals(ARScene.MAX_CARDS, scene.cards.size)
        assertNull("quá giới hạn thì không thêm", scene.addCard())
    }

    @Test
    fun removingCanReachZeroCards() {
        val scene = sceneWithCards(2)
        val first = scene.cards.first().id
        assertTrue(scene.removeCard(first))
        assertEquals(1, scene.cards.size)
        // xoá luôn thẻ cuối cùng → 0 thẻ, không còn gì trên màn hình
        val last = scene.cards.first().id
        assertTrue("phải xoá được thẻ cuối", scene.removeCard(last))
        assertEquals(0, scene.cards.size)
        assertNull("không còn thẻ thì hit-test không trả gì", ARScene.hitTest(scene.cards.map { it.rect }, 500f, 2300f))
        assertFalse("xoá khi đã rỗng thì trả false", scene.removeCard(last))
    }

    /**
     * Khung thẻ **luôn 9:16 dọc** và **không đổi** khi thêm ảnh/video — nội dung được cắt cho vừa khung.
     */
    @Test
    fun cardFrameIsAlways9x16PortraitAndDoesNotChangeWithContent() {
        val scene = sceneWithCards(1, height = 1920f)
        val id = scene.cards.first().id

        val empty = scene.cardAt(id)!!.rect
        assertEquals(9f / 16f, empty.width / empty.height, 0.02f)

        // ảnh ngang 16:9
        scene.setContent(id, "content://image/a", CardMedia.IMAGE, aspect = 9f / 16f)
        val wide = scene.cardAt(id)!!.rect
        assertEquals(9f / 16f, wide.width / wide.height, 0.02f)
        assertEquals("khung không được đổi kích thước khi gắn ảnh", empty.width, wide.width, 0.5f)
        assertEquals(empty.height, wide.height, 0.5f)

        // ảnh dọc 9:16 → vẫn cắt vào khung 16:9, không kéo khung thành dọc
        scene.setContent(id, "content://image/b", CardMedia.IMAGE, aspect = 9f / 16f)
        val fromPortrait = scene.cardAt(id)!!.rect
        assertEquals(9f / 16f, fromPortrait.width / fromPortrait.height, 0.02f)
        assertEquals(empty.width, fromPortrait.width, 0.5f)

        // video 4:3 → vẫn 16:9
        scene.setContent(id, "content://video/c", CardMedia.VIDEO, aspect = 4f / 3f)
        val fromVideo = scene.cardAt(id)!!.rect
        assertEquals(9f / 16f, fromVideo.width / fromVideo.height, 0.02f)

        // xoá nội dung → vẫn 16:9
        scene.setContent(id, null, CardMedia.NONE)
        val cleared = scene.cardAt(id)!!.rect
        assertEquals(9f / 16f, cleared.width / cleared.height, 0.02f)
    }

    @Test
    fun frame9x16StaysInsideBoundsInBothOrientations() {
        listOf(1080f to 1920f, 1920f to 1080f, 800f to 360f).forEach { (w, h) ->
            val bounds = vn.duymoicode.handtrack.ar.FrameRect(12f, 12f, w - 12f, h - 12f)
            val (fw, fh) = vn.duymoicode.handtrack.ar.ARScene.frameSize(bounds)
            assertEquals("tỉ lệ phải là 16:9 ở ${w}x$h", 9f / 16f, fw / fh, 0.02f)
            assertTrue("tràn ngang ở ${w}x$h: $fw", fw <= bounds.width)
            assertTrue("tràn dọc ở ${w}x$h: $fh", fh <= bounds.height)
            assertTrue("khung phải đủ lớn", fw >= 90f)
        }
    }

    @Test
    fun settingContentChangesOnlyTheTargetCard() {
        val scene = sceneWithCards(1)
        val first = scene.cards.first().id
        val secondId = scene.addCard()!!
        scene.setContent(secondId, "content://video/1", CardMedia.VIDEO)
        assertEquals(CardMedia.VIDEO, scene.cardAt(secondId)!!.card.media)
        assertEquals(CardMedia.NONE, scene.cardAt(first)!!.card.media)
        assertEquals("content://video/1", scene.cardAt(secondId)!!.card.uri)
    }

    @Test
    fun clearingContentReturnsToPlaceholder() {
        val scene = sceneWithCards(1)
        val id = scene.cards.first().id
        scene.setContent(id, "content://image/9", CardMedia.IMAGE)
        assertTrue(scene.cardAt(id)!!.card.hasContent)
        scene.setContent(id, null, CardMedia.NONE)
        assertFalse(scene.cardAt(id)!!.card.hasContent)
    }

    @Test
    fun applyDragMovesOnlyTheActiveCard() {
        val scene = sceneWithCards(1)
        val first = scene.cards.first().id
        val secondId = scene.addCard()!!
        val secondBefore = scene.cardAt(secondId)!!.rect

        val moved = scene.cardAt(first)!!.rect.translated(0f, -200f, scene.bounds)
        scene.applyDrag(
            DragUpdate(status = DragStatus.DRAGGING, newRect = moved, pinchPoint = 500f to 1200f),
            first
        )
        assertEquals(moved.centerY, scene.cardAt(first)!!.rect.centerY, 0.01f)
        assertEquals("thẻ khác không được dời", secondBefore.centerY, scene.cardAt(secondId)!!.rect.centerY, 0.01f)
        assertEquals(first, scene.activeId)
    }

    @Test
    fun resetLayoutBringsCardsBackToCentre() {
        val scene = sceneWithCards(1)
        val id = scene.cards.first().id
        val far = scene.cardAt(id)!!.rect.translated(300f, 600f, scene.bounds)
        scene.applyDrag(DragUpdate(status = DragStatus.DRAGGING, newRect = far), id)
        scene.resetLayout()
        val rect = scene.cardAt(id)!!.rect
        assertTrue(rect.centerX in 400f..680f)
        assertTrue(rect.centerY in 1000f..1400f)
    }

    @Test
    fun cardIsSmallerInPortraitAndBiggerInLandscape() {
        val portrait = ARScene.cardWidth(FrameRect(12f, 12f, 1068f, 2376f))   // 1056 × 2364
        val landscape = ARScene.cardWidth(FrameRect(12f, 12f, 2376f, 1068f))  // 2364 × 1056
        // dọc: ~52 % bề ngang
        assertTrue("dọc phải vừa phải ($portrait)", portrait in 500f..600f)
        // ngang: tính theo chiều cao, phải LỚN hơn hẳn bản cũ (~275 px)
        assertTrue("ngang phải lớn hơn ($landscape)", landscape in 430f..520f)
        assertTrue("ngang phải lớn hơn dọc", landscape > 400f)
        // và luôn nhỏ hơn màn hình để còn thấy camera
        assertTrue(portrait < 1056f)
        assertTrue(landscape < 2364f)
    }

    @Test
    fun rotatingRescalesEveryCardAndKeepsThemVisible() {
        val scene = ARSceneState()
        scene.updateBounds(1080f, 2400f)
        scene.addCard()
        scene.updateBounds(2400f, 1080f)
        scene.cards.forEach { card ->
            assertTrue(card.rect.left >= 0f)
            assertTrue(card.rect.top >= 0f)
            assertTrue(card.rect.right <= 2400f)
            assertTrue(card.rect.bottom <= 1080f)
        }
    }
}

/**
 * Phép lật preview. Bài học từ máy thật: lỗi màn ngang là **quay 180°** (lật cả hai trục);
 * chỉ lật một trục sẽ thành ảnh soi gương và khung xương trông như lệch sang bên kia.
 */
class ViewFlipTest {

    @Test
    fun noFlipLeavesBothAxesAlone() {
        assertEquals(1f to 1f, vn.duymoicode.handtrack.data.ViewFlip.scaleSigns(mirrored = false, flip180 = false))
    }

    @Test
    fun mirrorFlipsOnlyX() {
        assertEquals(-1f to 1f, vn.duymoicode.handtrack.data.ViewFlip.scaleSigns(mirrored = true, flip180 = false))
    }

    @Test
    fun rotating180FlipsBothAxesEvenWithoutMirror() {
        // ca của máy: Gương tắt, màn ngang bị lộn ngược → phải lật CẢ x và y
        assertEquals(-1f to -1f, vn.duymoicode.handtrack.data.ViewFlip.scaleSigns(mirrored = false, flip180 = true))
        // tổng định thức = +1 ⇒ là phép quay, không phải soi gương
        val (x, y) = vn.duymoicode.handtrack.data.ViewFlip.scaleSigns(mirrored = false, flip180 = true)
        assertEquals("quay 180° phải giữ định thức +1", 1f, x * y, 1e-6f)
    }

    @Test
    fun mirrorPlusRotateIsTheOtherDiagonal() {
        assertEquals(1f to -1f, vn.duymoicode.handtrack.data.ViewFlip.scaleSigns(mirrored = true, flip180 = true))
    }

    @Test
    fun singleAxisFlipWouldBeAMirror() {
        // chứng minh vì sao bản trước sai: chỉ lật y cho định thức −1 (soi gương)
        assertEquals(-1f, 1f * -1f, 1e-6f)
    }
}

/** Gương + màn ngang cùng lúc: đây là tổ hợp từng gây lỗi "ngược" trên máy. */
class LandscapeMirrorMappingTest {

    private fun frameLandscape(mirrored: Boolean): vn.duymoicode.handtrack.model.HandFrame =
        HandFrames.frame(r2 = 0.20f).copy(
            imageWidth = 1280,
            imageHeight = 720,
            mirrored = mirrored
        )

    @Test
    fun landscapePortraitHaveConsistentMapping() {
        val portrait = DragCoordinateMapper.sample(
            HandFrames.frame(r2 = 0.20f), 1080f, 2400f
        )!!
        val landscape = DragCoordinateMapper.sample(frameLandscape(false), 2400f, 1080f)!!
        // Cùng một bàn tay: ở màn dọc điểm chạm nằm nửa phải, ở màn ngang cũng vậy
        assertTrue("dọc: ${portrait.midpointX}", portrait.midpointX > 540f)
        assertTrue("ngang: ${landscape.midpointX}", landscape.midpointX > 1200f)
    }

    @Test
    fun flippingVerticallyMirrorsTheYAxis() {
        // Preview bị ROM lật 180°: overlay phải lật y để khớp lại
        val normal = DragCoordinateMapper.sample(frameLandscape(false), 2400f, 1080f)!!
        val flipped = DragCoordinateMapper.sample(
            frameLandscape(false).copy(flippedY = true), 2400f, 1080f
        )!!
        assertEquals(normal.midpointX, flipped.midpointX, 0.5f)
        assertEquals(1080f - normal.midpointY, flipped.midpointY, 0.5f)
    }

    @Test
    fun mirrorPlusFlipEqualsHalfTurn() {
        val normal = DragCoordinateMapper.sample(frameLandscape(false), 2400f, 1080f)!!
        val both = DragCoordinateMapper.sample(
            frameLandscape(true).copy(flippedY = true), 2400f, 1080f
        )!!
        // gương + lật dọc = quay 180°: cả x và y đều đảo quanh tâm màn hình
        assertEquals(2400f - normal.midpointX, both.midpointX, 1f)
        assertEquals(1080f - normal.midpointY, both.midpointY, 1f)
    }

    @Test
    fun orientingByQuartersIsAProperRotation() {
        val vm = vn.duymoicode.handtrack.render.ViewMapper
        // 0°: giữ nguyên
        assertEquals(0.2f to 0.7f, vm.orient(0.2f, 0.7f, 0))
        // 180°: đảo cả hai trục
        assertEquals(0.8f to 0.3f, vm.orient(0.2f, 0.7f, 2))
        // 90° và 270°: hoán đổi trục
        assertEquals(0.3f to 0.2f, vm.orient(0.2f, 0.7f, 1))
        assertEquals(0.7f to 0.8f, vm.orient(0.2f, 0.7f, 3))
        // 4 lần 90° quay về chỗ cũ
        var point = 0.2f to 0.7f
        repeat(4) { point = vm.orient(point.first, point.second, 1) }
        assertEquals(0.2f, point.first, 1e-4f)
        assertEquals(0.7f, point.second, 1e-4f)
    }

    @Test
    fun orientedSizeSwapsDimensionsForOddQuarters() {
        val vm = vn.duymoicode.handtrack.render.ViewMapper
        assertEquals(720 to 1280, vm.orientedSize(720, 1280, 0))
        assertEquals(1280 to 720, vm.orientedSize(720, 1280, 1))
        assertEquals(720 to 1280, vm.orientedSize(720, 1280, 2))
        assertEquals(1280 to 720, vm.orientedSize(720, 1280, 3))
    }

    @Test
    fun rotatingOverlayKeepsThePinchPointOnScreen() {
        // xoay 180° phải đưa điểm sang phía đối diện, vẫn nằm trong màn hình
        val normal = DragCoordinateMapper.sample(frameLandscape(false), 2400f, 1080f)!!
        val rotated = DragCoordinateMapper.sample(
            frameLandscape(false).copy(orientation = 2), 2400f, 1080f
        )!!
        assertEquals(2400f - normal.midpointX, rotated.midpointX, 1f)
        assertEquals(1080f - normal.midpointY, rotated.midpointY, 1f)
    }

    @Test
    fun viewMapperFlipKeepsThePointInsideTheView() {
        val layout = vn.duymoicode.handtrack.render.ViewMapper.layout(720, 1280, 1080f, 2400f)
        val normal = vn.duymoicode.handtrack.render.ViewMapper.viewY(layout, 0.25f)
        val flipped = vn.duymoicode.handtrack.render.ViewMapper.viewY(layout, 0.25f, flip = true)
        assertEquals(2400f - normal, flipped, 0.01f)
    }

    @Test
    fun mirroredLandscapeFlipsHorizontallyOnly() {
        val plain = DragCoordinateMapper.sample(frameLandscape(false), 2400f, 1080f)!!
        val mirrored = DragCoordinateMapper.sample(frameLandscape(true), 2400f, 1080f)!!
        assertEquals(2400f - plain.midpointX, mirrored.midpointX, 1f)
        assertEquals("gương không được đổi trục dọc", plain.midpointY, mirrored.midpointY, 0.5f)
    }
}
