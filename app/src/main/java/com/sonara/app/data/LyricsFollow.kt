package com.sonara.app.data

object LyricsFollowState {

    const val HOLD_MS: Long = 3000L

    const val TOUCH_HOLD_CAP_MS: Long = 30_000L

    const val SEEK_JUMP_LINES: Int = 3

    fun isSeekJump(previousIndex: Int, newIndex: Int): Boolean =
        previousIndex >= 0 && newIndex >= 0 &&
            kotlin.math.abs(newIndex - previousIndex) > SEEK_JUMP_LINES

    fun shouldFollow(activeIndex: Int, nowMs: Long, holdUntilMs: Long): Boolean =
        activeIndex >= 0 && nowMs >= holdUntilMs

    fun holdUntilFrom(nowMs: Long): Long = nowMs + HOLD_MS

    fun viewportCenterInContentCoords(
        viewportHeightPx: Int,
        beforeContentPaddingPx: Int,
    ): Int = viewportHeightPx / 2 - beforeContentPaddingPx

    fun centerScrollOffset(
        viewportHeightPx: Int,
        itemHeightPx: Int,
        beforeContentPaddingPx: Int,
    ): Int =
        beforeContentPaddingPx + itemHeightPx / 2 - viewportHeightPx / 2

    fun isNearCenter(
        itemOffsetPx: Int,
        itemSizePx: Int,
        viewportHeightPx: Int,
        tolerancePx: Int,
        beforeContentPaddingPx: Int,
    ): Boolean {
        val itemCenter = itemOffsetPx + itemSizePx / 2
        val viewportCenter =
            viewportCenterInContentCoords(viewportHeightPx, beforeContentPaddingPx)
        return kotlin.math.abs(itemCenter - viewportCenter) <= tolerancePx
    }

    fun centerDistancePx(
        itemOffsetPx: Int,
        itemSizePx: Int,
        viewportHeightPx: Int,
        beforeContentPaddingPx: Int,
    ): Int = (itemOffsetPx + itemSizePx / 2) -
        viewportCenterInContentCoords(viewportHeightPx, beforeContentPaddingPx)

    const val FOLLOW_SCROLL_MIN_MS: Int = 300

    const val FOLLOW_SCROLL_MAX_MS: Int = 600

    fun followScrollDurationMs(distancePx: Int): Int =
        (FOLLOW_SCROLL_MIN_MS + kotlin.math.abs(distancePx) / 2)
            .coerceIn(FOLLOW_SCROLL_MIN_MS, FOLLOW_SCROLL_MAX_MS)

    const val FOLLOW_MAX_CORRECTIONS: Int = 2

    const val FOLLOW_VERIFY_DELAY_MS: Long = 50L
}
