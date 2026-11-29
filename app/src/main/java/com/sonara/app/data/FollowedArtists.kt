package com.sonara.app.data


data class FollowedArtist(
    val key: String,
    val name: String,
    val browseId: String?,
    val followedAtMs: Long,
)

fun followKey(name: String, browseId: String?): String =
    if (!browseId.isNullOrBlank()) "uc:${browseId.trim()}"
    else "name:${name.trim().lowercase()}"

const val FOLLOWED_CACHE_TTL_MS: Long = 3_600_000L

const val FOLLOWED_REFRESH_MAX_ARTISTS: Int = 5

const val FOLLOWED_SHELF_MAX_ITEMS: Int = 10

fun followedCacheStale(fetchedAtMs: Long?, nowMs: Long): Boolean {
    if (fetchedAtMs == null || fetchedAtMs <= 0L) return true
    return nowMs - fetchedAtMs >= FOLLOWED_CACHE_TTL_MS
}

fun followedCacheEntryFor(
    tracks: List<Track>,
    nowMs: Long,
): Pair<Long, List<Track>>? =
    if (tracks.isEmpty()) null else nowMs to tracks

fun mergeFollowedReleases(
    perArtist: List<List<Track>>,
    limit: Int = FOLLOWED_SHELF_MAX_ITEMS,
): List<Track> {
    val out = ArrayList<Track>(limit)
    val seen = HashSet<String>()
    var index = 0
    var progressed: Boolean
    do {
        progressed = false
        for (list in perArtist) {
            if (out.size >= limit) break
            if (index < list.size) {
                progressed = true
                val t = list[index]
                if (seen.add(t.id)) out.add(t)
            }
        }
        index++
    } while (progressed && out.size < limit)
    return out
}
