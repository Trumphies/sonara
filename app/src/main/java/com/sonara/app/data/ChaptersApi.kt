package com.sonara.app.data

import org.json.JSONArray
import org.json.JSONObject


data class Chapter(
    val title: String,
    val startMs: Long,
)

object ChaptersApi {

    fun parseChapterTime(text: String?): Long? {
        val t = text?.trim() ?: return null
        if (!t.matches(Regex("""\d{1,2}:\d{2}(:\d{2})?"""))) return null
        val parts = t.split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000
            else -> null
        }
    }

    private fun runsText(textObj: JSONObject?): String? {
        if (textObj == null) return null
        val runs = textObj.optJSONArray("runs") ?: return textObj.optString("simpleText", null)
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text", "") ?: "")
        }
        return sb.toString().ifEmpty { null }
    }

    fun parseChapters(nextRoot: JSONObject): List<Chapter> {
        val panels = nextRoot.optJSONArray("engagementPanels") ?: return emptyList()
        for (i in 0 until panels.length()) {
            val section = panels.optJSONObject(i)
                ?.optJSONObject("engagementPanelSectionListRenderer") ?: continue
            val panelId = section.optString("panelIdentifier", "")
            val headerTitle = section.optJSONObject("header")
                ?.optJSONObject("engagementPanelTitleHeaderRenderer")
                ?.optJSONObject("title")
                ?.let { runsText(it) } ?: ""
            val isChapters = panelId.contains("macro-markers") ||
                headerTitle.equals("Chapters", ignoreCase = true)
            if (!isChapters) continue
            val contents = section.optJSONObject("content")
                ?.optJSONObject("macroMarkersListRenderer")
                ?.optJSONArray("contents") ?: return emptyList()
            val out = ArrayList<Chapter>()
            for (j in 0 until contents.length()) {
                val marker = contents.optJSONObject(j)
                    ?.optJSONObject("macroMarkersListItemRenderer") ?: continue
                val title = runsText(marker.optJSONObject("title")) ?: continue
                val startMs = parseChapterTime(
                    marker.optJSONObject("timeDescription")?.optString("simpleText", null),
                ) ?: continue
                out += Chapter(title, startMs)
            }
            val seen = HashSet<Long>()
            return out.sortedBy { it.startMs }.filter { seen.add(it.startMs) }
        }
        return emptyList()
    }

    fun activeChapter(chapters: List<Chapter>, positionMs: Long): Chapter? {
        if (chapters.isEmpty()) return null
        var active: Chapter? = null
        for (c in chapters) {
            if (c.startMs <= positionMs) active = c else break
        }
        return active ?: chapters.first()
    }
}
