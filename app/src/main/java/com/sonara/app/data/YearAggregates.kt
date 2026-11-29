package com.sonara.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone


data class DayAgg(
    val epochDay: Long,
    val plays: Int,
    val minutesMs: Long,
    val knownPlays: Int,
)

data class ArtistYearAgg(
    val year: Int,
    val key: String,
    val display: String,
    val plays: Int,
    val minutesMs: Long,
    val knownPlays: Int,
    val lastAtMs: Long,
)

data class SongYearAgg(
    val year: Int,
    val trackId: String,
    val title: String,
    val artist: String,
    val plays: Int,
    val minutesMs: Long,
    val knownPlays: Int,
    val lastAtMs: Long,
)

data class DayPartAgg(
    val year: Int,
    val part: String,
    val plays: Int,
)

data class YearTotal(
    val year: Int,
    val plays: Int,
    val minutesMs: Long,
    val knownPlays: Int,
)

data class YearAggregates(
    val days: Map<Long, DayAgg> = emptyMap(),
    val artists: Map<Pair<Int, String>, ArtistYearAgg> = emptyMap(),
    val songs: Map<Pair<Int, String>, SongYearAgg> = emptyMap(),
    val dayParts: Map<Pair<Int, String>, DayPartAgg> = emptyMap(),
    val activeDays: Set<Long> = emptySet(),
    val totals: Map<Int, YearTotal> = emptyMap(),
) {
    val isEmpty: Boolean get() = days.isEmpty() && artists.isEmpty() && songs.isEmpty()

    val firstDay: Long? get() = (days.keys + activeDays).minOrNull()

    companion object {
        val EMPTY = YearAggregates()
    }
}

object YearAggregatesLogic {
    const val MAX_KEYS_PER_YEAR = 200

    fun yearOf(event: PlayEvent): Int = PlayEvents.yearOf(event.atMs)

    fun dayPartOf(event: PlayEvent): String {
        val cal = Calendar.getInstance()
        cal.timeInMillis = event.atMs
        return when (cal.get(Calendar.HOUR_OF_DAY)) {
            in 5..10 -> "morning"
            in 11..14 -> "afternoon"
            else -> "evening"
        }
    }

    fun foldEvent(agg: YearAggregates, event: PlayEvent): YearAggregates {
        val year = yearOf(event)
        val day = PlayEvents.epochDay(event.atMs)
        val known = event.durationMs > 0L
        val durMs = if (known) event.durationMs else 0L

        val prevDay = agg.days[day]
        val nextDay = DayAgg(
            epochDay = day,
            plays = (prevDay?.plays ?: 0) + 1,
            minutesMs = (prevDay?.minutesMs ?: 0L) + durMs,
            knownPlays = (prevDay?.knownPlays ?: 0) + if (known) 1 else 0,
        )
        val days = agg.days + (day to nextDay)

        val artistDisplay = displayArtist(event.artist)
        var artists = agg.artists
        if (artistDisplay.isNotEmpty()) {
            val key = artistDisplay.lowercase()
            val aKey = year to key
            val prev = agg.artists[aKey]
            artists = artists + (aKey to ArtistYearAgg(
                year = year,
                key = key,
                display = artistDisplay,
                plays = (prev?.plays ?: 0) + 1,
                minutesMs = (prev?.minutesMs ?: 0L) + durMs,
                knownPlays = (prev?.knownPlays ?: 0) + if (known) 1 else 0,
                lastAtMs = maxOf(prev?.lastAtMs ?: 0L, event.atMs),
            ))
            artists = pruneYearKeys(artists, year) { it.plays }
        }

        val sKey = year to event.trackId
        val prevSong = agg.songs[sKey]
        var songs = agg.songs + (sKey to SongYearAgg(
            year = year,
            trackId = event.trackId,
            title = event.title,
            artist = artistDisplay,
            plays = (prevSong?.plays ?: 0) + 1,
            minutesMs = (prevSong?.minutesMs ?: 0L) + durMs,
            knownPlays = (prevSong?.knownPlays ?: 0) + if (known) 1 else 0,
            lastAtMs = maxOf(prevSong?.lastAtMs ?: 0L, event.atMs),
        ))
        songs = pruneYearKeys(songs, year) { it.plays }

        val part = dayPartOf(event)
        val pKey = year to part
        val prevPart = agg.dayParts[pKey]
        val dayParts = agg.dayParts + (pKey to DayPartAgg(
            year = year,
            part = part,
            plays = (prevPart?.plays ?: 0) + 1,
        ))

        val prevTotal = agg.totals[year]
        val totals = agg.totals + (year to YearTotal(
            year = year,
            plays = (prevTotal?.plays ?: 0) + 1,
            minutesMs = (prevTotal?.minutesMs ?: 0L) + durMs,
            knownPlays = (prevTotal?.knownPlays ?: 0) + if (known) 1 else 0,
        ))

        return agg.copy(
            days = days,
            artists = artists,
            songs = songs,
            dayParts = dayParts,
            activeDays = agg.activeDays + day,
            totals = totals,
        )
    }

    fun unfoldEvent(agg: YearAggregates, event: PlayEvent): YearAggregates {
        val year = yearOf(event)
        val day = PlayEvents.epochDay(event.atMs)
        val known = event.durationMs > 0L
        val durMs = if (known) event.durationMs else 0L

        val days = agg.days.toMutableMap()
        agg.days[day]?.let { prev ->
            val plays = (prev.plays - 1).coerceAtLeast(0)
            if (plays == 0) days.remove(day) else days[day] = prev.copy(
                plays = plays,
                minutesMs = (prev.minutesMs - durMs).coerceAtLeast(0L),
                knownPlays = (prev.knownPlays - if (known) 1 else 0).coerceAtLeast(0),
            )
        }

        val artists = agg.artists.toMutableMap()
        val artistDisplay = displayArtist(event.artist)
        if (artistDisplay.isNotEmpty()) {
            val aKey = year to artistDisplay.lowercase()
            agg.artists[aKey]?.let { prev ->
                val plays = (prev.plays - 1).coerceAtLeast(0)
                if (plays == 0) artists.remove(aKey) else artists[aKey] = prev.copy(
                    plays = plays,
                    minutesMs = (prev.minutesMs - durMs).coerceAtLeast(0L),
                    knownPlays = (prev.knownPlays - if (known) 1 else 0).coerceAtLeast(0),
                )
            }
        }

        val songs = agg.songs.toMutableMap()
        val sKey = year to event.trackId
        agg.songs[sKey]?.let { prev ->
            val plays = (prev.plays - 1).coerceAtLeast(0)
            if (plays == 0) songs.remove(sKey) else songs[sKey] = prev.copy(
                plays = plays,
                minutesMs = (prev.minutesMs - durMs).coerceAtLeast(0L),
                knownPlays = (prev.knownPlays - if (known) 1 else 0).coerceAtLeast(0),
            )
        }

        val dayParts = agg.dayParts.toMutableMap()
        val pKey = year to dayPartOf(event)
        agg.dayParts[pKey]?.let { prev ->
            val plays = (prev.plays - 1).coerceAtLeast(0)
            if (plays == 0) dayParts.remove(pKey) else dayParts[pKey] = prev.copy(plays = plays)
        }

        val totals = agg.totals.toMutableMap()
        agg.totals[year]?.let { prev ->
            val plays = (prev.plays - 1).coerceAtLeast(0)
            if (plays == 0) totals.remove(year) else totals[year] = prev.copy(
                plays = plays,
                minutesMs = (prev.minutesMs - durMs).coerceAtLeast(0L),
                knownPlays = (prev.knownPlays - if (known) 1 else 0).coerceAtLeast(0),
            )
        }

        return agg.copy(days = days, artists = artists, songs = songs, dayParts = dayParts, totals = totals)
    }

    fun mergeMax(a: YearAggregates, b: YearAggregates): YearAggregates {
        val days = LinkedHashMap<Long, DayAgg>()
        for ((k, v) in a.days) days[k] = v
        for ((k, v) in b.days) {
            val prev = days[k]
            days[k] = if (prev == null) v else DayAgg(
                epochDay = k,
                plays = maxOf(prev.plays, v.plays),
                minutesMs = maxOf(prev.minutesMs, v.minutesMs),
                knownPlays = maxOf(prev.knownPlays, v.knownPlays),
            )
        }
        val artists = LinkedHashMap<Pair<Int, String>, ArtistYearAgg>()
        for ((k, v) in a.artists) artists[k] = v
        for ((k, v) in b.artists) {
            val prev = artists[k]
            artists[k] = if (prev == null) v else {
                val winner = if (v.lastAtMs > prev.lastAtMs ||
                    (v.lastAtMs == prev.lastAtMs && v.plays > prev.plays)
                ) v else prev
                winner.copy(
                    plays = maxOf(prev.plays, v.plays),
                    minutesMs = maxOf(prev.minutesMs, v.minutesMs),
                    knownPlays = maxOf(prev.knownPlays, v.knownPlays),
                    lastAtMs = maxOf(prev.lastAtMs, v.lastAtMs),
                )
            }
        }
        val songs = LinkedHashMap<Pair<Int, String>, SongYearAgg>()
        for ((k, v) in a.songs) songs[k] = v
        for ((k, v) in b.songs) {
            val prev = songs[k]
            songs[k] = if (prev == null) v else {
                val winner = if (v.lastAtMs > prev.lastAtMs ||
                    (v.lastAtMs == prev.lastAtMs && v.plays > prev.plays)
                ) v else prev
                winner.copy(
                    plays = maxOf(prev.plays, v.plays),
                    minutesMs = maxOf(prev.minutesMs, v.minutesMs),
                    knownPlays = maxOf(prev.knownPlays, v.knownPlays),
                    lastAtMs = maxOf(prev.lastAtMs, v.lastAtMs),
                )
            }
        }
        val dayParts = LinkedHashMap<Pair<Int, String>, DayPartAgg>()
        for ((k, v) in a.dayParts) dayParts[k] = v
        for ((k, v) in b.dayParts) {
            val prev = dayParts[k]
            dayParts[k] = if (prev == null) v else prev.copy(plays = maxOf(prev.plays, v.plays))
        }
        val totals = LinkedHashMap<Int, YearTotal>()
        for ((k, v) in a.totals) totals[k] = v
        for ((k, v) in b.totals) {
            val prev = totals[k]
            totals[k] = if (prev == null) v else YearTotal(
                year = k,
                plays = maxOf(prev.plays, v.plays),
                minutesMs = maxOf(prev.minutesMs, v.minutesMs),
                knownPlays = maxOf(prev.knownPlays, v.knownPlays),
            )
        }
        return YearAggregates(
            days = days,
            artists = artists,
            songs = songs,
            dayParts = dayParts,
            activeDays = a.activeDays + b.activeDays,
            totals = totals,
        )
    }

    fun buildYearStats(agg: YearAggregates, year: Int): YearStats {
        val topTracks = agg.songs.values
            .filter { it.year == year }
            .sortedWith(
                compareByDescending<SongYearAgg> { it.plays }
                    .thenBy { it.title.lowercase() },
            )
            .take(PlayEvents.TOP_LIMIT)
            .map {
                YearTopTrack(
                    trackId = it.trackId,
                    title = it.title,
                    artist = it.artist,
                    plays = it.plays,
                )
            }
        val topArtists = agg.artists.values
            .filter { it.year == year }
            .sortedWith(
                compareByDescending<ArtistYearAgg> { it.plays }
                    .thenBy { it.display.lowercase() },
            )
            .take(PlayEvents.TOP_LIMIT)
            .map { YearTopArtist(artist = it.display, plays = it.plays) }
        val yearSongs = agg.songs.values.filter { it.year == year }
        val total = agg.totals[year]
        return YearStats(
            plays = total?.plays ?: yearSongs.sumOf { it.plays },
            minutes = (total?.minutesMs ?: yearSongs.sumOf { it.minutesMs }) / 60_000L,
            knownDurationPlays = total?.knownPlays ?: yearSongs.sumOf { it.knownPlays },
            topTracks = topTracks,
            topArtists = topArtists,
        )
    }

    fun streaks(agg: YearAggregates, nowMs: Long): StreakInfo =
        PlayEvents.streaksFromDays(agg.activeDays + agg.days.keys, nowMs)

    fun dominantDayPart(agg: YearAggregates, year: Int): String? {
        var best: String? = null
        var bestCount = 0
        for (part in listOf("morning", "afternoon", "evening")) {
            val c = agg.dayParts[year to part]?.plays ?: 0
            if (c > bestCount) {
                bestCount = c
                best = part
            }
        }
        return best
    }

    fun monthlyCounts(agg: YearAggregates): Map<Pair<Int, Int>, Int> {
        val out = LinkedHashMap<Pair<Int, Int>, Int>()
        val cal = Calendar.getInstance()
        for ((day, rec) in agg.days) {
            if (rec.plays <= 0) continue
            cal.timeInMillis = day * 86_400_000L
            val key = cal.get(Calendar.YEAR) to cal.get(Calendar.MONTH)
            out[key] = (out[key] ?: 0) + rec.plays
        }
        return out
    }

    fun sinceLabel(agg: YearAggregates): String? {
        val first = agg.firstDay ?: return null
        val fmt = SimpleDateFormat("d MMM yyyy", Locale.US)
        fmt.timeZone = TimeZone.getDefault()
        return fmt.format(Date(first * 86_400_000L))
    }


    private fun <T> pruneYearKeys(
        map: Map<Pair<Int, String>, T>,
        year: Int,
        playsOf: (T) -> Int,
    ): Map<Pair<Int, String>, T> {
        val yearKeys = map.keys.filter { it.first == year }
        if (yearKeys.size <= MAX_KEYS_PER_YEAR) return map
        val keep = yearKeys
            .sortedByDescending { playsOf(map.getValue(it)) }
            .take(MAX_KEYS_PER_YEAR)
            .toSet()
        return map.filterKeys { it.first != year || it in keep }
    }


    fun toJson(agg: YearAggregates): JSONObject {
        val o = JSONObject()
        o.put("v", 1)
        val daysArr = JSONArray()
        for (d in agg.days.values.sortedBy { it.epochDay }) {
            daysArr.put(JSONObject().apply {
                put("d", d.epochDay)
                put("p", d.plays)
                put("m", d.minutesMs)
                put("k", d.knownPlays)
            })
        }
        o.put("days", daysArr)
        val artArr = JSONArray()
        for (a in agg.artists.values.sortedByDescending { it.plays }) {
            artArr.put(JSONObject().apply {
                put("y", a.year)
                put("k", a.key)
                put("a", a.display)
                put("p", a.plays)
                put("m", a.minutesMs)
                put("n", a.knownPlays)
                put("l", a.lastAtMs)
            })
        }
        o.put("artists", artArr)
        val songArr = JSONArray()
        for (s in agg.songs.values.sortedByDescending { it.plays }) {
            songArr.put(JSONObject().apply {
                put("y", s.year)
                put("id", s.trackId)
                put("t", s.title)
                put("a", s.artist)
                put("p", s.plays)
                put("m", s.minutesMs)
                put("n", s.knownPlays)
                put("l", s.lastAtMs)
            })
        }
        o.put("songs", songArr)
        val partArr = JSONArray()
        for (p in agg.dayParts.values) {
            partArr.put(JSONObject().apply {
                put("y", p.year)
                put("p", p.part)
                put("c", p.plays)
            })
        }
        o.put("parts", partArr)
        val activeArr = JSONArray()
        for (d in agg.activeDays.sorted()) activeArr.put(d)
        o.put("active", activeArr)
        val totalArr = JSONArray()
        for (t in agg.totals.values.sortedBy { it.year }) {
            totalArr.put(JSONObject().apply {
                put("y", t.year)
                put("p", t.plays)
                put("m", t.minutesMs)
                put("n", t.knownPlays)
            })
        }
        o.put("totals", totalArr)
        return o
    }

    fun fromJson(raw: String?): YearAggregates {
        if (raw.isNullOrBlank()) return YearAggregates.EMPTY
        return try {
            fromJsonObject(JSONObject(raw))
        } catch (_: Exception) {
            YearAggregates.EMPTY
        }
    }

    fun fromJsonObject(o: JSONObject): YearAggregates {
        val days = LinkedHashMap<Long, DayAgg>()
        val daysArr = o.optJSONArray("days") ?: JSONArray()
        for (i in 0 until daysArr.length()) {
            val r = daysArr.optJSONObject(i) ?: continue
            val d = r.optLong("d", Long.MIN_VALUE)
            val p = r.optInt("p", 0)
            if (d == Long.MIN_VALUE || p <= 0) continue
            days[d] = DayAgg(d, p, r.optLong("m", 0L).coerceAtLeast(0L), r.optInt("k", 0).coerceAtLeast(0))
        }
        val artists = LinkedHashMap<Pair<Int, String>, ArtistYearAgg>()
        val artArr = o.optJSONArray("artists") ?: JSONArray()
        for (i in 0 until artArr.length()) {
            val r = artArr.optJSONObject(i) ?: continue
            val key = r.optString("k")
            val p = r.optInt("p", 0)
            if (key.isBlank() || p <= 0) continue
            val y = r.optInt("y", 0)
            artists[y to key] = ArtistYearAgg(
                year = y, key = key, display = r.optString("a"),
                plays = p, minutesMs = r.optLong("m", 0L).coerceAtLeast(0L),
                knownPlays = r.optInt("n", 0).coerceAtLeast(0),
                lastAtMs = r.optLong("l", 0L),
            )
        }
        val songs = LinkedHashMap<Pair<Int, String>, SongYearAgg>()
        val songArr = o.optJSONArray("songs") ?: JSONArray()
        for (i in 0 until songArr.length()) {
            val r = songArr.optJSONObject(i) ?: continue
            val id = r.optString("id")
            val p = r.optInt("p", 0)
            if (id.isBlank() || p <= 0) continue
            val y = r.optInt("y", 0)
            songs[y to id] = SongYearAgg(
                year = y, trackId = id, title = r.optString("t"),
                artist = r.optString("a"), plays = p,
                minutesMs = r.optLong("m", 0L).coerceAtLeast(0L),
                knownPlays = r.optInt("n", 0).coerceAtLeast(0),
                lastAtMs = r.optLong("l", 0L),
            )
        }
        val dayParts = LinkedHashMap<Pair<Int, String>, DayPartAgg>()
        val partArr = o.optJSONArray("parts") ?: JSONArray()
        for (i in 0 until partArr.length()) {
            val r = partArr.optJSONObject(i) ?: continue
            val part = r.optString("p")
            val c = r.optInt("c", 0)
            if (part.isBlank() || c <= 0) continue
            val y = r.optInt("y", 0)
            dayParts[y to part] = DayPartAgg(y, part, c)
        }
        val activeDays = HashSet<Long>()
        val activeArr = o.optJSONArray("active") ?: JSONArray()
        for (i in 0 until activeArr.length()) {
            val d = activeArr.optLong(i, Long.MIN_VALUE)
            if (d != Long.MIN_VALUE) activeDays += d
        }
        val totals = LinkedHashMap<Int, YearTotal>()
        val totalArr = o.optJSONArray("totals") ?: JSONArray()
        for (i in 0 until totalArr.length()) {
            val r = totalArr.optJSONObject(i) ?: continue
            val y = r.optInt("y", 0)
            val p = r.optInt("p", 0)
            if (y == 0 || p <= 0) continue
            totals[y] = YearTotal(
                year = y, plays = p,
                minutesMs = r.optLong("m", 0L).coerceAtLeast(0L),
                knownPlays = r.optInt("n", 0).coerceAtLeast(0),
            )
        }
        return YearAggregates(days, artists, songs, dayParts, activeDays, totals)
    }

    fun yearsOf(agg: YearAggregates): Set<Int> {
        val years = HashSet<Int>()
        years += agg.totals.keys
        for (k in agg.artists.keys) years += k.first
        for (k in agg.songs.keys) years += k.first
        for (k in agg.dayParts.keys) years += k.first
        return years
    }

    fun forYear(agg: YearAggregates, year: Int): YearAggregates {
        val cal = Calendar.getInstance()
        val days = agg.days.filterKeys { epochDay ->
            cal.timeInMillis = epochDay * 86_400_000L
            cal.get(Calendar.YEAR) == year
        }
        return YearAggregates(
            days = days,
            artists = agg.artists.filterKeys { it.first == year },
            songs = agg.songs.filterKeys { it.first == year },
            dayParts = agg.dayParts.filterKeys { it.first == year },
            activeDays = agg.activeDays,
            totals = agg.totals.filterKeys { it == year },
        )
    }
}
