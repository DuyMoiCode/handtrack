package vn.duymoicode.handtrack.morse

import vn.duymoicode.handtrack.gesture.PinchFinger

/** Một phần tử Morse thô do người dùng "đánh" bằng ngón tay. */
enum class MorseSymbol(val char: Char, val display: String) {
    DOT('.', "•"),
    DASH('-', "−"),
    SPACE(' ', "␣")
}

/**
 * Bảng mã Morse chuẩn ITU (chữ, số, dấu câu thường dùng) + bộ ghép ký tự.
 *
 * Thuần Kotlin → test được toàn bộ, không phụ thuộc Android/MediaPipe.
 *
 * Quy ước người dùng đặt:
 * - **ngón trỏ** → chấm (•)
 * - **ngón giữa** → gạch (−)
 * - **ngón áp út** → dấu cách
 *
 * Ngón út không dùng cho Morse (giữ nguyên chức năng chạm thông thường).
 */
object MorseCode {

    /** Ngón → phần tử Morse. Ngón út trả null vì không tham gia. */
    fun symbolFor(finger: PinchFinger, insideDragZone: Boolean): MorseSymbol? {
        // Đang chạm trong vùng kéo của thẻ thì đó là thao tác kéo, không phải đánh Morse
        if (insideDragZone) return null
        return when (finger) {
            PinchFinger.INDEX -> MorseSymbol.DOT
            PinchFinger.MIDDLE -> MorseSymbol.DASH
            PinchFinger.RING -> MorseSymbol.SPACE
            PinchFinger.PINKY -> null
        }
    }

    /** Bảng giải mã: chuỗi "." "-" → ký tự. */
    val TABLE: Map<String, Char> = buildMap {
        put(".-", 'A'); put("-...", 'B'); put("-.-.", 'C'); put("-..", 'D'); put(".", 'E')
        put("..-.", 'F'); put("--.", 'G'); put("....", 'H'); put("..", 'I'); put(".---", 'J')
        put("-.-", 'K'); put(".-..", 'L'); put("--", 'M'); put("-.", 'N'); put("---", 'O')
        put(".--.", 'P'); put("--.-", 'Q'); put(".-.", 'R'); put("...", 'S'); put("-", 'T')
        put("..-", 'U'); put("...-", 'V'); put(".--", 'W'); put("-..-", 'X'); put("-.--", 'Y')
        put("--..", 'Z')
        put("-----", '0'); put(".----", '1'); put("..---", '2'); put("...--", '3'); put("....-", '4')
        put(".....", '5'); put("-....", '6'); put("--...", '7'); put("---..", '8'); put("----.", '9')
        put(".-.-.-", '.'); put("--..--", ','); put("..--..", '?'); put(".-..-.", '"')
        put("---...", ':'); put("-.-.-.", ';'); put("-....-", '-'); put("-..-.", '/')
        put(".--.-.", '@'); put("..--.-", '_'); put(".--.-", '('); put("-.--.-", ')')
        put(".-...", '&'); put("...-..-", '$'); put("-...-", '='); put(".-.-.", '+')
        put(".----.", '\''); put("-.-.--", '!')
    }

    /** Giải một nhóm; trả null nếu không có trong bảng. */
    fun decode(group: String): Char? = TABLE[group]

    /**
     * Ngón út = **xoá ký tự** (không phải một phần tử Morse), nên tách khỏi [symbolFor].
     * Cùng luật: đang kéo thẻ thì không xoá.
     */
    fun isDelete(finger: PinchFinger, insideDragZone: Boolean): Boolean =
        !insideDragZone && finger == PinchFinger.PINKY

    /** Bảng tra ngược để hiển thị: ký tự → chuỗi chấm gạch. */
    val BY_CHAR: Map<Char, String> by lazy {
        TABLE.entries.associate { it.value to it.key }
    }

    /** Dấu câu, theo đúng thứ tự hiển thị trong bảng tra. */
    val PUNCTUATION: List<Char> = listOf(
        '.', ',', '?', '!', '\'', '"', '/', '(', ')', '&', ':', ';', '=', '+', '-', '_', '$', '@'
    )

    /**
     * Danh sách hiển thị trong bảng tra: **chỉ A–Z và 0–9** (36 ký tự).
     *
     * Dấu câu vẫn giải mã được khi đánh (nằm trong [TABLE]) nhưng **không** hiện trong bảng, để
     * bảng gọn và cố định kích thước, không phải cuộn.
     */
    fun referenceEntries(): List<Pair<Char, String>> {
        val letters = ('A'..'Z').mapNotNull { char -> BY_CHAR[char]?.let { char to it } }
        val digits = ('0'..'9').mapNotNull { char -> BY_CHAR[char]?.let { char to it } }
        return letters + digits
    }

    /**
     * Ký tự này còn khả năng không khi nhóm đang đánh là [pending]?
     *
     * Dùng cho tính năng **loại trừ**: ký tự nào không bắt đầu bằng nhóm đang đánh sẽ bị làm tối
     * trong bảng tra, để người dùng biết mình đang đi đúng hướng.
     */
    fun stillPossible(code: String, pending: String): Boolean =
        pending.isEmpty() || code.startsWith(pending)

    /** ".-" → "•−" để hiển thị. */
    fun pretty(group: String): String = group.map {
        if (it == '.') MorseSymbol.DOT.display else MorseSymbol.DASH.display
    }.joinToString("")
}

/**
 * Bộ ghép chữ từ các lần chạm ngón.
 *
 * - chấm/gạch được gom vào [pending] (nhóm đang đánh);
 * - **dấu cách** chốt nhóm hiện tại thành một ký tự; nếu nhóm đang rỗng thì thêm một dấu cách
 *   thật (để tách từ);
 * - nhóm không có trong bảng → ghi `?` để người dùng biết mà xoá, không mất dữ liệu.
 */
class MorseTextBuilder(initial: String = "") {

    var text: String = initial
        private set

    /** Nhóm đang đánh, dạng "." "-" để hiển thị "•−". */
    var pending: String = ""
        private set

    /** Bật gõ tiếng Việt kiểu Telex (aa=â, aw=ă, as=á …). Tắt thì mọi chữ là chữ Latinh. */
    var telex: Boolean = true

    /** Nhóm dài tối đa 7 phần tử (chuẩn Morse dài nhất là 7). */
    fun push(symbol: MorseSymbol): Char? {
        return when (symbol) {
            MorseSymbol.DOT -> {
                if (pending.length < MAX_GROUP) pending += '.'
                null
            }
            MorseSymbol.DASH -> {
                if (pending.length < MAX_GROUP) pending += '-'
                null
            }
            MorseSymbol.SPACE -> commit()
        }
    }

    /** Chốt nhóm hiện tại; trả về ký tự vừa thêm (null nếu chỉ thêm khoảng trắng). */
    fun commit(): Char? {
        if (pending.isEmpty()) {
            if (!text.endsWith(" ")) text += ' '
            return null
        }
        val char = MorseCode.decode(pending) ?: UNKNOWN
        pending = ""
        // Telex: chữ vừa chốt có thể là **phím dấu** cho chữ ngay trước (a+a=â, a+f=à …).
        if (telex && text.isNotEmpty()) {
            val replaced = VietnameseMarks.applyTelex(text.last(), char)
            if (replaced != null) {
                text = text.dropLast(1) + replaced
                return replaced
            }
        }
        text += char
        return char
    }

    fun backspace() {
        if (pending.isNotEmpty()) {
            pending = pending.dropLast(1)
            return
        }
        if (text.isNotEmpty()) text = text.dropLast(1)
    }

    fun clear() {
        text = ""
        pending = ""
    }

    /** Nhóm đang đánh hiển thị bằng ký tự đẹp (• −). */
    fun pendingDisplay(): String = pending.map {
        if (it == '.') MorseSymbol.DOT.display else MorseSymbol.DASH.display
    }.joinToString("")

    companion object {
        const val MAX_GROUP = 7
        const val UNKNOWN = '?'
    }
}
