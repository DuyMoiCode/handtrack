package vn.duymoicode.handtrack.ar

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lưu danh sách thẻ AR (URI nội dung + loại) trong máy.
 *
 * Chỉ lưu **đường dẫn** người dùng đã chọn qua hộp chọn tệp, không sao chép nội dung, không gửi
 * đi đâu. Quyền đọc từng URI được giữ lại bằng `takePersistableUriPermission` ở phía gọi.
 */
class ARCardStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("handtrack.cards", Context.MODE_PRIVATE)

    fun load(): List<ARCard> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    val uri = item.optString("uri", "").takeIf { it.isNotEmpty() }
                    val media = runCatching {
                        CardMedia.valueOf(item.optString("media", CardMedia.NONE.name))
                    }.getOrDefault(CardMedia.NONE)
                    add(
                        ARCard(
                            id = item.optInt("id", index + 1),
                            uri = uri,
                            media = if (uri == null) CardMedia.NONE else media,
                            aspect = item.optDouble("aspect", 0.0).toFloat()
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(cards: List<ARCard>) {
        val array = JSONArray()
        for (card in cards) {
            array.put(
                JSONObject()
                    .put("id", card.id)
                    .put("uri", card.uri ?: "")
                    .put("media", card.media.name)
                    .put("aspect", card.aspect.toDouble())
            )
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    private companion object {
        const val KEY = "cards"
    }
}
