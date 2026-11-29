package com.sonara.app.data


data class PlayCount(
    val track: Track,
    val count: Int,
    val lastPlayedAtMs: Long,
)

data class ArtistPlays(
    val artist: String,
    val plays: Int,
    val lastPlayedAtMs: Long,
)

fun mostPlayedTracks(counts: List<PlayCount>, limit: Int): List<PlayCount> {
    if (limit <= 0) return emptyList()
    return counts
        .filter { it.count > 0 }
        .sortedWith(
            compareByDescending<PlayCount> { it.count }
                .thenByDescending { it.lastPlayedAtMs },
        )
        .distinctBy { it.track.id }
        .take(limit)
}

fun mostPlayedArtists(counts: List<PlayCount>, limit: Int): List<ArtistPlays> {
    if (limit <= 0) return emptyList()
    val groups = LinkedHashMap<String, MutableList<PlayCount>>()
    for (pc in counts) {
        val artist = displayArtist(pc.track.artist)
        if (artist.isEmpty() || pc.count <= 0) continue
        groups.getOrPut(artist.lowercase()) { mutableListOf() }.add(pc)
    }
    return groups.values.mapNotNull { group ->
        if (group.isEmpty()) return@mapNotNull null
        val top = group.maxWithOrNull(
            compareBy<PlayCount> { it.count }.thenBy { it.lastPlayedAtMs },
        ) ?: return@mapNotNull null
        ArtistPlays(
            artist = displayArtist(top.track.artist),
            plays = group.sumOf { it.count },
            lastPlayedAtMs = group.maxOf { it.lastPlayedAtMs },
        )
    }
        .sortedWith(
            compareByDescending<ArtistPlays> { it.plays }
                .thenByDescending { it.lastPlayedAtMs },
        )
        .take(limit)
}

fun addRecentSearchQuery(
    existing: List<String>,
    query: String,
    max: Int = 8,
): List<String> {
    val q = query.trim()
    if (q.length < 2) return existing
    val deduped = existing.filterNot { it.equals(q, ignoreCase = true) }
    return (listOf(q) + deduped).take(max.coerceAtLeast(0))
}

fun selectLyricCardIndices(
    kind: LyricsApi.Kind,
    lines: List<LyricsApi.Line>,
    activeIndex: Int,
): List<Int> {
    return when (kind) {
        LyricsApi.Kind.SYNCED -> {
            val idx = if (activeIndex in lines.indices) activeIndex else 0
            if (lines.getOrNull(idx)?.text?.isNotBlank() == true) listOf(idx) else emptyList()
        }
        LyricsApi.Kind.PLAIN ->
            lines.mapIndexedNotNull { index, line ->
                if (line.text.isNotBlank()) index else null
            }.take(4)
        LyricsApi.Kind.EMPTY -> emptyList()
    }
}

fun selectLyricCardLines(
    kind: LyricsApi.Kind,
    lines: List<LyricsApi.Line>,
    activeIndex: Int,
): List<String> {
    return selectLyricCardIndices(kind, lines, activeIndex).map { lines[it].text }
}
