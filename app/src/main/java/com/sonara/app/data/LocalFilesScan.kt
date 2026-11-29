package com.sonara.app.data

import android.content.Context
import android.net.Uri

object LocalFilesScan {

    fun scanAll(
        context: Context,
        folders: List<LocalFolderEntry>,
        overrides: Map<String, LocalTagOverride>,
        preferredSources: Map<String, String>,
        hideMissing: Boolean,
    ): Pair<List<LocalTrackGroup>, List<LocalTrackGroup>> {
        val found = ArrayList<Track>()
        found += LocalMusic.scan(context)
        for (folder in folders) {
            val treeUri = runCatching { Uri.parse(folder.uriString) }.getOrNull()
                ?: continue
            found += SafFolderScanner.scanFolder(context, treeUri)
        }
        val withTags = LocalFilesPolicy.applyOverrides(found, overrides)
        val exists = HashMap<String, Boolean>()
        for (track in withTags) {
            if (track.id in exists) continue
            val uri = runCatching { Uri.parse(track.streamUrl) }.getOrNull()
            val result = if (uri == null) {
                null
            } else if (track.id.startsWith("saf:")) {
                SafFolderScanner.documentExists(context, uri)
            } else {
                SafFolderScanner.mediaStoreExists(context, uri)
            }
            exists[track.id] = result != false
        }
        val ordered = LinkedHashMap<String, MutableList<Track>>()
        for (track in withTags) {
            ordered.getOrPut(LocalFilesPolicy.groupKey(track)) { ArrayList() }.add(track)
        }
        val groups = ordered.entries.map { (key, copies) ->
            val wanted = preferredSources[key] ?: preferredSources[copies.first().id]
            val present = copies.filter { exists[it.id] == true }
            val effective = copies.firstOrNull { it.id == wanted && exists[it.id] == true }
                ?: present.firstOrNull()
                ?: copies.firstOrNull { it.id == wanted }
                ?: copies.first()
            LocalTrackGroup(
                key = key,
                copies = copies.toList(),
                effective = effective,
                missing = present.isEmpty(),
            )
        }
        val missing = groups.filter { it.missing }
        val shown = if (hideMissing) groups.filter { !it.missing } else groups
        return shown to missing
    }
}
