package com.sonara.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class TrackDurations(
    loadPersisted: () -> Map<String, Long>,
    private val savePersisted: (Map<String, Long>) -> Unit,
    private val lookup: (String) -> Result<Long>,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    companion object {
        const val MAX_ENTRIES = 500

        const val REQUEST_SPACING_MS = 120L

        const val FAILURE_COOLDOWN_MS = 60_000L

        const val UNKNOWN_COOLDOWN_MS = 600_000L
    }

    private val _cache = MutableStateFlow<Map<String, Long>>(
        LinkedHashMap<String, Long>().also { map ->
            loadPersisted().forEach { (k, v) ->
                if (k.isNotBlank() && v > 0) map[k] = v
            }
        },
    )

    val cache: StateFlow<Map<String, Long>> = _cache.asStateFlow()

    private val queue = Channel<String>(Channel.UNLIMITED)
    private val lock = Any()
    private val pendingOrFlight = HashSet<String>()
    private val cooldownUntil = HashMap<String, Long>()

    init {
        scope.launch {
            for (id in queue) {
                delay(REQUEST_SPACING_MS)
                val result = runCatching { lookup(id) }.getOrElse { Result.failure(it) }
                val ms = result.getOrNull() ?: 0L
                synchronized(lock) { pendingOrFlight.remove(id) }
                when {
                    result.isSuccess && ms > 0 -> put(id, ms)
                    result.isSuccess -> synchronized(lock) {
                        cooldownUntil[id] = System.currentTimeMillis() + UNKNOWN_COOLDOWN_MS
                    }
                    else -> synchronized(lock) {
                        cooldownUntil[id] = System.currentTimeMillis() + FAILURE_COOLDOWN_MS
                    }
                }
            }
        }
    }

    fun cachedMs(videoId: String?): Long {
        if (videoId.isNullOrBlank()) return 0L
        return _cache.value[videoId] ?: 0L
    }

    fun resolvedMs(track: Track): Long =
        track.durationMs.takeIf { it > 0 } ?: cachedMs(track.youtubeVideoId)

    fun request(videoId: String?) {
        if (videoId.isNullOrBlank()) return
        synchronized(lock) {
            if (_cache.value.containsKey(videoId)) return
            if (pendingOrFlight.contains(videoId)) return
            val until = cooldownUntil[videoId] ?: 0L
            if (System.currentTimeMillis() < until) return
            pendingOrFlight.add(videoId)
        }
        queue.trySend(videoId)
    }

    fun put(videoId: String, durationMs: Long) {
        if (videoId.isBlank() || durationMs <= 0) return
        val next = LinkedHashMap(_cache.value)
        next.remove(videoId)
        next[videoId] = durationMs
        while (next.size > MAX_ENTRIES) {
            val eldest = next.keys.firstOrNull() ?: break
            next.remove(eldest)
        }
        _cache.value = next
        runCatching { savePersisted(next) }
    }
}
