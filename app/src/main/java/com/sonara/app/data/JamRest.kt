package com.sonara.app.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.util.concurrent.TimeUnit

class JamRest(
    private val http: OkHttpClient,
    private val sseHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build(),
    private val baseUrl: String = DEFAULT_BASE_URL,
) {
    class JamRestException(message: String, val code: Int = -1) : Exception(message)

    class SseStalledException : Exception("SSE stream stalled (no data within read timeout)")

    data class SseEvent(val kind: String, val path: String, val data: Any?)

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun authSuffix(idToken: String): String =
        "?auth=" + java.net.URLEncoder.encode(idToken, Charsets.UTF_8.name())

    private fun sessionUrl(code: String, idToken: String, suffix: String = ""): String =
        "$baseUrl/jam/$code$suffix.json" + authSuffix(idToken)

    private fun nodeUrl(path: String, idToken: String): String =
        "$baseUrl/$path.json" + authSuffix(idToken)

    private fun executeText(request: Request): Pair<Int, String> {
        val resp = http.newCall(request).execute()
        val text = resp.body?.string().orEmpty()
        resp.close()
        return resp.code to text
    }

    fun getSessionJson(code: String, idToken: String): JSONObject? {
        val (status, text) = executeText(
            Request.Builder().url(sessionUrl(code, idToken)).get().build(),
        )
        if (status == 401 || status == 403) throw JamRestException("Unauthorized", status)
        if (!isOk(status)) throw JamRestException("HTTP $status while reading the session", status)
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed == "null") return null
        return JSONObject(trimmed)
    }

    fun putSession(code: String, body: JSONObject, idToken: String) {
        val (status, text) = executeText(
            Request.Builder().url(sessionUrl(code, idToken))
                .put(body.toString().toRequestBody(jsonMedia)).build(),
        )
        if (status == 401 || status == 403) throw JamRestException("Unauthorized", status)
        if (!isOk(status)) throw JamRestException("HTTP $status while creating the session", status)
    }

    fun patchNode(path: String, body: JSONObject, idToken: String) {
        val (status, _) = executeText(
            Request.Builder().url(nodeUrl(path, idToken))
                .patch(body.toString().toRequestBody(jsonMedia)).build(),
        )
        if (status == 401 || status == 403) throw JamRestException("Unauthorized", status)
        if (!isOk(status)) throw JamRestException("HTTP $status while writing $path", status)
    }

    fun deleteNode(path: String, idToken: String) {
        val (status, _) = executeText(
            Request.Builder().url(nodeUrl(path, idToken)).delete().build(),
        )
        if (status == 401 || status == 403) throw JamRestException("Unauthorized", status)
        if (!isOk(status) && status != 404) {
            throw JamRestException("HTTP $status while deleting $path", status)
        }
    }

    fun postQueueItem(code: String, item: JSONObject, idToken: String): String {
        val (status, text) = executeText(
            Request.Builder().url(sessionUrl(code, idToken, "/queue"))
                .post(item.toString().toRequestBody(jsonMedia)).build(),
        )
        if (status == 401 || status == 403) throw JamRestException("Unauthorized", status)
        if (!isOk(status)) throw JamRestException("HTTP $status while adding to the queue", status)
        return runCatching { JSONObject(text).optString("name") }.getOrDefault("")
    }

    fun postChildItem(code: String, child: String, item: JSONObject, idToken: String): String {
        val (status, text) = executeText(
            Request.Builder().url(sessionUrl(code, idToken, "/$child"))
                .post(item.toString().toRequestBody(jsonMedia)).build(),
        )
        if (status == 401 || status == 403) throw JamRestException("Unauthorized", status)
        if (!isOk(status)) throw JamRestException("HTTP $status while writing $child", status)
        return runCatching { JSONObject(text).optString("name") }.getOrDefault("")
    }

    fun getServerTimeOffset(idToken: String): Long {
        return try {
            val (status, text) = executeText(
                Request.Builder()
                    .url("$baseUrl/.info/serverTimeOffset.json" + authSuffix(idToken))
                    .get().build(),
            )
            if (!isOk(status)) return 0L
            val trimmed = text.trim()
            trimmed.toLongOrNull()
                ?: runCatching { JSONObject(trimmed).optLong("serverTimeOffset", 0L) }
                    .getOrDefault(0L)
        } catch (_: Exception) {
            0L
        }
    }


    @Volatile
    private var activeSseCall: okhttp3.Call? = null

    fun cancelStream() {
        try {
            activeSseCall?.cancel()
        } catch (_: Exception) {
        }
        activeSseCall = null
    }

    fun streamSession(
        code: String,
        idToken: String,
        onConnected: () -> Unit = {},
        onEvent: (SseEvent) -> Unit,
    ) {
        val request = Request.Builder()
            .url(sessionUrl(code, idToken))
            .header("Accept", "text/event-stream")
            .get()
            .build()
        val call = sseHttp.newCall(request)
        activeSseCall = call
        val resp = try {
            call.execute()
        } catch (e: IOException) {
            if (call.isCanceled()) return
            throw JamRestException("Stream connection failed: ${e.message}")
        }
        if (!resp.isSuccessful) {
            val text = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
            resp.close()
            if (resp.code == 401 || resp.code == 403) {
                throw JamRestException("Unauthorized", resp.code)
            }
            throw JamRestException("HTTP ${resp.code} while opening the stream", resp.code)
        }
        onConnected()
        val source = resp.body?.source()
            ?: run { resp.close(); throw JamRestException("Empty stream body") }
        try {
            var eventKind = ""
            val dataLines = StringBuilder()
            while (true) {
                val line = try {
                    source.readUtf8Line()
                } catch (e: java.net.SocketTimeoutException) {
                    if (call.isCanceled()) return
                    throw SseStalledException()
                } catch (e: IOException) {
                    if (call.isCanceled()) return
                    throw JamRestException("Stream read failed: ${e.message}")
                } ?: break 
                if (line.isEmpty()) {
                    if (eventKind.isNotEmpty() || dataLines.isNotEmpty()) {
                        dispatchSse(eventKind, dataLines.toString(), onEvent)
                    }
                    eventKind = ""
                    dataLines.clear()
                    continue
                }
                when {
                    line.startsWith("event:") -> eventKind = line.removePrefix("event:").trim()
                    line.startsWith("data:") -> {
                        if (dataLines.isNotEmpty()) dataLines.append('\n')
                        dataLines.append(line.removePrefix("data:").trim())
                    }
                    line.startsWith(":") -> Unit 
                    else -> Unit
                }
            }
        } finally {
            runCatching { resp.close() }
            if (activeSseCall === call) activeSseCall = null
        }
    }

    private fun dispatchSse(kind: String, dataText: String, onEvent: (SseEvent) -> Unit) {
        val event = parseSseEvent(kind, dataText) ?: return
        onEvent(event)
    }

    internal fun parseSseEvent(kind: String, dataText: String): SseEvent? {
        return when (kind) {
            "keep-alive" -> null
            "cancel" -> throw JamRestException("Stream cancelled by the server")
            "auth_revoked" -> throw JamRestException("Unauthorized", 401)
            "put", "patch" -> {
                if (dataText.isBlank()) return null
                val parsed: Any? = try {
                    JSONTokener(dataText).nextValue()
                } catch (_: Exception) {
                    return null
                }
                if (parsed !is JSONObject) return null
                val path = parsed.optString("path", "/")
                val data = if (parsed.isNull("data")) null else parsed.opt("data")
                SseEvent(kind, path, data)
            }
            else -> null
        }
    }

    private fun isOk(status: Int): Boolean = status in 200..299

    companion object {
        const val DEFAULT_BASE_URL: String =
            "https://mixtune-9f676-default-rtdb.asia-southeast1.firebasedatabase.app"
    }
}
