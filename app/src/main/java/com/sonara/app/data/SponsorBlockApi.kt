package com.sonara.app.data

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class SponsorBlockApi(
    private val http: OkHttpClient = defaultClient(),
) {
    companion object {
        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    fun fetchSegments(videoId: String): List<SponsorSegment> {
        if (videoId.isBlank()) return emptyList()
        return try {
            val params = SPONSORBLOCK_CATEGORIES.joinToString("&") { "category=$it" }
            val url = "https://sponsor.ajay.app/api/skipSegments?videoID=$videoId&$params"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "SONARA/1.0")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val text = resp.body?.string() ?: return emptyList()
                parseSegments(text)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
