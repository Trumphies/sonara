package com.sonara.app.data

enum class Source(val label: String) {
    YOUTUBE_MUSIC("YouTube Music"),
    LOCAL("Local"),
}

enum class Engine {
    EXOPLAYER,
    YOUTUBE,
}

enum class AudioQuality(val label: String) {
    BEST("Best (Opus)"),
    BALANCED("Balanced"),
    DATA_SAVER("Data saver (AAC)"),
}

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val source: Source,
    val engine: Engine,
    val durationMs: Long = 0,
    val streamUrl: String? = null,
    val youtubeVideoId: String? = null,
    val imageUrl: String? = null,
    val explicit: Boolean = false,
    val artistBrowseId: String? = null,
    val playCount: Long = 0,
    val countKind: String = "",
    val year: Int = 0,
    val isLive: Boolean = false,
    val isPodcastEpisode: Boolean = false,
    val podcastShowBrowseId: String? = null,
    val podcastShowTitle: String? = null,
    val collectionBrowseId: String? = null,
    val collectionKind: String? = null,
    val queueUid: String = java.util.UUID.randomUUID().toString(),
) {
    val displayDuration: String
        get() = formatDurationMs(durationMs)
}

data class Playlist(
    val id: String,
    val name: String,
    val trackIds: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
)

fun formatDurationMs(durationMs: Long): String {
    if (durationMs <= 0) return "--:--"
    val s = durationMs / 1000
    return "%d:%02d".format(s / 60, s % 60)
}
fun shareTextFor(track: Track): String {
    val url = track.youtubeVideoId
        ?.takeIf { it.isNotBlank() }
        ?.let { "https://music.youtube.com/watch?v=$it" }
    val head = displayArtist(track.artist).takeIf { it.isNotBlank() }
        ?.let { "${track.title} — $it (via SONARA)" }
        ?: "${track.title} (via SONARA)"
    return head + if (url != null) "\n$url" else ""
}
