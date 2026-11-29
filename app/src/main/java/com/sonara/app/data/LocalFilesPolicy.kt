package com.sonara.app.data

import org.json.JSONObject

data class LocalTagOverride(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
) {
    fun isEmpty(): Boolean = title.isBlank() && artist.isBlank() && album.isBlank()
}

data class LocalFolderEntry(
    val uriString: String,
    val displayName: String,
)

data class LocalTrackGroup(
    val key: String,
    val copies: List<Track>,
    val effective: Track,
    val missing: Boolean,
)
data class LocalGroup(
    val copies: List<Track>,
    val effectiveTrack: Track,
)

data class LocalEntry(
    val track: Track,
    val copies: List<Track>,
    val missing: Boolean,
)

object LocalFilesPolicy {
    const val MAX_SAF_FILES = 2000
    const val MAX_FOLDERS = 8

    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "flac", "ogg", "oga", "opus", "m4a", "aac", "wav", "wma", "aiff", "aif",
    )

    const val DIRECTORY_MIME = "vnd.android.document/directory"

    fun applyOverrides(
        tracks: List<Track>,
        overrides: Map<String, LocalTagOverride>,
    ): List<Track> = tracks.map { track ->
        val ov = overrides[track.id] ?: return@map track
        track.copy(
            title = ov.title.ifBlank { track.title },
            artist = ov.artist.ifBlank { track.artist },
            album = ov.album.ifBlank { track.album },
        )
    }

    fun overridesToJson(overrides: Map<String, LocalTagOverride>): String {
        val root = JSONObject()
        for ((id, ov) in overrides) {
            if (ov.isEmpty()) continue
            val obj = JSONObject()
            obj.put("t", ov.title)
            obj.put("a", ov.artist)
            obj.put("al", ov.album)
            root.put(id, obj)
        }
        return root.toString()
    }

    fun overridesFromJson(raw: String?): Map<String, LocalTagOverride> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val root = JSONObject(raw)
            val out = LinkedHashMap<String, LocalTagOverride>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val obj = root.optJSONObject(id) ?: continue
                val ov = LocalTagOverride(
                    title = obj.optString("t", ""),
                    artist = obj.optString("a", ""),
                    album = obj.optString("al", ""),
                )
                if (!ov.isEmpty()) out[id] = ov
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun groupKey(track: Track): String {
        fun norm(s: String): String = s.lowercase().trim().split(Regex("\\s+")).joinToString(" ")
        return norm(track.title) + "\u0001" + norm(track.artist) + "\u0001" + track.durationMs.toString()
    }

    fun groupDuplicates(
        tracks: List<Track>,
        preferred: Map<String, String> = emptyMap(),
    ): List<LocalGroup> {
        val ordered = LinkedHashMap<String, MutableList<Track>>()
        for (track in tracks) {
            ordered.getOrPut(groupKey(track)) { ArrayList() }.add(track)
        }
        return ordered.values.map { copies ->
            val key = groupKey(copies.first())
            val wanted = preferred[key] ?: preferred[copies.first().id]
            val effective = copies.firstOrNull { it.id == wanted } ?: copies.first()
            LocalGroup(copies = copies.toList(), effectiveTrack = effective)
        }
    }

    fun markMissing(
        tracks: List<Track>,
        missingIds: Set<String>,
    ): List<LocalEntry> {
        val groups = groupDuplicates(tracks)
        val copiesById = HashMap<String, List<Track>>()
        for (group in groups) {
            for (copy in group.copies) copiesById[copy.id] = group.copies
        }
        return tracks.map { track ->
            LocalEntry(
                track = track,
                copies = copiesById[track.id].orEmpty(),
                missing = track.id in missingIds,
            )
        }
    }

    fun isAudioFile(displayName: String, mimeType: String): Boolean {
        if (mimeType.startsWith("audio/")) return true
        val ext = displayName.substringAfterLast('.', "").lowercase()
        return ext in AUDIO_EXTENSIONS
    }

    fun isDirectory(displayName: String, mimeType: String): Boolean =
        mimeType == DIRECTORY_MIME

    fun normalizeFolderUris(uris: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        for (uri in uris) {
            val trimmed = uri.trim()
            if (trimmed.isNotEmpty()) seen.add(trimmed)
            if (seen.size >= MAX_FOLDERS) break
        }
        return seen.toList()
    }

    fun folderDisplayName(uriString: String): String {
        val decoded = runCatching {
            java.net.URLDecoder.decode(uriString, "UTF-8")
        }.getOrDefault(uriString)
        val docId = decoded.substringAfter("/tree/", "")
        val name = docId.substringAfterLast(':').substringAfterLast('/')
        return name.takeIf { it.isNotBlank() } ?: "Folder"
    }

    fun copyLabel(track: Track): String {
        if (track.id.startsWith("saf:")) {
            val decoded = runCatching {
                java.net.URLDecoder.decode(track.id.removePrefix("saf:"), "UTF-8")
            }.getOrDefault(track.id)
            val docId = decoded.substringAfter("/document/", "")
            val name = docId.substringAfterLast('/').substringAfterLast(':')
            return if (name.isNotBlank()) "Folder file: $name" else "Folder file"
        }
        return "Media library"
    }

    fun preferredSourcesToJson(preferred: Map<String, String>): String {
        val root = JSONObject()
        for ((k, v) in preferred) root.put(k, v)
        return root.toString()
    }

    fun preferredSourcesFromJson(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val root = JSONObject(raw)
            val out = LinkedHashMap<String, String>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = root.optString(k, "")
                if (v.isNotEmpty()) out[k] = v
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }
}
