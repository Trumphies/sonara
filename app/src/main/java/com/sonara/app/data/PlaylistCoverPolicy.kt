package com.sonara.app.data

object PlaylistCoverPolicy {
    const val MAX_DIMENSION_PX = 1024
    const val JPEG_QUALITY = 85
    const val DIR_NAME = "playlist_covers"
    const val STAGING_PREFIX = "playlist_cover_staging_"
    const val STAGING_SUFFIX = ".jpg"

    fun sanitizeId(id: String): String {
        val clean = id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(64)
        return clean.ifEmpty { "cover" }
    }

    fun fileNameFor(playlistId: String): String = sanitizeId(playlistId) + ".jpg"
}
