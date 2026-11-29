package com.sonara.app.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore

object SafFolderScanner {
    private const val MAX_DEPTH = 6

    private val PROJECTION = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
    )

    fun scanFolder(context: Context, treeUri: Uri): List<Track> {
        val out = ArrayList<Track>()
        try {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            scanChildren(context, treeUri, rootUri, depth = 0, out)
        } catch (_: Exception) {
        }
        return out
    }

    private fun scanChildren(
        context: Context,
        treeUri: Uri,
        parentUri: Uri,
        depth: Int,
        out: MutableList<Track>,
    ) {
        if (depth > MAX_DEPTH || out.size >= LocalFilesPolicy.MAX_SAF_FILES) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            DocumentsContract.getDocumentId(parentUri),
        )
        try {
            context.contentResolver.query(childrenUri, PROJECTION, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    if (out.size >= LocalFilesPolicy.MAX_SAF_FILES) return
                    val docId = cursor.getString(idCol) ?: continue
                    val name = cursor.getString(nameCol) ?: continue
                    val mime = cursor.getString(mimeCol) ?: ""
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    when {
                        LocalFilesPolicy.isDirectory(name, mime) -> {
                            scanChildren(context, treeUri, docUri, depth + 1, out)
                        }
                        LocalFilesPolicy.isAudioFile(name, mime) -> {
                            out.add(
                                Track(
                                    id = "saf:$docUri",
                                    title = name.substringBeforeLast('.'),
                                    artist = "Unknown artist",
                                    album = "",
                                    source = Source.LOCAL,
                                    engine = Engine.EXOPLAYER,
                                    durationMs = readDuration(context, docUri),
                                    streamUrl = docUri.toString(),
                                ),
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun readDuration(context: Context, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    fun mediaStoreExists(context: Context, contentUri: Uri): Boolean? {
        return try {
            context.contentResolver.query(
                contentUri, arrayOf(MediaStore.Audio.Media._ID), null, null, null,
            )?.use { cursor -> cursor.moveToFirst() }
        } catch (_: Exception) {
            null
        }
    }

    fun documentExists(context: Context, docUri: Uri): Boolean? {
        return try {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null, null, null,
            )?.use { cursor -> cursor.moveToFirst() }
        } catch (_: Exception) {
            null
        }
    }
}
