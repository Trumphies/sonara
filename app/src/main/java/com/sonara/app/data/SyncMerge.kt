package com.sonara.app.data

fun shouldDropOnPull(
    metaTs: Long,
    lastSyncMs: Long,
    presentInCloud: Boolean,
    tombstoned: Boolean,
): Boolean {
    if (lastSyncMs <= 0) return false
    if (presentInCloud || tombstoned) return false
    if (metaTs <= 0) return false
    return metaTs <= lastSyncMs
}
