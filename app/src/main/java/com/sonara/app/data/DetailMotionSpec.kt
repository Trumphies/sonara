package com.sonara.app.data

object DetailMotionSpec {
    fun morphMs(theme: AppThemeId): Int =
        paletteFor(theme, AppThemeMode.LIGHT).morphMs

    fun tabSlideMs(theme: AppThemeId): Int =
        paletteFor(theme, AppThemeMode.LIGHT).tabSlideMs

    fun panelFadeMs(theme: AppThemeId): Int =
        paletteFor(theme, AppThemeMode.LIGHT).panelFadeMs

    fun panelExitMs(theme: AppThemeId): Int =
        paletteFor(theme, AppThemeMode.LIGHT).panelExitMs

    fun tintMs(theme: AppThemeId): Int =
        paletteFor(theme, AppThemeMode.LIGHT).tintMs

    fun waveAmpMs(theme: AppThemeId): Int =
        paletteFor(theme, AppThemeMode.LIGHT).waveAmpMs

    fun motionEasing(theme: AppThemeId): AppMotionEasing =
        paletteFor(theme, AppThemeMode.LIGHT).motionEasing

    const val MORPH_MS = 150

    const val TINT_MS = 200

    const val TAB_SLIDE_MS = 300

    const val PANEL_FADE_MS = 180

    const val PANEL_EXIT_MS = 120

    const val WAVE_AMP_MS = 450

    const val BREATHE_MS = 5200

    const val PRESS_TRANSPORT = 0.88f

    const val PRESS_PILL = 0.94f

    const val PRESS_TAB = 0.97f

    const val WAVE_AMP_PLAYING_DP = 6f

    const val WAVE_AMP_PAUSED_DP = 3f

    const val BREATHE_MIN = 1f

    const val BREATHE_MAX = 1.035f

    val FAST_OUT_SLOW_IN_BEZIER = floatArrayOf(0.4f, 0.0f, 0.2f, 1.0f)

    fun waveAmplitudeDp(playing: Boolean, reducedMotion: Boolean): Float =
        if (reducedMotion) WAVE_AMP_PLAYING_DP
        else if (playing) WAVE_AMP_PLAYING_DP else WAVE_AMP_PAUSED_DP

    fun tabIndicatorIndex(selected: Int, tabCount: Int): Int {
        if (tabCount <= 0) return 0
        return selected.coerceIn(0, tabCount - 1)
    }

    fun pressScale(pressed: Boolean, pressedScale: Float): Float =
        if (pressed) pressedScale.coerceIn(0.8f, 1f) else 1f

    fun breatheActive(playing: Boolean, reducedMotion: Boolean): Boolean =
        playing && !reducedMotion

    fun decorativeMotionAllowed(reducedMotion: Boolean): Boolean = !reducedMotion
}
