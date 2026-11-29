package com.sonara.app.data

import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class FirebaseRest(
    private val http: OkHttpClient,
    private val apiKey: String,
    private val projectId: String,
    private val identityBaseUrl: String = "https://identitytoolkit.googleapis.com",
    private val secureTokenBaseUrl: String = "https://securetoken.googleapis.com",
    private val firestoreBaseUrl: String = "https://firestore.googleapis.com",
) {
    class FirebaseException(message: String) : Exception(message)

    class RefreshTokenInvalid(message: String) : Exception(message)

    class RefreshTransient(message: String, cause: Throwable? = null) : Exception(message, cause)

    data class FirebaseSession(
        val uid: String,
        val email: String,
        val displayName: String,
        val photoUrl: String,
        val idToken: String,
        val refreshToken: String,
        val expiresInSec: Long,
    )

    data class RawDocument(val name: String, val fields: JSONObject) {
        val docId: String get() = name.substringAfterLast("/")
    }

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun postJson(url: String, body: JSONObject, bearer: String? = null): JSONObject {
        val reqBuilder = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody(jsonMedia))
        if (bearer != null) reqBuilder.header("Authorization", "Bearer $bearer")
        val resp = http.newCall(reqBuilder.build()).execute()
        val text = resp.body?.string().orEmpty()
        resp.close()
        if (!resp.isSuccessful) throw FirebaseException("HTTP ${resp.code}: ${text.take(200)}")
        return JSONObject(text)
    }

    private fun patchJson(url: String, body: JSONObject, bearer: String? = null): JSONObject {
        val reqBuilder = Request.Builder()
            .url(url)
            .patch(body.toString().toRequestBody(jsonMedia))
        if (bearer != null) reqBuilder.header("Authorization", "Bearer $bearer")
        val resp = http.newCall(reqBuilder.build()).execute()
        val text = resp.body?.string().orEmpty()
        resp.close()
        if (!resp.isSuccessful) throw FirebaseException("HTTP ${resp.code}: ${text.take(200)}")
        return JSONObject(text)
    }

    private fun postForm(url: String, form: FormBody): JSONObject {
        val resp = http.newCall(Request.Builder().url(url).post(form).build()).execute()
        val text = resp.body?.string().orEmpty()
        resp.close()
        if (!resp.isSuccessful) throw FirebaseException("HTTP ${resp.code}: ${text.take(200)}")
        return JSONObject(text)
    }

    private fun getJson(url: String, bearer: String): JSONObject {
        val resp = http.newCall(
            Request.Builder().url(url).header("Authorization", "Bearer $bearer").build(),
        ).execute()
        val text = resp.body?.string().orEmpty()
        resp.close()
        if (!resp.isSuccessful) throw FirebaseException("HTTP ${resp.code}: ${text.take(200)}")
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    private fun delete(url: String, bearer: String) {
        val resp = http.newCall(
            Request.Builder().url(url).delete()
                .header("Authorization", "Bearer $bearer").build(),
        ).execute()
        resp.close()
        if (!resp.isSuccessful && resp.code != 404) {
            throw FirebaseException("HTTP ${resp.code} while deleting the document")
        }
    }


    fun signInWithGoogleIdToken(googleIdToken: String): FirebaseSession {
        val body = JSONObject()
        body.put("postBody", "id_token=$googleIdToken&providerId=google.com")
        body.put("requestUri", "http://localhost")
        body.put("returnIdToken", true)
        body.put("returnSecureToken", true)
        val json = postJson(
            "$identityBaseUrl/v1/accounts:signInWithIdp?key=$apiKey",
            body,
        )
        return FirebaseSession(
            uid = json.optString("localId"),
            email = json.optString("email"),
            displayName = json.optString("displayName"),
            photoUrl = json.optString("photoUrl"),
            idToken = json.optString("idToken"),
            refreshToken = json.optString("refreshToken"),
            expiresInSec = json.optString("expiresIn", "3600").toLongOrNull() ?: 3600L,
        )
    }

    fun refreshIdToken(refreshToken: String): FirebaseSession {
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .build()
        val json = try {
            postForm("$secureTokenBaseUrl/v1/token?key=$apiKey", form)
        } catch (e: FirebaseException) {
            val code = httpCodeOf(e)
            if (code == 400 || code == 401) {
                throw RefreshTokenInvalid("Refresh token rejected (HTTP $code)")
            }
            throw RefreshTransient("Token refresh failed (HTTP $code)", e)
        } catch (e: java.io.IOException) {
            throw RefreshTransient("Token refresh failed: no connection", e)
        }
        val newIdToken = json.optString("access_token")
            .ifEmpty { json.optString("id_token") }
        return FirebaseSession(
            uid = json.optString("user_id"),
            email = "",
            displayName = "",
            photoUrl = "",
            idToken = newIdToken,
            refreshToken = json.optString("refresh_token"),
            expiresInSec = json.optString("expires_in", "3600").toLongOrNull() ?: 3600L,
        )
    }


    private fun documentsBase(): String =
        "$firestoreBaseUrl/v1/projects/$projectId/databases/(default)/documents"

    private fun urlEncode(value: String): String =
        java.net.URLEncoder.encode(value, Charsets.UTF_8.name())

    fun listDocuments(uid: String, collection: String, idToken: String): List<RawDocument> {
        val out = mutableListOf<RawDocument>()
        var pageToken: String? = null
        do {
            var url = "${documentsBase()}/users/$uid/$collection?pageSize=100"
            if (pageToken != null) url += "&pageToken=" + urlEncode(pageToken)
            val json = getJson(url, idToken)
            val docs = json.optJSONArray("documents") ?: JSONArray()
            for (i in 0 until docs.length()) {
                val d = docs.getJSONObject(i)
                out.add(RawDocument(d.optString("name"), d.optJSONObject("fields") ?: JSONObject()))
            }
            pageToken = json.optString("nextPageToken").takeIf { it.isNotEmpty() }
        } while (pageToken != null)
        return out
    }

    fun upsertDocument(
        uid: String,
        collection: String,
        docId: String,
        fields: JSONObject,
        idToken: String,
    ) {
        val mask = fields.keys().asSequence().toList()
            .joinToString("&") { "updateMask.fieldPaths=" + urlEncode(it) }
        val body = JSONObject().put("fields", fields)
        patchJson(
            "${documentsBase()}/users/$uid/$collection/$docId?$mask",
            body,
            bearer = idToken,
        )
    }

    fun deleteDocument(uid: String, collection: String, docId: String, idToken: String) {
        delete("${documentsBase()}/users/$uid/$collection/$docId", idToken)
    }

    fun deleteDocuments(uid: String, collection: String, docIds: List<String>, idToken: String) {
        for (chunk in docIds.chunked(100)) {
            val writes = JSONArray()
            for (docId in chunk) {
                writes.put(
                    JSONObject().put(
                        "delete",
                        "${documentsBase()}/users/$uid/$collection/$docId",
                    ),
                )
            }
            postJson(
                "${documentsBase()}:batchWrite",
                JSONObject().put("writes", writes),
                bearer = idToken,
            )
        }
    }

    companion object {
        fun httpCodeOf(e: Exception): Int? {
            val m = Regex("HTTP (\\d+)").find(e.message.orEmpty()) ?: return null
            return m.groupValues.getOrNull(1)?.toIntOrNull()
        }

        fun isHttpCode(e: Exception, code: Int): Boolean = httpCodeOf(e) == code


        fun stringField(v: String): JSONObject = JSONObject().put("stringValue", v)

        fun intField(v: Long): JSONObject = JSONObject().put("integerValue", v.toString())

        fun boolField(v: Boolean): JSONObject = JSONObject().put("booleanValue", v)

        fun timestampField(epochMs: Long): JSONObject =
            JSONObject().put("timestampValue", formatRfc3339(epochMs))

        fun arrayField(values: List<JSONObject>): JSONObject {
            val arr = JSONArray()
            values.forEach { arr.put(it) }
            return JSONObject().put("arrayValue", JSONObject().put("values", arr))
        }

        fun mapField(fields: JSONObject): JSONObject =
            JSONObject().put("mapValue", JSONObject().put("fields", fields))

        fun formatRfc3339(epochMs: Long): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            return sdf.format(java.util.Date(epochMs))
        }

        fun parseRfc3339(v: String): Long {
            return try {
                val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                sdf.parse(v)?.time ?: 0L
            } catch (_: Exception) {
                0L
            }
        }


        fun fieldString(fields: JSONObject, name: String): String =
            fields.optJSONObject(name)?.optString("stringValue").orEmpty()

        fun fieldLong(fields: JSONObject, name: String): Long =
            fields.optJSONObject(name)?.optString("integerValue")?.toLongOrNull() ?: 0L

        fun fieldBool(fields: JSONObject, name: String): Boolean =
            fields.optJSONObject(name)?.optBoolean("booleanValue") ?: false

        fun fieldTimestampMs(fields: JSONObject, name: String): Long {
            val raw = fields.optJSONObject(name)?.optString("timestampValue").orEmpty()
            return if (raw.isEmpty()) 0L else parseRfc3339(raw)
        }

        fun fieldMapList(fields: JSONObject, name: String): List<JSONObject> {
            val out = mutableListOf<JSONObject>()
            val values = fields.optJSONObject(name)
                ?.optJSONObject("arrayValue")?.optJSONArray("values") ?: return out
            for (i in 0 until values.length()) {
                val item = values.optJSONObject(i) ?: continue
                out.add(item.optJSONObject("mapValue")?.optJSONObject("fields") ?: JSONObject())
            }
            return out
        }
    }
}
