package com.sonara.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar


data class ProfileArtist(
    val artist: String,
    val plays: Int,
    val score: Double,
)

data class ArtistCluster(
    val artist: String,
    val topTracks: List<String>,
)

data class TasteSeed(
    val artistNames: List<String>,
    val moods: List<String>,
    val createdAtMs: Long,
    val realPlaysAtSeed: Int,
    val seedArtistKeys: List<String>,
)

fun seedDecayFactor(realPlaysSinceSeed: Int): Double {
    val n = realPlaysSinceSeed.coerceAtLeast(0)
    return Math.pow(0.5, n / 50.0)
}

fun tasteSeedToJson(seed: TasteSeed): String {
    val o = JSONObject()
    o.put("artists", JSONArray(seed.artistNames))
    o.put("moods", JSONArray(seed.moods))
    o.put("createdAt", seed.createdAtMs)
    o.put("realPlaysAtSeed", seed.realPlaysAtSeed)
    o.put("seedArtistKeys", JSONArray(seed.seedArtistKeys))
    return o.toString()
}

fun tasteSeedFromJson(raw: String?): TasteSeed? {
    if (raw.isNullOrBlank()) return null
    return try {
        val o = JSONObject(raw)
        val artists = o.optJSONArray("artists")?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
        } ?: return null
        val moods = o.optJSONArray("moods")?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }
        } ?: emptyList()
        val keys = o.optJSONArray("seedArtistKeys")?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }
        } ?: emptyList()
        TasteSeed(
            artistNames = artists,
            moods = moods,
            createdAtMs = o.optLong("createdAt", 0L),
            realPlaysAtSeed = o.optInt("realPlaysAtSeed", 0),
            seedArtistKeys = keys,
        )
    } catch (_: Exception) {
        null
    }
}

data class TasteProfile(
    val topArtists: List<ProfileArtist>,
    val clusters: List<ArtistCluster>,
    val topEra: String?,
    val dominantDayPart: String?,
    val freshnessLine: String?,
    val artistPlays: Map<String, Int>,
    val trackPlays: Map<String, Int>,
    val totalPlays: Int,
    val distinctDays: Int,
    val hasData: Boolean,
)

fun dayPartOfHour(hour: Int): String = when (hour) {
    in 5..10 -> "morning"
    in 11..14 -> "afternoon"
    else -> "evening"
}

private fun localHour(atMs: Long): Int {
    val cal = Calendar.getInstance()
    cal.timeInMillis = atMs
    return cal.get(Calendar.HOUR_OF_DAY)
}

fun computeTasteProfile(
    counts: List<PlayCount>,
    events: List<PlayEvent>,
    likedTracks: List<Track>,
    followed: List<FollowedArtist>,
    searches: List<String>,
    seed: TasteSeed?,
    hiddenArtistKeys: Set<String>,
    notInterested: List<NotInterestedEntry>,
    nowMs: Long,
): TasteProfile {
    val artistPlays = LinkedHashMap<String, Int>()
    val artistDisplay = LinkedHashMap<String, String>()
    val trackPlays = LinkedHashMap<String, Int>()
    var totalPlays = 0
    for (pc in counts) {
        if (pc.count <= 0) continue
        totalPlays += pc.count
        trackPlays[pc.track.id] = pc.count
        val key = displayArtist(pc.track.artist).lowercase()
        if (key.isEmpty()) continue
        artistPlays[key] = (artistPlays[key] ?: 0) + pc.count
        artistDisplay.putIfAbsent(key, displayArtist(pc.track.artist))
    }
    val scores = LinkedHashMap<String, Double>()
    for ((key, plays) in artistPlays) scores[key] = plays.toDouble()
    val likedByArtist = LinkedHashMap<String, Int>()
    for (t in likedTracks) {
        val key = displayArtist(t.artist).lowercase()
        if (key.isEmpty()) continue
        likedByArtist[key] = (likedByArtist[key] ?: 0) + 1
        artistDisplay.putIfAbsent(key, displayArtist(t.artist))
    }
    for ((key, n) in likedByArtist) scores[key] = (scores[key] ?: 0.0) + 3.0 * n
    val followedKeys = HashSet<String>()
    for (f in followed) {
        val key = displayArtist(f.name).lowercase()
        if (key.isEmpty()) continue
        followedKeys.add(followKey(f.name, f.browseId))
        scores[key] = (scores[key] ?: 0.0) + 5.0
        artistDisplay.putIfAbsent(key, displayArtist(f.name))
    }
    for (q in searches) {
        val needle = q.trim().lowercase()
        if (needle.length < 2) continue
        for (key in scores.keys) {
            if (key.contains(needle) || needle.contains(key)) {
                scores[key] = scores[key]!! + 0.5
            }
        }
    }
    val decay = seedDecayFactor((totalPlays - (seed?.realPlaysAtSeed ?: 0)).coerceAtLeast(0))
    if (seed != null) {
        for (name in seed.artistNames) {
            val key = displayArtist(name).lowercase()
            if (key.isEmpty()) continue
            scores[key] = (scores[key] ?: 0.0) + 8.0 * decay
            artistDisplay.putIfAbsent(key, displayArtist(name))
        }
    }
    val niArtists = activeNotInterested(notInterested, nowMs)
        .map { displayArtist(it.artist).lowercase() }.filter { it.isNotEmpty() }.toSet()
    for (key in niArtists) {
        if (key in scores) scores[key] = scores[key]!! * 0.5
    }
    val ranked = scores.entries
        .filter { (key, _) -> key !in hiddenArtistKeys }
        .map { (key, score) ->
            ProfileArtist(
                artist = artistDisplay[key] ?: key,
                plays = artistPlays[key] ?: 0,
                score = score,
            )
        }
        .sortedWith(compareByDescending<ProfileArtist> { it.score }.thenBy { it.artist.lowercase() })
    val topArtists = ranked.take(5)
    val clusters = topArtists.take(3).map { pa ->
        val key = pa.artist.lowercase()
        val top = counts.filter { displayArtist(it.track.artist).lowercase() == key }
            .sortedWith(compareByDescending<PlayCount> { it.count }.thenByDescending { it.lastPlayedAtMs })
            .take(3).map { it.track.title }
        ArtistCluster(artist = pa.artist, topTracks = top)
    }
    val eraPlays = LinkedHashMap<String, Int>()
    for (pc in counts) {
        val year = pc.track.year
        if (year <= 0 || pc.count <= 0) continue
        val era = "${year / 10 * 10}s"
        eraPlays[era] = (eraPlays[era] ?: 0) + pc.count
    }
    val topEra = eraPlays.maxByOrNull { it.value }?.key
    val dayPartCounts = LinkedHashMap<String, Int>()
    val days = HashSet<Long>()
    for (e in events) {
        days.add(PlayEvents.epochDay(e.atMs))
        val part = dayPartOfHour(localHour(e.atMs))
        dayPartCounts[part] = (dayPartCounts[part] ?: 0) + 1
    }
    val dominantDayPart = dayPartCounts.maxByOrNull { it.value }?.key
        ?.takeIf { dayPartCounts.values.sum() > 0 }
    val weekAgo = nowMs - 7L * 24L * 3_600_000L
    val weekTop = events.filter { it.atMs >= weekAgo }
        .groupingBy { displayArtist(it.artist) }.eachCount()
        .maxByOrNull { it.value }
    val freshnessLine = when {
        weekTop != null && weekTop.value >= 5 ->
            "You've been replaying ${weekTop.key} a lot this week"
        else -> {
            val lastByTrack = events.groupBy { it.trackId }
                .mapValues { (_, list) -> list.maxOf { it.atMs } }
            val forgotten = lastByTrack.entries
                .filter { nowMs - it.value >= 30L * 24L * 3_600_000L }
                .maxByOrNull { nowMs - it.value }
            forgotten?.let { (id, last) ->
                val title = events.firstOrNull { it.trackId == id }?.title ?: return@let null
                val daysAgo = ((nowMs - last) / 86_400_000L).toInt()
                "You haven't played \"$title\" in $daysAgo days"
            }
        }
    }
    val hasData = ranked.isNotEmpty() || totalPlays > 0
    return TasteProfile(
        topArtists = topArtists,
        clusters = clusters,
        topEra = topEra,
        dominantDayPart = dominantDayPart,
        freshnessLine = freshnessLine,
        artistPlays = artistPlays,
        trackPlays = trackPlays,
        totalPlays = totalPlays,
        distinctDays = days.size,
        hasData = hasData,
    )
}

fun whyReasonFor(
    track: Track,
    artistPlays: Map<String, Int>,
    trackPlays: Map<String, Int> = emptyMap(),
    followedArtistKeys: Set<String> = emptySet(),
    likedIds: Set<String> = emptySet(),
    lastPlayedAt: Map<String, Long> = emptyMap(),
    nowMs: Long,
): String? {
    val artist = displayArtist(track.artist)
    val key = artist.lowercase()
    val ownPlays = trackPlays[track.id] ?: 0
    if (ownPlays > 0) {
        return "Because you played this song $ownPlays ${if (ownPlays == 1) "time" else "times"}"
    }
    val plays = artistPlays[key] ?: 0
    if (plays > 0 && artist.isNotEmpty()) {
        return "Because you played $artist $plays ${if (plays == 1) "time" else "times"}"
    }
    if (artist.isNotEmpty() && followKey(artist, track.artistBrowseId) in followedArtistKeys) {
        return "From artists you follow"
    }
    if (track.id in likedIds) return "Because you liked this song"
    val last = lastPlayedAt[track.id]
    if (last != null && last > 0L) {
        val daysAgo = ((nowMs - last) / 86_400_000L).toInt()
        if (daysAgo >= 30) return "You haven't played this in $daysAgo days"
    }
    return null
}
