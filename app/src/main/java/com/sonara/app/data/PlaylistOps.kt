package com.sonara.app.data


enum class PlaylistNameProblem { BLANK, DUPLICATE }

fun validatePlaylistName(rawName: String, otherNames: List<String>): PlaylistNameProblem? {
    val name = rawName.trim()
    if (name.isEmpty()) return PlaylistNameProblem.BLANK
    if (otherNames.any { it.trim().equals(name, ignoreCase = true) }) {
        return PlaylistNameProblem.DUPLICATE
    }
    return null
}

fun moveTrackIds(ids: List<String>, from: Int, to: Int): List<String> {
    if (from !in ids.indices || to !in ids.indices) return ids
    if (from == to) return ids
    val mutable = ids.toMutableList()
    val item = mutable.removeAt(from)
    mutable.add(to, item)
    return mutable
}

fun renamePlaylistIn(list: List<Playlist>, id: String, newName: String): List<Playlist> =
    list.map { if (it.id == id) it.copy(name = newName.trim()) else it }

fun deletePlaylistFrom(list: List<Playlist>, id: String): List<Playlist> =
    list.filter { it.id != id }
