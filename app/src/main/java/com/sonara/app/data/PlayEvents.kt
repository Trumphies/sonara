package com.sonara.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone


data class PlayEvent(
    val trackId: String,
    val atMs: Long,
    val durationMs: Long,
    val title: String,
    val artist: String,
    val imageUrl: String? = null,
)

data class YearTopTrack(
    val trackId: String,
    val title: String,
    val artist: String,
    val plays: Int,
)

data class YearTopArtist(
    val artist: String,
    val plays: Int,
)

data class YearStats(
    val plays: Int,
    val minutes: Long,
    val knownDurationPlays: Int,
    val topTracks: List<YearTopTrack>,
    val topArtists: List<YearTopArtist>,
) {
    val hasData: Boolean get() = plays > 0
}

data class StreakInfo(
    val current: Int,
    val longest: Int,
)

object PlayEvents {
    const val MAX_EVENTS = 2000

    const val TOP_LIMIT = 5

    fun yearOf(atMs: Long): Int {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = atMs
        return cal.get(Calendar.YEAR)
    }

    fun epochDay(atMs: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = atMs
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis / 86_400_000L
    }

    fun streaksFromDays(days: Set<Long>, nowMs: Long): StreakInfo {
        if (days.isEmpty()) return StreakInfo(0, 0)
        val today = epochDay(nowMs)
        val anchor = if (today in days) today else today - 1
        var current = 0
        if (anchor in days) {
            var d = anchor
            while (d in days) {
                current++
                d--
            }
        }
        val sorted = days.sorted()
        var longest = 0
        var run = 0
        var prev: Long? = null
        for (d in sorted) {
            run = if (prev != null && d == prev + 1) run + 1 else 1
            if (run > longest) longest = run
            prev = d
        }
        return StreakInfo(current, longest)
    }

    fun computeStreaks(events: List<PlayEvent>, nowMs: Long): StreakInfo =
        streaksFromDays(events.map { epochDay(it.atMs) }.toSet(), nowMs)

    fun activeDaysToJson(days: Set<Long>): String {
        val arr = JSONArray()
        for (d in days.sorted()) arr.put(d)
        return arr.toString()
    }

    fun activeDaysFromJson(raw: String?): Set<Long> {
        if (raw.isNullOrBlank()) return emptySet()
        return try {
            val arr = JSONArray(raw)
            val out = HashSet<Long>()
            for (i in 0 until arr.length()) {
                val d = arr.optLong(i, Long.MIN_VALUE)
                if (d != Long.MIN_VALUE) out += d
            }
            out
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun recordPlayEvent(
        existing: List<PlayEvent>,
        event: PlayEvent,
        maxEvents: Int = MAX_EVENTS,
    ): List<PlayEvent> {
        if (maxEvents <= 0) return emptyList()
        return (existing + event).takeLast(maxEvents)
    }

    fun computeYearStats(events: List<PlayEvent>, year: Int): YearStats {
        val inYear = events.filter { yearOf(it.atMs) == year }
        val known = inYear.filter { it.durationMs > 0 }
        val minutes = known.sumOf { it.durationMs } / 60_000L
        val trackGroups = LinkedHashMap<String, MutableList<PlayEvent>>()
        for (e in inYear) trackGroups.getOrPut(e.trackId) { mutableListOf() }.add(e)
        val topTracks = trackGroups.values.mapNotNull { group ->
            val latest = group.maxByOrNull { it.atMs } ?: return@mapNotNull null
            YearTopTrack(
                trackId = latest.trackId,
                title = latest.title,
                artist = displayArtist(latest.artist),
                plays = group.size,
            )
        }.sortedWith(
            compareByDescending<YearTopTrack> { it.plays }.thenBy { it.title.lowercase() },
        ).take(TOP_LIMIT)
        val artistGroups = LinkedHashMap<String, MutableList<PlayEvent>>()
        for (e in inYear) {
            val artist = displayArtist(e.artist)
            if (artist.isEmpty()) continue
            artistGroups.getOrPut(artist.lowercase()) { mutableListOf() }.add(e)
        }
        val topArtists = artistGroups.values.mapNotNull { group ->
            val latest = group.maxByOrNull { it.atMs } ?: return@mapNotNull null
            YearTopArtist(
                artist = displayArtist(latest.artist),
                plays = group.size,
            )
        }.sortedWith(
            compareByDescending<YearTopArtist> { it.plays }.thenBy { it.artist.lowercase() },
        ).take(TOP_LIMIT)
        return YearStats(
            plays = inYear.size,
            minutes = minutes,
            knownDurationPlays = known.size,
            topTracks = topTracks,
            topArtists = topArtists,
        )
    }


    fun eventsToJson(events: List<PlayEvent>): JSONArray {
        val arr = JSONArray()
        for (e in events) {
            arr.put(JSONObject().apply {
                put("id", e.trackId)
                put("at", e.atMs)
                put("dur", e.durationMs)
                put("title", e.title)
                put("artist", e.artist)
                put("img", e.imageUrl ?: "")
            })
        }
        return arr
    }

    fun eventsFromJson(raw: String?): List<PlayEvent> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<PlayEvent>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val at = o.optLong("at", 0L)
                if (id.isBlank() || at <= 0) continue
                out += PlayEvent(
                    trackId = id,
                    atMs = at,
                    durationMs = o.optLong("dur", 0L),
                    title = o.optString("title"),
                    artist = o.optString("artist"),
                    imageUrl = o.optString("img").takeIf { it.isNotEmpty() },
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun eventsRoundTrip(events: List<PlayEvent>): List<PlayEvent> =
        eventsFromJson(eventsToJson(events).toString())
}
