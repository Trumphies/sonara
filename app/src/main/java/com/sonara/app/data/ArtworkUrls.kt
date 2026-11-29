package com.sonara.app.data

data class ThumbCandidate(val width: Int, val url: String)

fun pickLargestThumbUrl(candidates: List<ThumbCandidate>): String? {
    var bestWidth = 0
    var bestUrl: String? = null
    var lastUrl: String? = null
    for (c in candidates) {
        val url = c.url.trim()
        if (url.isEmpty()) continue
        lastUrl = url
        if (c.width > bestWidth) {
            bestWidth = c.width
            bestUrl = url
        } else if (c.width == bestWidth && c.width > 0) {
            bestUrl = url
        }
    }
    return bestUrl ?: lastUrl
}

private val SIZE_PARAM = Regex("=w(\\d+)-h(\\d+)")

const val THUMB_UPGRADE_PX = 544

fun upgradeThumbUrl(url: String): String {
    if (!url.contains("googleusercontent.com/")) return url
    val m = SIZE_PARAM.find(url) ?: return url
    val w = m.groupValues[1].toIntOrNull() ?: return url
    val h = m.groupValues[2].toIntOrNull() ?: return url
    if (w <= 0 || w != h || w >= THUMB_UPGRADE_PX) return url
    return url.replaceRange(m.range, "=w$THUMB_UPGRADE_PX-h$THUMB_UPGRADE_PX")
}

fun selectArtworkUrl(candidates: List<ThumbCandidate>): String? {
    val picked = pickLargestThumbUrl(candidates) ?: return null
    return upgradeThumbUrl(picked)
}
