package vn.duymoicode.handtrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.duymoicode.handtrack.morse.MorseCode
import vn.duymoicode.handtrack.morse.MorseSymbol
import vn.duymoicode.handtrack.morse.MorseTextBuilder
import vn.duymoicode.handtrack.morse.VietnameseMarks

/**
 * Gõ tiếng Việt kiểu **Telex** trên Morse: chữ cái trước, phím dấu sau.
 *
 * Quy ước kiểm: `aa`→â, `ee`→ê, `oo`→ô, `aw`→ă, `ow`→ơ, `uw`→ư, `dd`→đ, `as`→á, `af`→à,
 * `ar`→ả, `ax`→ã, `aj`→ạ, `az`→bỏ dấu. Ghép dấu bằng NFC nên `ă`+sắc=`ắ`, `ơ`+nặng=`ợ`.
 */
class VietnameseMarksTest {

    private fun apply(last: Char, key: Char): Char? = VietnameseMarks.applyTelex(last, key)

    @Test
    fun vowlDoublingAddsCircumflex() {
        assertEquals('â', apply('a', 'a'))
        assertEquals('ê', apply('e', 'e'))
        assertEquals('ô', apply('o', 'o'))
    }

    @Test
    fun wAddsBreveHornOrUw() {
        assertEquals('ă', apply('a', 'w'))
        assertEquals('ơ', apply('o', 'w'))
        assertEquals('ư', apply('u', 'w'))
    }

    @Test
    fun ddMakesDStroke() {
        assertEquals('đ', apply('d', 'd'))
        assertNull("d + phím khác không đổi", apply('d', 's'))
    }

    @Test
    fun toneKeysMatchTelexConvention() {
        assertEquals('á', apply('a', 's'))
        assertEquals('à', apply('a', 'f'))
        assertEquals('ả', apply('a', 'r'))
        assertEquals('ã', apply('a', 'x'))
        assertEquals('ạ', apply('a', 'j'))
        assertEquals("z bỏ dấu", 'a', apply('á', 'z'))
    }

    @Test
    fun toneKeepsLetterModifier() {
        assertEquals("ă + sắc", 'ắ', apply('ă', 's'))
        assertEquals("â + huyền", 'ầ', apply('â', 'f'))
        assertEquals("ơ + nặng", 'ợ', apply('ơ', 'j'))
        assertEquals("ư + ngã", 'ữ', apply('ư', 'x'))
    }

    @Test
    fun letterFormKeepsExistingTone() {
        // đang có dấu thanh rồi đổi dấu chữ: ắ (ă+sắc) + a → ấ (â+sắc)
        assertEquals('ấ', apply('ắ', 'a'))
    }

    @Test
    fun uppercaseStaysUppercase() {
        assertEquals('Â', apply('A', 'a'))
        assertEquals('Á', apply('A', 's'))
        assertEquals('Đ', apply('D', 'd'))
        assertEquals('Ắ', apply('Ă', 's'))
    }

    @Test
    fun unrelatedKeysAreNotModifiers() {
        assertNull("b + s không phải dấu", apply('b', 's'))
        assertNull("phím không thuộc Telex", apply('a', 'k'))
        assertNull("dấu cách không phải chữ", apply(' ', 's'))
    }

    @Test
    fun telexCanBeTurnedOff() {
        val builder = MorseTextBuilder()
        builder.telex = false
        // "A" rồi "S" → hai chữ riêng, không thành "Á"
        builder.push(MorseSymbol.DOT); builder.push(MorseSymbol.DASH); builder.commit()
        builder.push(MorseSymbol.DOT); builder.push(MorseSymbol.DOT); builder.push(MorseSymbol.DOT); builder.commit()
        assertEquals("AS", builder.text)
    }

    @Test
    fun typingAAOnMorseProducesAWithCircumflex() {
        val builder = MorseTextBuilder()
        // A = .- , rồi A nữa = phím dấu → Â
        builder.push(MorseSymbol.DOT); builder.push(MorseSymbol.DASH); builder.commit()
        builder.push(MorseSymbol.DOT); builder.push(MorseSymbol.DASH); builder.commit()
        assertEquals("Â", builder.text)
    }

    @Test
    fun typingAFOnMorseProducesGraveAccent() {
        val builder = MorseTextBuilder()
        builder.push(MorseSymbol.DOT); builder.push(MorseSymbol.DASH); builder.commit()  // A
        // F = ..-.
        builder.push(MorseSymbol.DOT); builder.push(MorseSymbol.DOT)
        builder.push(MorseSymbol.DASH); builder.push(MorseSymbol.DOT)
        builder.commit()
        assertEquals("À", builder.text)
    }

    @Test
    fun telexAlsoAppliesToWordsAsInRealTelex() {
        // Đúng quy ước Telex: "SO" + "S" ⇒ "SÓ" — người viết tiếng Việt coi đây là hành vi đúng.
        val builder = MorseTextBuilder()
        builder.push(MorseSymbol.DOT); builder.push(MorseSymbol.DOT); builder.push(MorseSymbol.DOT); builder.commit()
        builder.push(MorseSymbol.DASH); builder.push(MorseSymbol.DASH); builder.push(MorseSymbol.DASH); builder.commit()
        builder.push(MorseSymbol.DOT); builder.push(MorseSymbol.DOT); builder.push(MorseSymbol.DOT); builder.commit()
        assertEquals("SÓ", builder.text)
    }

    @Test
    fun realCharacterCodesStillWork() {
        // "S" một mình (chưa có chữ trước) vẫn là chữ S, không phải phím dấu
        val builder = MorseTextBuilder()
        builder.push(MorseSymbol.DOT); builder.push(MorseSymbol.DOT); builder.push(MorseSymbol.DOT); builder.commit()
        assertEquals("S", builder.text)
    }

    @Test
    fun unknownGroupStillMarked() {
        val builder = MorseTextBuilder()
        repeat(7) { builder.push(MorseSymbol.DASH) }
        builder.commit()
        assertEquals("?", builder.text)
    }

    @Test
    fun morseTableUnchanged() {
        // Telex không thêm ký tự nào vào bảng: vẫn 36 mục chữ + số
        assertTrue(MorseCode.referenceEntries().size == 36)
    }
}
