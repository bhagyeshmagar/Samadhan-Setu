package `in`.samadhansetu.android.data.api

import org.json.JSONArray
import org.json.JSONObject
import retrofit2.Response

object ApiErrorParser {
    fun <T> message(response: Response<T>): String {
        val raw = runCatching { response.errorBody()?.string() }.getOrNull()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val obj = JSONObject(raw)
                val detail = obj.opt("detail")
                when (detail) {
                    is String -> if (detail.isNotBlank()) return detail
                    is JSONArray -> {
                        val msgs = (0 until detail.length()).mapNotNull { idx ->
                            val item = detail.optJSONObject(idx) ?: return@mapNotNull null
                            val loc = item.optJSONArray("loc")
                            val field = if (loc != null && loc.length() > 0) loc.optString(loc.length() - 1) else ""
                            val msg = item.optString("msg")
                            if (field.isNotBlank()) "$field: $msg" else msg
                        }
                        if (msgs.isNotEmpty()) return msgs.joinToString("; ")
                    }
                }
                val msg = obj.optString("message")
                if (msg.isNotBlank()) return msg
            }
        }
        return "HTTP ${response.code()} ${response.message()}".trim()
    }
}
