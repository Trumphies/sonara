package com.sonara.app.data

import org.json.JSONArray
import org.json.JSONObject


object LyricsOffsetPolicy {
    const val OFFSET_STEP_MS: Long = 500L

    const val OFFSET_MAX_MS: Long = 10_000L

    fun clampOffset(offsetMs: Long): Long =
        offsetMs.coerceIn(-OFFSET_MAX_MS, OFFSET_MAX_MS)

    fun effectivePositionMs(
        positionMs: Long,
        globalOffsetMs: Long,
        perSongOffsetMs: Long,
    ): Long = (positionMs + globalOffsetMs + perSongOffsetMs).coerceAtLeast(0L)

    fun offsetLabel(offsetMs: Long): String {
        if (offsetMs == 0L) return "0s"
        val sign = if (offsetMs > 0) "+" else "-"
        val abs = kotlin.math.abs(offsetMs)
        val whole = abs / 1000
        val frac = (abs % 1000) / 100
        return if (frac == 0L) "$sign${whole}s" else "$sign$whole.${frac}s"
    }
}

object LyricsFindPolicy {
    fun findMatches(lines: List<LyricsApi.Line>, query: String): List<Int> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return lines.mapIndexedNotNull { i, line ->
            i.takeIf { line.text.contains(q, ignoreCase = true) }
        }
    }

    fun nextMatch(matches: List<Int>, currentMatchPos: Int, forward: Boolean): Int {
        if (matches.isEmpty()) return -1
        return if (forward) {
            matches[(currentMatchPos + 1).mod(matches.size)]
        } else {
            matches[(currentMatchPos - 1).mod(matches.size)]
        }
    }
}

data class LyricsEdit(
    val kind: LyricsApi.Kind,
    val lines: List<LyricsApi.Line>,
    val savedAtMs: Long,
)

object LyricsEditCodec {
    fun editToJson(edit: LyricsEdit): String {
        val root = JSONObject()
        root.put("kind", edit.kind.name)
        root.put("savedAt", edit.savedAtMs)
        val arr = JSONArray()
        for (line in edit.lines) {
            val o = JSONObject()
            o.put("t", line.timeMs)
            o.put("text", line.text)
            if (line.endMs > 0) o.put("end", line.endMs)
            if (line.words.isNotEmpty()) {
                val warr = JSONArray()
                for (w in line.words) {
                    val wo = JSONObject()
                    wo.put("t", w.timeMs)
                    wo.put("text", w.text)
                    warr.put(wo)
                }
                o.put("words", warr)
            }
            arr.put(o)
        }
        root.put("lines", arr)
        return root.toString()
    }

    fun editFromJson(raw: String?): LyricsEdit? {
        if (raw.isNullOrBlank()) return null
        return try {
            val root = JSONObject(raw)
            val kind = try {
                LyricsApi.Kind.valueOf(root.optString("kind", ""))
            } catch (_: IllegalArgumentException) {
                return null
            }
            val arr = root.optJSONArray("lines") ?: return null
            val lines = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val warr = o.optJSONArray("words")
                val words = if (warr == null) {
                    emptyList()
                } else {
                    (0 until warr.length()).mapNotNull { j ->
                        val wo = warr.optJSONObject(j) ?: return@mapNotNull null
                        LyricsApi.Word(wo.optLong("t", 0L), wo.optString("text", ""))
                    }
                }
                LyricsApi.Line(
                    o.optLong("t", 0L),
                    o.optString("text", ""),
                    words,
                    o.optLong("end", 0L),
                )
            }.filter { it.text.isNotBlank() }
            if (lines.isEmpty()) return null
            LyricsEdit(kind, lines, root.optLong("savedAt", 0L))
        } catch (_: Exception) {
            null
        }
    }

    fun applyEdit(
        original: List<LyricsApi.Line>,
        editedTexts: List<String>,
    ): List<LyricsApi.Line> {
        return original.mapIndexedNotNull { i, line ->
            val newText = editedTexts.getOrNull(i)?.trim() ?: line.text
            if (newText.isBlank()) return@mapIndexedNotNull null
            if (newText == line.text) line
            else LyricsApi.Line(line.timeMs, newText, emptyList(), line.endMs)
        }
    }
}

object LyricsOffsetsCodec {
    fun toJson(offsets: Map<String, Long>): String {
        val root = JSONObject()
        for ((k, v) in offsets) root.put(k, v)
        return root.toString()
    }

    fun fromJson(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val root = JSONObject(raw)
            val out = LinkedHashMap<String, Long>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = root.optLong(k, 0L)
            }
            out.filterValues { it != 0L }
        } catch (_: Exception) {
            emptyMap()
        }
    }
}

object LyricsSourceOrder {
    fun fetchOrder(pref: LyricsApi.LyricsSource): List<LyricsApi.LyricsSource> {
        return when (pref) {
            LyricsApi.LyricsSource.AUTO -> listOf(
                LyricsApi.LyricsSource.LRCLIB,
                LyricsApi.LyricsSource.YOUTUBE_MUSIC,
            )
            LyricsApi.LyricsSource.LRCLIB -> listOf(LyricsApi.LyricsSource.LRCLIB)
            LyricsApi.LyricsSource.YOUTUBE_MUSIC ->
                listOf(LyricsApi.LyricsSource.YOUTUBE_MUSIC)
        }
    }
}

enum class LyricsStyle(val fontSizeSp: Int, val lineHeightSp: Int) {
    STANDARD(22, 28),
    LARGE(30, 38),
}

fun hasWordTimings(lines: List<LyricsApi.Line>): Boolean =
    lines.any { it.words.isNotEmpty() }
