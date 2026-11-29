package com.sonara.app.data

enum class SearchSort { BEST_MATCH, MOST_PLAYED, NEWEST }

fun sortSearchTracks(tracks: List<Track>, sort: SearchSort): List<Track> {
    return when (sort) {
        SearchSort.BEST_MATCH -> tracks
        SearchSort.MOST_PLAYED -> tracks.sortedWith(
            compareByDescending<Track> { it.playCount > 0 }
                .thenByDescending { it.playCount },
        )
        SearchSort.NEWEST -> tracks.sortedWith(
            compareByDescending<Track> { it.year > 0 }
                .thenByDescending { it.year },
        )
    }
}
