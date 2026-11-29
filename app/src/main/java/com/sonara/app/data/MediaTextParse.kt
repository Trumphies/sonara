package com.sonara.app.data


data class CountInfo(val count: Long, val kind: String)

fun parseDurationText(s: String): Long? {
    val t = s.trim()
    val normalized = if (t.matches(Regex("\\d{1,2}\\.\\d{2}"))) t.replace(".", ":") else t
    if (!normalized.matches(Regex("\\d{1,2}:\\d{2}(:\\d{2})?"))) return null
    val parts = normalized.split(":").mapNotNull { it.toLongOrNull() }
    return when (parts.size) {
        2 -> (parts[0] * 60 + parts[1]) * 1000
        3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000
        else -> null
    }
}

private val COUNT_RE = Regex("(\\d+(?:[.,]\\d+)?)\\s*(rb|jt|K|M|B)\\b")

fun parseCountFromSubtitle(parts: List<String>): CountInfo {
    for (part in parts) {
        val lower = part.lowercase()
        val kind = when {
            lower.contains("pemutaran") || lower.contains("plays") -> "plays"
            lower.contains("ditonton") || lower.contains("views") -> "views"
            else -> continue
        }
        val m = COUNT_RE.find(part) ?: continue
        val number = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: continue
        val multiplier = when (m.groupValues[2]) {
            "rb", "K" -> 1_000L
            "jt", "M" -> 1_000_000L
            "B" -> 1_000_000_000L
            else -> 1L
        }
        return CountInfo((number * multiplier).toLong(), kind)
    }
    return CountInfo(0L, "")
}

fun parseYearFromSubtitle(parts: List<String>): Int {
    val yearRe = Regex("^(19|20)\\d{2}$")
    for (part in parts) {
        val t = part.trim()
        if (yearRe.matches(t)) return t.toInt()
    }
    return 0
}

fun formatPlayCount(count: Long, kind: String): String {
    val num = when {
        count >= 1_000_000_000L -> {
            val v = count / 1_000_000_000.0
            (if (v == v.toLong().toDouble()) "${v.toLong()}" else "%.1f".format(v)) + "B"
        }
        count >= 1_000_000L -> {
            val v = count / 1_000_000.0
            (if (v == v.toLong().toDouble()) "${v.toLong()}" else "%.1f".format(v)) + "M"
        }
        count >= 1_000L -> "${count / 1_000L}K"
        else -> "$count"
    }
    return if (kind.isNotBlank()) "$num $kind" else num
}
