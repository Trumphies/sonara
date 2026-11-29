package com.sonara.app.data

object PlaybackSpeedPolicy {

    val SPEED_CHOICES: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

    const val DEFAULT_RATE: Float = 1.0f

    const val MIN_RATE: Float = 0.5f
    const val MAX_RATE: Float = 2.0f

    fun formatSpeed(rate: Float): String {
        val r = coerceRate(rate)
        val text = if (r == r.toInt().toFloat() || (r * 2) == (r * 2).toInt().toFloat()) {
            "%.1f".format(r)
        } else {
            "%.2f".format(r)
        }
        return "${text}×"
    }

    fun coerceRate(rate: Float): Float = rate.coerceIn(MIN_RATE, MAX_RATE)

    fun isLongForm(durationMs: Long): Boolean = durationMs >= RESUME_MIN_DURATION_MS

    fun effectiveStartRate(
        jamActive: Boolean,
        perEpisodeRate: Float?,
        defaultRate: Float,
    ): Float {
        if (jamActive) return DEFAULT_RATE
        if (perEpisodeRate != null) return coerceRate(perEpisodeRate)
        return coerceRate(defaultRate)
    }
}
