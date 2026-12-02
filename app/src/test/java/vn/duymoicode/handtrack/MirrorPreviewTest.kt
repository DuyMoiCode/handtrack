package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.data.MirrorPolicy
import vn.duymoicode.handtrack.data.ViewFlip

/**
 * Gương preview là **cài đặt được**, không cố định: Sony Xperia hiển thị camera trước không gương
 * → người dùng tắt "Gương hình" là khớp lại, không phải cài bản khác.
 */
class MirrorPreviewTest {

    @Test
    fun frontCameraMirrorsWhenSettingOn() {
        assertTrue(MirrorPolicy.mirrored(mirrorEnabled = true, frontCamera = true))
    }

    @Test
    fun frontCameraDoesNotMirrorWhenSettingOff() {
        assertFalse(
            "tắt gương → preview đúng chiều thật (máy Sony)",
            MirrorPolicy.mirrored(mirrorEnabled = false, frontCamera = true)
        )
    }

    @Test
    fun backCameraNeverMirrors() {
        assertFalse(MirrorPolicy.mirrored(mirrorEnabled = true, frontCamera = false))
        assertFalse(MirrorPolicy.mirrored(mirrorEnabled = false, frontCamera = false))
    }

    @Test
    fun scaleSignsMatchMirrorChoice() {
        // Không gương, không quay 180° → giữ nguyên
        assertEquals(1f to 1f, ViewFlip.scaleSigns(mirrored = false, flip180 = false))
        // Gương → lật ngang
        assertEquals(-1f to 1f, ViewFlip.scaleSigns(mirrored = true, flip180 = false))
        // Quay 180° (máy ngang) không gương → lật cả hai trục
        assertEquals(-1f to -1f, ViewFlip.scaleSigns(mirrored = false, flip180 = true))
        // Quay 180° + gương → chỉ lật dọc
        assertEquals(1f to -1f, ViewFlip.scaleSigns(mirrored = true, flip180 = true))
    }
}
