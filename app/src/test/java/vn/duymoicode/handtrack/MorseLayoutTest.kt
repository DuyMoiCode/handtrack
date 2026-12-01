package vn.duymoicode.handtrack

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.duymoicode.handtrack.ui.HandTrackScreen
import vn.duymoicode.handtrack.ui.UiStatus

/**
 * Kiểm bố cục bằng cách **render thật** màn hình trong Robolectric rồi đọc toạ độ nút.
 *
 * Yêu cầu của người dùng:
 * - màn **ngang**: bảng ký hiệu ở **bên phải**, thanh chữ ở **dưới và căn giữa**;
 * - màn **dọc**: thanh chữ ở trên, bảng ở dưới, cùng căn giữa;
 * - bảng thông tin (trạng thái) là **cột dọc gọn, dán mép trái** — nên nửa phải của nó
 *   phải kết thúc trước giữa màn hình.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MorseLayoutTest {

    @get:Rule
    val rule = createComposeRule()

    private fun render() {
        rule.setContent {
            MaterialTheme {
                HandTrackScreen(
                    status = UiStatus(hands = 1, sides = listOf("Trái")),
                    hasPermission = true,
                    onRequestPermission = {},
                    morseText = "chao",
                    morsePending = "•−"
                )
            }
        }
    }

    private fun rootWidthDp(): Float = rule.onRoot().getUnclippedBoundsInRoot().width.value
    private fun rootHeightDp(): Float = rule.onRoot().getUnclippedBoundsInRoot().height.value

    private fun card() = rule.onNodeWithTag("morse-card").getUnclippedBoundsInRoot()
    private fun panelBounds() = rule.onNodeWithTag("morse-panel").getUnclippedBoundsInRoot()

    @Test
    @Config(sdk = [33], qualifiers = "w800dp-h360dp-land-mdpi")
    fun landscape_panelIsOnTheRight_andTextCardIsBottomCentered() {
        render()
        val w = rootWidthDp()
        val h = rootHeightDp()
        assertEquals("màn ngang 800x360", 800f, w, 2f)

        // Ô báo chạm nằm trong bảng -> phải ở nửa PHẢI màn hình.
        val chip = rule.onNodeWithTag("chip-INDEX").getUnclippedBoundsInRoot()
        assertTrue("bảng Morse phải ở nửa phải, left=${chip.left}", chip.left.value > w / 2f)

        // Ký hiệu tra cứu cũng ở nửa phải.
        val entry = rule.onNodeWithText("A").getUnclippedBoundsInRoot()
        assertTrue("bảng ký hiệu phải ở nửa phải, left=${entry.left}", entry.left.value > w / 2f)

        // Thanh chữ: sát đáy và căn giữa.
        val text = card()
        val centerX = (text.left.value + text.right.value) / 2f
        assertEquals("thanh chữ phải căn giữa", w / 2f, centerX, 30f)

        // Bảng không tràn lên dải trạng thái ở trên, không đè thanh chữ.
        assertTrue("bảng phải nằm dưới dải trạng thái, top=${chip.top}", chip.top.value >= 56f)
        assertTrue("bảng phải kết thúc trên thanh chữ, bottom=${chip.bottom}", chip.bottom.value <= h - 76f)

        // Không còn tên ngón nào trong các ô báo chạm: chỉ ký hiệu.
        listOf("Trỏ", "Giữa", "Áp út", "Út").forEach { label ->
            assertTrue(
                "ô báo chạm không được ghi chữ \"$label\"",
                rule.onAllNodesWithText(label).fetchSemanticsNodes().isEmpty()
            )
        }
        // Bảng tra chỉ có chữ và số: đủ 36 ký tự, không có dấu câu.
        listOf("A", "Z", "0", "9").forEach { ch ->
            assertTrue(
                "bảng ký hiệu thiếu \"$ch\"",
                rule.onAllNodesWithText(ch).fetchSemanticsNodes().isNotEmpty()
            )
        }
        listOf("?", "/", "=", "@", "&", "$").forEach { mark ->
            assertTrue(
                "bảng ký hiệu không được có dấu \"$mark\"",
                rule.onAllNodesWithText(mark).fetchSemanticsNodes().isEmpty()
            )
        }

        // Thẻ chữ dưới không còn nhãn "MORSE" (chỉ bảng ký hiệu còn tiêu đề).
        assertEquals(
            "chỉ bảng ký hiệu còn chữ MORSE",
            1, rule.onAllNodesWithText("MORSE").fetchSemanticsNodes().size
        )

        // Bảng thông tin: cột dọc, dán mép trái.
        val hands = rule.onNodeWithText("1 tay").getUnclippedBoundsInRoot()
        assertTrue("bảng thông tin phải ở mép trái, left=${hands.left}", hands.left.value < 40f)
        assertTrue("bảng thông tin phải hẹp, right=${hands.right}", hands.right.value < w / 2f)
        // "1 tay" và "Trái" phải cùng một dòng.
        val side = rule.onNodeWithText("Trái").getUnclippedBoundsInRoot()
        assertTrue(
            "bên tay phải nằm cùng dòng với số tay, side.top=${side.top}, hands.top=${hands.top}",
            kotlin.math.abs(side.top.value - hands.top.value) < 6f
        )

        println("LANDSCAPE 800x360 -> chip(left=${chip.left}, top=${chip.top}) " +
            "entry(left=${entry.left}) card(top=${text.top}, centerX=$centerX) " +
            "status(left=${hands.left}, right=${hands.right})")
    }

    /**
     * Bảng ký tự phải **cố định**: đủ 36 ký tự trong 4 cột × 9 hàng, không cuộn, và kích thước
     * không đổi khi đang đánh mã (nhờ vậy chữ trong bảng không nhảy).
     */
    @Test
    @Config(sdk = [33], qualifiers = "w800dp-h360dp-land-mdpi")
    fun panelSizeIsFixedWhileTyping() {
        val pending = androidx.compose.runtime.mutableStateOf("")
        rule.setContent {
            MaterialTheme {
                HandTrackScreen(
                    status = UiStatus(hands = 1, sides = listOf("Trái")),
                    hasPermission = true,
                    onRequestPermission = {},
                    morseText = "chao",
                    morsePending = "•−",
                    morsePendingRaw = pending.value
                )
            }
        }
        rule.waitForIdle()
        val before = panelBounds()
        // 4 cột × 9 hàng × 16 dp + chip (30) + nhãn + đệm 8/8 → khung cao cố định
        assertTrue("bảng quá thấp: ${before.height}", before.height.value > 190f)
        assertTrue("bảng quá cao: ${before.height}", before.height.value < 240f)

        rule.runOnIdle { pending.value = ".-" }
        rule.waitForIdle()
        val after = panelBounds()
        assertEquals("rộng phải giữ nguyên", before.width.value, after.width.value, 0.5f)
        assertEquals("cao phải giữ nguyên", before.height.value, after.height.value, 0.5f)

        // chữ cuối bảng (số 9) vẫn nằm trong khung, không bị đẩy ra ngoài
        val last = rule.onNodeWithText("9").getUnclippedBoundsInRoot()
        assertTrue("số 9 phải nằm trong khung bảng", last.bottom.value <= after.bottom.value + 1f)
        println("PANEL fixed -> ${before.width} x ${before.height}, 9.bottom=${last.bottom}")

        rule.runOnIdle { pending.value = "" }
    }

    @Test
    @Config(sdk = [33], qualifiers = "w360dp-h800dp-port-mdpi")
    fun portrait_panelIsBelow_andTextCardIsCentered() {
        render()
        val w = rootWidthDp()
        val h = rootHeightDp()
        assertEquals("màn dọc 360x800", 360f, w, 2f)

        val text = card()
        val chip = rule.onNodeWithTag("chip-INDEX").getUnclippedBoundsInRoot()

        // Bảng ở dưới thanh chữ.
        assertTrue("bảng phải ở dưới thanh chữ (cardTop=${text.top}, chipTop=${chip.top})",
            chip.top.value > text.top.value)

        // Thanh chữ trải gần hết chiều ngang và căn giữa.
        val cardCenter = (text.left.value + text.right.value) / 2f
        assertEquals("thanh chữ căn giữa", w / 2f, cardCenter, 20f)
        val chipCenter = (chip.left.value + chip.right.value) / 2f
        assertTrue("ô chạm phải nằm trong nửa trái", chipCenter < w / 2f)
        assertTrue("bảng phải ở đáy màn hình", chip.bottom.value > h - 320f)

        // Bảng thông tin vẫn gọn bên trái.
        val hands = rule.onNodeWithText("1 tay").getUnclippedBoundsInRoot()
        assertTrue("bảng thông tin phải ở mép trái, left=${hands.left}", hands.left.value < 40f)
        assertTrue("bảng thông tin phải hẹp, right=${hands.right}", hands.right.value < w / 2f)

        println("PORTRAIT 360x800 -> card(top=${text.top}, centerX=$cardCenter) " +
            "chip(top=${chip.top}, bottom=${chip.bottom}) status(right=${hands.right})")
    }
}
