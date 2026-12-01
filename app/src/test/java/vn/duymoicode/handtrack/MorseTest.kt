package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.gesture.PinchFinger
import vn.duymoicode.handtrack.morse.MorseCode
import vn.duymoicode.handtrack.morse.MorseSymbol
import vn.duymoicode.handtrack.morse.MorseTextBuilder

/** Quy ước ngón → ký hiệu, và việc không đánh Morse khi tay đang nằm trong vùng kéo thẻ. */
class MorseFingerMapTest {

    @Test
    fun indexIsDotMiddleIsDashRingIsSpace() {
        assertEquals(MorseSymbol.DOT, MorseCode.symbolFor(PinchFinger.INDEX, insideDragZone = false))
        assertEquals(MorseSymbol.DASH, MorseCode.symbolFor(PinchFinger.MIDDLE, insideDragZone = false))
        assertEquals(MorseSymbol.SPACE, MorseCode.symbolFor(PinchFinger.RING, insideDragZone = false))
    }

    @Test
    fun pinkyDoesNotTypeButDeletes() {
        assertNull("ngón út không phải phần tử Morse", MorseCode.symbolFor(PinchFinger.PINKY, insideDragZone = false))
        assertTrue("ngón út = xoá ký tự", MorseCode.isDelete(PinchFinger.PINKY, insideDragZone = false))
        // các ngón khác không xoá
        listOf(PinchFinger.INDEX, PinchFinger.MIDDLE, PinchFinger.RING).forEach { finger ->
            assertTrue(!MorseCode.isDelete(finger, insideDragZone = false))
        }
    }

    @Test
    fun deleteIsBlockedInsideTheDragZone() {
        PinchFinger.ALL.forEach { finger ->
            assertTrue(!MorseCode.isDelete(finger, insideDragZone = true))
        }
    }

    @Test
    fun touchingInsideTheCardDragZoneNeverTypes() {
        // Chạm trong 1/3 dưới của thẻ AR = thao tác kéo, không phải Morse
        PinchFinger.ALL.forEach { finger ->
            assertNull(
                "ngón ${finger.label} không được đánh Morse khi đang kéo thẻ",
                MorseCode.symbolFor(finger, insideDragZone = true)
            )
        }
    }
}

/** Giải mã Morse: bảng chuẩn + ghép chữ + xoá. */
class MorseCodeTest {

    @Test
    fun decodesLettersFromTheStandardTable() {
        assertEquals('S', MorseCode.decode("..."))
        assertEquals('O', MorseCode.decode("---"))
        assertEquals('A', MorseCode.decode(".-"))
        assertEquals('E', MorseCode.decode("."))
        assertEquals('T', MorseCode.decode("-"))
        assertEquals('Z', MorseCode.decode("--.."))
    }

    @Test
    fun decodesDigitsAndPunctuation() {
        assertEquals('0', MorseCode.decode("-----"))
        assertEquals('9', MorseCode.decode("----."))
        assertEquals('?', MorseCode.decode("..--.."))
        assertEquals('/', MorseCode.decode("-..-."))
    }

    @Test
    fun referenceTableHasOnlyLettersAndDigits() {
        val entries = MorseCode.referenceEntries()
        // A–Z (26) × 0–9 (10) = 36, đúng 4 cột × 9 hàng, không cuộn
        assertEquals(36, entries.size)
        assertEquals('A', entries.first().first)
        assertEquals(".-", entries.first().second)
        assertEquals('0', entries[26].first)
        assertEquals('9', entries.last().first)
        entries.forEach { (char, _) ->
            assertTrue("bảng tra chỉ được có chữ và số, gặp '$char'", char.isLetterOrDigit())
        }
        // dấu câu KHÔNG hiện trong bảng nhưng vẫn giải mã được khi đánh
        listOf('.', ',', '?', '!', '/', '=', '+', '@').forEach { char ->
            assertTrue("thiếu '$char' trong bảng giải mã", MorseCode.BY_CHAR.containsKey(char))
            assertEquals(char, MorseCode.decode(MorseCode.BY_CHAR.getValue(char)))
            assertTrue("'$char' không được nằm trong bảng tra", entries.none { it.first == char })
        }
    }

    @Test
    fun stillPossibleFiltersByPrefix() {
        // chưa đánh gì → mọi ký tự đều khả thi
        assertTrue(MorseCode.stillPossible(".-", ""))
        // "." → chỉ những mã bắt đầu bằng chấm
        assertTrue(MorseCode.stillPossible(".-", "."))
        assertFalse(MorseCode.stillPossible("-", "."))
        assertFalse(MorseCode.stillPossible("----", ".-"))
        // ".-" → A và J (".---") còn, B ("-...") hết
        assertTrue(MorseCode.stillPossible(MorseCode.BY_CHAR.getValue('A'), ".-"))
        assertTrue(MorseCode.stillPossible(MorseCode.BY_CHAR.getValue('J'), ".-"))
        assertFalse(MorseCode.stillPossible(MorseCode.BY_CHAR.getValue('B'), ".-"))
        // nhóm đúng bằng mã → vẫn còn (đang đúng ký tự đó)
        assertTrue(MorseCode.stillPossible("--", "--"))
    }

    @Test
    fun prettyUsesReadableSymbols() {
        assertEquals("•−", MorseCode.pretty(".-"))
        assertEquals("•••", MorseCode.pretty("..."))
        assertEquals("−−−", MorseCode.pretty("---"))
    }

    @Test
    fun unknownGroupDecodesToNull() {
        assertNull(MorseCode.decode("......"))
        assertNull(MorseCode.decode(""))
        assertNull(MorseCode.decode(".-.-.-.-"))
    }
}

/** Ghép chữ từ các lần chạm ngón: nhóm, ký tự, khoảng trắng, xoá. */
class MorseTextBuilderTest {

    private fun MorseTextBuilder.dot() = push(MorseSymbol.DOT)
    private fun MorseTextBuilder.dash() = push(MorseSymbol.DASH)
    private fun MorseTextBuilder.space() = push(MorseSymbol.SPACE)

    @Test
    fun dotsAndDashesFillThePendingGroupWithoutCommitting() {
        val builder = MorseTextBuilder()
        builder.dot(); builder.dot(); builder.dot()
        assertEquals("...", builder.pending)
        assertEquals("•••", builder.pendingDisplay())
        assertEquals("chưa chốt thì chưa có chữ", "", builder.text)
    }

    @Test
    fun spaceCommitsTheGroupToALetter() {
        val builder = MorseTextBuilder()
        builder.dot(); builder.dot(); builder.dot()
        builder.space()
        assertEquals("S", builder.text)
        assertEquals("", builder.pending)
    }

    @Test
    fun typingSosProducesSos() {
        val builder = MorseTextBuilder()
        // Test bộ giải mã Morse thuần: tắt Telex (Telex cố tình đổi "SO" thành "SÓ").
        builder.telex = false
        // S = ...
        repeat(3) { builder.dot() }
        builder.space()
        // O = ---
        repeat(3) { builder.dash() }
        builder.space()
        // S = ...
        repeat(3) { builder.dot() }
        builder.space()
        assertEquals("SOS", builder.text)
    }

    @Test
    fun spaceWithEmptyGroupAddsARealSpace() {
        val builder = MorseTextBuilder()
        repeat(3) { builder.dot() }
        builder.space()          // S
        builder.space()          // khoảng trắng tách từ
        assertEquals("S ", builder.text)
        builder.space()          // không nhân đôi khoảng trắng
        assertEquals("S ", builder.text)
    }

    @Test
    fun unknownGroupIsMarkedSoNothingIsLostSilently() {
        val builder = MorseTextBuilder()
        // 7 gạch: dài hơn mọi mã trong bảng (kể cả dấu câu 6 ký hiệu) và không phải lệnh dấu
        repeat(7) { builder.dash() }
        builder.space()
        assertEquals("?", builder.text)
    }

    @Test
    fun backspaceRemovesPendingFirstThenText() {
        val builder = MorseTextBuilder()
        repeat(3) { builder.dot() }
        builder.space()          // "S"
        builder.dot(); builder.dash()
        builder.backspace()      // xoá "-" trong nhóm đang đánh
        assertEquals(".", builder.pending)
        assertEquals("S", builder.text)
        builder.backspace()      // xoá "."
        assertEquals("", builder.pending)
        builder.backspace()      // xoá chữ "S"
        assertEquals("", builder.text)
    }

    @Test
    fun clearEmptiesEverything() {
        val builder = MorseTextBuilder("HELLO")
        builder.dot()
        builder.clear()
        assertEquals("", builder.text)
        assertEquals("", builder.pending)
    }

    @Test
    fun groupIsCappedAtSevenElements() {
        val builder = MorseTextBuilder()
        repeat(12) { builder.dot() }
        assertEquals(MorseTextBuilder.MAX_GROUP, builder.pending.length)
    }

    @Test
    fun longTextKeepsWorking() {
        val builder = MorseTextBuilder()
        builder.telex = false
        repeat(20) {
            builder.dot(); builder.space()   // E
        }
        assertEquals(20, builder.text.length)
        assertTrue(builder.text.all { it == 'E' })
    }
}
