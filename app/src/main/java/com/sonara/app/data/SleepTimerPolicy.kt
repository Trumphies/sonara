package com.sonara.app.data


val SLEEP_TIMER_CHOICES_MINUTES: List<Int> = listOf(0, 15, 30, 60)

fun sleepRemainingMinutes(endsAtMs: Long?, nowMs: Long): Int? {
    if (endsAtMs == null) return null
    val remainingMs = endsAtMs - nowMs
    if (remainingMs <= 0L) return null
    return ((remainingMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
}

fun sleepRemainingLabel(endsAtMs: Long?, nowMs: Long): String? {
    val minutes = sleepRemainingMinutes(endsAtMs, nowMs) ?: return null
    return "${minutes}m"
}
