package com.sonara.app.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class YoutubeMusicApi(
    private val http: OkHttpClient = SonaraHttp.defaultHttp(),
) {
    companion object {
        private const val WEB_API_KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"
        private const val SEARCH_URL =
            "https://music.youtube.com/youtubei/v1/search?key=$WEB_API_KEY"

        private val SEARCH_FILTER_PARAMS = listOf(
            "songs" to "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D",
            "videos" to "EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D",
            "albums" to "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D",
            "artists" to "EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D",
            "playlists" to "EgeKAQQoAEABagoQCRAKEAUQAxAE",
        )
        private const val PLAYER_BASE = "https://www.youtube.com/youtubei/v1"

        private const val VISION_NAME = "VISIONOS"
        private const val VISION_VERSION = "1.02"
        private const val VISION_NUMBER = "101" 
        private const val VISION_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 " +
                "(KHTML, like Gecko) Version/26.0 Safari/605.1.15"
        private const val VISION_MAKE = "Apple"
        private const val VISION_MODEL = "RealityDevice17,1"
        private const val VISION_OS = "visionOS"
        private const val VISION_OS_VERSION = "26.5.23O471"

        private const val WEB_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        private const val ANDROID_AGENT =
            "com.google.android.youtube/19.09.37 (Linux; U; Android 14; Pixel 7) gzip"

        private val JSON = "application/json".toMediaType()
    }

    private data class InnertubeClient(
        val name: String,
        val version: String,
        val clientNumber: String,
        val userAgent: String,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val androidSdkVersion: Int? = null,
        val useVisitor: Boolean = false,
    )

    private val streamClients = listOf(
        InnertubeClient(
            VISION_NAME, VISION_VERSION, VISION_NUMBER, VISION_AGENT,
            VISION_MAKE, VISION_MODEL, VISION_OS, VISION_OS_VERSION,
            useVisitor = true,
        ),
        InnertubeClient("WEB", "2.20240111.09.00", "1", WEB_AGENT),
        InnertubeClient(
            "ANDROID", "19.09.37", "3", ANDROID_AGENT,
            androidSdkVersion = 34,
        ),
        InnertubeClient("TVHTML5", "7.20240111.09.00", "7", WEB_AGENT),
    )

    data class YtmResult(
        val videoId: String,
        val title: String,
        val artist: String,
        val durationMs: Long,
        val isSong: Boolean,
        val explicit: Boolean,
        val imageUrl: String? = null,
        val artistBrowseId: String? = null,
        val playCount: Long = 0,
        val countKind: String = "",
        val year: Int = 0,
        val isPodcastEpisode: Boolean = false,
        val podcastShowTitle: String = "",
        val kind: String = "track",
        val browseId: String? = null,
    )

    data class YtmStream(
        val url: String,
        val itag: Int,
        val mimeType: String,
        val durationMs: Long,
        val isLive: Boolean = false,
        val hlsManifestUrl: String? = null,
        val bitrate: Int = 0,
    )

    @Volatile
    var audioQuality: AudioQuality = AudioQuality.BEST


    @Volatile
    private var cachedVisitor: String? = null

    @Volatile
    private var cachedVisitorAtMs: Long = 0L

    private val visitorHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val gateHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private fun clientContext(client: InnertubeClient, visitor: String?): JSONObject {
        val c = JSONObject().apply {
            put("clientName", client.name)
            put("clientVersion", client.version)
            client.deviceMake?.let { put("deviceMake", it) }
            client.deviceModel?.let { put("deviceModel", it) }
            client.osName?.let { put("osName", it) }
            client.osVersion?.let { put("osVersion", it) }
            client.androidSdkVersion?.let { put("androidSdkVersion", it) }
            put("userAgent", client.userAgent)
            put("hl", "en")
            put("timeZone", "UTC")
            put("utcOffsetMinutes", 0)
            if (client.useVisitor && !visitor.isNullOrBlank()) put("visitorData", visitor)
        }
        return JSONObject().apply { put("client", c) }
    }

    private fun clientHeaders(client: InnertubeClient, visitor: String?): Request.Builder {
        val b = Request.Builder()
            .header("Content-Type", "application/json")
            .header("User-Agent", client.userAgent)
            .header("Origin", "https://www.youtube.com")
            .header("X-YouTube-Client-Name", client.clientNumber)
            .header("X-YouTube-Client-Version", client.version)
        if (client.useVisitor && !visitor.isNullOrBlank()) {
            b.header("X-Goog-Visitor-Id", visitor)
        }
        return b
    }

    private fun visionContext(visitor: String?): JSONObject =
        clientContext(streamClients[0], visitor)

    private fun visionHeaders(visitor: String?): Request.Builder =
        clientHeaders(streamClients[0], visitor)

    private fun playerRequestBody(
        videoId: String,
        client: InnertubeClient,
        visitor: String?,
    ): okhttp3.RequestBody {
        return JSONObject().apply {
            put("videoId", videoId)
            put(
                "playbackContext",
                JSONObject().apply {
                    put(
                        "contentPlaybackContext",
                        JSONObject().apply {
                            put("html5Preference", "HTML5_PREF_WANTS")
                        },
                    )
                },
            )
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            put("context", clientContext(client, visitor))
        }.toString().toRequestBody(JSON)
    }

    private fun playerResponse(
        videoId: String,
        client: InnertubeClient,
        visitor: String?,
    ): Result<JSONObject> {
        return try {
            val req = clientHeaders(client, visitor)
                .url("$PLAYER_BASE/player?prettyPrint=false")
                .post(playerRequestBody(videoId, client, visitor))
                .build()
            visitorHttp.newCall(req).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) {
                    return Result.failure(
                        IllegalStateException("YouTube didn't respond (HTTP ${resp.code})."),
                    )
                }
                Result.success(JSONObject(text))
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Failed to fetch the stream: ${friendly(e)}"))
        }
    }

    private fun fetchVisitorId(): String? {
        return try {
            val body = JSONObject().apply {
                put("context", visionContext(null))
            }.toString().toRequestBody(JSON)
            val req = visionHeaders(null)
                .url("$PLAYER_BASE/visitor_id?prettyPrint=false")
                .post(body)
                .build()
            visitorHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val text = resp.body?.string() ?: return null
                JSONObject(text).optJSONObject("responseContext")
                    ?.optString("visitorData", null)?.takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun visitorId(): String? {
        val now = System.currentTimeMillis()
        val cached = cachedVisitor
        if (cached != null && now - cachedVisitorAtMs < 6 * 60 * 60 * 1000L) return cached
        val fresh = fetchVisitorId()
        if (fresh != null) {
            cachedVisitor = fresh
            cachedVisitorAtMs = now
        }
        return fresh ?: cached
    }

    private fun dropVisitor() {
        cachedVisitor = null
        cachedVisitorAtMs = 0L
    }


    fun resolveStream(videoId: String): Result<YtmStream> =
        resolveStreamDetailed(videoId).result

    data class ResolveOutcome(val result: Result<YtmStream>, val trace: ResolveTrace)

    fun resolveStreamDetailed(videoId: String): ResolveOutcome {
        val attempts = ArrayList<ResolveAttempt>()
        val go = GoEngine.resolveStream(videoId)
        if (go.isSuccess) {
            val stream = go.getOrThrow()
            if (stream.isLive || streamServes(stream.url)) {
                attempts += ResolveAttempt(
                    "Go engine",
                    "OK — ${stream.mimeType.ifBlank { "stream" }}",
                )
                return ResolveOutcome(go, ResolveTrace(attempts))
            }
            attempts += ResolveAttempt("Go engine", "stream rejected (Range check failed)")
        } else {
            attempts += ResolveAttempt(
                "Go engine",
                go.exceptionOrNull()?.message ?: "Go engine returned an error",
            )
        }
        val first = resolveStreamOnce(videoId, visitorId(), attempts)
        if (first.isSuccess) return ResolveOutcome(first, ResolveTrace(attempts))
        dropVisitor()
        attempts += ResolveAttempt("New visitor ID", "requested; retrying the client chain")
        val second = resolveStreamOnce(videoId, visitorId(), attempts)
        if (second.isSuccess) return ResolveOutcome(second, ResolveTrace(attempts))
        return ResolveOutcome(first, ResolveTrace(attempts)) 
    }


    fun fetchVideoDescription(videoId: String): String? {
        val first = fetchVideoDescriptionOnce(videoId, visitorId())
        if (first != null) return first
        dropVisitor()
        return fetchVideoDescriptionOnce(videoId, visitorId())
    }

    private fun fetchVideoDescriptionOnce(
        videoId: String,
        visitor: String?,
    ): String? {
        val root = playerResponse(videoId, streamClients[0], visitor).getOrNull()
            ?: return null
        val status = root.optJSONObject("playabilityStatus")
            ?.optString("status", "") ?: ""
        if (status != "OK") return null
        val desc = root.optJSONObject("videoDetails")
            ?.optString("shortDescription", "") ?: ""
        return desc.trim().takeIf { it.isNotEmpty() }
    }


    data class VideoMeta(
        val videoId: String,
        val title: String,
        val artist: String,
        val durationMs: Long,
        val imageUrl: String?,
        val isLive: Boolean = false,
    )

    fun lookupVideo(videoId: String): Result<VideoMeta> {
        val first = lookupVideoOnce(videoId, visitorId())
        if (first.isSuccess) return first
        dropVisitor()
        return lookupVideoOnce(videoId, visitorId())
    }

    private fun lookupVideoOnce(videoId: String, visitor: String?): Result<VideoMeta> {
        val root = playerResponse(videoId, streamClients[0], visitor).getOrNull()
            ?: return Result.failure(
                IllegalStateException("Couldn't load that video."),
            )
        val status = root.optJSONObject("playabilityStatus")
            ?.optString("status", "") ?: ""
        if (status != "OK") {
            return Result.failure(
                IllegalStateException("That video isn't playable."),
            )
        }
        val details = root.optJSONObject("videoDetails")
            ?: return Result.failure(IllegalStateException("Couldn't load that video."))
        val title = details.optString("title", "").trim()
        if (title.isEmpty()) {
            return Result.failure(IllegalStateException("Couldn't load that video."))
        }
        val artist = details.optString("author", "").trim()
        val lengthSec = details.optString("lengthSeconds", "0").toLongOrNull() ?: 0L
        val isLive = details.optBoolean("isLiveContent", false)
        var imageUrl: String? = null
        val thumbs = details.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        if (thumbs != null) {
            val candidates = ArrayList<ThumbCandidate>()
            for (i in 0 until thumbs.length()) {
                val t = thumbs.optJSONObject(i) ?: continue
                candidates += ThumbCandidate(
                    t.optInt("width", 0),
                    t.optString("url", ""),
                )
            }
            imageUrl = selectArtworkUrl(candidates)
        }
        return Result.success(
            VideoMeta(
                videoId = videoId,
                title = title,
                artist = artist,
                durationMs = lengthSec * 1000,
                imageUrl = imageUrl,
                isLive = isLive,
            ),
        )
    }

    fun trackFromResult(r: YtmResult): Track = Track(
        id = "ytm:${r.videoId}",
        title = r.title,
        artist = r.artist,
        album = "",
        source = Source.YOUTUBE_MUSIC,
        engine = Engine.YOUTUBE,
        durationMs = r.durationMs,
        youtubeVideoId = r.videoId,
        imageUrl = r.imageUrl,
        explicit = r.explicit,
        artistBrowseId = r.artistBrowseId,
        playCount = r.playCount,
        countKind = r.countKind,
        year = r.year,
        isPodcastEpisode = r.isPodcastEpisode,
        podcastShowTitle = r.podcastShowTitle.takeIf { it.isNotBlank() },
    )

    private fun resolveStreamOnce(
        videoId: String,
        visitor: String?,
        attempts: MutableList<ResolveAttempt>,
    ): Result<YtmStream> {
        var firstRestriction: String? = null
        var lastGateError: String? = null
        var anyClientOk = false
        var firstHls: String? = null
        var bestUngated: JSONObject? = null
        var bestUngatedClient: String? = null
        var bestUngatedDurationMs = 0L
        for (client in streamClients) {
            val root = playerResponse(videoId, client, visitor).getOrNull() ?: continue
            val status = root.optJSONObject("playabilityStatus")
            val playStatus = status?.optString("status", "") ?: ""
            if (playStatus != "OK") {
                val message = playabilityMessage(playStatus, status)
                if (firstRestriction == null) {
                    firstRestriction = message
                }
                attempts += ResolveAttempt(client.name, message)
                continue
            }
            anyClientOk = true
            val videoDetails = root.optJSONObject("videoDetails")
            val lengthSec = videoDetails?.optString("lengthSeconds", "0")
                ?.toLongOrNull() ?: 0L
            val isLive = videoDetails?.optBoolean("isLive", false) ?: false
            val streaming = root.optJSONObject("streamingData")
            if (firstHls == null) {
                firstHls = streaming?.optString("hlsManifestUrl", "")
                    ?.takeIf { it.isNotBlank() }
            }
            if (isLive) {
                val hls = streaming?.optString("hlsManifestUrl", "") ?: ""
                if (hls.isBlank()) {
                    attempts += ResolveAttempt(client.name, "OK, live but no HLS manifest")
                    continue
                }
                attempts += ResolveAttempt(client.name, "OK — live stream (HLS manifest)")
                return Result.success(
                    YtmStream(
                        url = hls,
                        itag = 0,
                        mimeType = "application/x-mpegURL",
                        durationMs = 0L,
                        isLive = true,
                        hlsManifestUrl = hls,
                    ),
                )
            }
            val formats = streaming?.optJSONArray("adaptiveFormats")
            if (formats == null) {
                attempts += ResolveAttempt(client.name, "OK, but no streaming data")
                continue
            }
            val candidates = audioCandidates(formats)
            if (candidates.isEmpty()) {
                attempts += ResolveAttempt(client.name, "OK, but no audio formats")
                continue
            }
            val approxMs = candidates[0].optString("approxDurationMs", "")
                .toLongOrNull() ?: 0L
            val durationMs = if (lengthSec > 0) lengthSec * 1000 else approxMs
            if (bestUngated == null) {
                bestUngated = candidates[0]
                bestUngatedClient = client.name
                bestUngatedDurationMs = durationMs
            }
            var gated = false
            for (f in candidates.take(3)) {
                val url = f.optString("url", "")
                if (url.isBlank()) continue
                if (!streamServes(url)) {
                    lastGateError = "YouTube rejected this song's stream. Try again later."
                    continue
                }
                val bitrate = f.optInt("bitrate", 0)
                attempts += ResolveAttempt(
                    client.name,
                    "OK — ${f.optString("mimeType", "audio")} (itag ${f.optInt("itag", 0)}" +
                        (if (bitrate > 0) ", ${bitrate / 1000} kbps" else "") + ")",
                )
                gated = true
                return Result.success(
                    YtmStream(
                        url = url,
                        itag = f.optInt("itag", 0),
                        mimeType = f.optString("mimeType", ""),
                        durationMs = durationMs,
                        isLive = false,
                        bitrate = bitrate,
                    ),
                )
            }
            if (!gated) {
                attempts += ResolveAttempt(
                    client.name,
                    "OK, but every audio format failed the Range check",
                )
            }
        }
        val hls = firstHls
        if (hls != null) {
            attempts += ResolveAttempt("HLS manifest", "OK — HLS manifest (fallback)")
            return Result.success(
                YtmStream(
                    url = hls,
                    itag = 0,
                    mimeType = "application/x-mpegURL",
                    durationMs = 0L,
                    isLive = false,
                    hlsManifestUrl = hls,
                ),
            )
        }
        val ungated = bestUngated
        if (ungated != null) {
            attempts += ResolveAttempt(
                "${bestUngatedClient ?: "Unknown client"} (ungated)",
                "best format without Range check — the player decides",
            )
            return Result.success(
                YtmStream(
                    url = ungated.optString("url"),
                    itag = ungated.optInt("itag", 0),
                    mimeType = ungated.optString("mimeType", ""),
                    durationMs = bestUngatedDurationMs,
                    isLive = false,
                    bitrate = ungated.optInt("bitrate", 0),
                ),
            )
        }
        return Result.failure(
            IllegalStateException(
                if (anyClientOk) {
                    lastGateError
                        ?: "YouTube didn't provide a playable stream " +
                            "for this song (it may be members-only / sign-in-only)."
                } else {
                    firstRestriction
                        ?: "YouTube didn't provide a stream for this song."
                },
            ),
        )
    }

    private fun audioCandidates(formats: JSONArray): List<JSONObject> {
        val opus = ArrayList<JSONObject>()
        var aac140: JSONObject? = null
        val others = ArrayList<JSONObject>()
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            val url = f.optString("url", "")
            if (url.isBlank()) continue 
            if (f.optBoolean("isDrc", false)) continue 
            val mime = f.optString("mimeType", "")
            if (!mime.startsWith("audio/")) continue
            when {
                mime.contains("opus") -> opus.add(f)
                f.optInt("itag", 0) == 140 && mime.contains("mp4a.40.2") -> {
                    if (aac140 == null) aac140 = f
                }
                else -> others.add(f)
            }
        }
        val opusSorted = opus.sortedByDescending { it.optInt("bitrate", 0) }
        val othersSorted = others.sortedByDescending { it.optInt("bitrate", 0) }
        val ordered = when (audioQuality) {
            AudioQuality.BEST -> opusSorted + listOfNotNull(aac140) + othersSorted
            AudioQuality.DATA_SAVER ->
                listOfNotNull(aac140) +
                    opusSorted.sortedBy { it.optInt("bitrate", 0) } + othersSorted
            AudioQuality.BALANCED -> opusSorted + listOfNotNull(aac140) + othersSorted
        }
        return ordered.take(6)
    }

    private fun streamServes(url: String): Boolean {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Range", "bytes=0-0")
                .get()
                .build()
            gateHttp.newCall(req).execute().use { resp ->
                resp.code == 206 || resp.code == 200
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun playabilityMessage(status: String, obj: JSONObject?): String {
        val reason = obj?.optString("reason", "") ?: ""
        val reasonLower = reason.lowercase()
        return when {
            status == "LOGIN_REQUIRED" && reason.contains("bot", ignoreCase = true) ->
                "YouTube asked for verification (suspected bot). Try again later."
            status == "LOGIN_REQUIRED" ->
                "This song only plays when signed in to YouTube."
            status == "AGE_VERIFICATION_REQUIRED" || status == "AGE_GATE" ->
                "This song is age-restricted to signed-in YouTube users."
            reasonLower.contains("age") || reasonLower.contains("dewasa") ->
                "This song is age-restricted — it only plays when signed in to YouTube."
            reasonLower.contains("country") || reasonLower.contains("region") ||
                reasonLower.contains("not available in your") ||
                reasonLower.contains("wilayah") ->
                "This song isn't available in your region."
            reasonLower.contains("private") || reasonLower.contains("deleted") ||
                reasonLower.contains("removed") || reasonLower.contains("dihapus") ->
                "This song's video was deleted or made private."
            reasonLower.contains("premium") || reasonLower.contains("member") ->
                "This song is for YouTube members / Premium subscribers."
            reasonLower.contains("copyright") || reasonLower.contains("hak cipta") ->
                "This song is blocked for copyright reasons."
            status == "RESTRICTED" ->
                "This song is restricted (age, region, or content)."
            status == "UNPLAYABLE" &&
                (reasonLower.contains("video unavailable") ||
                    reasonLower.contains("this video is unavailable") ||
                    reason.isBlank()) ->
                "This song isn't available on YouTube."
            status == "UNPLAYABLE" && reason.isNotBlank() ->
                "Can't play: $reason"
            status == "UNPLAYABLE" ->
                "This song can't be played on YouTube Music."
            status == "ERROR" ->
                "YouTube error for this song. Try another song."
            status.isBlank() ->
                "YouTube didn't return a readable response."
            else ->
                "YouTube answered '$status' for this song" +
                    if (reason.isNotBlank()) ": $reason" else "."
        }
    }


    fun search(
        query: String,
        gl: String = "ID",
        hl: String = "id",
        forceKotlin: Boolean = false,
        includeCollections: Boolean = false,
    ): Result<List<Track>> {
        return searchRaw(query, gl, hl, forceKotlin, includeCollections).map { results ->
            results.map { r ->
                Track(
                    id = if (r.kind == "track") "ytm:${r.videoId}"
                    else "collection:${r.kind}:${r.browseId}",
                    title = r.title,
                    artist = r.artist,
                    album = "",
                    source = Source.YOUTUBE_MUSIC,
                    engine = Engine.YOUTUBE,
                    durationMs = r.durationMs,
                    youtubeVideoId = r.videoId.takeIf { r.kind == "track" && it.isNotBlank() },
                    imageUrl = r.imageUrl,
                    explicit = r.explicit,
                    artistBrowseId = r.artistBrowseId,
                    playCount = r.playCount,
                    countKind = r.countKind,
                    year = r.year,
                    isPodcastEpisode = r.isPodcastEpisode,
                    podcastShowTitle = r.podcastShowTitle.takeIf { it.isNotBlank() },
                    collectionBrowseId = r.browseId.takeIf { r.kind != "track" },
                    collectionKind = r.kind.takeIf { it != "track" },
                )
            }
        }
    }

    fun searchRaw(
        query: String,
        gl: String = "ID",
        hl: String = "id",
        forceKotlin: Boolean = false,
        includeCollections: Boolean = false,
    ): Result<List<YtmResult>> {
        val result: Result<List<YtmResult>> = if (!forceKotlin) {
            if (includeCollections) {
                val goAll = GoEngine.searchAllYtm(query)
                if (goAll.isSuccess) {
                    goAll
                } else {
                    val first = searchRawFiltered(query, gl, hl)
                    if (first.isSuccess) first else searchRawFiltered(query, gl, hl)
                }
            } else {
                val go = GoEngine.searchYtm(query)
                if (go.isSuccess) {
                    go
                } else {
                    val first = searchRawOnce(query, gl, hl)
                    if (first.isSuccess) first else searchRawOnce(query, gl, hl)
                }
            }
        } else {
            if (includeCollections) {
                val first = searchRawFiltered(query, gl, hl)
                if (first.isSuccess) first else searchRawFiltered(query, gl, hl)
            } else {
                val first = searchRawOnce(query, gl, hl)
                if (first.isSuccess) first else searchRawOnce(query, gl, hl)
            }
        }
        return result.map { list ->
            list.distinctBy {
                if (it.videoId.isNotBlank()) "v:${it.videoId}"
                else "${it.kind}:${it.browseId ?: it.title}"
            }
        }
    }

    private fun searchRawFiltered(
        query: String,
        gl: String,
        hl: String,
    ): Result<List<YtmResult>> {
        val pool = Executors.newFixedThreadPool(SEARCH_FILTER_PARAMS.size)
        try {
            val futures = SEARCH_FILTER_PARAMS.map { (filterKind, params) ->
                pool.submit<Result<List<YtmResult>>> {
                    searchRawOnce(query, gl, hl, params, classifyCollections = true, filterKind = filterKind)
                }
            }
            val settled = futures.map { runCatching { it.get(35, TimeUnit.SECONDS) }.getOrNull() }
            val okLists = settled.filter { it?.isSuccess == true }
            if (okLists.isEmpty()) {
                val err = settled.firstOrNull { it?.isFailure == true }
                    ?.exceptionOrNull()
                return Result.failure(
                    err ?: IllegalStateException("YouTube Music search failed."),
                )
            }
            return Result.success(okLists.flatMap { it!!.getOrThrow() })
        } catch (e: Exception) {
            return Result.failure(
                IllegalStateException("YouTube Music search failed: ${friendly(e)}"),
            )
        } finally {
            pool.shutdown()
        }
    }

    private fun searchRawOnce(
        query: String,
        gl: String,
        hl: String,
        params: String? = null,
        classifyCollections: Boolean = false,
        filterKind: String = "songs",
    ): Result<List<YtmResult>> {
        return try {
            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20240101.00.00")
                        put("hl", hl)
                        put("gl", gl)
                    })
                })
                put("query", query)
                if (params != null) put("params", params)
            }.toString().toRequestBody(JSON)
            val req = Request.Builder()
                .url(SEARCH_URL)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                .header("Accept", "application/json")
                .post(body)
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) {
                    return Result.failure(
                        IllegalStateException(
                            "YouTube Music didn't respond (HTTP ${resp.code}). " +
                                "Check your internet, then try again.",
                        ),
                    )
                }
                Result.success(parseSearch(JSONObject(text), classifyCollections, filterKind))
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("YouTube Music search failed: ${friendly(e)}"),
            )
        }
    }

    fun browse(
        browseId: String,
        gl: String = "ID",
        hl: String = "id",
        params: String? = null,
    ): Result<JSONObject> {
        return try {
            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20240101.00.00")
                        put("hl", hl)
                        put("gl", gl)
                    })
                })
                put("browseId", browseId)
                if (!params.isNullOrBlank()) put("params", params)
            }.toString().toRequestBody(JSON)
            val req = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/browse?key=$WEB_API_KEY")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                .header("Accept", "application/json")
                .post(body)
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) {
                    return Result.failure(
                        IllegalStateException(
                            "YouTube Music didn't respond (HTTP ${resp.code}). " +
                                "Check your internet, then try again.",
                        ),
                    )
                }
                Result.success(JSONObject(text))
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("YouTube Music browse failed: ${friendly(e)}"),
            )
        }
    }

    fun browseContinuation(token: String): Result<JSONObject> {
        return try {
            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20240101.00.00")
                        put("hl", "id")
                        put("gl", "ID")
                    })
                })
                put("continuation", token)
            }.toString().toRequestBody(JSON)
            val req = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/browse?key=$WEB_API_KEY")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                .header("Accept", "application/json")
                .post(body)
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) {
                    return Result.failure(
                        IllegalStateException(
                            "YouTube Music didn't respond (HTTP ${resp.code}). " +
                                "Check your internet, then try again.",
                        ),
                    )
                }
                Result.success(JSONObject(text))
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("YouTube Music browse failed: ${friendly(e)}"),
            )
        }
    }

    fun searchShows(query: String): List<PodcastShowRow> {
        if (query.isBlank()) return emptyList()
        return try {
            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20240101.00.00")
                        put("hl", "id")
                        put("gl", "ID")
                    })
                })
                put("query", query)
            }.toString().toRequestBody(JSON)
            val req = Request.Builder()
                .url(SEARCH_URL)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                .header("Accept", "application/json")
                .post(body)
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val text = resp.body?.string() ?: return emptyList()
                PodcastApi.parseSearchShows(JSONObject(text))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun fetchChapters(videoId: String): Result<List<Chapter>> {
        val body = JSONObject().apply {
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB")
                    put("clientVersion", "2.20240111.09.00")
                    put("hl", "en")
                    put("gl", "US")
                })
            })
            put("videoId", videoId)
        }
        return nextRaw(body).map { ChaptersApi.parseChapters(it) }
    }

    fun nextRaw(body: JSONObject): Result<JSONObject> {
        return try {
            val client = streamClients[1] 
            val req = clientHeaders(client, null)
                .url("$PLAYER_BASE/next?key=$WEB_API_KEY")
                .post(body.toString().toRequestBody(JSON))
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) {
                    return Result.failure(
                        IllegalStateException(
                            "YouTube didn't respond (HTTP ${resp.code}). " +
                                "Check your internet, then try again.",
                        ),
                    )
                }
                Result.success(JSONObject(text))
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("YouTube comments failed: ${friendly(e)}"),
            )
        }
    }


    fun searchSuggestions(input: String): List<SearchSuggestion> {
        if (input.isBlank()) return emptyList()
        return try {
            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20240101.00.00")
                        put("hl", "id")
                        put("gl", "ID")
                    })
                })
                put("input", input)
            }.toString().toRequestBody(JSON)
            val req = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/music/get_search_suggestions?key=$WEB_API_KEY")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                .header("Accept", "application/json")
                .post(body)
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val text = resp.body?.string() ?: return emptyList()
                parseSearchSuggestions(JSONObject(text))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun fetchRadio(seedVideoId: String): Result<List<RadioItem>> {
        return try {
            val body = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20240111.09.00")
                        put("hl", "id")
                        put("gl", "ID")
                    })
                })
                put("videoId", seedVideoId)
                put("playlistId", "RD$seedVideoId")
            }.toString().toRequestBody(JSON)
            val req = Request.Builder()
                .url("$PLAYER_BASE/next?key=$WEB_API_KEY")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                .header("Accept", "application/json")
                .post(body)
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) {
                    return Result.failure(
                        IllegalStateException(
                            "YouTube Music didn't respond (HTTP ${resp.code}). " +
                                "Check your internet, then try again.",
                        ),
                    )
                }
                Result.success(parseRadioPanels(JSONObject(text)))
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("Couldn't load the radio: ${friendly(e)}"),
            )
        }
    }

    private fun friendly(e: Exception): String {
        val msg = e.message ?: ""
        return when {
            msg.contains("Unable to resolve host", ignoreCase = true) ->
                "no internet / host unreachable"
            msg.contains("timeout", ignoreCase = true) ||
                msg.contains("timed out", ignoreCase = true) ->
                "connection timed out — slow internet"
            msg.contains("Failed to connect", ignoreCase = true) ->
                "couldn't connect to YouTube"
            else -> msg.ifBlank { "unknown error" }
        }
    }

    private fun parseSearch(
        root: JSONObject,
        classifyCollections: Boolean = false,
        filterKind: String = "songs",
    ): List<YtmResult> {
        val out = ArrayList<YtmResult>()
        val seen = HashSet<String>()
        fun add(item: YtmResult?) {
            if (item == null) return
            val key = if (item.videoId.isNotBlank()) "v:${item.videoId}"
            else "${item.kind}:${item.browseId ?: item.title}"
            if (seen.add(key)) out.add(item)
        }
        fun walk(node: Any?) {
            when (node) {
                is JSONObject -> {
                    if (node.has("musicResponsiveListItemRenderer")) {
                        val item = node.getJSONObject("musicResponsiveListItemRenderer")
                        add(parseItem(item, classifyCollections, filterKind))
                    }
                    if (classifyCollections && node.has("musicTwoRowItemRenderer")) {
                        add(parseTwoRowCard(node.getJSONObject("musicTwoRowItemRenderer"), filterKind))
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) walk(node.get(keys.next()))
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) walk(node.get(i))
                }
            }
        }
        walk(root)
        return out
    }

    private fun parseCollectionItem(item: JSONObject, filterKind: String): YtmResult? {
        val endpoint = item.optJSONObject("navigationEndpoint") ?: return null
        val browse = endpoint.optJSONObject("browseEndpoint") ?: return null
        val browseId = browse.optString("browseId", "").takeIf { it.isNotBlank() }
        val pageType = browse.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType", "")
        val kind = when (pageType) {
            "MUSIC_PAGE_TYPE_ALBUM" -> "album"
            "MUSIC_PAGE_TYPE_ARTIST", "MUSIC_PAGE_TYPE_USER_CHANNEL" -> "artist"
            "MUSIC_PAGE_TYPE_PLAYLIST" -> "playlist"
            else -> when (filterKind) {
                "albums" -> "album"
                "artists" -> "artist"
                "playlists" -> "playlist"
                else -> return null
            }
        }
        if (browseId == null) return null
        val columns = item.optJSONArray("flexColumns") ?: return null
        if (columns.length() < 1) return null
        val title = runsText(columns.getJSONObject(0).optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")) ?: return null
        var subtitle = ""
        var playCount = 0L
        var countKind = ""
        var year = 0
        var explicit = false
        if (columns.length() > 1) {
            subtitle = runsText(columns.getJSONObject(1).optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")) ?: ""
            val parts = subtitle.split(" • ")
            val count = parseCountFromSubtitle(parts)
            playCount = count.count
            countKind = count.kind
            year = parseYearFromSubtitle(parts)
            explicit = subtitle.contains("Explicit", ignoreCase = true)
        }
        var artistBrowseId: String? = null
        if (kind == "artist") {
            artistBrowseId = browseId
        } else if (columns.length() > 1) {
            val runs = columns.getJSONObject(1)
                .optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")?.optJSONArray("runs")
            if (runs != null) {
                for (i in 0 until runs.length()) {
                    val bid = runs.getJSONObject(i)
                        .optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?.optString("browseId", "")
                        ?.takeIf { it.isNotBlank() }
                    if (bid != null && bid.startsWith("UC")) { artistBrowseId = bid; break }
                }
            }
        }
        return YtmResult(
            videoId = "",
            title = title,
            artist = subtitle,
            durationMs = 0L,
            isSong = false,
            explicit = explicit,
            imageUrl = collectionImageUrl(item),
            artistBrowseId = artistBrowseId,
            playCount = playCount,
            countKind = countKind,
            year = year,
            kind = kind,
            browseId = browseId,
        )
    }

    private fun collectionImageUrl(item: JSONObject): String? {
        val thumbs = item.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?: item.optJSONObject("thumbnailRenderer")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")
                ?.optJSONArray("thumbnails")
            ?: return null
        val candidates = ArrayList<ThumbCandidate>()
        for (i in 0 until thumbs.length()) {
            val t = thumbs.optJSONObject(i) ?: continue
            candidates += ThumbCandidate(t.optInt("width", 0), t.optString("url", ""))
        }
        return selectArtworkUrl(candidates)
    }

    private fun parseTwoRowCard(twoRow: JSONObject, filterKind: String): YtmResult? {
        val title = runsText(twoRow.optJSONObject("title")) ?: return null
        val subtitle = runsText(twoRow.optJSONObject("subtitle")) ?: ""
        val endpoint = twoRow.optJSONObject("navigationEndpoint")
        val browseId = endpoint?.optJSONObject("browseEndpoint")
            ?.optString("browseId", "")?.takeIf { it.isNotBlank() }
        val videoId = endpoint?.optJSONObject("watchEndpoint")
            ?.optString("videoId", "")?.takeIf { it.isNotBlank() }
        val imageUrl = collectionImageUrl(twoRow)
        if (browseId != null) {
            val kind = when {
                browseId.startsWith("MPRE") -> "album"
                browseId.startsWith("UC") -> "artist"
                browseId.startsWith("VL") -> "playlist"
                else -> when (filterKind) {
                    "albums" -> "album"
                    "artists" -> "artist"
                    "playlists" -> "playlist"
                    else -> return null
                }
            }
            return YtmResult(
                videoId = "",
                title = title,
                artist = subtitle,
                durationMs = 0L,
                isSong = false,
                explicit = false,
                imageUrl = imageUrl,
                artistBrowseId = browseId.takeIf { kind == "artist" },
                kind = kind,
                browseId = browseId,
            )
        }
        if (videoId != null) {
            return YtmResult(
                videoId = videoId,
                title = title,
                artist = subtitle,
                durationMs = 0L,
                isSong = false,
                explicit = false,
                imageUrl = imageUrl ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            )
        }
        return null
    }

    private fun parseItem(
        item: JSONObject,
        classifyCollections: Boolean = false,
        filterKind: String = "songs",
    ): YtmResult? {
        if (classifyCollections) {
            parseCollectionItem(item, filterKind)?.let { return it }
        }
        val videoId = findVideoId(item) ?: return null
        val columns = item.optJSONArray("flexColumns") ?: return null
        if (columns.length() < 1) return null
        val title = runsText(columns.getJSONObject(0).optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")) ?: return null
        var artist = ""
        var durationMs = 0L
        var explicit = false
        var playCount = 0L
        var countKind = ""
        var year = 0
        var isPodcastEpisode = false
        var podcastShowTitle = ""
        if (columns.length() > 1) {
            val second = runsText(columns.getJSONObject(1).optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")) ?: ""
            artist = extractArtistFromSubtitle(second)
            val epParts = second.split(" • ")
            if (epParts.firstOrNull()?.trim().equals("Episode", ignoreCase = true)) {
                isPodcastEpisode = true
                podcastShowTitle = epParts.lastOrNull()?.trim() ?: ""
                artist = podcastShowTitle
            }
            val parts = second.split(" • ")
            for (p in parts) {
                parseDuration(p)?.let { durationMs = it }
            }
            explicit = second.contains("Explicit", ignoreCase = true)
            val count = parseCountFromSubtitle(parts)
            playCount = count.count
            countKind = count.kind
            year = parseYearFromSubtitle(parts)
        }
        val fixed = item.optJSONArray("fixedColumns")
        if (fixed != null && durationMs == 0L) {
            for (i in 0 until fixed.length()) {
                val t = runsText(fixed.getJSONObject(i).optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text"))
                parseDuration(t ?: "")?.let { durationMs = it }
            }
        }
        var imageUrl: String? = null
        val thumbs = item.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
        if (thumbs != null) {
            val candidates = ArrayList<ThumbCandidate>()
            for (i in 0 until thumbs.length()) {
                val t = thumbs.optJSONObject(i) ?: continue
                candidates += ThumbCandidate(
                    t.optInt("width", 0),
                    t.optString("url", ""),
                )
            }
            imageUrl = selectArtworkUrl(candidates)
        }
        if (imageUrl.isNullOrBlank()) imageUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        var artistBrowseId: String? = null
        if (columns.length() > 1) {
            val runs = columns.getJSONObject(1)
                .optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")?.optJSONArray("runs")
            if (runs != null) {
                for (i in 0 until runs.length()) {
                    val bid = runs.getJSONObject(i)
                        .optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?.optString("browseId", null)
                        ?.takeIf { it.isNotBlank() }
                    if (bid != null && bid.startsWith("UC")) { artistBrowseId = bid; break }
                }
            }
        }
        val isSong = item.optJSONObject("overlay")
            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicPlayButtonRenderer")
            ?.optJSONObject("playNavigationEndpoint")
            ?.optJSONObject("watchEndpoint")
            ?.optString("watchEndpointMusicSupportedConfigs")
            ?.contains("MUSIC_VIDEO_TYPE_ATV") == true ||
            item.toString().contains("MUSIC_VIDEO_TYPE_ATV")
        return YtmResult(videoId, title, artist, durationMs, isSong, explicit, imageUrl, artistBrowseId, playCount, countKind, year, isPodcastEpisode, podcastShowTitle)
    }

    private fun findVideoId(node: Any?): String? {
        when (node) {
            is JSONObject -> {
                if (node.has("videoId")) {
                    val v = node.optString("videoId", "")
                    if (v.isNotEmpty()) return v
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    findVideoId(node.get(keys.next()))?.let { return it }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    findVideoId(node.get(i))?.let { return it }
                }
            }
        }
        return null
    }

    private fun runsText(textObj: JSONObject?): String? {
        if (textObj == null) return null
        val runs = textObj.optJSONArray("runs") ?: return textObj.optString("simpleText", null)
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.getJSONObject(i).optString("text", ""))
        }
        return sb.toString().ifEmpty { null }
    }

    private fun parseDuration(s: String): Long? {
        val t = s.trim()
        val normalized = if (t.matches(Regex("\\d{1,2}\\.\\d{2}"))) t.replace(".", ":") else t
        if (!normalized.matches(Regex("\\d{1,2}:\\d{2}(:\\d{2})?"))) return null
        val parts = normalized.split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000
            else -> null
        }
    }
}
