package com.sonara.app.data


data class NotInterestedEntry(
    val trackId: String,
    val artist: String,
    val atMs: Long,
)

const val NOT_INTERESTED_TTL_MS: Long = 30L * 24L * 3_600_000L

fun activeNotInterested(entries: List<NotInterestedEntry>, nowMs: Long): List<NotInterestedEntry> =
    entries.filter { it.atMs > 0L && nowMs - it.atMs < NOT_INTERESTED_TTL_MS }

fun isTrackNotInterested(entries: List<NotInterestedEntry>, trackId: String, nowMs: Long): Boolean =
    activeNotInterested(entries, nowMs).any { it.trackId == trackId }

data class FeedbackFilterState(
    val hiddenArtistKeys: Set<String>,
    val hiddenTrackIds: Set<String>,
    val notInterested: List<NotInterestedEntry>,
)

fun hiddenArtistKey(artist: String): String = displayArtist(artist).lowercase()

fun isArtistHidden(hiddenArtistKeys: Set<String>, artist: String): Boolean {
    val key = hiddenArtistKey(artist)
    return key.isNotEmpty() && key in hiddenArtistKeys
}

fun filterHiddenTracks(
    tracks: List<Track>,
    hiddenArtistKeys: Set<String>,
    hiddenTrackIds: Set<String>,
    notInterested: List<NotInterestedEntry>,
    nowMs: Long,
): List<Track> {
    val niIds = activeNotInterested(notInterested, nowMs).map { it.trackId }.toSet()
    return tracks.filter { track ->
        track.id !in hiddenTrackIds &&
            track.id !in niIds &&
            !isArtistHidden(hiddenArtistKeys, track.artist)
    }
}

data class SkipEvent(
    val trackId: String,
    val atMs: Long,
    val positionMs: Long,
    val durationMs: Long,
    val manual: Boolean,
)

const val MAX_SKIP_EVENTS = 500

fun recordSkipEvent(
    existing: List<SkipEvent>,
    event: SkipEvent,
    maxEvents: Int = MAX_SKIP_EVENTS,
): List<SkipEvent> {
    if (maxEvents <= 0) return emptyList()
    return (existing + event).takeLast(maxEvents)
}

fun shouldRecordManualSkip(positionMs: Long): Boolean = positionMs in 0L..<30_000L

fun completionRatio(event: SkipEvent): Double? {
    if (event.durationMs <= 0L || event.positionMs < 0L) return null
    return (event.positionMs.toDouble() / event.durationMs.toDouble()).coerceIn(0.0, 1.0)
}

fun completedTrackIds(skips: List<SkipEvent>): Set<String> =
    skips.filter { !it.manual || (completionRatio(it) ?: 0.0) >= 0.8 }.map { it.trackId }.toSet()

fun removePlayForTrack(
    events: List<PlayEvent>,
    counts: List<PlayCount>,
    trackId: String,
): Pair<List<PlayEvent>, List<PlayCount>> {
    val idx = events.indexOfLast { it.trackId == trackId }
    val newEvents = if (idx >= 0) events.toMutableList().also { it.removeAt(idx) } else events
    val newCounts = counts.mapNotNull { pc ->
        if (pc.track.id != trackId) pc
        else {
            val next = pc.count - 1
            if (next <= 0) null else pc.copy(count = next)
        }
    }
    return newEvents to newCounts
}
