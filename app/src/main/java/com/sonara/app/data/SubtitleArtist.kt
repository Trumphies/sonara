package com.sonara.app.data


val SUBTITLE_TYPE_LABELS: Set<String> = setOf(
    "song", "video", "music video", "lagu", "album", "single", "ep",
    "artist", "playlist", "podcast", "episode",
)

private val DURATION_PART = Regex("""\d{1,2}[:.]\d{2}(:\d{2})?""")
private val YEAR_PART = Regex("""\d{4}""")
private val DATE_PART = Regex(
    """(\d{1,2}\s+(jan|feb|mar|apr|mei|may|jun|jul|agu|aug|sep|okt|oct|nov|des|dec)(\s+\d{4})?""" +
        """|(jan|feb|mar|apr|mei|may|jun|jul|agu|aug|sep|okt|oct|nov|des|dec)\s+\d{1,2}(,?\s+\d{4})?)""",
    RegexOption.IGNORE_CASE,
)

fun isNonArtistSubtitlePart(part: String): Boolean {
    val t = part.trim()
    if (t.isEmpty()) return true
    val lower = t.lowercase()
    if (lower in SUBTITLE_TYPE_LABELS) return true
    if (lower == "explicit") return true
    if (DURATION_PART.matches(t)) return true
    if (YEAR_PART.matches(t)) return true
    if (DATE_PART.matches(t)) return true
    return false
}

fun extractArtistFromSubtitle(subtitle: String): String {
    for (part in subtitle.split(" • ")) {
        if (!isNonArtistSubtitlePart(part)) return part.trim()
    }
    return ""
}

fun displayArtist(artist: String): String {
    val t = artist.trim()
    if (t.isEmpty()) return ""
    if (t.lowercase() in SUBTITLE_TYPE_LABELS) return ""
    return t
}

fun isUsableArtist(artist: String): Boolean = displayArtist(artist).isNotEmpty()
