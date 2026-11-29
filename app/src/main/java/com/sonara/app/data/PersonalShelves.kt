package com.sonara.app.data


private const val DAY_MS = 86_400_000L

private fun lastPlayByTrack(events: List<PlayEvent>): Map<String, Long> =
    events.groupBy { it.trackId }.mapValues { (_, list) -> list.maxOf { it.atMs } }

private fun firstPlayByTrack(events: List<PlayEvent>): Map<String, Long> =
    events.groupBy { it.trackId }.mapValues { (_, list) -> list.minOf { it.atMs } }

fun listenAgainTracks(
    counts: List<PlayCount>,
    events: List<PlayEvent>,
    likedTracks: List<Track>,
    skips: List<SkipEvent>,
    hiddenArtistKeys: Set<String>,
    hiddenTrackIds: Set<String>,
    notInterested: List<NotInterestedEntry>,
    nowMs: Long,
    limit: Int = 10,
): List<Track> {
    val lastByTrack = lastPlayByTrack(events)
    val firstByTrack = firstPlayByTrack(events)
    val likedIds = likedTracks.map { it.id }.toSet()
    val completed = completedTrackIds(skips)
    val qualified = ArrayList<PlayCount>()
    for (pc in counts) {
        if (pc.count <= 0) continue
        val last = lastByTrack[pc.track.id] ?: pc.lastPlayedAtMs
        if (last <= 0L || nowMs - last > 30L * DAY_MS) continue
        val first = firstByTrack[pc.track.id]
        val repeatInterval = first != null && pc.count >= 2 &&
            last - first >= 7L * DAY_MS
        val likedRecent = pc.track.id in likedIds && nowMs - last <= 14L * DAY_MS
        val completedRepeat = pc.track.id in completed && pc.count >= 2
        if (repeatInterval || likedRecent || completedRepeat) qualified.add(pc)
    }
    val tracks = qualified
        .sortedWith(compareByDescending<PlayCount> { it.count }.thenByDescending { it.lastPlayedAtMs })
        .map { it.track }
    return filterHiddenTracks(tracks, hiddenArtistKeys, hiddenTrackIds, notInterested, nowMs)
        .take(limit.coerceAtLeast(0))
}

fun forgottenFavoriteTracks(
    counts: List<PlayCount>,
    events: List<PlayEvent>,
    hiddenArtistKeys: Set<String>,
    hiddenTrackIds: Set<String>,
    notInterested: List<NotInterestedEntry>,
    nowMs: Long,
    limit: Int = 10,
): List<Track> {
    val lastByTrack = lastPlayByTrack(events)
    val top50 = mostPlayedTracks(counts, 50)
    val forgotten = top50.filter { pc ->
        val last = lastByTrack[pc.track.id] ?: pc.lastPlayedAtMs
        last > 0L && nowMs - last > 30L * DAY_MS
    }.map { it.track }
    val day = PlayEvents.epochDay(nowMs)
    val shuffled = forgotten.sortedBy { (it.id + "|" + day).hashCode() }
    return filterHiddenTracks(shuffled, hiddenArtistKeys, hiddenTrackIds, notInterested, nowMs)
        .take(limit.coerceAtLeast(0))
}

fun freshFindTracks(
    candidates: List<Track>,
    playedArtistKeys: Set<String>,
    knownTrackIds: Set<String>,
    hiddenArtistKeys: Set<String>,
    hiddenTrackIds: Set<String>,
    notInterested: List<NotInterestedEntry>,
    nowMs: Long,
    limit: Int = 10,
): List<Track> {
    val seen = HashSet<String>()
    val fresh = ArrayList<Track>()
    for (track in candidates) {
        if (!seen.add(track.id)) continue
        if (track.id in knownTrackIds) continue
        if (displayArtist(track.artist).lowercase() in playedArtistKeys) continue
        fresh.add(track)
    }
    return filterHiddenTracks(fresh, hiddenArtistKeys, hiddenTrackIds, notInterested, nowMs)
        .take(limit.coerceAtLeast(0))
}

fun dominantDayPart(events: List<PlayEvent>, nowMs: Long): Pair<String, Int>? {
    val days = events.map { PlayEvents.epochDay(it.atMs) }.toSet()
    if (days.size < 7) return null
    val counts = LinkedHashMap<String, Int>()
    for (e in events) {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = e.atMs
        val part = dayPartOfHour(cal.get(java.util.Calendar.HOUR_OF_DAY))
        counts[part] = (counts[part] ?: 0) + 1
    }
    val top = counts.maxByOrNull { it.value } ?: return null
    return top.key to days.size
}

data class BecauseRow(
    val artist: String,
    val tracks: List<Track>,
    val reason: String,
)
