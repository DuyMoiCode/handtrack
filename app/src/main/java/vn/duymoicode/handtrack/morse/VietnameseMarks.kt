package vn.duymoicode.handtrack.morse

import java.text.Normalizer

/**
 * Dấu tiếng Việt cho chữ đánh bằng Morse — kiểu **Telex**: đánh chữ cái, rồi đánh phím dấu.
 *
 * Morse ITU không có ă â ê ô ơ ư đ và dấu thanh, nên không bịa mã riêng cho từng chữ. Thay vào đó
 * làm đúng như bàn phím Telex quen thuộc:
 *
 * | Gõ | Ra | Gõ | Ra |
 * |---|---|---|---|
 * | `aa` | â | `ee` | ê |
 * | `oo` | ô | `ow` | ơ |
 * | `aw` | ă | `uw` | ư |
 * | `dd` | đ | | |
 * | `as` | á | `af` | à |
 * | `ar` | ả | `ax` | ã |
 * | `aj` | ạ | `az` | a (bỏ dấu) |
 *
 * Phím dấu chỉ tác dụng lên **ký tự ngay trước** và chỉ khi ký tự đó là nguyên âm (hoặc `d` với
 * `dd`). Ghép dấu bằng chuẩn hoá Unicode NFC nên `ă` + sắc = `ắ`, `ơ` + nặng = `ợ`.
 */
object VietnameseMarks {

    private const val BREVE = '\u0306'      // dấu trăng (ă)
    private const val CIRCUMFLEX = '\u0302' // dấu mũ (â ê ô)
    private const val HORN = '\u031B'       // dấu móc (ơ ư)

    /** Dấu thanh: sắc, huyền, hỏi, ngã, nặng. */
    private val TONE_MARKS = listOf('\u0301', '\u0300', '\u0309', '\u0303', '\u0323')

    /** Dấu phụ của chữ (trăng, mũ, móc). */
    private val LETTER_MODIFIERS = setOf(BREVE, CIRCUMFLEX, HORN)

    private val TONES_BY_KEY: Map<Char, Char> = mapOf(
        's' to '\u0301', // sắc
        'f' to '\u0300', // huyền
        'r' to '\u0309', // hỏi
        'x' to '\u0303', // ngã
        'j' to '\u0323'  // nặng
    )

    private val VOWELS = setOf('a', 'e', 'i', 'o', 'u', 'y')

    /**
     * Áp một phím Telex lên ký tự [last].
     *
     * @return ký tự mới, hoặc `null` nếu phím này không phải dấu (khi đó phải thêm như chữ thường).
     */
    fun applyTelex(last: Char, key: Char): Char? {
        if (last.isWhitespace() || !last.isLetter()) return null
        val lowerKey = key.lowercaseChar()
        val base = baseLetter(last)
        val isVowel = base in VOWELS || letterModifier(last) != null

        // Phím dấu thanh
        TONES_BY_KEY[lowerKey]?.let { mark ->
            if (!isVowel) return null
            return changeTone(last, mark)
        }
        if (lowerKey == 'z') {
            if (!isVowel) return null
            return changeTone(last, null)
        }
        // Phím đổi dấu chữ
        if (lowerKey == 'd') {
            return if (base == 'd') changeForm(last, 'đ') else null
        }
        if (!isVowel && base !in setOf('a', 'e', 'o', 'u')) return null
        val target = when (lowerKey) {
            'a' -> if (base == 'a') 'â' else null
            'e' -> if (base == 'e') 'ê' else null
            'o' -> if (base == 'o') 'ô' else null
            'w' -> when (base) {
                'a' -> 'ă'
                'o' -> 'ơ'
                'u' -> 'ư'
                else -> null
            }
            else -> null
        } ?: return null
        return changeForm(last, target)
    }

    /** Đổi dấu chữ (giữ nguyên dấu thanh và kiểu hoa/thường). */
    fun changeForm(char: Char, target: Char): Char {
        val nfd = Normalizer.normalize(char.toString(), Normalizer.Form.NFD)
        val base = nfd.firstOrNull() ?: return char
        if (!base.isLetter()) return char
        val tone = nfd.drop(1).firstOrNull { it in TONE_MARKS }
        // 'đ' không phân rã được
        if (target == 'đ' || target == 'Đ') {
            return if (char.isUpperCase()) 'Đ' else 'đ'
        }
        val modifier = when (target.lowercaseChar()) {
            'ă' -> BREVE
            'â', 'ê', 'ô' -> CIRCUMFLEX
            'ơ', 'ư' -> HORN
            else -> return char
        }
        val composed = Normalizer.normalize(
            buildString {
                append(base)
                append(modifier)
                if (tone != null) append(tone)
            },
            Normalizer.Form.NFC
        )
        return restoreCase(char, composed)
    }

    /** Đặt/bỏ dấu thanh, giữ dấu chữ và kiểu hoa/thường. */
    fun changeTone(char: Char, mark: Char?): Char {
        val nfd = Normalizer.normalize(char.toString(), Normalizer.Form.NFD)
        val base = nfd.firstOrNull() ?: return char
        if (!base.isLetter()) return char
        val modifiers = nfd.drop(1).filter { it in LETTER_MODIFIERS }
        val composed = Normalizer.normalize(
            buildString {
                append(base)
                modifiers.forEach { append(it) }
                if (mark != null) append(mark)
            },
            Normalizer.Form.NFC
        )
        return restoreCase(char, composed)
    }

    private fun baseLetter(char: Char): Char =
        Normalizer.normalize(char.toString(), Normalizer.Form.NFD).firstOrNull()?.lowercaseChar()
            ?: char.lowercaseChar()

    private fun letterModifier(char: Char): Char? =
        Normalizer.normalize(char.toString(), Normalizer.Form.NFD).drop(1).firstOrNull { it in LETTER_MODIFIERS }

    private fun restoreCase(original: Char, composed: String): Char {
        if (composed.isEmpty()) return original
        return if (original.isUpperCase()) {
            composed.uppercase().firstOrNull() ?: original
        } else {
            composed.firstOrNull() ?: original
        }
    }
}
