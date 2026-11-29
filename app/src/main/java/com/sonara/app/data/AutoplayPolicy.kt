package com.sonara.app.data


data class AutoplayInputs(
    val dislikedTrackIds: Set<String>,
    val hiddenArtistKeys: Set<String>,
    val hiddenTrackIds: Set<String>,
    val notInterestedTrackIds: Set<String>,
    val playedInLast24h: Set<String>,
    val likedIds: Set<String>,
    val followedArtistKeys: Set<String>,
    val top20Artists: Set<String>,
    val likedArtists: Set<String>,
    val unplayed30dIds: Set<String>,
    val sessionSkippedTrackIds: Set<String>,
    val sessionSkippedArtists: Set<String>,
    val boostedArtists: Set<String>,
)

fun scoreAutoplayCandidate(track: Track, inputs: AutoplayInputs): Int {
    val artistKey = displayArtist(track.artist).lowercase()
    var score = 0
    if (artistKey in inputs.likedArtists) score += 3
    if (followKey(track.artist, track.artistBrowseId) in inputs.followedArtistKeys) score += 3
    if (artistKey in inputs.top20Artists) score += 2
    if (track.id in inputs.likedIds) score += 4
    if (track.id in inputs.unplayed30dIds) score += 2
    if (artistKey in inputs.boostedArtists) score += 5
    if (track.id in inputs.sessionSkippedTrackIds) score -= 10
    if (artistKey in inputs.sessionSkippedArtists) score -= 5
    return score
}

fun filterAndScoreAutoplay(
    candidates: List<Track>,
    seed: Track,
    inputs: AutoplayInputs,
): List<Track> {
    val seen = HashSet<String>()
    val filtered = ArrayList<Track>()
    for (track in candidates) {
        if (track.id == seed.id) continue
        if (track.id in inputs.dislikedTrackIds) continue
        if (track.id in inputs.hiddenTrackIds) continue
        if (track.id in inputs.notInterestedTrackIds) continue
        if (track.id in inputs.playedInLast24h) continue
        if (isArtistHidden(inputs.hiddenArtistKeys, track.artist)) continue
        if (!seen.add(track.id)) continue
        filtered.add(track)
    }
    return filtered.sortedWith(compareByDescending<Track> { scoreAutoplayCandidate(it, inputs) })
}

data class JamFilterInputs(
    val dislikedTrackIds: Set<String>,
    val hiddenArtistKeys: Set<String>,
    val hiddenTrackIds: Set<String>,
    val recentTrackIds: Set<String>,
)

fun jamCandidateAllowed(
    track: Track,
    playedVideoIds: Set<String>,
    queuedVideoIds: Set<String>,
    currentVideoId: String?,
    filter: JamFilterInputs,
): Boolean {
    val videoId = track.youtubeVideoId.orEmpty()
    if (videoId.isBlank()) return false
    if (videoId == currentVideoId) return false
    if (videoId in playedVideoIds) return false
    if (videoId in queuedVideoIds) return false
    if (track.id in filter.dislikedTrackIds) return false
    if (track.id in filter.hiddenTrackIds) return false
    if (track.id in filter.recentTrackIds) return false
    if (isArtistHidden(filter.hiddenArtistKeys, track.artist)) return false
    return true
}
