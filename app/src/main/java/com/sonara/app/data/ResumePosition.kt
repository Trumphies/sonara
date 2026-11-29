package com.sonara.app.data


const val RESUME_MIN_DURATION_MS: Long = 600_000L

const val RESUME_MIN_POSITION_MS: Long = 10_000L

const val RESUME_END_MARGIN_MS: Long = 15_000L

const val RESUME_SAVE_INTERVAL_MS: Long = 5_000L

fun resumePositionFor(savedMs: Long?, durationMs: Long): Long? {
    if (savedMs == null || savedMs <= 0L) return null
    if (durationMs < RESUME_MIN_DURATION_MS) return null
    if (savedMs <= RESUME_MIN_POSITION_MS) return null
    if (savedMs >= durationMs - RESUME_END_MARGIN_MS) return null
    return savedMs
}

fun positionToStore(positionMs: Long, durationMs: Long): Long? {
    if (durationMs < RESUME_MIN_DURATION_MS) return null
    if (positionMs <= RESUME_MIN_POSITION_MS) return null
    if (positionMs >= durationMs - RESUME_END_MARGIN_MS) return null
    return positionMs
}
