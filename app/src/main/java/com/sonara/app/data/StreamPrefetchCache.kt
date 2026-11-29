package com.sonara.app.data

class StreamPrefetchCache(
    private val ttlMs: Long = 300_000L,
    private val maxSlots: Int = 4,
) {

    data class Entry(
        val videoId: String,
        val url: String,
        val durationMs: Long,
        val cachedAtMs: Long,
    )

    private val slots = LinkedHashMap<String, Entry>()

    @Synchronized
    fun isFresh(videoId: String, nowMs: Long): Boolean {
        val e = slots[videoId] ?: return false
        return nowMs - e.cachedAtMs < ttlMs
    }

    @Synchronized
    fun put(videoId: String, url: String, durationMs: Long, nowMs: Long) {
        if (videoId.isBlank() || url.isBlank()) return
        val expired = slots.entries.filter { nowMs - it.value.cachedAtMs >= ttlMs }.map { it.key }
        for (key in expired) slots.remove(key)
        slots.remove(videoId)
        while (slots.size >= maxSlots) {
            val eldest = slots.keys.firstOrNull() ?: break
            slots.remove(eldest)
        }
        slots[videoId] = Entry(videoId, url, durationMs, nowMs)
    }

    @Synchronized
    fun take(videoId: String, nowMs: Long): Entry? {
        val e = slots[videoId] ?: return null
        if (nowMs - e.cachedAtMs >= ttlMs) {
            slots.remove(videoId)
            return null
        }
        slots.remove(videoId)
        return e
    }

    @Synchronized
    fun clear() {
        slots.clear()
    }
}
