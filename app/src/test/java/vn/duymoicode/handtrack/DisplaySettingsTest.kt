package vn.duymoicode.handtrack

import android.content.Context
import android.util.Size
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.duymoicode.handtrack.data.DisplaySettings
import vn.duymoicode.handtrack.data.MirrorPolicy

/** Cấu hình đổi bằng cách chạm trong bảng trạng thái: đúng thứ tự, nhớ sau khi mở lại. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DisplaySettingsTest {

    private fun settings(context: Context = ApplicationProvider.getApplicationContext()) =
        DisplaySettings(context)

    @Test
    fun defaultsAreBalancedAndSelfieMirrored() {
        val s = settings()
        // Camera trước luôn gương và FPS cố định 30 — hai thứ này không còn trong cài đặt.
        assertTrue("camera trước luôn hiển thị kiểu gương", DisplaySettings.MIRROR_PREVIEW)
        assertEquals(30, DisplaySettings.TARGET_FPS)
        assertEquals(Size(1920, 1080), s.previewSize)
        // 960×540 là mặc định: đo thật nhanh nhất (25,0 ms) trong ba cỡ, độ chính xác như 1280×720
        assertEquals(Size(960, 540), s.analysisSize)
    }

    @Test
    fun fpsIsFixedAtThirty() {
        // FPS không còn là cài đặt: luôn 30 và không có API để đổi.
        assertEquals(30, DisplaySettings.TARGET_FPS)
    }

    @Test
    fun analysisSizeCycleGoesFromLightToSharp() {
        val s = settings()
        s.analysisSize = Size(640, 360)
        assertEquals(Size(960, 540), s.cycleAnalysisSize())
        assertEquals(Size(1280, 720), s.cycleAnalysisSize())
        assertEquals(Size(640, 360), s.cycleAnalysisSize())
    }

    @Test
    fun previewSizeCycleTogglesBetweenTwoChoices() {
        val s = settings()
        s.previewSize = Size(1280, 720)
        assertEquals(Size(1920, 1080), s.cyclePreviewSize())
        assertEquals(Size(1280, 720), s.cyclePreviewSize())
    }

    @Test
    fun valuesSurviveReopen() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val first = DisplaySettings(context)
        first.analysisSize = Size(640, 360)
        first.previewSize = Size(1280, 720)

        val second = DisplaySettings(context)
        assertEquals(Size(640, 360), second.analysisSize)
        assertEquals(Size(1280, 720), second.previewSize)
    }

    @Test
    fun overlayMirrorsOnlyWhenFrontCameraAndEnabled() {
        // Mặc định: không lật → preview và khung xương cùng hệ, đúng như máy thật yêu cầu
        assertFalse(MirrorPolicy.mirrored(mirrorEnabled = false, frontCamera = true))
        assertFalse(MirrorPolicy.mirrored(mirrorEnabled = false, frontCamera = false))
        // Bật "Gương" thì chỉ camera trước mới lật
        assertTrue(MirrorPolicy.mirrored(mirrorEnabled = true, frontCamera = true))
        assertFalse("camera sau không bao giờ được lật", MirrorPolicy.mirrored(mirrorEnabled = true, frontCamera = false))
    }

    @Test
    fun everySizeKeepsSixteenByNine() {
        // lệch tỉ lệ giữa preview và luồng AI là skeleton trôi → mọi lựa chọn phải 16:9
        DisplaySettings.ANALYSIS_SIZES.forEach { assertEquals(16f / 9f, it.width.toFloat() / it.height, 0.01f) }
        DisplaySettings.PREVIEW_SIZES.forEach { assertEquals(16f / 9f, it.width.toFloat() / it.height, 0.01f) }
    }
}
