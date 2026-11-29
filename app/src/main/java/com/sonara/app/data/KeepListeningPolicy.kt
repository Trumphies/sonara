package com.sonara.app.data


data class ResumeSnapshot(
    val trackId: String,
    val videoId: String?,
    val title: String,
    val artist: String,
    val showTitle: String?,
    val imageUrl: String?,
    val durationMs: Long,
    val savedAtMs: Long,
    val positionMs: Long,
    val showBrowseId: String = "",
)

object KeepListeningPolicy {

    const val MAX_SNAPSHOTS: Int = 20

    const val SHELF_LIMIT: Int = 10

    fun keepListeningList(
        snapshots: List<ResumeSnapshot>,
        playedIds: Set<String>,
        limit: Int = SHELF_LIMIT,
    ): List<ResumeSnapshot> {
        return snapshots
            .filter { it.trackId !in playedIds && it.positionMs > 0L }
            .sortedByDescending { it.savedAtMs }
            .take(limit)
    }

    fun remainingMs(snapshot: ResumeSnapshot): Long =
        (snapshot.durationMs - snapshot.positionMs).coerceAtLeast(0L)
}
