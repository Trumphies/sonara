package com.sonara.app.data

import org.json.JSONArray
import org.json.JSONObject

object ArtistApi {

    data class AlbumItem(
        val title: String,
        val subtitle: String,
        val imageUrl: String?,
        val browseId: String?,
        val kindLabel: String,
    )

    data class SimilarArtist(
        val name: String,
        val imageUrl: String?,
        val browseId: String?,
    )

    data class ArtistProfile(
        val name: String,
        val browseId: String,
        val imageUrl: String?,
        val aboutText: String?,
        val topSongs: List<YoutubeMusicApi.YtmResult>,
        val albums: List<AlbumItem>,
        val similarArtists: List<SimilarArtist>,
        val isSearchFallback: Boolean,
        val searchTracks: List<Track> = emptyList(),
    )

    data class HistoryBlock(
        val kind: HistoryKind,
        val label: String,
        val text: String,
    )

    enum class HistoryKind { VIDEO_DESCRIPTION, ARTIST_ABOUT }

    data class HistoryContent(val blocks: List<HistoryBlock>)


    fun runsText(textObj: JSONObject?): String? {
        if (textObj == null) return null
        val runs = textObj.optJSONArray("runs") ?: return textObj.optString("simpleText", null)
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text", "") ?: "")
        }
        val out = sb.toString()
        return out.ifBlank { null }
    }

    fun largestThumb(node: JSONObject?): String? {
        if (node == null) return null
        val thumbs = node.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?: node.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")
                ?.optJSONArray("thumbnails")
            ?: node.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            ?: node.optJSONArray("thumbnails")
            ?: return null
        if (thumbs.length() == 0) return null
        val candidates = ArrayList<ThumbCandidate>()
        for (i in 0 until thumbs.length()) {
            val t = thumbs.optJSONObject(i) ?: continue
            candidates += ThumbCandidate(t.optInt("width", 0), t.optString("url", ""))
        }
        return selectArtworkUrl(candidates)
    }

    private fun browseIdOfRun(run: JSONObject?): String? =
        run?.optJSONObject("navigationEndpoint")
            ?.optJSONObject("browseEndpoint")
            ?.optString("browseId", null)?.takeIf { it.isNotBlank() }

    private fun firstRunWithBrowseId(textObj: JSONObject?): Pair<String, String?>? {
        if (textObj == null) return null
        val runs = textObj.optJSONArray("runs") ?: return null
        for (i in 0 until runs.length()) {
            val run = runs.optJSONObject(i) ?: continue
            val text = run.optString("text", "")
            val bid = browseIdOfRun(run)
            if (bid != null) return text to bid
        }
        return null
    }

    fun firstArtistName(artist: String): String =
        artist.split(",").firstOrNull()?.trim().orEmpty().ifBlank { artist.trim() }


    fun resolveArtistBrowseId(searchRoot: JSONObject, artistName: String): String? {
        val wanted = artistName.trim()
        if (wanted.isEmpty()) return null
        val pairs = ArrayList<Pair<String, String>>()
        fun walk(node: Any?) {
            when (node) {
                is JSONObject -> {
                    val runs = node.optJSONArray("runs")
                    if (runs != null) {
                        for (i in 0 until runs.length()) {
                            val run = runs.optJSONObject(i) ?: continue
                            val bid = browseIdOfRun(run) ?: continue
                            if (bid.startsWith("UC")) {
                                pairs.add(run.optString("text", "") to bid)
                            }
                        }
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) walk(node.get(keys.next()))
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) walk(node.get(i))
                }
            }
        }
        walk(searchRoot)
        pairs.firstOrNull { it.first.equals(wanted, ignoreCase = true) }?.let { return it.second }
        pairs.firstOrNull { it.first.trim().equals(wanted, ignoreCase = true) }?.let { return it.second }
        return null
    }


    fun parseArtistBrowse(root: JSONObject, browseId: String): ArtistProfile? {
        var header: JSONObject? = null
        fun findHeader(node: Any?) {
            if (header != null) return
            when (node) {
                is JSONObject -> {
                    if (node.has("musicImmersiveHeaderRenderer")) {
                        header = node.getJSONObject("musicImmersiveHeaderRenderer")
                        return
                    }
                    if (node.has("musicDetailHeaderRenderer")) {
                        header = node.getJSONObject("musicDetailHeaderRenderer")
                        return
                    }
                    val keys = node.keys()
                    while (keys.hasNext() && header == null) findHeader(node.get(keys.next()))
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        if (header != null) return
                        findHeader(node.get(i))
                    }
                }
            }
        }
        findHeader(root)
        val name = header?.let { runsText(it.optJSONObject("title")) } ?: return null
        val imageUrl = header?.let { largestThumb(it.optJSONObject("thumbnail")) }

        var aboutText: String? = null
        val topSongs = ArrayList<YoutubeMusicApi.YtmResult>()
        val albums = ArrayList<AlbumItem>()
        val similar = ArrayList<SimilarArtist>()

        fun visitShelves(node: Any?) {
            when (node) {
                is JSONObject -> {
                    if (node.has("musicDescriptionShelfRenderer")) {
                        val shelf = node.getJSONObject("musicDescriptionShelfRenderer")
                        val shelfHeader = runsText(shelf.optJSONObject("header"))
                        if ((shelfHeader == "About" || shelfHeader == "Tentang") && aboutText == null) {
                            aboutText = runsText(shelf.optJSONObject("description"))
                                ?.trim()?.takeIf { it.isNotEmpty() }
                        }
                    }
                    if (node.has("musicShelfRenderer")) {
                        val shelf = node.getJSONObject("musicShelfRenderer")
                        val title = runsText(shelf.optJSONObject("title"))
                        if (title == "Top songs" || title == "Lagu teratas") {
                            val contents = shelf.optJSONArray("contents")
                            if (contents != null) {
                                for (i in 0 until contents.length()) {
                                    val item = contents.optJSONObject(i)
                                        ?.optJSONObject("musicResponsiveListItemRenderer")
                                        ?: continue
                                    parseListItem(item, name)?.let { topSongs.add(it) }
                                }
                            }
                        }
                    }
                    if (node.has("musicCarouselShelfRenderer")) {
                        val shelf = node.getJSONObject("musicCarouselShelfRenderer")
                        val shelfHeader = shelf.optJSONObject("header")
                            ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                            ?.optJSONObject("title")
                        val title = runsText(shelfHeader)
                        val contents = shelf.optJSONArray("contents")
                        if (contents != null && (title == "Albums" || title == "Album" ||
                                title == "Singles & EPs" || title == "Single & EP" ||
                                title == "Singles & EP")) {
                            for (i in 0 until contents.length()) {
                                val twoRow = contents.optJSONObject(i)
                                    ?.optJSONObject("musicTwoRowItemRenderer") ?: continue
                                parseAlbumItem(twoRow)?.let { albums.add(it) }
                            }
                        }
                        if (contents != null && (title == "Fans might also like" ||
                                title == "Penggemar mungkin juga suka")) {
                            for (i in 0 until contents.length()) {
                                val twoRow = contents.optJSONObject(i)
                                    ?.optJSONObject("musicTwoRowItemRenderer") ?: continue
                                val titlePair = firstRunWithBrowseId(twoRow.optJSONObject("title"))
                                val nm = runsText(twoRow.optJSONObject("title")) ?: continue
                                if (similar.any { it.name == nm }) continue
                                val bid = titlePair?.second
                                    ?: twoRow.optJSONObject("navigationEndpoint")
                                        ?.optJSONObject("browseEndpoint")
                                        ?.optString("browseId", null)
                                similar.add(
                                    SimilarArtist(
                                        name = nm,
                                        imageUrl = largestThumb(twoRow.optJSONObject("thumbnailRenderer")),
                                        browseId = bid?.takeIf { it.startsWith("UC") },
                                    ),
                                )
                            }
                        }
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) visitShelves(node.get(keys.next()))
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) visitShelves(node.get(i))
                }
            }
        }
        visitShelves(root)

        return ArtistProfile(
            name = name,
            browseId = browseId,
            imageUrl = imageUrl,
            aboutText = aboutText,
            topSongs = topSongs,
            albums = albums.distinctBy { it.title + it.subtitle },
            similarArtists = similar,
            isSearchFallback = false,
        )
    }

    fun parseListItem(
        item: JSONObject,
        fallbackArtist: String,
    ): YoutubeMusicApi.YtmResult? {
        var videoId: String? = null
        fun findVideo(node: Any?) {
            if (videoId != null) return
            when (node) {
                is JSONObject -> {
                    val we = node.optJSONObject("watchEndpoint")
                    if (we != null) {
                        val id = we.optString("videoId", null)?.takeIf { it.isNotBlank() }
                        if (id != null) { videoId = id; return }
                    }
                    val keys = node.keys()
                    while (keys.hasNext() && videoId == null) findVideo(node.get(keys.next()))
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        if (videoId != null) return
                        findVideo(node.get(i))
                    }
                }
            }
        }
        findVideo(item)
        val vid = videoId ?: return null
        val columns = item.optJSONArray("flexColumns") ?: return null
        if (columns.length() < 1) return null
        fun colText(idx: Int): String? {
            if (idx >= columns.length()) return null
            return runsText(
                columns.getJSONObject(idx)
                    .optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text"),
            )
        }
        val title = colText(0) ?: return null
        var artist = fallbackArtist
        var durationMs = 0L
        var explicit = false
        if (columns.length() > 1) {
            val second = colText(1) ?: ""
            if (second.isNotBlank()) {
                val extracted = extractArtistFromSubtitle(second)
                if (extracted.isNotEmpty()) artist = extracted
                for (p in second.split(" • ")) {
                    parseDuration(p)?.let { durationMs = it }
                }
                explicit = second.contains("Explicit", ignoreCase = true)
            }
        }
        var imageUrl: String? = largestThumb(item.optJSONObject("thumbnail"))
        if (imageUrl.isNullOrBlank()) imageUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
        return YoutubeMusicApi.YtmResult(vid, title, artist, durationMs, false, explicit, imageUrl)
    }

    fun parseAlbumItem(twoRow: JSONObject): AlbumItem? {
        val title = runsText(twoRow.optJSONObject("title")) ?: return null
        val subtitle = runsText(twoRow.optJSONObject("subtitle")) ?: ""
        val kindLabel = when {
            subtitle.contains("Single", ignoreCase = true) -> "Single"
            subtitle.contains("Album", ignoreCase = true) -> "Album"
            subtitle.contains("EP", ignoreCase = true) -> "EP"
            else -> ""
        }
        val bid = firstRunWithBrowseId(twoRow.optJSONObject("title"))?.second
            ?: twoRow.optJSONObject("navigationEndpoint")
                ?.optJSONObject("browseEndpoint")
                ?.optString("browseId", null)
        return AlbumItem(
            title = title,
            subtitle = subtitle,
            imageUrl = largestThumb(twoRow.optJSONObject("thumbnailRenderer")),
            browseId = bid?.takeIf { it.isNotBlank() },
            kindLabel = kindLabel,
        )
    }

    fun parseDuration(text: String): Long? {
        val t = text.trim()
        val m = Regex("""^(\d+)[.:](\d{2})$""").matchEntire(t) ?: return null
        val min = m.groupValues[1].toLongOrNull() ?: return null
        val sec = m.groupValues[2].toLongOrNull() ?: return null
        if (sec >= 60) return null
        return (min * 60 + sec) * 1000
    }


    fun fetchArtistProfile(
        api: YoutubeMusicApi,
        artistName: String,
        browseId: String?,
        gl: String = "ID",
        hl: String = "id",
    ): ArtistProfile {
        val name = firstArtistName(artistName)
        var bid = browseId?.takeIf { it.isNotBlank() }
        if (bid == null) {
            bid = resolveFromSearch(api, name, gl, hl)
        }
        if (bid != null) {
            val root = api.browse(bid, gl, hl).getOrNull()
            if (root != null) {
                val profile = runCatching { parseArtistBrowse(root, bid) }.getOrNull()
                if (profile != null) return profile
            }
        }
        val tracks = api.search(name, gl, hl, forceKotlin = true)
            .getOrElse { emptyList() }
        return ArtistProfile(
            name = name,
            browseId = bid ?: "",
            imageUrl = null,
            aboutText = null,
            topSongs = searchFallbackTopSongs(tracks),
            albums = emptyList(),
            similarArtists = emptyList(),
            isSearchFallback = true,
            searchTracks = tracks,
        )
    }

    private fun resolveFromSearch(
        api: YoutubeMusicApi,
        name: String,
        gl: String,
        hl: String,
    ): String? {
        val results = api.searchRaw(name, gl, hl, forceKotlin = true).getOrNull()
            ?: return null
        return results.firstOrNull {
            it.artist.equals(name, ignoreCase = true) && it.artistBrowseId != null
        }?.artistBrowseId
    }

    fun fetchHistory(
        api: YoutubeMusicApi,
        track: Track,
    ): HistoryContent {
        val blocks = ArrayList<HistoryBlock>()
        val videoId = track.youtubeVideoId
        if (!videoId.isNullOrBlank()) {
            val desc = runCatching { api.fetchVideoDescription(videoId) }.getOrNull()
            if (!desc.isNullOrBlank()) {
                blocks.add(
                    HistoryBlock(
                        kind = HistoryKind.VIDEO_DESCRIPTION,
                        label = "From the video description",
                        text = desc,
                    ),
                )
            }
        }
        val profile = runCatching {
            fetchArtistProfile(api, track.artist, track.artistBrowseId)
        }.getOrNull()
        val about = profile?.aboutText?.takeIf { it.isNotBlank() }
        if (about != null) {
            blocks.add(
                HistoryBlock(
                    kind = HistoryKind.ARTIST_ABOUT,
                    label = "About the artist",
                    text = about,
                ),
            )
        }
        return HistoryContent(blocks)
    }
}

fun searchFallbackTopSongs(
    tracks: List<Track>,
    limit: Int = 5,
): List<YoutubeMusicApi.YtmResult> =
    tracks.filter { !it.youtubeVideoId.isNullOrBlank() }
        .take(limit)
        .map { t ->
            YoutubeMusicApi.YtmResult(
                videoId = t.youtubeVideoId!!,
                title = t.title,
                artist = t.artist,
                durationMs = t.durationMs,
                isSong = false,
                explicit = t.explicit,
                imageUrl = t.imageUrl,
                artistBrowseId = t.artistBrowseId,
                playCount = t.playCount,
                countKind = t.countKind,
                year = t.year,
                isPodcastEpisode = t.isPodcastEpisode,
                podcastShowTitle = t.podcastShowTitle ?: "",
            )
        }

