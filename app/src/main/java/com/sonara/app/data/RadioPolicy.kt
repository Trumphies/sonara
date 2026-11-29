package com.sonara.app.data


const val RADIO_FETCH_CAP = 25

const val RADIO_REFILL_THRESHOLD = 3

fun filterRadioItems(
    items: List<RadioItem>,
    seedVideoId: String,
    dislikedTrackIds: Set<String>,
    hiddenArtistKeys: Set<String> = emptySet(),
    hiddenTrackIds: Set<String> = emptySet(),
): List<RadioItem> {
    val seen = HashSet<String>()
    val out = ArrayList<RadioItem>()
    for (item in items) {
        if (item.videoId == seedVideoId) continue
        if (dislikedTrackIds.contains("ytm:${item.videoId}")) continue
        if (hiddenTrackIds.contains("ytm:${item.videoId}")) continue
        if (isArtistHidden(hiddenArtistKeys, item.artist)) continue
        if (!seen.add(item.videoId)) continue
        out.add(item)
        if (out.size >= RADIO_FETCH_CAP) break
    }
    return out
}

fun needsRadioRefill(remaining: Int, refillInFlight: Boolean): Boolean =
    !refillInFlight && remaining <= RADIO_REFILL_THRESHOLD
