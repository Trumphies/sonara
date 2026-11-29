package com.sonara.app.data

import org.json.JSONArray

data class SponsorSegment(
    val startSec: Double,
    val endSec: Double,
    val category: String,
)

val SPONSORBLOCK_CATEGORIES: Set<String> = setOf(
    "sponsor", "intro", "outro", "selfpromo", "music_offtopic", "interaction",
)

fun parseSegments(body: String): List<SponsorSegment> {
    if (body.isBlank()) return emptyList()
    return try {
        val arr = JSONArray(body)
        val out = ArrayList<SponsorSegment>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val category = o.optString("category", "")
            if (category !in SPONSORBLOCK_CATEGORIES) continue
            val seg = o.optJSONArray("segment") ?: continue
            if (seg.length() < 2) continue
            val start = seg.optDouble(0, Double.NaN)
            val end = seg.optDouble(1, Double.NaN)
            if (start.isNaN() || end.isNaN() || end <= start || start < 0) continue
            out.add(SponsorSegment(start, end, category))
        }
        out.sortedBy { it.startSec }
    } catch (_: Exception) {
        emptyList()
    }
}

fun decideSkip(positionSec: Double, segments: List<SponsorSegment>): Double? {
    var target: Double? = null
    for (seg in segments) {
        if (positionSec >= seg.startSec && positionSec < seg.endSec) {
            if (target == null || seg.endSec > target) target = seg.endSec
        }
    }
    return target
}
