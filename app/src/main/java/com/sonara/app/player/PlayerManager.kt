package com.sonara.app.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.sonara.app.data.Engine
import com.sonara.app.data.JamFilterInputs
import com.sonara.app.data.LocalStore
import com.sonara.app.data.PlayEvent
import com.sonara.app.data.PlaybackSpeedPolicy
import com.sonara.app.data.RESUME_MIN_POSITION_MS
import com.sonara.app.data.RESUME_SAVE_INTERVAL_MS
import com.sonara.app.data.ResolveTrace
import com.sonara.app.data.Source
import com.sonara.app.data.SponsorBlockApi
import com.sonara.app.data.SponsorSegment
import com.sonara.app.data.StreamPrefetchCache
import com.sonara.app.data.SkipEvent
import com.sonara.app.data.Track
import com.sonara.app.data.YoutubeMusicApi
import com.sonara.app.data.computeTasteProfile
import com.sonara.app.data.displayArtist
import com.sonara.app.data.filterAndScoreAutoplay
import com.sonara.app.data.followKey
import com.sonara.app.data.shouldRecordManualSkip
import com.sonara.app.data.whyReasonFor
import com.sonara.app.data.decideSkip
import com.sonara.app.data.filterRadioItems
import com.sonara.app.data.needsRadioRefill
import com.sonara.app.data.positionToStore
import com.sonara.app.data.resumePositionFor
import com.sonara.app.data.toTrack
import com.sonara.app.service.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class PlayerManager(
    private val appContext: Context,
    private val store: LocalStore,
    val embed: WebEmbedPlayer,
) {
    enum class RepeatMode { OFF, ALL, ONE }

    data class SkipUndo(
        val trackId: String,
        val skippedFromSec: Double,
        val expiresAtMs: Long,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    val sleepTimer = SleepTimer { pause() }

    fun setSleepTimer(minutes: Int) {
        _sleepEndOfTrack.value = false
        if (minutes <= 0) sleepTimer.cancel()
        else sleepTimer.start(scope, minutes * 60_000L)
    }

    val sleepTimerEndsAtMs: StateFlow<Long?> = sleepTimer.endsAtMs

    private val _sleepEndOfTrack = MutableStateFlow(false)
    val sleepEndOfTrack: StateFlow<Boolean> = _sleepEndOfTrack.asStateFlow()

    fun setSleepTimerEndOfTrack() {
        sleepTimer.cancel()
        _sleepEndOfTrack.value = true
    }

    private val _userPlaybackRate = MutableStateFlow(store.defaultPlaybackRate)
    val userPlaybackRate: StateFlow<Float> = _userPlaybackRate.asStateFlow()

    fun setUserPlaybackRate(rate: Float) {
        val r = PlaybackSpeedPolicy.coerceRate(rate)
        _userPlaybackRate.value = r
        store.defaultPlaybackRate = r
        val current = _currentTrack.value
        if (current != null) {
            val dur = _durationMs.value.takeIf { it > 0 } ?: current.durationMs
            if (PlaybackSpeedPolicy.isLongForm(dur)) {
                store.saveEpisodeSpeed(current.id, r)
            }
        }
        if (!jamActiveProvider()) setPlaybackRate(r)
    }

    private val _queue = MutableStateFlow<List<Track>>(emptyList())
    val queue: StateFlow<List<Track>> = _queue.asStateFlow()

    private val _currentIndex = MutableStateFlow(-1)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    private val _currentTrack = MutableStateFlow<Track?>(null)
    val currentTrack: StateFlow<Track?> = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _resolveTrace = MutableStateFlow(ResolveTrace.EMPTY)
    val resolveTrace: StateFlow<ResolveTrace> = _resolveTrace.asStateFlow()

    private val _currentStream = MutableStateFlow<YoutubeMusicApi.YtmStream?>(null)
    val currentStream: StateFlow<YoutubeMusicApi.YtmStream?> = _currentStream.asStateFlow()

    private val _radioQueue = MutableStateFlow<List<Track>>(emptyList())
    val radioQueue: StateFlow<List<Track>> = _radioQueue.asStateFlow()

    private val _radioIndex = MutableStateFlow(-1)
    val radioIndex: StateFlow<Int> = _radioIndex.asStateFlow()

    private val _radioActive = MutableStateFlow(false)
    val radioActive: StateFlow<Boolean> = _radioActive.asStateFlow()

    private val _radioSeed = MutableStateFlow<Track?>(null)
    val radioSeed: StateFlow<Track?> = _radioSeed.asStateFlow()

    private var radioGeneration = 0

    private var radioRefillInFlight = false

    private var jamPrivateOverride: Boolean? = null
    private val _privateSession = MutableStateFlow(store.privateSession)
    val privateSession: StateFlow<Boolean> = _privateSession.asStateFlow()

    fun isPrivateSessionEffective(): Boolean = jamPrivateOverride ?: store.privateSession

    fun setPrivateSession(on: Boolean) {
        store.privateSession = on
        refreshPrivateSessionFlow()
    }

    fun setJamPrivateOverride(on: Boolean?) {
        jamPrivateOverride = on
        refreshPrivateSessionFlow()
    }

    fun setPrivateSessionForCurrentContext(on: Boolean) {
        if (jamActiveProvider()) jamPrivateOverride = on else store.privateSession = on
        refreshPrivateSessionFlow()
    }

    private fun refreshPrivateSessionFlow() {
        _privateSession.value = isPrivateSessionEffective()
    }

    private val _autoplayEnabled = MutableStateFlow(store.autoplayEnabled)
    val autoplayEnabled: StateFlow<Boolean> = _autoplayEnabled.asStateFlow()

    fun setAutoplayEnabled(on: Boolean) {
        store.autoplayEnabled = on
        _autoplayEnabled.value = on
    }

    private val _autoplayQueue = MutableStateFlow<List<Track>>(emptyList())
    val autoplayQueue: StateFlow<List<Track>> = _autoplayQueue.asStateFlow()

    private val _autoplayIndex = MutableStateFlow(-1)
    val autoplayIndex: StateFlow<Int> = _autoplayIndex.asStateFlow()

    private val _autoplaySeed = MutableStateFlow<Track?>(null)
    val autoplaySeed: StateFlow<Track?> = _autoplaySeed.asStateFlow()

    private val _autoplayReason = MutableStateFlow<String?>(null)
    val autoplayReason: StateFlow<String?> = _autoplayReason.asStateFlow()

    private var autoplayGeneration = 0
    private var autoplayFetchInFlight = false

    private val sessionSkippedTrackIds = HashSet<String>()
    private val sessionSkippedArtists = HashSet<String>()

    private val boostedArtists = HashSet<String>()

    fun clearAutoplay() {
        autoplayGeneration++
        autoplayFetchInFlight = false
        _autoplayQueue.value = emptyList()
        _autoplayIndex.value = -1
        _autoplaySeed.value = null
        _autoplayReason.value = null
    }

    fun clearSessionTasteSignals() {
        sessionSkippedTrackIds.clear()
        sessionSkippedArtists.clear()
        boostedArtists.clear()
    }

    fun jamFilterInputs(): JamFilterInputs =
        store.jamFilterInputs(System.currentTimeMillis())

    private fun radioHiddenFilter(): Pair<Set<String>, Set<String>> {
        val fs = store.feedbackFilterState(System.currentTimeMillis())
        return fs.hiddenArtistKeys to fs.hiddenTrackIds
    }

    private val sponsorBlockApi = SponsorBlockApi()

    private val _segments = MutableStateFlow<List<SponsorSegment>>(emptyList())
    val segments: StateFlow<List<SponsorSegment>> = _segments.asStateFlow()

    private val _skipUndo = MutableStateFlow<SkipUndo?>(null)
    val skipUndo: StateFlow<SkipUndo?> = _skipUndo.asStateFlow()

    private var skipUndoTimeout: Runnable? = null

    private val _shuffle = MutableStateFlow(false)
    val shuffle: StateFlow<Boolean> = _shuffle.asStateFlow()

    private val _repeat = MutableStateFlow(RepeatMode.OFF)
    val repeat: StateFlow<RepeatMode> = _repeat.asStateFlow()

    private val _volume = MutableStateFlow(80)
    val volume: StateFlow<Int> = _volume.asStateFlow()

    private val ytmApi = YoutubeMusicApi()

    var jamActiveProvider: () -> Boolean = { false }

    private var lastResumeSaveAtMs: Long = 0L

    private val prefetchCache = StreamPrefetchCache()

    private val inFlightResolves =
        mutableMapOf<String, Deferred<YoutubeMusicApi.ResolveOutcome>>()

    private fun sharedResolveDetailed(
        videoId: String,
    ): Deferred<YoutubeMusicApi.ResolveOutcome> {
        synchronized(inFlightResolves) {
            inFlightResolves[videoId]?.let { return it }
            val deferred = scope.async {
                try {
                    ytmApi.audioQuality = store.audioQuality
                    ytmApi.resolveStreamDetailed(videoId)
                } catch (e: Exception) {
                    YoutubeMusicApi.ResolveOutcome(
                        Result.failure(e),
                        ResolveTrace.EMPTY,
                    )
                }
            }
            deferred.invokeOnCompletion {
                synchronized(inFlightResolves) {
                    if (inFlightResolves[videoId] === deferred) {
                        inFlightResolves.remove(videoId)
                    }
                }
            }
            inFlightResolves[videoId] = deferred
            return deferred
        }
    }

    private fun sharedResolve(videoId: String): Deferred<Result<YoutubeMusicApi.YtmStream>> =
        scope.async { sharedResolveDetailed(videoId).await().result }

    private var playbackRate: Float = 1.0f

    fun setPlaybackRate(rate: Float) {
        if (rate == playbackRate) return
        playbackRate = rate
        try {
            exoPlayer.setPlaybackSpeed(rate)
        } catch (_: Exception) {
        }
    }

    fun currentPlaybackRate(): Float = playbackRate

    fun prefetchStream(videoId: String) {
        if (videoId.isBlank()) return
        if (prefetchCache.isFresh(videoId, System.currentTimeMillis())) return
        scope.launch {
            val stream = sharedResolve(videoId).await().getOrNull() ?: return@launch
            prefetchCache.put(videoId, stream.url, stream.durationMs, System.currentTimeMillis())
        }
    }

    fun hasPrefetchedStream(videoId: String): Boolean =
        prefetchCache.isFresh(videoId, System.currentTimeMillis())

    private val exoPlayer: ExoPlayer = ExoPlayer.Builder(appContext)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
             false,
        )
        .setHandleAudioBecomingNoisy(false)
        .build().apply {
        addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                _isBuffering.value = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) {
                    onTrackEnded()
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                if (activeEngine == Engine.EXOPLAYER) {
                    _isPlaying.value = playing
                    if (playing) {
                        onAudibleStart?.invoke(
                            _currentTrack.value?.id.orEmpty(),
                            generation,
                        )
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (activeEngine == Engine.EXOPLAYER) {
                    _isBuffering.value = false
                    _isPlaying.value = false
                    val track = _currentTrack.value
                    if (track != null && track.youtubeVideoId != null &&
                        resolveRetryTrackId != track.id &&
                        exoPlayer.currentPosition < 2000
                    ) {
                        resolveRetryTrackId = track.id
                        retryResolve(track, error)
                        return
                    }
                    _error.value = friendlyPlaybackError(error)
                }
            }
        })
    }

    private var activeEngine: Engine? = null
    private var generation = 0
    private var embedWatchdog: Runnable? = null

    var onAudibleStart: ((trackId: String, generation: Int) -> Unit)? = null

    var onTrackEndedNatural: ((endedTrack: Track) -> Unit)? = null

    private var resolveRetryTrackId: String? = null

    private fun friendlyPlaybackError(error: PlaybackException): String {
        val raw = error.message ?: ""
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "There's a network problem playing this song. " +
                    "Check your internet, then try again."
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ->
                "This song's stream was rejected or expired by YouTube. " +
                    "Try again — the stream will be fetched again."
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
                "This device doesn't support this song's audio format."
            else ->
                if (raw.isBlank() || raw.equals("Source error", ignoreCase = true)) {
                    "YouTube couldn't open this song's stream. Try again."
                } else {
                    "Couldn't play audio: $raw"
                }
        }
    }

    private fun retryResolve(track: Track, originalError: PlaybackException) {
        val videoId = track.youtubeVideoId ?: run {
            _error.value = friendlyPlaybackError(originalError)
            return
        }
        val gen = generation
        scope.launch {
            val result = ytmApi.resolveStream(videoId)
            mainHandler.post {
                if (gen != generation) return@post
                if (_currentTrack.value?.id != track.id) return@post
                val stream = result.getOrNull()
                if (stream != null) {
                    val resolved = track.copy(
                        engine = Engine.EXOPLAYER,
                        streamUrl = stream.url,
                        durationMs = if (stream.durationMs > 0) {
                            stream.durationMs
                        } else {
                            track.durationMs
                        },
                    )
                    replaceCurrentTrack(resolved)
                    playExo(resolved)
                } else {
                    _error.value = friendlyPlaybackError(originalError)
                }
            }
        }
    }

    private val audioManager: AudioManager by lazy {
        appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    private var pausedByFocusLoss = false
    private var focusDucked = false
    private var focusDuckScale = 1f

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        onAudioFocusChange(change)
    }

    private val focusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setOnAudioFocusChangeListener(focusChangeListener)
            .setAcceptsDelayedFocusGain(true)
            .build()
    }

    private fun acquirePlaybackFocus() {
        try {
            val result = audioManager.requestAudioFocus(focusRequest)
            if (result != AudioManager.AUDIOFOCUS_REQUEST_GRANTED &&
                result != AudioManager.AUDIOFOCUS_REQUEST_DELAYED
            ) {
                Log.w("PlayerManager", "Audio focus request returned $result; playing anyway")
            }
        } catch (e: Exception) {
            Log.w("PlayerManager", "requestAudioFocus failed: ${e.message}", e)
        }
        registerNoisyReceiver()
    }

    private fun releasePlaybackFocus() {
        try {
            audioManager.abandonAudioFocusRequest(focusRequest)
        } catch (e: Exception) {
            Log.w("PlayerManager", "abandonAudioFocus failed: ${e.message}", e)
        }
        unregisterNoisyReceiver()
    }

    private fun onAudioFocusChange(change: Int) {
        when (AudioFocusPolicy.actionFor(change, pausedByFocusLoss, focusDucked)) {
            AudioFocusPolicy.Action.PAUSE_PERMANENT -> {
                pausedByFocusLoss = false
                pauseEngines()
                releasePlaybackFocus()
            }
            AudioFocusPolicy.Action.PAUSE_TRANSIENT -> {
                pausedByFocusLoss = true
                pauseEngines()
            }
            AudioFocusPolicy.Action.DUCK -> {
                focusDucked = true
                focusDuckScale = AudioFocusPolicy.DUCK_SCALE
                applyVolume()
            }
            AudioFocusPolicy.Action.RESTORE_AND_RESUME_IF_PAUSED -> {
                val resumeAfter = pausedByFocusLoss
                focusDucked = false
                focusDuckScale = 1f
                pausedByFocusLoss = false
                applyVolume()
                if (resumeAfter && _currentTrack.value != null && !_isPlaying.value) {
                    resume()
                }
            }
            AudioFocusPolicy.Action.IGNORE -> Unit
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && _isPlaying.value) {
                pause()
            }
        }
    }
    private var noisyRegistered = false

    private fun registerNoisyReceiver() {
        if (noisyRegistered) return
        try {
            ContextCompat.registerReceiver(
                appContext,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyRegistered = true
        } catch (e: Exception) {
            Log.w("PlayerManager", "register noisy receiver failed: ${e.message}", e)
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyRegistered) return
        noisyRegistered = false
        try {
            appContext.unregisterReceiver(noisyReceiver)
        } catch (_: Exception) {
        }
    }

    private var fadeScale = 1f
    private var fadeGen = 0
    private var fadeRunnable: Runnable? = null
    private var lastEmbedVolume = -1

    private fun applyVolume(crossfadeScale: Float = 1f) {
        val exoScale = (_volume.value / 100f) * fadeScale * crossfadeScale.coerceIn(0f, 1f) * focusDuckScale
        try {
            exoPlayer.volume = exoScale
        } catch (_: Exception) {
        }
        val embedPct = (_volume.value * focusDuckScale).toInt().coerceIn(0, 100)
        if (embedPct != lastEmbedVolume) {
            lastEmbedVolume = embedPct
            embed.setVolume(embedPct)
        }
    }

    private fun startFadeIn() {
        cancelFade()
        if (store.gapless) {
            fadeScale = 1f
            applyVolume()
            return
        }
        val gen = ++fadeGen
        fadeScale = 0f
        applyVolume()
        var ticks = 0
        val step = object : Runnable {
            override fun run() {
                if (gen != fadeGen) return
                ticks++
                fadeScale = (ticks / 12f).coerceIn(0f, 1f)
                applyVolume()
                if (ticks < 12) {
                    fadeRunnable = this
                    mainHandler.postDelayed(this, 25)
                } else {
                    fadeRunnable = null
                }
            }
        }
        fadeRunnable = step
        mainHandler.postDelayed(step, 25)
    }

    private fun fadeOutThenPause() {
        cancelFade()
        val gen = ++fadeGen
        var ticks = 0
        val step = object : Runnable {
            override fun run() {
                if (gen != fadeGen) return
                ticks++
                fadeScale = (1f - ticks / 6f).coerceIn(0f, 1f)
                applyVolume()
                if (ticks < 6) {
                    fadeRunnable = this
                    mainHandler.postDelayed(this, 25)
                } else {
                    fadeRunnable = null
                    try {
                        exoPlayer.pause()
                    } catch (_: Exception) {
                    }
                }
            }
        }
        fadeRunnable = step
        mainHandler.postDelayed(step, 25)
    }

    private fun cancelFade() {
        fadeGen++
        fadeRunnable?.let { mainHandler.removeCallbacks(it) }
        fadeRunnable = null
    }

    init {
        embed.onState = { state ->
            if (activeEngine == Engine.YOUTUBE) {
                _isPlaying.value = state.playing
                _positionMs.value = state.positionMs
                if (state.durationMs > 0) _durationMs.value = state.durationMs
                if (state.playing) {
                    cancelEmbedWatchdog()
                    onAudibleStart?.invoke(
                        _currentTrack.value?.id.orEmpty(),
                        generation,
                    )
                }
                if (state.ended) onTrackEnded()
            }
        }
        embed.onError = { message ->
            if (activeEngine == Engine.YOUTUBE) {
                cancelEmbedWatchdog()
                _isBuffering.value = false
                _isPlaying.value = false
                _error.value = "YouTube player error ($message). Try again."
            }
        }
        startExoPolling()
        restoreQueue()
    }


    fun playQueue(tracks: List<Track>, index: Int = 0) {
        if (tracks.isEmpty()) return
        clearRadio()
        clearAutoplay()
        clearSessionTasteSignals()
        _queue.value = tracks.map {
            it.copy(queueUid = java.util.UUID.randomUUID().toString())
        }
        saveQueue()
        playAt(index)
    }

    fun playTrack(track: Track) {
        val list = _queue.value.toMutableList()
        val existing = list.indexOfFirst { it.id == track.id }
        if (existing >= 0) {
            playAt(existing)
        } else {
            list.add(track.copy(queueUid = java.util.UUID.randomUUID().toString()))
            _queue.value = list
            saveQueue()
            playAt(list.lastIndex)
        }
    }

    fun addToQueue(track: Track): Track {
        val copy = track.copy(queueUid = java.util.UUID.randomUUID().toString())
        _queue.value = _queue.value + copy
        saveQueue()
        return copy
    }

    fun addTracksToQueue(tracks: List<Track>): Int {
        if (tracks.isEmpty()) return 0
        val copies = tracks.map {
            it.copy(queueUid = java.util.UUID.randomUUID().toString())
        }
        _queue.value = _queue.value + copies
        saveQueue()
        return copies.size
    }

    fun playNext(track: Track) {
        val list = _queue.value.toMutableList()
        val at = (_currentIndex.value + 1).coerceIn(0, list.size)
        list.add(at, track.copy(queueUid = java.util.UUID.randomUUID().toString()))
        _queue.value = list
        saveQueue()
    }

    fun removeFromQueue(index: Int) {
        val list = _queue.value.toMutableList()
        if (index !in list.indices) return
        val wasCurrent = index == _currentIndex.value
        list.removeAt(index)
        _queue.value = list
        saveQueue()
        if (wasCurrent) {
            if (list.isEmpty()) stop() else playAt(index.coerceAtMost(list.lastIndex))
        } else {
            _currentIndex.value = indexAfterRemove(_currentIndex.value, index)
        }
    }

    fun clearQueue() {
        stop()
        clearAutoplay()
        _queue.value = emptyList()
        _currentIndex.value = -1
        saveQueue()
    }

    fun removeQueuedByVideoId(videoId: String): Boolean {
        if (videoId.isBlank()) return false
        val list = _queue.value
        val cur = _currentIndex.value
        val idx = list.indices.firstOrNull { it > cur && list[it].youtubeVideoId == videoId }
            ?: list.indices.firstOrNull { it != cur && list[it].youtubeVideoId == videoId }
            ?: return false
        removeFromQueue(idx)
        return true
    }

    fun insertIntoQueue(index: Int, track: Track) {
        val list = _queue.value.toMutableList()
        val at = index.coerceIn(0, list.size)
        list.add(at, track)
        _queue.value = list
        saveQueue()
        _currentIndex.value = indexAfterInsert(_currentIndex.value, at)
    }

    fun moveQueue(from: Int, to: Int) {
        val list = _queue.value.toMutableList()
        if (from !in list.indices || to !in list.indices) return
        val item = list.removeAt(from)
        list.add(to, item)
        _queue.value = list
        saveQueue()
        val cur = _currentIndex.value
        _currentIndex.value = when {
            cur == from -> to
            from < cur && to >= cur -> cur - 1
            from > cur && to <= cur -> cur + 1
            else -> cur
        }
    }

    fun toggleShuffle() {
        _shuffle.value = !_shuffle.value
        if (_shuffle.value) {
            val list = _queue.value.toMutableList()
            val cur = _currentIndex.value
            if (cur in list.indices) {
                val current = list.removeAt(cur)
                list.shuffle()
                list.add(0, current)
                _queue.value = list
                _currentIndex.value = 0
                saveQueue()
            }
        }
    }

    fun cycleRepeat() {
        _repeat.value = when (_repeat.value) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
    }

    fun retryCurrent() {
        val track = _currentTrack.value ?: return
        _error.value = null
        resolveRetryTrackId = null
        startTrack(track.copy(streamUrl = null))
    }


    fun playAt(index: Int) {
        val list = _queue.value
        if (index !in list.indices) return
        _currentIndex.value = index
        startTrack(list[index])
    }

    fun togglePlay() {
        val track = _currentTrack.value ?: return
        if (_isPlaying.value) pause() else resume(track)
    }

    fun pause() {
        pausedByFocusLoss = false
        pauseEngines()
        releasePlaybackFocus()
    }

    private fun pauseEngines() {
        saveResumeForCurrent()
        _isPlaying.value = false
        when (activeEngine) {
            Engine.EXOPLAYER -> fadeOutThenPause()
            Engine.YOUTUBE -> embed.pause() 
            else -> Unit
        }
    }

    fun resume(track: Track? = _currentTrack.value) {
        if (track == null) return
        acquirePlaybackFocus()
        when (activeEngine) {
            Engine.EXOPLAYER -> {
                exoPlayer.play()
                startFadeIn()
            }
            Engine.YOUTUBE -> embed.play()
            else -> startTrack(track)
        }
        _isPlaying.value = true
        startService()
    }

    fun next(manual: Boolean = true) {
        if (_repeat.value == RepeatMode.ONE && !manual) {
            _currentTrack.value?.let { startTrack(it) }
            return
        }
        if (!jamActiveProvider()) {
            if (manual) {
                recordSkipForCurrent()
                markAutoplaySkipIfCurrent()
            }
            val list = _queue.value
            val nextUser = nextPlayableIndex(list.size, _currentIndex.value) {
                store.isDisliked(list[it].id)
            }
            if (nextUser >= 0) {
                playAt(nextUser)
                return
            }
            val nextRadio = _radioIndex.value + 1
            if (_radioActive.value && nextRadio in _radioQueue.value.indices) {
                playRadioAt(nextRadio)
                return
            }
            if (_repeat.value == RepeatMode.ALL && list.isNotEmpty()) {
                val wrap = nextPlayableIndex(list.size, -1) {
                    store.isDisliked(list[it].id)
                }
                if (wrap >= 0) {
                    playAt(wrap)
                    return
                }
            }
            if (_repeat.value == RepeatMode.OFF && _autoplayEnabled.value) {
                val seedTrack = _currentTrack.value
                if (seedTrack != null) {
                    val nextAuto = _autoplayIndex.value + 1
                    if (nextAuto in _autoplayQueue.value.indices) {
                        playAutoplayAt(nextAuto)
                        return
                    }
                    _isPlaying.value = false
                    ensureAutoplayPick(seedTrack)
                    return
                }
            }
            _isPlaying.value = false
            return
        }
        val list = _queue.value
        if (list.isEmpty()) return
        val nextIndex = _currentIndex.value + 1
        if (nextIndex in list.indices) {
            playAt(nextIndex)
        } else if (_repeat.value == RepeatMode.ALL) {
            playAt(0)
        } else {
            _isPlaying.value = false
        }
    }

    fun previous() {
        if (_positionMs.value > 3000) {
            seekTo(0)
            return
        }
        val prev = _currentIndex.value - 1
        if (prev >= 0) playAt(prev) else seekTo(0)
    }


    fun startRadioWithArtistBoost(seed: Track) {
        startRadio(seed, boostArtist = true)
    }

    fun startRadio(seed: Track, boostArtist: Boolean = false) {
        if (jamActiveProvider()) return
        val seedVideoId = seed.youtubeVideoId?.takeIf { it.isNotBlank() } ?: return
        if (boostArtist) {
            val key = displayArtist(seed.artist).lowercase()
            if (key.isNotEmpty()) boostedArtists.add(key)
        }
        radioGeneration++
        val gen = radioGeneration
        _radioSeed.value = seed
        _radioQueue.value = emptyList()
        _radioIndex.value = -1
        _radioActive.value = true
        radioRefillInFlight = false
        scope.launch {
            val result = ytmApi.fetchRadio(seedVideoId)
            val items = result.getOrNull() ?: emptyList()
            val disliked = store.dislikedIds()
            val (hiddenArtists, hiddenTracks) = radioHiddenFilter()
            val tracks = filterRadioItems(items, seedVideoId, disliked, hiddenArtists, hiddenTracks)
                .map { it.toTrack().copy(queueUid = java.util.UUID.randomUUID().toString()) }
            val ordered = orderBoostedFirst(tracks)
            mainHandler.post {
                if (gen != radioGeneration || !_radioActive.value) return@post
                _radioQueue.value = ordered
                maybeRefillRadio()
            }
        }
        if (_currentTrack.value?.id != seed.id) {
            playTrack(seed)
        }
    }

    fun playRadioAt(index: Int) {
        val list = _radioQueue.value
        if (index !in list.indices) return
        _radioIndex.value = index
        startTrack(list[index])
        maybeRefillRadio()
    }

    fun clearRadio() {
        radioGeneration++
        radioRefillInFlight = false
        _radioQueue.value = emptyList()
        _radioIndex.value = -1
        _radioActive.value = false
        _radioSeed.value = null
    }

    private fun maybeRefillRadio() {
        if (!_radioActive.value || jamActiveProvider()) return
        val list = _radioQueue.value
        val remaining = list.size - (_radioIndex.value + 1)
        if (!needsRadioRefill(remaining, radioRefillInFlight)) return
        val lastVideoId = list.lastOrNull()?.youtubeVideoId
            ?.takeIf { it.isNotBlank() } ?: return
        radioRefillInFlight = true
        val gen = radioGeneration
        scope.launch {
            try {
                val result = ytmApi.fetchRadio(lastVideoId)
                val items = result.getOrNull() ?: emptyList()
                val existing = list.mapNotNull { it.youtubeVideoId }.toSet()
                val fresh = items.filter { it.videoId !in existing }
                val disliked = store.dislikedIds()
                val (hiddenArtists, hiddenTracks) = radioHiddenFilter()
                val tracks = orderBoostedFirst(
                    filterRadioItems(fresh, lastVideoId, disliked, hiddenArtists, hiddenTracks)
                        .map { it.toTrack().copy(queueUid = java.util.UUID.randomUUID().toString()) },
                )
                mainHandler.post {
                    radioRefillInFlight = false
                    if (gen != radioGeneration || !_radioActive.value) return@post
                    if (tracks.isNotEmpty()) _radioQueue.value = list + tracks
                }
            } catch (_: Exception) {
                mainHandler.post { radioRefillInFlight = false }
            }
        }
    }

    fun onTrackDisliked(trackId: String) {
        if (jamActiveProvider()) return
        purgeFromStreamQueue(trackId)
        if (_currentTrack.value?.id == trackId) {
            next(manual = true)
        }
    }

    private fun purgeFromStreamQueue(trackId: String) {
        val radio = _radioQueue.value
        if (radio.any { it.id == trackId }) {
            val removedAtOrBefore = radio.take((_radioIndex.value + 1).coerceIn(0, radio.size))
                .count { it.id == trackId }
            _radioQueue.value = radio.filterNot { it.id == trackId }
            if (removedAtOrBefore > 0) {
                _radioIndex.value = (_radioIndex.value - removedAtOrBefore).coerceAtLeast(-1)
            }
        }
        val auto = _autoplayQueue.value
        if (auto.any { it.id == trackId }) {
            val removedAtOrBefore = auto.take((_autoplayIndex.value + 1).coerceIn(0, auto.size))
                .count { it.id == trackId }
            _autoplayQueue.value = auto.filterNot { it.id == trackId }
            if (removedAtOrBefore > 0) {
                _autoplayIndex.value = (_autoplayIndex.value - removedAtOrBefore).coerceAtLeast(-1)
            }
        }
    }

    private fun orderBoostedFirst(tracks: List<Track>): List<Track> {
        if (boostedArtists.isEmpty()) return tracks
        return tracks.sortedWith(
            compareByDescending<Track> { displayArtist(it.artist).lowercase() in boostedArtists },
        )
    }


    private fun recordSkipForCurrent() {
        if (isPrivateSessionEffective()) return
        val track = _currentTrack.value ?: return
        val pos = _positionMs.value
        if (!shouldRecordManualSkip(pos)) return
        val dur = _durationMs.value.takeIf { it > 0 } ?: track.durationMs
        runCatching {
            store.recordSkipEvent(
                SkipEvent(track.id, System.currentTimeMillis(), pos, dur, true),
            )
        }
    }

    private fun markAutoplaySkipIfCurrent() {
        val idx = _autoplayIndex.value
        val list = _autoplayQueue.value
        if (idx !in list.indices) return
        val track = list[idx]
        if (_currentTrack.value?.id != track.id) return
        sessionSkippedTrackIds.add(track.id)
        val key = displayArtist(track.artist).lowercase()
        if (key.isNotEmpty()) sessionSkippedArtists.add(key)
    }

    fun playAutoplayAt(index: Int) {
        val list = _autoplayQueue.value
        if (index !in list.indices) return
        _autoplayIndex.value = index
        startTrack(list[index])
        maybePrefetchAutoplay()
    }

    private fun ensureAutoplayPick(seedTrack: Track) {
        if (autoplayFetchInFlight || jamActiveProvider()) return
        val videoId = seedTrack.youtubeVideoId?.takeIf { it.isNotBlank() } ?: return
        autoplayFetchInFlight = true
        val gen = ++autoplayGeneration
        scope.launch {
            val items = runCatching { ytmApi.fetchRadio(videoId) }
                .getOrNull()?.getOrNull() ?: emptyList()
            val now = System.currentTimeMillis()
            val base = store.localAutoplayInputs(now).copy(
                sessionSkippedTrackIds = sessionSkippedTrackIds.toSet(),
                sessionSkippedArtists = sessionSkippedArtists.toSet(),
                boostedArtists = boostedArtists.toSet(),
            )
            val picked = filterAndScoreAutoplay(
                items.map { it.toTrack().copy(queueUid = java.util.UUID.randomUUID().toString()) },
                seedTrack,
                base,
            ).firstOrNull()
            val reason = picked?.let { whyReasonForPick(it) }
            mainHandler.post {
                autoplayFetchInFlight = false
                if (gen != autoplayGeneration || picked == null) return@post
                _autoplayQueue.value = _autoplayQueue.value + picked
                if (_autoplaySeed.value == null) _autoplaySeed.value = seedTrack
                _autoplayReason.value = reason
                val cur = _currentTrack.value
                if (cur?.id == seedTrack.id && !_isPlaying.value &&
                    _autoplayIndex.value == -1
                ) {
                    playAutoplayAt(_autoplayQueue.value.lastIndex)
                }
            }
        }
    }

    private fun maybePrefetchAutoplay() {
        if (!_autoplayEnabled.value || jamActiveProvider()) return
        val list = _autoplayQueue.value
        val remaining = list.size - (_autoplayIndex.value + 1)
        if (remaining > 0 || autoplayFetchInFlight) return
        val last = list.lastOrNull() ?: return
        ensureAutoplayPick(last)
    }

    private fun whyReasonForPick(track: Track): String? {
        val now = System.currentTimeMillis()
        val fs = store.feedbackFilterState(now)
        val profile = computeTasteProfile(
            store.playCounts(), store.playEvents(), store.likedTracks(),
            store.followedArtists(), store.recentSearches(), store.tasteSeed(),
            fs.hiddenArtistKeys, fs.notInterested, now,
        )
        val lastPlayed = store.playEvents().groupBy { it.trackId }
            .mapValues { (_, list) -> list.maxOf { it.atMs } }
        val followedKeys = store.followedArtists()
            .map { followKey(it.name, it.browseId) }.toSet()
        return whyReasonFor(
            track, profile.artistPlays, profile.trackPlays,
            followedKeys, store.likedIds(), lastPlayed, now,
        )
    }

    fun undoLastSkip() {
        val undo = _skipUndo.value ?: return
        if (_currentTrack.value?.id != undo.trackId) return
        if (activeEngine == Engine.EXOPLAYER) {
            try {
                exoPlayer.seekTo((undo.skippedFromSec * 1000).toLong())
            } catch (_: Exception) {
            }
        }
        clearSkipUndo()
    }

    fun clearSkipUndo() {
        _skipUndo.value = null
        skipUndoTimeout?.let { mainHandler.removeCallbacks(it) }
        skipUndoTimeout = null
    }

    fun seekTo(positionMs: Long) {
        when (activeEngine) {
            Engine.EXOPLAYER -> exoPlayer.seekTo(positionMs)
            Engine.YOUTUBE -> embed.seekSeconds(positionMs / 1000.0)
            else -> Unit
        }
        _positionMs.value = positionMs
        if (positionMs < RESUME_MIN_POSITION_MS && !jamActiveProvider()) {
            _currentTrack.value?.let { track ->
                runCatching { store.clearResumePosition(track.id) }
            }
        }
    }

    fun setVolume(percent: Int) {
        val v = percent.coerceIn(0, 100)
        _volume.value = v
        applyVolume()
    }

    fun stop() {
        saveResumeForCurrent()
        generation++
        cancelFade()
        fadeScale = 1f
        cancelEmbedWatchdog()
        setPlaybackRate(1.0f)
        try {
            exoPlayer.stop()
        } catch (_: Exception) {
        }
        embed.stop()
        activeEngine = null
        _isPlaying.value = false
        _positionMs.value = 0
        _currentTrack.value = null
        pausedByFocusLoss = false
        focusDucked = false
        focusDuckScale = 1f
        releasePlaybackFocus()
        stopService()
    }

    fun clearError() {
        _error.value = null
    }

    fun release() {
        try {
            exoPlayer.release()
        } catch (_: Exception) {
        }
        embed.destroy()
    }


    private fun startTrack(track: Track) {
        generation++
        val gen = generation
        cancelEmbedWatchdog()
        resolveRetryTrackId = null
        setPlaybackRate(
            PlaybackSpeedPolicy.effectiveStartRate(
                jamActive = jamActiveProvider(),
                perEpisodeRate = if (PlaybackSpeedPolicy.isLongForm(track.durationMs)) {
                    store.episodeSpeed(track.id)
                } else {
                    null
                },
                defaultRate = _userPlaybackRate.value,
            ),
        )
        lastResumeSaveAtMs = 0L
        _error.value = null
        _currentTrack.value = track
        _positionMs.value = 0
        _durationMs.value = track.durationMs
        _isBuffering.value = true
        _resolveTrace.value = ResolveTrace.EMPTY
        _currentStream.value = null
        _segments.value = emptyList()
        clearSkipUndo()
        val videoIdForSegments = track.youtubeVideoId?.takeIf { it.isNotBlank() }
        if (store.skipSponsoredSegments && videoIdForSegments != null) {
            scope.launch {
                val segs = sponsorBlockApi.fetchSegments(videoIdForSegments)
                mainHandler.post {
                    if (gen == generation && segs.isNotEmpty()) {
                        _segments.value = segs
                    }
                }
            }
        }
        if (!isPrivateSessionEffective()) {
            runCatching { store.addRecentTrack(track) }
            runCatching { store.recordPlay(track) }
            runCatching {
                store.recordPlayEvent(
                    PlayEvent(
                        trackId = track.id,
                        atMs = System.currentTimeMillis(),
                        durationMs = track.durationMs,
                        title = track.title,
                        artist = track.artist,
                        imageUrl = track.imageUrl,
                    ),
                )
            }
        }
        ytmApi.audioQuality = store.audioQuality
        val needsResolve = track.engine == Engine.YOUTUBE ||
            (track.streamUrl.isNullOrBlank() && !track.youtubeVideoId.isNullOrEmpty())
        if (needsResolve) {
            playYtmTrack(track, gen)
        } else {
            playExo(track)
        }
    }

    private fun playYtmTrack(track: Track, gen: Int) {
        val videoId = track.youtubeVideoId
        if (videoId.isNullOrEmpty()) {
            _error.value = "Unknown YouTube video for this song"
            _isBuffering.value = false
            return
        }
        val knownUrl = track.streamUrl
        if (!knownUrl.isNullOrBlank()) {
            playExo(track)
            return
        }
        val prefetched = prefetchCache.take(videoId, System.currentTimeMillis())
        if (prefetched != null) {
            val resolved = track.copy(
                engine = Engine.EXOPLAYER,
                streamUrl = prefetched.url,
                durationMs = if (prefetched.durationMs > 0) prefetched.durationMs else track.durationMs,
            )
            replaceCurrentTrack(resolved)
            playExo(resolved)
            return
        }
        scope.launch {
            val outcome = sharedResolveDetailed(videoId).await()
            val result = outcome.result
            mainHandler.post {
                if (gen != generation) return@post
                _resolveTrace.value = outcome.trace
                val stream = result.getOrNull()
                if (stream != null) {
                    _currentStream.value = stream
                    val resolved = track.copy(
                        engine = Engine.EXOPLAYER,
                        streamUrl = stream.url,
                        durationMs = if (stream.durationMs > 0) stream.durationMs else track.durationMs,
                        isLive = stream.isLive || track.isLive,
                    )
                    replaceCurrentTrack(resolved)
                    playExo(resolved)
                } else {
                    _error.value = null
                    playEmbed(
                        track,
                        gen,
                        result.exceptionOrNull()?.message,
                    )
                }
            }
        }
    }

    private fun replaceCurrentTrack(track: Track) {
        val list = _queue.value.toMutableList()
        val idx = _currentIndex.value
        if (idx in list.indices && list[idx].id == track.id) {
            list[idx] = track
            _queue.value = list
            saveQueue()
        }
        _currentTrack.value = track
        _durationMs.value = track.durationMs
    }

    private fun playEmbed(track: Track, gen: Int, resolveReason: String? = null) {
        val id = track.youtubeVideoId
        if (id.isNullOrEmpty()) {
            _error.value = "Unknown YouTube video for this song"
            _isBuffering.value = false
            return
        }
        activeEngine = Engine.YOUTUBE
        _isPlaying.value = false 
        acquirePlaybackFocus()
        embed.loadYouTube(id)
        startService()
        val watchdog = Runnable {
            if (gen == generation && activeEngine == Engine.YOUTUBE && !_isPlaying.value) {
                _isBuffering.value = false
                _error.value = resolveReason
                    ?: "The YouTube player isn't responding. Check your internet, then try again."
            }
        }
        embedWatchdog = watchdog
        mainHandler.postDelayed(watchdog, 12_000)
    }

    private fun cancelEmbedWatchdog() {
        embedWatchdog?.let { mainHandler.removeCallbacks(it) }
        embedWatchdog = null
    }

    private fun playExo(track: Track) {
        val url = track.streamUrl
        if (url.isNullOrEmpty()) {
            _error.value = "No stream for this song"
            _isBuffering.value = false
            return
        }
        activeEngine = Engine.EXOPLAYER
        acquirePlaybackFocus()
        if (!jamActiveProvider() && PlaybackSpeedPolicy.isLongForm(track.durationMs)) {
            store.episodeSpeed(track.id)?.let { setPlaybackRate(it) }
        }
        try {
            val isHls = url.contains("manifest.googlevideo.com") ||
                url.endsWith(".m3u8", ignoreCase = true)
            val item = if (isHls) {
                MediaItem.Builder()
                    .setUri(url)
                    .setMimeType(MimeTypes.APPLICATION_M3U8)
                    .build()
            } else {
                MediaItem.fromUri(url)
            }
            exoPlayer.setMediaItem(item)
            exoPlayer.prepare()
            startFadeIn()
            exoPlayer.play()
            _isPlaying.value = true
            applyResumeSeek(track)
            startService()
        } catch (e: Exception) {
            _error.value = "Couldn't play: ${e.message}"
            _isBuffering.value = false
        }
    }

    private fun onTrackEnded() {
        val endedTrack = _currentTrack.value
        endedTrack?.let { track ->
            runCatching { store.clearResumePosition(track.id) }
        }
        if (!isPrivateSessionEffective()) {
            endedTrack?.let { track ->
                val dur = _durationMs.value.takeIf { it > 0 } ?: track.durationMs
                runCatching {
                    store.recordSkipEvent(
                        SkipEvent(track.id, System.currentTimeMillis(), dur, dur, false),
                    )
                }
            }
        }
        if (_sleepEndOfTrack.value && !jamActiveProvider()) {
            _sleepEndOfTrack.value = false
            sleepTimer.cancel()
            pause()
            return
        }
        if (_repeat.value == RepeatMode.ONE) {
            _currentTrack.value?.let { startTrack(it) }
        } else {
            endedTrack?.let { track -> runCatching { onTrackEndedNatural?.invoke(track) } }
            next(manual = false)
        }
    }

    private fun startExoPolling() {
        val r = object : Runnable {
            override fun run() {
                try {
                    if (activeEngine == Engine.EXOPLAYER) {
                        _positionMs.value = exoPlayer.currentPosition
                        val d = exoPlayer.duration
                        if (d > 0) _durationMs.value = d
                        val nowMs = System.currentTimeMillis()
                        if (_isPlaying.value && !jamActiveProvider() &&
                            nowMs - lastResumeSaveAtMs >= RESUME_SAVE_INTERVAL_MS
                        ) {
                            lastResumeSaveAtMs = nowMs
                            saveResumeForCurrent()
                        }
                        if (store.skipSponsoredSegments && _segments.value.isNotEmpty()) {
                            val posSec = exoPlayer.currentPosition / 1000.0
                            val targetSec = decideSkip(posSec, _segments.value)
                            if (targetSec != null) {
                                val targetMs = (targetSec * 1000).toLong()
                                val curTrack = _currentTrack.value
                                if (curTrack != null && targetMs > exoPlayer.currentPosition) {
                                    val undo = SkipUndo(
                                        trackId = curTrack.id,
                                        skippedFromSec = posSec,
                                        expiresAtMs = nowMs + 6_000,
                                    )
                                    _skipUndo.value = undo
                                    skipUndoTimeout?.let { mainHandler.removeCallbacks(it) }
                                    val timeout = Runnable {
                                        if (_skipUndo.value == undo) _skipUndo.value = null
                                        skipUndoTimeout = null
                                    }
                                    skipUndoTimeout = timeout
                                    mainHandler.postDelayed(timeout, 6_000)
                                    try {
                                        exoPlayer.seekTo(targetMs)
                                    } catch (_: Exception) {
                                    }
                                    _positionMs.value = targetMs
                                }
                            }
                        }
                        var crossScale = 1f
                        val fadeSec = store.crossfadeSeconds
                        if (fadeSec > 0 && !store.gapless && d > 0) {
                            val remaining = d - exoPlayer.currentPosition
                            val window = fadeSec * 1000L
                            if (remaining in 1 until window) {
                                crossScale = (remaining.toFloat() / window).coerceIn(0.15f, 1f)
                            }
                        }
                        applyVolume(crossScale)
                    }
                } catch (_: Exception) {
                }
                mainHandler.postDelayed(this, 100)
            }
        }
        mainHandler.postDelayed(r, 100)
    }

    private fun saveResumeForCurrent() {
        if (jamActiveProvider()) return
        if (activeEngine != Engine.EXOPLAYER) return
        val track = _currentTrack.value ?: return
        val pos = try {
            exoPlayer.currentPosition
        } catch (_: Exception) {
            _positionMs.value
        }
        val dur = _durationMs.value.takeIf { it > 0 } ?: track.durationMs
        if (dur <= 0L) return
        val toStore = positionToStore(pos, dur)
        runCatching {
            if (toStore != null) {
                store.saveResumeSnapshot(track, toStore, System.currentTimeMillis())
            } else {
                store.clearResumePosition(track.id)
            }
        }
    }

    private fun applyResumeSeek(track: Track) {
        if (jamActiveProvider()) return
        val duration = track.durationMs.takeIf { it > 0 } ?: return
        val saved = store.resumePosition(track.id)
        val resumeAt = resumePositionFor(saved, duration) ?: return
        try {
            exoPlayer.seekTo(resumeAt)
        } catch (_: Exception) {
            return
        }
        _positionMs.value = resumeAt
    }

    private fun startService() {
        try {
            val intent = Intent(appContext, PlaybackService::class.java)
            ContextCompat.startForegroundService(appContext, intent)
        } catch (e: Exception) {
            Log.w("PlayerManager", "startForegroundService failed: ${e.message}", e)
        }
    }

    private fun stopService() {
        try {
            appContext.stopService(Intent(appContext, PlaybackService::class.java))
        } catch (_: Exception) {
        }
    }


    private fun saveQueue() {
        try {
            val prefs = appContext.getSharedPreferences("sonara", Context.MODE_PRIVATE)
            val arr = JSONArray()
            for (t in _queue.value) {
                val o = JSONObject()
                o.put("id", t.id)
                o.put("title", t.title)
                o.put("artist", t.artist)
                o.put("album", t.album)
                o.put("source", t.source.name)
                o.put("engine", t.engine.name)
                o.put("durationMs", t.durationMs)
                o.put("streamUrl", t.streamUrl ?: "")
                o.put("youtubeVideoId", t.youtubeVideoId ?: "")
                o.put("imageUrl", t.imageUrl ?: "")
                o.put("explicit", t.explicit)
                arr.put(o)
            }
            prefs.edit().putString("last_queue_json", arr.toString()).apply()
        } catch (_: Exception) {
        }
    }

    private fun restoreQueue() {
        try {
            val prefs = appContext.getSharedPreferences("sonara", Context.MODE_PRIVATE)
            val raw = prefs.getString("last_queue_json", null) ?: return
            val arr = JSONArray(raw)
            val list = ArrayList<Track>()
            for (i in 0 until arr.length()) {
                try {
                    val o = arr.getJSONObject(i)
                    val source = try {
                        Source.valueOf(o.optString("source", "YOUTUBE_MUSIC"))
                    } catch (_: IllegalArgumentException) {
                        continue
                    }
                    val engine = try {
                        Engine.valueOf(o.optString("engine", "EXOPLAYER"))
                    } catch (_: IllegalArgumentException) {
                        Engine.EXOPLAYER
                    }
                    val savedUrl = o.optString("streamUrl")
                        .takeIf { it.isNotEmpty() }
                    val keptUrl = savedUrl?.takeIf {
                        it.startsWith("content://") || it.startsWith("file://")
                    }
                    val videoId = o.optString("youtubeVideoId")
                        .takeIf { it.isNotEmpty() }
                    val restoredEngine =
                        if (keptUrl == null && videoId != null) Engine.YOUTUBE
                        else engine
                    list.add(
                        Track(
                            id = o.optString("id"),
                            title = o.optString("title"),
                            artist = o.optString("artist"),
                            album = o.optString("album"),
                            source = source,
                            engine = restoredEngine,
                            durationMs = o.optLong("durationMs", 0),
                            streamUrl = keptUrl,
                            youtubeVideoId = videoId,
                            imageUrl = o.optString("imageUrl").takeIf { it.isNotEmpty() },
                            explicit = o.optBoolean("explicit", false),
                        ),
                    )
                } catch (_: Exception) {
                    continue
                }
            }
            if (list.isNotEmpty()) {
                _queue.value = list
                _currentIndex.value = 0
                _currentTrack.value = list[0]
                _durationMs.value = list[0].durationMs
            }
        } catch (_: Exception) {
        }
    }
}
