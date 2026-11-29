package com.sonara.app.data

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest

data class SyncUiState(
    val configured: Boolean = SyncConfig.isConfigured,
    val signedIn: Boolean = false,
    val displayName: String = "",
    val email: String = "",
    val photoUrl: String = "",
    val lastSyncedAtMs: Long? = null,
    val pending: Boolean = false,
    val error: String? = null,
)

data class JamCredentials(
    val uid: String,
    val displayName: String,
    val photoUrl: String,
    val idToken: String,
)

class JamAuthInvalid : Exception("Jam credentials invalid")

class JamAuthTransient : Exception("Jam credentials refresh failed transiently")

enum class LibraryChangeKind { LIKED, PLAYLIST, RECENT }

class SyncManager(
    private val context: Context,
    private val store: LocalStore,
    private val rest: FirebaseRest = FirebaseRest(
        SonaraHttp.defaultHttp(),
        SyncConfig.FIREBASE_API_KEY,
        SyncConfig.FIREBASE_PROJECT_ID,
    ),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val secure = store.secure

    private val _uiState = MutableStateFlow(SyncUiState())
    val uiState: StateFlow<SyncUiState> = _uiState.asStateFlow()

    @Volatile
    private var applyingRemote = false
    private var pushJob: Job? = null

    private val autoSyncLoop = AutoSyncLoop { syncPeriodic() }
    private var lastPeriodicErrorToastMs = 0L

    fun startPeriodicSync() = autoSyncLoop.start(scope)

    fun stopPeriodicSync() = autoSyncLoop.stop()

    fun syncPeriodic(onMessage: (String) -> Unit = {}) {
        scope.launch {
            try {
                syncNowInternal()
            } catch (e: SessionInvalid) {
                clearSessionOnly()
                _uiState.value = SyncUiState(configured = true, signedIn = false)
                emitMessageDeduped(onMessage, "Session expired, sign in again.")
            } catch (e: SessionTransient) {
                setError("No internet — try again later.")
                emitMessageDeduped(onMessage, "Sync failed — try again later.")
            } catch (e: Exception) {
                setError(friendlySyncError(e))
                emitMessageDeduped(onMessage, "Sync failed — try again later.")
            }
        }
    }

    private suspend fun emitMessageDeduped(onMessage: (String) -> Unit, message: String) {
        val now = System.currentTimeMillis()
        if (now - lastPeriodicErrorToastMs < 60_000L) return
        lastPeriodicErrorToastMs = now
        emitMessage(onMessage, message)
    }

    private suspend fun emitMessage(onMessage: (String) -> Unit, msg: String) {
        withContext(Dispatchers.Main) { onMessage(msg) }
    }

    @Volatile
    private var session: FirebaseRest.FirebaseSession? = null

    private class SessionInvalid : Exception("Session invalid")

    private class SessionTransient : Exception("Session refresh failed transiently")

    private val tokenLock = Any()

    private val tokenRefreshMarginMs = 300_000L

    init {
        store.onLibraryChanged = { kind, changedIds, removedIds ->
            onLocalChange(kind, changedIds, removedIds)
        }
        store.onAggregatesChanged = {
            if (!applyingRemote && _uiState.value.signedIn) {
                _uiState.value = _uiState.value.copy(pending = true, error = null)
                pushJob?.cancel()
                pushJob = scope.launch {
                    delay(2000L)
                    runCatching { syncNowInternal() }
                }
            }
        }
        restoreSession()
    }


    fun googleSignInIntent(): Intent? {
        if (!SyncConfig.isConfigured) return null
        return try {
            val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestIdToken(SyncConfig.GOOGLE_WEB_CLIENT_ID)
                .requestEmail()
                .build()
            GoogleSignIn.getClient(context, gso).signInIntent
        } catch (e: Exception) {
            setError("Google sign-in isn't available on this device.")
            null
        }
    }

    fun handleGoogleSignInResult(data: Intent?, onMessage: (String) -> Unit) {
        if (data == null) {
            onMessage("Sign-in cancelled.")
            return
        }
        scope.launch {
            try {
                val account = GoogleSignIn.getSignedInAccountFromIntent(data)
                    .getResult(ApiException::class.java)
                val googleIdToken = account.idToken
                    ?: throw IllegalStateException("Couldn't get a Google token.")
                val fresh = rest.signInWithGoogleIdToken(googleIdToken)
                if (store.syncAccountUid() != null && store.syncAccountUid() != fresh.uid) {
                    store.saveSyncMeta(JSONObject())
                    store.saveSyncTombstones(JSONObject())
                    store.setLastSyncAtMs(0L)
                }
                store.setSyncAccountUid(fresh.uid)
                secure.put(KEY_NAME, null)
                secure.put(KEY_EMAIL, null)
                secure.put(KEY_PHOTO, null)
                persistSession(fresh, account.displayName, account.email, account.photoUrl?.toString())
                setSignedIn()
                syncNowInternal()
                emitMessage(onMessage, "Signed in as ${account.displayName ?: account.email ?: "Google"}.")
            } catch (e: ApiException) {
                emitMessage(onMessage, googleErrorMessage(e))
            } catch (e: Exception) {
                val friendly = friendlyLoginError(e)
                setError(friendly)
                emitMessage(onMessage, friendly)
            }
        }
    }

    private fun googleErrorMessage(e: ApiException): String = when (e.statusCode) {
        12501 -> "Sign-in cancelled."
        7 -> "No internet — try again later."
        10 -> "Sign-in isn't configured correctly (check the Web Client ID / SHA-1 in Firebase)."
        12500 -> "Sign-in failed — try again."
        else -> "Sign-in failed (${e.statusCode})."
    }


    private fun restoreSession() {
        if (!SyncConfig.isConfigured) return
        if (secure.get(KEY_REFRESH) == null) return
        scope.launch {
            try {
                ensureIdToken()
                setSignedIn()
                syncNowInternal()
            } catch (e: SessionInvalid) {
                clearSessionOnly()
                _uiState.value = SyncUiState(configured = true, signedIn = false)
            } catch (_: Exception) {
                _uiState.value = SyncUiState(configured = true, signedIn = false)
            }
        }
    }

    private fun persistSession(
        fresh: FirebaseRest.FirebaseSession,
        displayName: String?,
        email: String?,
        photoUrl: String?,
    ) {
        session = fresh
        secure.put(KEY_REFRESH, fresh.refreshToken)
        secure.put(KEY_ID_TOKEN, fresh.idToken)
        secure.put(KEY_ID_EXP, (System.currentTimeMillis() + fresh.expiresInSec * 1000L).toString())
        secure.put(KEY_UID, fresh.uid)
        if (displayName != null) secure.put(KEY_NAME, displayName)
        if (email != null) secure.put(KEY_EMAIL, email)
        if (photoUrl != null) secure.put(KEY_PHOTO, photoUrl)
    }

    private fun setSignedIn() {
        _uiState.value = SyncUiState(
            configured = true,
            signedIn = true,
            displayName = secure.get(KEY_NAME).orEmpty(),
            email = secure.get(KEY_EMAIL).orEmpty(),
            photoUrl = secure.get(KEY_PHOTO).orEmpty(),
            lastSyncedAtMs = store.lastSyncAtMs().takeIf { it > 0 },
            pending = false,
            error = null,
        )
    }

    private fun setError(message: String) {
        _uiState.value = _uiState.value.copy(error = message, pending = false)
    }

    private fun friendlySyncError(e: Exception): String {
        Log.w("SyncManager", "Sync failed: ${e.message}", e)
        val msg = e.message.orEmpty()
        return when {
            e is SessionInvalid -> "Session expired, sign in again."
            e is SessionTransient || e is java.io.IOException ->
                "No internet — try again later."
            msg.contains("HTTP 400") ->
                "Sync failed — data couldn't be sent. Try again later."
            else -> "Sync failed — try again later."
        }
    }

    private fun friendlyLoginError(e: Exception): String {
        Log.w("SyncManager", "Sign-in failed: ${e.message}", e)
        return if (e is java.io.IOException) {
            "No internet — try again later."
        } else {
            "Sign-in failed — try again."
        }
    }

    private fun ensureIdToken(forceRefresh: Boolean = false): String {
        synchronized(tokenLock) {
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                val storedToken = secure.get(KEY_ID_TOKEN)
                val expMs = secure.get(KEY_ID_EXP)?.toLongOrNull() ?: 0L
                if (!storedToken.isNullOrEmpty() && expMs > now + tokenRefreshMarginMs) {
                    return storedToken
                }
            }
            val refreshToken = secure.get(KEY_REFRESH) ?: throw SessionInvalid()
            val fresh = try {
                rest.refreshIdToken(refreshToken)
            } catch (e: FirebaseRest.RefreshTokenInvalid) {
                throw SessionInvalid()
            } catch (e: Exception) {
                throw SessionTransient()
            }
            if (fresh.idToken.isEmpty()) {
                throw SessionTransient()
            }
            val effective = if (fresh.refreshToken.isEmpty()) {
                fresh.copy(refreshToken = refreshToken)
            } else {
                fresh
            }
            persistSession(effective, null, null, null)
            return effective.idToken
        }
    }

    fun jamCredentialsOrThrow(forceRefresh: Boolean = false): JamCredentials {
        val uid = secure.get(KEY_UID) ?: throw JamAuthInvalid()
        return try {
            val token = ensureIdToken(forceRefresh = forceRefresh)
            JamCredentials(
                uid = uid,
                displayName = secure.get(KEY_NAME).orEmpty(),
                photoUrl = secure.get(KEY_PHOTO).orEmpty(),
                idToken = token,
            )
        } catch (e: SessionInvalid) {
            throw JamAuthInvalid()
        } catch (_: Exception) {
            throw JamAuthTransient()
        }
    }

    fun signOut() {
        scope.launch {
            try {
                val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build()
                GoogleSignIn.getClient(context, gso).signOut()
            } catch (_: Exception) {
            }
            clearSessionOnly()
            _uiState.value = SyncUiState(configured = SyncConfig.isConfigured, signedIn = false)
        }
    }

    private fun clearSessionOnly() {
        pushJob?.cancel()
        session = null
        secure.put(KEY_REFRESH, null)
        secure.put(KEY_ID_TOKEN, null)
        secure.put(KEY_ID_EXP, null)
        secure.put(KEY_UID, null)
        secure.put(KEY_NAME, null)
        secure.put(KEY_EMAIL, null)
        secure.put(KEY_PHOTO, null)
    }


    private fun onLocalChange(kind: LibraryChangeKind, changedIds: List<String>, removedIds: List<String>) {
        if (applyingRemote) return
        val now = System.currentTimeMillis()
        val meta = store.syncMeta()
        val coll = when (kind) {
            LibraryChangeKind.LIKED -> "liked"
            LibraryChangeKind.PLAYLIST -> "playlists"
            LibraryChangeKind.RECENT -> "history"
        }
        for (id in changedIds) setMetaTs(meta, coll, docIdFor(id), now)
        store.saveSyncMeta(meta)
        if (removedIds.isNotEmpty() && (coll == "liked" || coll == "playlists")) {
            val tomb = store.syncTombstones()
            for (id in removedIds) {
                val did = docIdFor(id)
                val c = tomb.optJSONObject(coll) ?: JSONObject().also { tomb.put(coll, it) }
                c.put(did, now)
                removeMetaTs(meta, coll, did)
            }
            store.saveSyncTombstones(tomb)
            store.saveSyncMeta(meta)
        }
        if (_uiState.value.signedIn) {
            _uiState.value = _uiState.value.copy(pending = true, error = null)
            pushJob?.cancel()
            pushJob = scope.launch {
                delay(2000L)
                runCatching { syncNowInternal() }
            }
        }
    }

    fun syncNow(onMessage: (String) -> Unit = {}) {
        scope.launch {
            try {
                syncNowInternal()
                emitMessage(onMessage, "Synced.")
            } catch (e: SessionInvalid) {
                clearSessionOnly()
                _uiState.value = SyncUiState(configured = true, signedIn = false)
                emitMessage(onMessage, "Session expired, sign in again.")
            } catch (e: SessionTransient) {
                setError("No internet — try again later.")
                emitMessage(onMessage, "Sync failed — try again later.")
            } catch (e: Exception) {
                setError(friendlySyncError(e))
                emitMessage(onMessage, "Sync failed — try again later.")
            }
        }
    }

    private fun syncNowInternal() {
        if (!SyncConfig.isConfigured) return
        val uid = secure.get(KEY_UID) ?: return
        _uiState.value = _uiState.value.copy(pending = true, error = null)
        var attempt = 0
        while (true) {
            attempt++
            try {
                val idToken = ensureIdToken()
                runSyncWithToken(uid, idToken)
                return
            } catch (e: SessionInvalid) {
                clearSessionOnly()
                _uiState.value = SyncUiState(configured = true, signedIn = false)
                throw e
            } catch (e: SessionTransient) {
                setError("No internet — try again later.")
                throw e
            } catch (e: FirebaseRest.FirebaseException) {
                if (FirebaseRest.isHttpCode(e, 401) && attempt == 1) {
                    try {
                        ensureIdToken(forceRefresh = true)
                    } catch (re: SessionInvalid) {
                        clearSessionOnly()
                        _uiState.value = SyncUiState(configured = true, signedIn = false)
                        throw re
                    } catch (_: Exception) {
                        setError("No internet — try again later.")
                        throw SessionTransient()
                    }
                    continue
                }
                if (FirebaseRest.isHttpCode(e, 401)) {
                    clearSessionOnly()
                    _uiState.value = SyncUiState(configured = true, signedIn = false)
                    throw SessionInvalid()
                }
                setError(friendlySyncError(e))
                throw e
            } catch (e: Exception) {
                setError(friendlySyncError(e))
                throw e
            }
        }
    }

    private fun runSyncWithToken(uid: String, idToken: String) {
        val firstSync = store.lastSyncAtMs() == 0L
        pullYearStats(idToken, uid)
        if (firstSync) {
            pushAll(idToken, uid)
            pullAll(idToken, uid)
        } else {
            pullAll(idToken, uid)
            pushAll(idToken, uid)
        }
        store.setLastSyncAtMs(System.currentTimeMillis())
        _uiState.value = _uiState.value.copy(
            pending = false,
            error = null,
            lastSyncedAtMs = store.lastSyncAtMs(),
        )
    }


    private fun pullYearStats(idToken: String, uid: String) {
        if (store.yearAggregatesClearedAtMs() > 0L) return
        val cloud = rest.listDocuments(uid, "yearstats", idToken)
        if (cloud.isEmpty()) return
        var merged: YearAggregates? = null
        for (doc in cloud) {
            val decoded = decodeYearStatsDoc(doc)
            merged = if (merged == null) decoded
            else YearAggregatesLogic.mergeMax(merged, decoded)
        }
        val incoming = merged ?: return
        applyingRemote = true
        try {
            store.applyYearAggregatesFromCloud(incoming)
        } finally {
            applyingRemote = false
        }
    }

    private fun pushYearStats(idToken: String, uid: String) {
        if (store.yearAggregatesClearedAtMs() > 0L) {
            val cloud = rest.listDocuments(uid, "yearstats", idToken)
            if (cloud.isNotEmpty()) {
                runCatching {
                    rest.deleteDocuments(uid, "yearstats", cloud.map { it.docId }, idToken)
                }
            }
            store.clearYearAggregatesClearedFlag()
            return
        }
        val agg = store.yearAggregates()
        if (agg.isEmpty) return
        val now = System.currentTimeMillis()
        for (year in YearAggregatesLogic.yearsOf(agg)) {
            rest.upsertDocument(
                uid, "yearstats", "year-$year",
                encodeYearStatsDoc(YearAggregatesLogic.forYear(agg, year), now),
                idToken,
            )
        }
    }

    private fun encodeYearStatsDoc(agg: YearAggregates, updatedAtMs: Long): JSONObject {
        val o = JSONObject()
        o.put("updatedAtMs", FirebaseRest.intField(updatedAtMs))
        o.put("updatedAt", FirebaseRest.timestampField(updatedAtMs))
        val days = agg.days.values.sortedBy { it.epochDay }.map { d ->
            FirebaseRest.mapField(JSONObject().apply {
                put("d", FirebaseRest.intField(d.epochDay))
                put("p", FirebaseRest.intField(d.plays.toLong()))
                put("m", FirebaseRest.intField(d.minutesMs))
                put("k", FirebaseRest.intField(d.knownPlays.toLong()))
            })
        }
        o.put("days", FirebaseRest.arrayField(days))
        val artists = agg.artists.values.map { a ->
            FirebaseRest.mapField(JSONObject().apply {
                put("y", FirebaseRest.intField(a.year.toLong()))
                put("k", FirebaseRest.stringField(a.key))
                put("a", FirebaseRest.stringField(a.display))
                put("p", FirebaseRest.intField(a.plays.toLong()))
                put("m", FirebaseRest.intField(a.minutesMs))
                put("n", FirebaseRest.intField(a.knownPlays.toLong()))
                put("l", FirebaseRest.intField(a.lastAtMs))
            })
        }
        o.put("artists", FirebaseRest.arrayField(artists))
        val songs = agg.songs.values.map { s ->
            FirebaseRest.mapField(JSONObject().apply {
                put("y", FirebaseRest.intField(s.year.toLong()))
                put("id", FirebaseRest.stringField(s.trackId))
                put("t", FirebaseRest.stringField(s.title))
                put("a", FirebaseRest.stringField(s.artist))
                put("p", FirebaseRest.intField(s.plays.toLong()))
                put("m", FirebaseRest.intField(s.minutesMs))
                put("n", FirebaseRest.intField(s.knownPlays.toLong()))
                put("l", FirebaseRest.intField(s.lastAtMs))
            })
        }
        o.put("songs", FirebaseRest.arrayField(songs))
        val parts = agg.dayParts.values.map { p ->
            FirebaseRest.mapField(JSONObject().apply {
                put("y", FirebaseRest.intField(p.year.toLong()))
                put("p", FirebaseRest.stringField(p.part))
                put("c", FirebaseRest.intField(p.plays.toLong()))
            })
        }
        o.put("parts", FirebaseRest.arrayField(parts))
        val active = agg.activeDays.sorted().map { d ->
            FirebaseRest.intField(d)
        }
        o.put("active", FirebaseRest.arrayField(active))
        val totals = agg.totals.values.map { t ->
            FirebaseRest.mapField(JSONObject().apply {
                put("y", FirebaseRest.intField(t.year.toLong()))
                put("p", FirebaseRest.intField(t.plays.toLong()))
                put("m", FirebaseRest.intField(t.minutesMs))
                put("n", FirebaseRest.intField(t.knownPlays.toLong()))
            })
        }
        o.put("totals", FirebaseRest.arrayField(totals))
        return o
    }

    private fun decodeYearStatsDoc(doc: FirebaseRest.RawDocument): YearAggregates {
        val f = doc.fields
        val days = LinkedHashMap<Long, DayAgg>()
        for (m in FirebaseRest.fieldMapList(f, "days")) {
            val d = FirebaseRest.fieldLong(m, "d")
            val p = FirebaseRest.fieldLong(m, "p").toInt()
            if (d == 0L || p <= 0) continue
            days[d] = DayAgg(
                epochDay = d,
                plays = p,
                minutesMs = FirebaseRest.fieldLong(m, "m").coerceAtLeast(0L),
                knownPlays = FirebaseRest.fieldLong(m, "k").toInt().coerceAtLeast(0),
            )
        }
        val artists = LinkedHashMap<Pair<Int, String>, ArtistYearAgg>()
        for (m in FirebaseRest.fieldMapList(f, "artists")) {
            val key = FirebaseRest.fieldString(m, "k")
            val p = FirebaseRest.fieldLong(m, "p").toInt()
            if (key.isBlank() || p <= 0) continue
            val y = FirebaseRest.fieldLong(m, "y").toInt()
            artists[y to key] = ArtistYearAgg(
                year = y, key = key,
                display = FirebaseRest.fieldString(m, "a"),
                plays = p,
                minutesMs = FirebaseRest.fieldLong(m, "m").coerceAtLeast(0L),
                knownPlays = FirebaseRest.fieldLong(m, "n").toInt().coerceAtLeast(0),
                lastAtMs = FirebaseRest.fieldLong(m, "l"),
            )
        }
        val songs = LinkedHashMap<Pair<Int, String>, SongYearAgg>()
        for (m in FirebaseRest.fieldMapList(f, "songs")) {
            val id = FirebaseRest.fieldString(m, "id")
            val p = FirebaseRest.fieldLong(m, "p").toInt()
            if (id.isBlank() || p <= 0) continue
            val y = FirebaseRest.fieldLong(m, "y").toInt()
            songs[y to id] = SongYearAgg(
                year = y, trackId = id,
                title = FirebaseRest.fieldString(m, "t"),
                artist = FirebaseRest.fieldString(m, "a"),
                plays = p,
                minutesMs = FirebaseRest.fieldLong(m, "m").coerceAtLeast(0L),
                knownPlays = FirebaseRest.fieldLong(m, "n").toInt().coerceAtLeast(0),
                lastAtMs = FirebaseRest.fieldLong(m, "l"),
            )
        }
        val dayParts = LinkedHashMap<Pair<Int, String>, DayPartAgg>()
        for (m in FirebaseRest.fieldMapList(f, "parts")) {
            val part = FirebaseRest.fieldString(m, "p")
            val c = FirebaseRest.fieldLong(m, "c").toInt()
            if (part.isBlank() || c <= 0) continue
            val y = FirebaseRest.fieldLong(m, "y").toInt()
            dayParts[y to part] = DayPartAgg(y, part, c)
        }
        val activeDays = HashSet<Long>()
        val activeArr = f.optJSONObject("active")?.optJSONArray("values")
        if (activeArr != null) {
            for (i in 0 until activeArr.length()) {
                val v = activeArr.optJSONObject(i)?.optString("integerValue")?.toLongOrNull()
                if (v != null) activeDays += v
            }
        }
        val totals = LinkedHashMap<Int, YearTotal>()
        for (m in FirebaseRest.fieldMapList(f, "totals")) {
            val y = FirebaseRest.fieldLong(m, "y").toInt()
            val p = FirebaseRest.fieldLong(m, "p").toInt()
            if (y == 0 || p <= 0) continue
            totals[y] = YearTotal(
                year = y, plays = p,
                minutesMs = FirebaseRest.fieldLong(m, "m").coerceAtLeast(0L),
                knownPlays = FirebaseRest.fieldLong(m, "n").toInt().coerceAtLeast(0),
            )
        }
        return YearAggregates(days, artists, songs, dayParts, activeDays, totals)
    }


    private fun pullAll(idToken: String, uid: String) {
        applyingRemote = true
        try {
            pullPlaylists(idToken, uid)
            pullLiked(idToken, uid)
            pullHistory(idToken, uid)
        } finally {
            applyingRemote = false
        }
    }

    private fun pullPlaylists(idToken: String, uid: String) {
        val cloud = rest.listDocuments(uid, "playlists", idToken)
        val cloudById = cloud.associateBy { it.docId }
        val meta = store.syncMeta()
        val tomb = store.syncTombstones()
        val local = store.playlists().toMutableList()
        val localById = local.associateBy { it.id }
        val lastSync = store.lastSyncAtMs()
        for (doc in cloud) {
            val pid = doc.docId
            val cloudTs = FirebaseRest.fieldLong(doc.fields, "updatedAtMs")
            val existing = localById[pid]
            if (existing == null) {
                if (tombHas(tomb, "playlists", pid)) continue
                local.add(decodePlaylist(doc))
                setMetaTs(meta, "playlists", pid, cloudTs)
                cacheSnapshots(doc)
            } else if (cloudTs > metaTs(meta, "playlists", pid)) {
                val idx = local.indexOfFirst { it.id == pid }
                if (idx >= 0) local[idx] = decodePlaylist(doc)
                setMetaTs(meta, "playlists", pid, cloudTs)
                cacheSnapshots(doc)
            }
        }
        if (lastSync > 0) {
            val removed = local.filter { pl ->
                shouldDropOnPull(
                    metaTs(meta, "playlists", pl.id),
                    lastSync,
                    pl.id in cloudById,
                    tombHas(tomb, "playlists", pl.id),
                )
            }
            for (r in removed) {
                local.removeAll { it.id == r.id }
                removeMetaTs(meta, "playlists", r.id)
            }
        }
        store.savePlaylists(local)
        store.saveSyncMeta(meta)
    }

    private fun pullLiked(idToken: String, uid: String) {
        val cloud = rest.listDocuments(uid, "liked", idToken)
        val cloudById = cloud.associateBy { it.docId }
        val meta = store.syncMeta()
        val tomb = store.syncTombstones()
        val local = store.likedTracks().toMutableList()
        val localByDoc = local.associateBy { docIdFor(it.id) }
        val lastSync = store.lastSyncAtMs()
        for (doc in cloud) {
            val did = doc.docId
            val cloudTs = FirebaseRest.fieldLong(doc.fields, "updatedAtMs")
            val existing = localByDoc[did]
            if (existing == null) {
                if (tombHas(tomb, "liked", did)) continue
                local.add(snapshotToTrack(doc.fields))
                setMetaTs(meta, "liked", did, cloudTs)
            } else if (cloudTs > metaTs(meta, "liked", did)) {
                val idx = local.indexOfFirst { docIdFor(it.id) == did }
                if (idx >= 0) local[idx] = snapshotToTrack(doc.fields)
                setMetaTs(meta, "liked", did, cloudTs)
            }
        }
        if (lastSync > 0) {
            val removed = local.filter { t ->
                val did = docIdFor(t.id)
                shouldDropOnPull(
                    metaTs(meta, "liked", did),
                    lastSync,
                    did in cloudById,
                    tombHas(tomb, "liked", did),
                )
            }
            for (r in removed) {
                local.removeAll { it.id == r.id }
                removeMetaTs(meta, "liked", docIdFor(r.id))
            }
        }
        store.replaceLikedTracks(local)
        store.saveSyncMeta(meta)
    }

    private fun pullHistory(idToken: String, uid: String) {
        val cloud = rest.listDocuments(uid, "history", idToken)
        val meta = store.syncMeta()
        val merged = LinkedHashMap<String, Pair<Track, Long>>()
        for (t in store.recentTracks()) {
            val did = docIdFor(t.id)
            merged[did] = t to metaTs(meta, "history", did)
        }
        for (doc in cloud) {
            val did = doc.docId
            val playedAt = FirebaseRest.fieldLong(doc.fields, "playedAtMs")
            val cloudTs = FirebaseRest.fieldLong(doc.fields, "updatedAtMs")
            val track = snapshotToTrack(doc.fields)
            val prev = merged[did]
            if (prev == null || playedAt >= prev.second) {
                merged[did] = track to playedAt
            }
            setMetaTs(meta, "history", did, cloudTs)
        }
        val kept = merged.values.sortedByDescending { it.second }.take(20).map { it.first }
        store.setRecentTracks(kept)
        store.cacheKnownTracks(kept)
        store.saveSyncMeta(meta)
    }


    private fun pushAll(idToken: String, uid: String) {
        pushPlaylists(idToken, uid)
        pushLiked(idToken, uid)
        pushHistory(idToken, uid)
        pushYearStats(idToken, uid)
        pushProfile(idToken, uid)
        store.saveSyncTombstones(JSONObject())
    }

    private fun pushPlaylists(idToken: String, uid: String) {
        val meta = store.syncMeta()
        val resolver = knownTrackMap()
        val now = System.currentTimeMillis()
        for (pl in store.playlists()) {
            var ts = metaTs(meta, "playlists", pl.id)
            if (ts == 0L) {
                ts = now
                setMetaTs(meta, "playlists", pl.id, ts)
            }
            rest.upsertDocument(uid, "playlists", pl.id, encodePlaylist(pl, resolver, ts), idToken)
        }
        val tomb = store.syncTombstones()
        val removedIds = tomb.optJSONObject("playlists")?.keys()?.asSequence()?.toList().orEmpty()
        for (id in removedIds) {
            runCatching { rest.deleteDocument(uid, "playlists", id, idToken) }
        }
        store.saveSyncMeta(meta)
    }

    private fun pushLiked(idToken: String, uid: String) {
        val meta = store.syncMeta()
        val now = System.currentTimeMillis()
        for (t in store.likedTracks()) {
            val did = docIdFor(t.id)
            var ts = metaTs(meta, "liked", did)
            if (ts == 0L) {
                ts = now
                setMetaTs(meta, "liked", did, ts)
            }
            rest.upsertDocument(uid, "liked", did, encodeLiked(t, ts), idToken)
        }
        val tomb = store.syncTombstones()
        val removedIds = tomb.optJSONObject("liked")?.keys()?.asSequence()?.toList().orEmpty()
        for (id in removedIds) {
            runCatching { rest.deleteDocument(uid, "liked", id, idToken) }
        }
        store.saveSyncMeta(meta)
    }

    private fun pushHistory(idToken: String, uid: String) {
        val meta = store.syncMeta()
        val now = System.currentTimeMillis()
        val local = store.recentTracks()
        for (t in local) {
            val did = docIdFor(t.id)
            val playedAt = metaTs(meta, "history", did).takeIf { it > 0 } ?: now
            var ts = metaTs(meta, "history", did)
            if (ts == 0L) {
                ts = now
                setMetaTs(meta, "history", did, ts)
            }
            rest.upsertDocument(uid, "history", did, encodeHistory(t, playedAt, ts), idToken)
        }
        val cloud = rest.listDocuments(uid, "history", idToken)
        val byPlayed = cloud.sortedByDescending {
            FirebaseRest.fieldLong(it.fields, "playedAtMs")
        }
        val extra = byPlayed.drop(50).map { it.docId }
        if (extra.isNotEmpty()) {
            runCatching { rest.deleteDocuments(uid, "history", extra, idToken) }
        }
        store.saveSyncMeta(meta)
    }

    private fun pushProfile(idToken: String, uid: String) {
        val now = System.currentTimeMillis()
        val fields = JSONObject()
        fields.put("displayName", FirebaseRest.stringField(secure.get(KEY_NAME).orEmpty()))
        fields.put("email", FirebaseRest.stringField(secure.get(KEY_EMAIL).orEmpty()))
        fields.put("photoUrl", FirebaseRest.stringField(secure.get(KEY_PHOTO).orEmpty()))
        fields.put("updatedAtMs", FirebaseRest.intField(now))
        fields.put("updatedAt", FirebaseRest.timestampField(now))
        runCatching { rest.upsertDocument(uid, "meta", "profile", fields, idToken) }
    }

    fun deleteCloudData(onMessage: (String) -> Unit) {
        scope.launch {
            try {
                val uid = secure.get(KEY_UID) ?: run {
                    emitMessage(onMessage, "Not signed in — no cloud data.")
                    return@launch
                }
                var attempt = 0
                var deleted = false
                while (!deleted) {
                    attempt++
                    try {
                        val idToken = ensureIdToken(forceRefresh = attempt > 1)
                        deleteCloudDataWithToken(uid, idToken)
                        deleted = true
                    } catch (e: FirebaseRest.FirebaseException) {
                        if (FirebaseRest.isHttpCode(e, 401) && attempt == 1) continue
                        throw e
                    }
                }
                store.saveSyncMeta(JSONObject())
                store.saveSyncTombstones(JSONObject())
                store.setLastSyncAtMs(0L)
                store.setSyncAccountUid(null)
                clearSessionOnly()
                _uiState.value = SyncUiState(configured = SyncConfig.isConfigured, signedIn = false)
                emitMessage(onMessage, "Cloud data deleted. Data on this device remains.")
            } catch (e: SessionInvalid) {
                clearSessionOnly()
                _uiState.value = SyncUiState(configured = true, signedIn = false)
                emitMessage(onMessage, "Session expired, sign in again.")
            } catch (e: SessionTransient) {
                setError("No internet — try again later.")
                emitMessage(onMessage, "Failed to delete cloud data — try again later.")
            } catch (e: Exception) {
                Log.w("SyncManager", "Failed to delete cloud data: ${e.message}", e)
                setError("Failed to delete cloud data — try again later.")
                emitMessage(onMessage, "Failed to delete cloud data — try again later.")
            }
        }
    }

    private fun deleteCloudDataWithToken(uid: String, idToken: String) {
        for (coll in listOf("playlists", "liked", "history", "yearstats")) {
            val docs = rest.listDocuments(uid, coll, idToken)
            if (docs.isNotEmpty()) {
                rest.deleteDocuments(uid, coll, docs.map { it.docId }, idToken)
            }
        }
        runCatching { rest.deleteDocument(uid, "meta", "profile", idToken) }
    }


    private fun encodePlaylist(p: Playlist, resolver: Map<String, Track>, updatedAtMs: Long): JSONObject {
        val o = JSONObject()
        o.put("name", FirebaseRest.stringField(p.name))
        o.put("updatedAtMs", FirebaseRest.intField(updatedAtMs))
        o.put("updatedAt", FirebaseRest.timestampField(updatedAtMs))
        val trackFields = p.trackIds.map { id ->
            val t = resolver[id] ?: placeholderTrack(id)
            FirebaseRest.mapField(snapshotFields(t))
        }
        o.put("tracks", FirebaseRest.arrayField(trackFields))
        return o
    }

    private fun decodePlaylist(doc: FirebaseRest.RawDocument): Playlist {
        val trackIds = FirebaseRest.fieldMapList(doc.fields, "tracks").map { f ->
            FirebaseRest.fieldString(f, "trackId")
        }.filter { it.isNotEmpty() }
        return Playlist(
            id = doc.docId,
            name = FirebaseRest.fieldString(doc.fields, "name"),
            trackIds = trackIds,
            createdAt = FirebaseRest.fieldLong(doc.fields, "updatedAtMs"),
        )
    }

    private fun cacheSnapshots(doc: FirebaseRest.RawDocument) {
        val tracks = FirebaseRest.fieldMapList(doc.fields, "tracks").map { snapshotToTrack(it) }
        if (tracks.isNotEmpty()) store.cacheKnownTracks(tracks)
    }

    private fun encodeLiked(t: Track, updatedAtMs: Long): JSONObject {
        val o = snapshotFields(t)
        o.put("likedAtMs", FirebaseRest.intField(updatedAtMs))
        o.put("updatedAtMs", FirebaseRest.intField(updatedAtMs))
        o.put("updatedAt", FirebaseRest.timestampField(updatedAtMs))
        return o
    }

    private fun encodeHistory(t: Track, playedAtMs: Long, updatedAtMs: Long): JSONObject {
        val o = snapshotFields(t)
        o.put("playedAtMs", FirebaseRest.intField(playedAtMs))
        o.put("updatedAtMs", FirebaseRest.intField(updatedAtMs))
        o.put("updatedAt", FirebaseRest.timestampField(updatedAtMs))
        return o
    }

    private fun snapshotFields(t: Track): JSONObject {
        val o = JSONObject()
        o.put("trackId", FirebaseRest.stringField(t.id))
        o.put("videoId", FirebaseRest.stringField(t.youtubeVideoId ?: t.id.removePrefix("ytm:")))
        o.put("title", FirebaseRest.stringField(t.title))
        o.put("artist", FirebaseRest.stringField(t.artist))
        o.put("imageUrl", FirebaseRest.stringField(t.imageUrl ?: ""))
        o.put("source", FirebaseRest.stringField(t.source.name))
        return o
    }

    private fun snapshotToTrack(f: JSONObject): Track {
        val trackId = FirebaseRest.fieldString(f, "trackId")
        val videoId = FirebaseRest.fieldString(f, "videoId")
        val source = try {
            Source.valueOf(FirebaseRest.fieldString(f, "source").ifEmpty { "YOUTUBE_MUSIC" })
        } catch (_: IllegalArgumentException) {
            Source.YOUTUBE_MUSIC
        }
        return Track(
            id = trackId.ifEmpty { "ytm:$videoId" },
            title = FirebaseRest.fieldString(f, "title"),
            artist = FirebaseRest.fieldString(f, "artist"),
            source = source,
            engine = Engine.EXOPLAYER,
            youtubeVideoId = videoId.ifEmpty { null },
            imageUrl = FirebaseRest.fieldString(f, "imageUrl").takeIf { it.isNotEmpty() },
        )
    }

    private fun placeholderTrack(id: String): Track {
        val videoId = id.removePrefix("ytm:")
        return Track(
            id = id,
            title = "",
            artist = "",
            source = if (id.startsWith("ytm:")) Source.YOUTUBE_MUSIC else Source.LOCAL,
            engine = Engine.EXOPLAYER,
            youtubeVideoId = videoId.takeIf { id.startsWith("ytm:") },
        )
    }


    private fun knownTrackMap(): Map<String, Track> {
        val map = LinkedHashMap<String, Track>()
        for (t in store.likedTracks()) map[t.id] = t
        for (t in store.recentTracks()) map[t.id] = t
        for (t in store.knownTracks()) map[t.id] = t
        runCatching {
            val downloads = Downloads(context)
            for (t in downloads.listTracks()) map[t.id] = t
        }
        return map
    }

    private fun metaTs(meta: JSONObject, coll: String, docId: String): Long =
        meta.optJSONObject(coll)?.optLong(docId, 0L) ?: 0L

    private fun setMetaTs(meta: JSONObject, coll: String, docId: String, ts: Long) {
        val c = meta.optJSONObject(coll) ?: JSONObject().also { meta.put(coll, it) }
        c.put(docId, ts)
    }

    private fun removeMetaTs(meta: JSONObject, coll: String, docId: String) {
        meta.optJSONObject(coll)?.remove(docId)
    }

    private fun tombHas(tomb: JSONObject, coll: String, docId: String): Boolean =
        tomb.optJSONObject(coll)?.has(docId) == true

    companion object {
        fun docIdFor(trackId: String): String {
            if (trackId.startsWith("ytm:")) {
                val videoId = trackId.removePrefix("ytm:")
                if (videoId.isNotEmpty() && '/' !in videoId) return videoId
            }
            val digest = MessageDigest.getInstance("SHA-1")
                .digest(trackId.toByteArray(Charsets.UTF_8))
            return "local-" + digest.joinToString("") { "%02x".format(it) }.take(32)
        }

        private const val KEY_UID = "sync_uid"
        private const val KEY_NAME = "sync_name"
        private const val KEY_EMAIL = "sync_email"
        private const val KEY_PHOTO = "sync_photo"
        private const val KEY_ID_TOKEN = "sync_id_token"
        private const val KEY_ID_EXP = "sync_id_exp_ms"
        private const val KEY_REFRESH = "sync_refresh_token"
    }
}
