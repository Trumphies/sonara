package com.sonara.app.data

import org.json.JSONArray
import org.json.JSONObject

data class SearchSuggestion(
    val text: String,
    val query: String?,
    val videoId: String?,
)

private fun suggestionRunsText(textObj: JSONObject?): String? {
    if (textObj == null) return null
    val runs = textObj.optJSONArray("runs") ?: return textObj.optString("simpleText").ifEmpty { null }
    val sb = StringBuilder()
    for (i in 0 until runs.length()) {
        sb.append(runs.optJSONObject(i)?.optString("text", "") ?: "")
    }
    return sb.toString().ifEmpty { null }
}

fun parseSearchSuggestions(root: JSONObject): List<SearchSuggestion> {
    val out = ArrayList<SearchSuggestion>()
    fun walk(node: Any?) {
        when (node) {
            is JSONObject -> {
                if (node.has("searchSuggestionRenderer")) {
                    val item = node.getJSONObject("searchSuggestionRenderer")
                    val text = suggestionRunsText(item.optJSONObject("suggestion")) ?: ""
                    if (text.isNotBlank()) {
                        val endpoint = item.optJSONObject("navigationEndpoint")
                        val watch = endpoint?.optJSONObject("watchEndpoint")
                        val videoId = watch?.optString("videoId", "")?.takeIf { it.isNotBlank() }
                        val query = endpoint?.optJSONObject("searchEndpoint")
                            ?.optString("query", "")?.takeIf { it.isNotBlank() }
                            ?: text
                        out.add(SearchSuggestion(text, query, videoId))
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) walk(node.get(keys.next()))
            }
            is JSONArray -> {
                for (i in 0 until node.length()) walk(node.get(i))
            }
        }
    }
    walk(root)
    return out
}
