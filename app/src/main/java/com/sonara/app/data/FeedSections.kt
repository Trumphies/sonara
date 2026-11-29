package com.sonara.app.data



enum class MoodChip { ALL, FEEL_GOOD, RELAX, COMMUTE, ENERGIZE }

fun moodChipLabel(mood: MoodChip): String = when (mood) {
    MoodChip.ALL -> "All"
    MoodChip.FEEL_GOOD -> "Feel good"
    MoodChip.RELAX -> "Relax"
    MoodChip.COMMUTE -> "Commute"
    MoodChip.ENERGIZE -> "Energize"
}

fun moodChipFromLabel(label: String): MoodChip? =
    MoodChip.entries.firstOrNull { moodChipLabel(it).equals(label.trim(), ignoreCase = true) }

fun seedDefaultMood(seed: TasteSeed?): MoodChip? {
    val first = seed?.moods?.firstOrNull { it.isNotBlank() } ?: return null
    return moodChipFromLabel(first)
}

fun defaultMood(seedMood: MoodChip?, dayPartMood: MoodChip?): MoodChip =
    seedMood ?: dayPartMood ?: MoodChip.ALL

data class MoodQuery(val query: String, val gl: String, val hl: String)

fun moodQueries(mood: MoodChip): List<MoodQuery> = when (mood) {
    MoodChip.ALL -> listOf(
        MoodQuery(HOME_TRENDING_QUERY, "ID", "id"),
        MoodQuery(HOME_TOP_QUERY, "ID", "id"),
    )
    MoodChip.FEEL_GOOD -> listOf(MoodQuery(MOOD_FEEL_GOOD_QUERY, "ID", "id"))
    MoodChip.RELAX -> listOf(MoodQuery(MOOD_RELAX_QUERY, "ID", "id"))
    MoodChip.COMMUTE -> listOf(MoodQuery(MOOD_COMMUTE_QUERY, "ID", "id"))
    MoodChip.ENERGIZE -> listOf(MoodQuery(MOOD_ENERGIZE_QUERY, "ID", "id"))
}

const val HOME_TRENDING_QUERY = "lagu viral Indonesia"

const val HOME_TOP_QUERY = "lagu terpopuler Indonesia"

const val MOOD_FEEL_GOOD_QUERY = "lagu senang Indonesia"

const val MOOD_RELAX_QUERY = "lagu santai Indonesia"

const val MOOD_COMMUTE_QUERY = "lagu perjalanan Indonesia"

const val MOOD_ENERGIZE_QUERY = "lagu semangat Indonesia"


fun mergeTracks(tracks: List<Track>): List<Pair<Track, Set<Source>>> {
    fun norm(s: String): String =
        s.lowercase().filter { it.isLetterOrDigit() || it == ' ' }
            .split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    val seenIds = HashSet<String>()
    val order = ArrayList<String>()
    val byKey = LinkedHashMap<String, Pair<Track, MutableSet<Source>>>()
    for (t in tracks) {
        if (!seenIds.add(t.id)) continue
        val key = norm(t.title) + "|" + norm(t.artist)
        val existing = byKey[key]
        if (existing == null) {
            order.add(key)
            byKey[key] = t to mutableSetOf(t.source)
        } else {
            existing.second.add(t.source)
        }
    }
    return order.map { byKey.getValue(it).let { (t, s) -> t to s.toSet() } }
}

fun dedupeTracks(tracks: List<Track>, limit: Int): List<Track> {
    if (limit <= 0) return emptyList()
    val seen = LinkedHashSet<String>()
    val out = ArrayList<Track>()
    for (t in tracks) {
        if (seen.add(t.id)) out.add(t)
        if (out.size >= limit) break
    }
    return out
}

fun posterTracks(feed: List<Track>, limit: Int = 8): List<Track> =
    dedupeTracks(feed, limit)

fun communityPicksTracks(results: List<Track>, limit: Int = 3): List<Track> =
    dedupeTracks(results, limit)


fun archiveMixTracks(
    recent: List<Track>,
    counts: List<PlayCount>,
    limit: Int = 10,
): List<Track> {
    val merged = ArrayList<Track>()
    merged.addAll(recent)
    for (pc in mostPlayedTracks(counts, limit)) {
        merged.add(pc.track)
    }
    return dedupeTracks(merged, limit)
}

fun replayMixTracks(counts: List<PlayCount>, limit: Int = 10): List<Track> =
    mostPlayedTracks(counts, limit).map { it.track }

data class RecapCard(
    val title: String,
    val subtitle: String,
    val tracks: List<Track>,
)

fun recapCards(counts: List<PlayCount>, recent: List<Track>): List<RecapCard> {
    val cards = ArrayList<RecapCard>()
    val top = replayMixTracks(counts, limit = 5)
    if (top.isNotEmpty()) {
        cards.add(
            RecapCard(
                title = "Most played",
                subtitle = "Your most played songs",
                tracks = top,
            ),
        )
    }
    val recentDeduped = dedupeTracks(recent, limit = 5)
    if (recentDeduped.isNotEmpty()) {
        cards.add(
            RecapCard(
                title = "Recently played",
                subtitle = "Songs you played recently",
                tracks = recentDeduped,
            ),
        )
    }
    return cards
}


enum class ChartRegion { INDONESIA, GLOBAL }

fun chartRegionParams(region: ChartRegion): MoodQuery = when (region) {
    ChartRegion.INDONESIA -> MoodQuery("", "ID", "id")
    ChartRegion.GLOBAL -> MoodQuery("", "US", "en")
}

data class ChartQueries(val trendingQuery: String, val topQuery: String)

fun chartQueries(region: ChartRegion): ChartQueries = when (region) {
    ChartRegion.INDONESIA -> ChartQueries(
        trendingQuery = "lagu trending Indonesia",
        topQuery = "top lagu Indonesia",
    )
    ChartRegion.GLOBAL -> ChartQueries(
        trendingQuery = "trending songs",
        topQuery = "top songs today",
    )
}

const val CHARTS_PROVENANCE = "Built from trending searches on YouTube Music"

data class RankedTrack(val rank: Int, val track: Track)

data class RankedArtist(val rank: Int, val artist: String, val topTrack: Track)

fun rankTracks(tracks: List<Track>, limit: Int): List<RankedTrack> =
    dedupeTracks(tracks, limit).mapIndexed { i, t -> RankedTrack(i + 1, t) }

fun topArtistsFromTracks(tracks: List<Track>, limit: Int): List<RankedArtist> {
    if (limit <= 0) return emptyList()
    val seen = LinkedHashMap<String, Track>()
    for (t in dedupeTracks(tracks, Int.MAX_VALUE)) {
        val key = displayArtist(t.artist).lowercase()
        if (key.isEmpty()) continue
        seen.putIfAbsent(key, t)
    }
    return seen.values.take(limit).mapIndexed { i, t ->
        RankedArtist(i + 1, displayArtist(t.artist), t)
    }
}

data class ChartData(
    val trending: List<RankedTrack>,
    val dailyTop: List<RankedTrack>,
    val topArtists: List<RankedArtist>,
)

fun buildChartData(
    trendingResults: List<Track>,
    topResults: List<Track>,
): ChartData {
    val trending = rankTracks(trendingResults, limit = 20)
    val trendingIds = trending.map { it.track.id }.toSet()
    val dailyTop = rankTracks(
        topResults.filterNot { it.id in trendingIds },
        limit = 20,
    )
    val artists = topArtistsFromTracks(trendingResults + topResults, limit = 5)
    return ChartData(trending, dailyTop, artists)
}


enum class ExploreDestination { NEW_RELEASES, CHARTS, MOODS_AND_GENRES }

data class ExploreTile(
    val destination: ExploreDestination,
    val title: String,
    val subtitle: String,
)

val EXPLORE_TILES = listOf(
    ExploreTile(ExploreDestination.NEW_RELEASES, "New releases", "Fresh songs, just out"),
    ExploreTile(ExploreDestination.CHARTS, "Charts", "What's trending now"),
    ExploreTile(ExploreDestination.MOODS_AND_GENRES, "Moods & genres", "Find your vibe"),
)

data class MoodGroup(val title: String, val tiles: List<String>)

val MOOD_GROUPS = listOf(
    MoodGroup(
        "For you",
        listOf("Family", "Romance", "Commute", "Jazz", "1970s", "Focus"),
    ),
    MoodGroup(
        "Moods & moments",
        listOf("Chill", "Energize", "Feel good", "Party", "Sad", "Sleep", "Workout", "Gaming"),
    ),
    MoodGroup(
        "Genres",
        listOf("Pop", "Rock", "Hip-Hop", "R&B", "Metal", "Indie", "K-Pop", "Dangdut", "Latin", "Classical"),
    ),
)

const val NEW_RELEASES_QUERY = "lagu baru Indonesia"

const val COMMUNITY_PICKS_QUERY = "lagu favorit Indonesia"

const val WORKOUT_QUERY = "lagu workout Indonesia"
