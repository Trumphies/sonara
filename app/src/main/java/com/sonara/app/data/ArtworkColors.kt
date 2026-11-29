package com.sonara.app.data


fun relativeLuminance(argb: Int): Double {
    fun lin(channel: Int): Double {
        val s = channel / 255.0
        return if (s <= 0.04045) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * lin((argb shr 16) and 0xFF) +
        0.7152 * lin((argb shr 8) and 0xFF) +
        0.0722 * lin(argb and 0xFF)
}

fun contrastRatio(argb1: Int, argb2: Int): Double {
    val l1 = relativeLuminance(argb1)
    val l2 = relativeLuminance(argb2)
    val hi = maxOf(l1, l2)
    val lo = minOf(l1, l2)
    return (hi + 0.05) / (lo + 0.05)
}

private fun scaleRgb(argb: Int, factor: Double): Int {
    val a = (argb ushr 24) and 0xFF
    fun scale(channel: Int): Int =
        (channel * factor).toInt().coerceIn(0, 255)
    return (a shl 24) or
        (scale((argb shr 16) and 0xFF) shl 16) or
        (scale((argb shr 8) and 0xFF) shl 8) or
        scale(argb and 0xFF)
}

fun derivePanelColor(avgArgb: Int, maxLuminance: Double = 0.055): Int {
    var c = avgArgb or (0xFF shl 24)
    var guard = 0
    while (relativeLuminance(c) > maxLuminance && guard < 40) {
        c = scaleRgb(c, 0.9)
        guard++
    }
    return c
}

fun deriveMiniHeaderColor(panelArgb: Int, maxLuminance: Double = 0.09): Int {
    fun mix(channel: Int): Int =
        (channel + (255 - channel) * 0.16).toInt().coerceIn(0, 255)
    val a = (panelArgb ushr 24) and 0xFF
    var c = (a shl 24) or
        (mix((panelArgb shr 16) and 0xFF) shl 16) or
        (mix((panelArgb shr 8) and 0xFF) shl 8) or
        mix(panelArgb and 0xFF)
    var guard = 0
    while (relativeLuminance(c) > maxLuminance && guard < 40) {
        c = scaleRgb(c, 0.9)
        guard++
    }
    return c
}

fun deriveCardTint(avgArgb: Int): Int {
    val fallback = 0xFF4A6B84.toInt()
    var c = avgArgb or (0xFF shl 24)
    var guard = 0
    while (relativeLuminance(c) > 0.15 && guard < 40) {
        c = scaleRgb(c, 0.85)
        guard++
    }
    return if (contrastRatio(0xFFFFFFFF.toInt(), c) >= 3.0 &&
        contrastRatio(0xFFFFB59A.toInt(), c) >= 3.0
    ) {
        c
    } else {
        fallback
    }
}
