package com.sonara.app.data

import android.content.Context
import android.util.Log
import com.sonara.app.player.PlayerManager
import com.sonara.app.ui.showToast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

enum class JamRole { HOST, GUEST }

enum class JamConnection { IDLE, CONNECTING, LIVE, RECONNECTING, OFFLINE }

data class JamUiState(
    val active: Boolean = false,
    val role: JamRole = JamRole.GUEST,
    val code: String = "",
    val hostName: String = "",
    val connection: JamConnection = JamConnection.IDLE,
    val transport: String = "",
    val members: List<JamMember> = emptyList(),
    val queue: List<JamQueueItem> = emptyList(),
    val upcomingQueue: List<JamQueueItem> = emptyList(),
    val nowTitle: String = "",
    val nowArtist: String = "",
    val hostLocalOnly: Boolean = false,
    val waitingForHost: Boolean = false,
    val hostAway: Boolean = false,
    val followProblem: String? = null,
    val recentReactions: List<JamReaction> = emptyList(),
    val sharedControl: Boolean = false,
    val canControl: Boolean = true,
    val voteCounts: Map<String, Int> = emptyMap(),
    val votedKeys: Set<String> = emptySet(),
    val messages: List<JamChatMessage> = emptyList(),
    val orbitMembers: List<JamMember> = emptyList(),
)

class JamSessionManager(
    private val appContext: Context,
    private val player: PlayerManager,
    private val sync: SyncManager,
    private val rest: JamRest = JamRest(SonaraHttp.defaultHttp()),
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val positionPublishIntervalMs: Long = 10_000L,
    private val followWatchIntervalMs: Long = 2_000L,
    private val followStallMs: Long = 6_000L,
    private val followBufferStallMs: Long = 20_000L,
    private val safetyPollIntervalMs: Long = 3_000L,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _uiState = MutableStateFlow(JamUiState())
    val uiState: StateFlow<JamUiState> = _uiState.asStateFlow()

    private val _guestLocked = MutableStateFlow(false)
    val guestLocked: StateFlow<Boolean> = _guestLocked.asStateFlow()

    private class SessionGone : Exception("Session expired, sign in again.")

    private class JamTransient : Exception("Jam credentials refresh failed transiently")

    @Volatile
    private var sessionScope: CoroutineScope? = null

    @Volatile
    private var sessionActive: Boolean = false

    @Volatile
    private var currentCreds: JamCredentials? = null

    @Volatile
    private var sessionCode: String = ""

    @Volatile
    private var role: JamRole = JamRole.GUEST

    @Volatile
    private var clockOffsetMs: Long = 0L

    @Volatile
    private var stateReceivedAtMs: Long = 0L

    @Volatile
    private var lastStateVersionKey: String = ""

    @Volatile
    private var audiblePublishedKey: String? = null

    @Volatile
    private var publishDegraded: Boolean = false

    @Volatile
    private var nodeJson: JSONObject = JSONObject()

    private val snapshotFlow = MutableStateFlow<JamSnapshot?>(null)

    @Volatile
    private var lastSnapshotAtMs: Long = 0L

    @Volatile
    private var hadContent: Boolean = false

    @Volatile
    private var endedHandled: Boolean = false

    @Volatile
    private var connection: JamConnection = JamConnection.IDLE

    @Volatile
    private var transport: String = ""

    private val appendedQueueKeys = mutableSetOf<String>()

    private val queueKeyByQueueUid = mutableMapOf<String, String>()

    private var consumedThroughKeyLocal: String = ""

    private val sessionPlayedVideoIds = mutableSetOf<String>()

    private val appliedJumpRequestKeys = mutableSetOf<String>()

    private val appliedReorderRequestKeys = mutableSetOf<String>()

    private val appliedControlRequestKeys = mutableSetOf<String>()

    @Volatile
    private var lastChatSentAtMs: Long = 0L

    @Volatile
    private var autoplayInFlight: Boolean = false

    private val autoplayApi by lazy { YoutubeMusicApi() }

    private data class Published(val videoId: String, val playing: Boolean, val positionMs: Long, val atMs: Long)

    @Volatile
    private var lastPublished: Published? = null

    private val prefetchAttemptAtMs = mutableMapOf<String, Long>()

    @Volatile
    private var lastReactionSentAtMs: Long = 0L

    @Volatile
    private var followVersionKey: String = ""
    @Volatile
    private var followAttempts: Int = 0
    @Volatile
    private var followTick: Long = 0L
    @Volatile
    private var followLastAttemptTick: Long = -100L
    @Volatile
    private var followLastPosMs: Long = 0L
    @Volatile
    private var followLastPosAtMs: Long = 0L
    @Volatile
    private var followPrevTickPosMs: Long = 0L
    @Volatile
    private var followBufferingSinceMs: Long = 0L
    @Volatile
    private var followEndedSinceMs: Long = 0L
    @Volatile
    private var followHealthyTicks: Int = 0
    @Volatile
    private var followProblemInternal: String? = null

    private fun setFollowProblem(text: String?) {
        if (followProblemInternal == text) return
        followProblemInternal = text
        publishUi()
    }


    fun shareText(code: String): String =
        "Join my Jam on SONARA! Tap to join: ${jamShareUrl(code)} — " +
            "or open SONARA, tap Jam, and enter the code $code."

    fun isInSession(): Boolean = sessionScope != null

    fun createSession(onResult: (Result<String>) -> Unit) {
        scope.launch {
            val creds = try {
                sync.jamCredentialsOrThrow(forceRefresh = true)
            } catch (e: JamAuthInvalid) {
                onResult(Result.failure(Exception("Sign in with Google to start a Jam.")))
                return@launch
            } catch (e: JamAuthTransient) {
                onResult(Result.failure(Exception("No internet — try again later.")))
                return@launch
            }
            var code = ""
            for (attempt in 1..5) {
                val candidate = generateJamCode()
                val existing = runCatching {
                    rest.getSessionJson(candidate, creds.idToken)
                }.getOrNull()
                val snap = existing?.let { parseJamSnapshot(it) }
                if (snap == null || snap.ended) {
                    code = candidate
                    break
                }
            }
            if (code.isEmpty()) {
                onResult(Result.failure(Exception("Couldn't create a session code — try again.")))
                return@launch
            }
            val body = JSONObject()
            body.put(
                "host",
                JSONObject().put("uid", creds.uid)
                    .put("name", creds.displayName.ifEmpty { "Host" }),
            )
            body.put("queue", JSONObject())
            body.put(
                "members",
                JSONObject().put(creds.uid, memberJson(creds)),
            )
            body.put("ended", false)
            body.put("createdAtMs", serverTimestampJson())
            try {
                rest.putSession(code, body, creds.idToken)
            } catch (e: Exception) {
                Log.w(TAG, "Jam create failed: ${e.message}")
                onResult(Result.failure(Exception(friendlyJamError(e))))
                return@launch
            }
            currentCreds = creds
            startSession(code, JamRole.HOST, creds)
            showToast(appContext, "Jam started — code $code")
            onResult(Result.success(code))
        }
    }

    fun joinSession(codeRaw: String, onResult: (Result<Unit>) -> Unit) {
        val code = normalizeJamCode(codeRaw)
        if (!isValidJamCode(code)) {
            onResult(Result.failure(Exception("Enter the 6-character Jam code.")))
            return
        }
        scope.launch {
            val creds = try {
                sync.jamCredentialsOrThrow(forceRefresh = true)
            } catch (e: JamAuthInvalid) {
                onResult(Result.failure(Exception("Sign in with Google to join a Jam.")))
                return@launch
            } catch (e: JamAuthTransient) {
                onResult(Result.failure(Exception("No internet — try again later.")))
                return@launch
            }
            val json = try {
                rest.getSessionJson(code, creds.idToken)
            } catch (e: Exception) {
                Log.w(TAG, "Jam join read failed: ${e.message}")
                onResult(Result.failure(Exception(friendlyJamError(e))))
                return@launch
            }
            if (json == null) {
                onResult(Result.failure(Exception("No Jam with that code.")))
                return@launch
            }
            val snap = parseJamSnapshot(json)
            if (snap?.ended == true) {
                onResult(Result.failure(Exception("This Jam has ended.")))
                return@launch
            }
            currentCreds = creds
            startSession(code, JamRole.GUEST, creds, seedJson = json)
            try {
                withToken { c ->
                    rest.patchNode(
                        "jam/$code/members/${c.uid}",
                        memberJson(c),
                        c.idToken,
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Jam presence write failed: ${e.message}")
            }
            showToast(appContext, "Joined the Jam.")
            onResult(Result.success(Unit))
        }
    }

    fun leaveSession() {
        val code = sessionCode
        val creds = currentCreds
        scope.launch {
            if (code.isNotEmpty() && creds != null && role == JamRole.GUEST) {
                runCatching {
                    rest.deleteNode("jam/$code/members/${creds.uid}", creds.idToken)
                }
            }
        }
        teardown()
        showToast(appContext, "You left the Jam.")
    }

    fun endSession() {
        val code = sessionCode
        val creds = currentCreds
        scope.launch {
            if (code.isNotEmpty() && creds != null) {
                runCatching {
                    rest.patchNode("jam/$code", JSONObject().put("ended", true), creds.idToken)
                }
            }
        }
        teardown()
        showToast(appContext, "Jam ended.")
    }

    fun addTrackToQueue(track: Track, onResult: (String) -> Unit) {        val code = sessionCode
        if (sessionScope == null || code.isEmpty()) {
            onResult("You're not in a Jam.")
            return
        }
        val videoId = track.youtubeVideoId
        if (videoId.isNullOrBlank()) {
            onResult("Only YouTube Music songs can be added to a Jam.")
            return
        }
        scope.launch {
            val creds = currentCreds
            if (creds == null) {
                onResult("You're not in a Jam.")
                return@launch
            }
            val item = JSONObject()
            item.put("videoId", videoId)
            item.put("title", track.title)
            item.put("artist", track.artist)
            item.put("artworkUrl", track.imageUrl.orEmpty())
            item.put("addedBy", creds.uid)
            item.put("addedByName", creds.displayName.ifEmpty { "Someone" })
            item.put("addedAtMs", serverTimestampJson())
            try {
                withToken { c -> rest.postQueueItem(code, item, c.idToken) }
                onResult("Added to the Jam queue.")
            } catch (e: Exception) {
                Log.w(TAG, "Jam queue add failed: ${e.message}")
                onResult(friendlyJamError(e))
            }
        }
    }

    fun removeQueueItem(item: JamQueueItem, onResult: (String) -> Unit) {
        val code = sessionCode
        if (sessionScope == null || code.isEmpty()) {
            onResult("You're not in a Jam.")
            return
        }
        if (role != JamRole.HOST) {
            onResult("Only the host can remove songs from the Jam queue.")
            return
        }
        if (item.key.isBlank()) {
            onResult("That song is no longer in the Jam queue.")
            return
        }
        val st = snapshotFlow.value?.state
        val isCurrent = when {
            !st?.queueKey.isNullOrBlank() -> item.key == st.queueKey
            !st?.videoId.isNullOrBlank() -> item.videoId == st.videoId
            else -> false
        }
        if (isCurrent) {
            onResult("The song that's playing can't be removed from the Jam queue.")
            return
        }
        scope.launch {
            val creds = currentCreds
            if (creds == null) {
                onResult("You're not in a Jam.")
                return@launch
            }
            try {
                withToken { c -> rest.deleteNode("jam/$code/queue/${item.key}", c.idToken) }
                runCatching {
                    withToken { c -> rest.deleteNode("jam/$code/votes/${item.key}", c.idToken) }
                }
                queueKeyByQueueUid.entries.removeAll { it.value == item.key }
                withContext(Dispatchers.Main) {
                    runCatching { player.removeQueuedByVideoId(item.videoId) }
                }
                onResult("Removed from the Jam queue.")
            } catch (e: Exception) {
                Log.w(TAG, "Jam queue remove failed: ${e.message}")
                onResult(friendlyJamError(e))
            }
        }
    }


    private fun isCurrentSessionItem(item: JamQueueItem, st: JamState?): Boolean {
        return when {
            !st?.queueKey.isNullOrBlank() -> item.key == st.queueKey
            !st?.videoId.isNullOrBlank() -> item.videoId == st.videoId
            else -> false
        }
    }

    fun jumpToQueueItem(item: JamQueueItem, onResult: (String) -> Unit) {
        val code = sessionCode
        if (sessionScope == null || code.isEmpty()) {
            onResult("You're not in a Jam.")
            return
        }
        if (role != JamRole.HOST) {
            onResult("Only the host can jump to a song in the Jam queue.")
            return
        }
        if (item.key.isBlank() || item.videoId.isBlank()) {
            onResult("That song is no longer in the Jam queue.")
            return
        }
        if (isCurrentSessionItem(item, snapshotFlow.value?.state)) {
            onResult("\"${item.title}\" is already playing.")
            return
        }
        scope.launch {
            val applied = applyJumpToItem(item)
            onResult(
                if (applied) "Jumped to \"${item.title}\"."
                else "That song is no longer in the Jam queue.",
            )
        }
    }

    private suspend fun applyJumpToItem(item: JamQueueItem): Boolean {
        if (!sessionActive || role != JamRole.HOST) return false
        val targetKey = item.key
        val applied = withContext(Dispatchers.Main) {
            val list = player.queue.value
            val idx = list.indexOfFirst { track ->
                queueKeyByQueueUid[track.queueUid] == targetKey
            }
            if (idx >= 0) {
                player.playAt(idx)
                true
            } else {
                appendedQueueKeys.add(targetKey)
                val appended = player.addToQueue(item.toTrack())
                queueKeyByQueueUid[appended.queueUid] = targetKey
                val at = player.queue.value.indexOfFirst { it.queueUid == appended.queueUid }
                if (at >= 0) {
                    player.playAt(at)
                    true
                } else {
                    false
                }
            }
        }
        if (applied) {
            sessionPlayedVideoIds.add(item.videoId)
            publishFromPlayer(force = true)
        }
        return applied
    }

    fun requestJumpToQueueItem(item: JamQueueItem, onResult: (String) -> Unit) {
        val code = sessionCode
        if (sessionScope == null || code.isEmpty()) {
            onResult("You're not in a Jam.")
            return
        }
        if (item.key.isBlank() || item.videoId.isBlank()) {
            onResult("That song is no longer in the Jam queue.")
            return
        }
        if (isCurrentSessionItem(item, snapshotFlow.value?.state)) {
            onResult("\"${item.title}\" is already playing.")
            return
        }
        if (role == JamRole.HOST) {
            jumpToQueueItem(item, onResult)
            return
        }
        scope.launch {
            val creds = currentCreds
            if (creds == null) {
                onResult("You're not in a Jam.")
                return@launch
            }
            val req = JSONObject()
            req.put("queueKey", item.key)
            req.put("videoId", item.videoId)
            req.put("senderUid", creds.uid)
            req.put("senderName", creds.displayName.ifEmpty { "Someone" })
            req.put("sentAtMs", serverTimestampJson())
            try {
                withToken { c -> rest.postChildItem(code, "jumpRequests", req, c.idToken) }
                onResult("Asked the host to jump to \"${item.title}\".")
            } catch (e: Exception) {
                Log.w(TAG, "Jam jump request failed: ${e.message}")
                onResult(friendlyJamError(e))
            }
        }
    }

    private suspend fun hostJumpRequestWatch() {
        snapshotFlow.collect { snap ->
            if (snap == null) return@collect
            val now = clockMs()
            for (req in snap.jumpRequests) {
                val fresh = isJumpRequestFresh(req, now)
                if (!fresh) {
                    runCatching {
                        withToken { c ->
                            rest.deleteNode("jam/$sessionCode/jumpRequests/${req.key}", c.idToken)
                        }
                    }
                    appliedJumpRequestKeys.add(req.key)
                    continue
                }
                if (req.key in appliedJumpRequestKeys) continue
                appliedJumpRequestKeys.add(req.key)
                val target = resolveJumpTarget(snap.queue, req.queueKey, req.videoId)
                if (target == null) {
                    runCatching {
                        withToken { c ->
                            rest.deleteNode("jam/$sessionCode/jumpRequests/${req.key}", c.idToken)
                        }
                    }
                    continue
                }
                if (isCurrentSessionItem(target, snap.state)) {
                    runCatching {
                        withToken { c ->
                            rest.deleteNode("jam/$sessionCode/jumpRequests/${req.key}", c.idToken)
                        }
                    }
                    continue
                }
                val applied = runCatching { applyJumpToItem(target) }
                    .onFailure { Log.w(TAG, "Jam jump request ${req.key} failed: ${it.message}") }
                    .getOrDefault(false)
                runCatching {
                    withToken { c ->
                        rest.deleteNode("jam/$sessionCode/jumpRequests/${req.key}", c.idToken)
                    }
                }
                if (!applied) {
                    Log.w(TAG, "Jam jump request ${req.key} could not be applied")
                }
            }
        }
    }


    fun reorderSessionQueue(newOrder: List<JamQueueItem>, onResult: (String) -> Unit) {
        val code = sessionCode
        if (sessionScope == null || code.isEmpty()) {
            onResult("You're not in a Jam.")
            return
        }
        val snap = snapshotFlow.value
        if (snap == null) {
            onResult("The Jam queue isn't loaded yet.")
            return
        }
        val currentKeys = upcomingJamQueue(snap.queue, snap.state).map { it.key }
        val newKeys = newOrder.map { it.key }
        if (newKeys == currentKeys) {
            onResult("The queue is already in that order.")
            return
        }
        if (!validateReorderKeys(currentKeys, newKeys)) {
            onResult("That queue order is no longer current — try again.")
            return
        }
        if (role == JamRole.HOST) {
            scope.launch {
                val applied = applyReorder(newKeys, snap)
                onResult(if (applied) "Queue order updated." else "Couldn't update the queue order.")
            }
            return
        }
        scope.launch {
            val creds = currentCreds
            if (creds == null) {
                onResult("You're not in a Jam.")
                return@launch
            }
            val req = JSONObject()
            req.put("orderedKeys", JSONArray(newKeys))
            req.put("senderUid", creds.uid)
            req.put("senderName", creds.displayName.ifEmpty { "Someone" })
            req.put("sentAtMs", serverTimestampJson())
            try {
                withToken { c -> rest.postChildItem(code, "reorderRequests", req, c.idToken) }
                onResult("Asked the host to reorder the queue.")
            } catch (e: Exception) {
                Log.w(TAG, "Jam reorder request failed: ${e.message}")
                onResult(friendlyJamError(e))
            }
        }
    }

    private suspend fun applyReorder(newUpcomingKeys: List<String>, snap: JamSnapshot): Boolean {
        val currentUpcomingKeys = upcomingJamQueue(snap.queue, snap.state).map { it.key }
        val fullOrder = buildReorderedQueueOrder(snap.queue, currentUpcomingKeys, newUpcomingKeys)
            ?: return false
        val code = sessionCode
        if (code.isEmpty()) return false
        try {
            withToken { c ->
                val body = JSONObject()
                body.put("queueOrder", JSONArray(fullOrder))
                rest.patchNode("jam/$code", body, c.idToken)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Jam queueOrder write failed: ${e.message}")
            return false
        }
        runCatching { reorderLocalQueue(newUpcomingKeys) }
        return true
    }

    private suspend fun reorderLocalQueue(newUpcomingKeys: List<String>) {
        val queue0 = player.queue.value
        val currentIndex = player.currentIndex.value
        val uidForKey = queueKeyByQueueUid.entries.associate { (uid, key) -> key to uid }
        val targetPositions = mutableListOf<Int>()
        val mappedUids = mutableSetOf<String>()
        for (i in queue0.indices) {
            if (i <= currentIndex) continue
            val key = queueKeyByQueueUid[queue0[i].queueUid] ?: continue
            if (key !in newUpcomingKeys) continue
            targetPositions.add(i)
            mappedUids.add(queue0[i].queueUid)
        }
        if (targetPositions.size < 2) return
        val wantedUidOrder = newUpcomingKeys.mapNotNull { uidForKey[it] }
            .filter { it in mappedUids }
        if (wantedUidOrder.size < 2) return
        withContext(Dispatchers.Main) {
            for ((posIndex, pos) in targetPositions.withIndex()) {
                if (posIndex >= wantedUidOrder.size) break
                val wantUid = wantedUidOrder[posIndex]
                val from = player.queue.value.indexOfFirst { it.queueUid == wantUid }
                if (from < 0 || from == pos) continue
                player.moveQueue(from, pos)
            }
        }
    }

    private suspend fun hostReorderRequestWatch() {
        snapshotFlow.collect { snap ->
            if (snap == null) return@collect
            val now = clockMs()
            for (req in snap.reorderRequests) {
                val fresh = isReorderRequestFresh(req, now)
                if (!fresh) {
                    runCatching {
                        withToken { c ->
                            rest.deleteNode("jam/$sessionCode/reorderRequests/${req.key}", c.idToken)
                        }
                    }
                    appliedReorderRequestKeys.add(req.key)
                    continue
                }
                if (req.key in appliedReorderRequestKeys) continue
                appliedReorderRequestKeys.add(req.key)
                val currentUpcoming = upcomingJamQueue(snap.queue, snap.state).map { it.key }
                if (!validateReorderKeys(currentUpcoming, req.orderedKeys)) {
                    runCatching {
                        withToken { c ->
                            rest.deleteNode("jam/$sessionCode/reorderRequests/${req.key}", c.idToken)
                        }
                    }
                    continue
                }
                val applied = applyReorder(req.orderedKeys, snap)
                runCatching {
                    withToken { c ->
                        rest.deleteNode("jam/$sessionCode/reorderRequests/${req.key}", c.idToken)
                    }
                }
                if (!applied) {
                    Log.w(TAG, "Jam reorder request ${req.key} could not be applied")
                }
            }
        }
    }

    private fun onNaturalTrackEnd(endedTrack: Track) {
        if (!sessionActive || role != JamRole.HOST) return
        sessionPlayedVideoIds.add(endedTrack.youtubeVideoId.orEmpty())
        if (autoplayInFlight) return
        scope.launch { runAutoplayFallback(endedTrack) }
    }

    private suspend fun runAutoplayFallback(endedTrack: Track) {
        if (!sessionActive || role != JamRole.HOST) return
        autoplayInFlight = true
        try {
            val snap = snapshotFlow.value
            if (upcomingJamQueue(snap?.queue.orEmpty(), snap?.state).isNotEmpty()) return
            if (!isPlayerStoppedOn(endedTrack)) return
            val feed = fetchAutoplayFeed()
            if (feed.isEmpty()) {
                showToast(appContext, "Couldn't load a song to keep the Jam going.")
                return
            }
            val queuedIds = snap?.queue.orEmpty().map { it.videoId }.toSet()
            val jamAutoplayFilter = player.jamFilterInputs()
            var remaining = JAM_AUTOPLAY_MAX_RESOLVE_TRIES
            var cursor = feed
            while (remaining > 0) {
                val pick = pickAutoplayTrack(
                    cursor,
                    sessionPlayedVideoIds,
                    queuedIds,
                    endedTrack.youtubeVideoId,
                    jamAutoplayFilter.dislikedTrackIds,
                    jamAutoplayFilter.hiddenArtistKeys,
                    jamAutoplayFilter.hiddenTrackIds,
                    jamAutoplayFilter.recentTrackIds,
                ) ?: break
                cursor = cursor.dropWhile { it.youtubeVideoId != pick.youtubeVideoId }.drop(1)
                remaining--
                val videoId = pick.youtubeVideoId.orEmpty()
                val resolvable = runCatching {
                    withContext(Dispatchers.IO) { autoplayApi.resolveStream(videoId).isSuccess }
                }.getOrDefault(false)
                if (!resolvable) continue
                if (!autoplayStillValid(endedTrack)) return
                if (commitAutoplayPick(pick)) return
                return
            }
            showToast(appContext, "Couldn't load a song to keep the Jam going.")
        } finally {
            autoplayInFlight = false
        }
    }

    private suspend fun isPlayerStoppedOn(endedTrack: Track): Boolean {
        return withContext(Dispatchers.Main) {
            val current = player.currentTrack.value
            current?.youtubeVideoId == endedTrack.youtubeVideoId && !player.isPlaying.value
        }
    }

    private suspend fun autoplayStillValid(endedTrack: Track): Boolean {
        if (!sessionActive || role != JamRole.HOST) return false
        val snap = snapshotFlow.value
        if (upcomingJamQueue(snap?.queue.orEmpty(), snap?.state).isNotEmpty()) return false
        return isPlayerStoppedOn(endedTrack)
    }

    private suspend fun fetchAutoplayFeed(): List<Track> {
        return withContext(Dispatchers.IO) {
            val first = runCatching {
                autoplayApi.search(HOME_TRENDING_QUERY, gl = "ID", hl = "id", forceKotlin = true).getOrNull()
            }.getOrNull().orEmpty()
            if (first.isNotEmpty()) return@withContext first
            runCatching {
                autoplayApi.search(HOME_TOP_QUERY, gl = "ID", hl = "id", forceKotlin = true).getOrNull()
            }.getOrNull().orEmpty()
        }
    }

    private suspend fun commitAutoplayPick(pick: Track): Boolean {
        val code = sessionCode
        if (!sessionActive || code.isEmpty()) return false
        val creds = currentCreds ?: return false
        val videoId = pick.youtubeVideoId.orEmpty()
        if (videoId.isBlank()) return false
        val item = JSONObject()
        item.put("videoId", videoId)
        item.put("title", pick.title)
        item.put("artist", pick.artist)
        item.put("artworkUrl", pick.imageUrl.orEmpty())
        item.put("addedBy", creds.uid)
        item.put("addedByName", creds.displayName.ifEmpty { "Someone" })
        item.put("addedAtMs", serverTimestampJson())
        val key = try {
            withToken { c -> rest.postQueueItem(code, item, c.idToken) }
        } catch (e: Exception) {
            Log.w(TAG, "Jam autoplay queue add failed: ${e.message}")
            return false
        }
        if (!sessionActive) return false
        val played = withContext(Dispatchers.Main) {
            if (key.isNotEmpty()) appendedQueueKeys.add(key)
            val appended = player.addToQueue(pick)
            if (key.isNotEmpty()) queueKeyByQueueUid[appended.queueUid] = key
            val at = player.queue.value.indexOfFirst { it.queueUid == appended.queueUid }
            if (at >= 0) {
                player.playAt(at)
                true
            } else {
                false
            }
        }
        if (played) {
            sessionPlayedVideoIds.add(videoId)
            publishFromPlayer(force = true)
        }
        return played
    }

    fun sendReaction(reactionId: String, onError: (String) -> Unit) {
        val code = sessionCode
        if (!isValidReactionId(reactionId)) {
            onError("That reaction isn't available.")
            return
        }
        if (sessionScope == null || code.isEmpty()) {
            onError("You're not in a Jam.")
            return
        }
        val now = clockMs()
        if (!canSendReaction(lastReactionSentAtMs, now)) {
            onError("Wait a moment before sending another reaction.")
            return
        }
        scope.launch {
            val creds = currentCreds
            if (creds == null) {
                onError("You're not in a Jam.")
                return@launch
            }
            val item = JSONObject()
            item.put("reactionId", reactionId)
            item.put("senderUid", creds.uid)
            item.put("senderName", creds.displayName.ifEmpty { "Someone" })
            item.put("sentAtMs", serverTimestampJson())
            try {
                withToken { c -> rest.postChildItem(code, "reactions", item, c.idToken) }
                lastReactionSentAtMs = clockMs()
            } catch (e: Exception) {
                Log.w(TAG, "Jam reaction failed: ${e.message}")
                onError(friendlyJamError(e))
            }
        }
    }


    fun toggleVote(item: JamQueueItem, onResult: (String) -> Unit) {
        val code = sessionCode
        if (sessionScope == null || code.isEmpty()) {
            onResult("You're not in a Jam.")
            return
        }
        if (item.key.isBlank()) {
            onResult("That song is no longer in the Jam queue.")
            return
        }
        val snap = snapshotFlow.value
        val votedByMe = currentCreds?.uid?.takeIf { it.isNotEmpty() }?.let { uid ->
            snap?.voteMap?.get(item.key)?.contains(uid)
        } == true
        scope.launch {
            val creds = currentCreds
            if (creds == null) {
                onResult("You're not in a Jam.")
                return@launch
            }
            try {
                withToken { c ->
                    if (toggleVoteAction(votedByMe) == VoteToggle.REMOVE) {
                        rest.deleteNode("jam/$code/votes/${item.key}/${creds.uid}", c.idToken)
                    } else {
                        val body = JSONObject().put(creds.uid, true)
                        rest.patchNode("jam/$code/votes/${item.key}", body, c.idToken)
                    }
                }
                onResult("")
            } catch (e: Exception) {
                Log.w(TAG, "Jam vote failed: ${e.message}")
                onResult(friendlyJamError(e))
            }
        }
    }

    fun sendChatMessage(rawText: String, onError: (String) -> Unit) {
        val code = sessionCode
        val text = sanitizeChatText(rawText)
        if (text == null) {
            onError("Write something first.")
            return
        }
        if (sessionScope == null || code.isEmpty()) {
            onError("You're not in a Jam.")
            return
        }
        val now = clockMs()
        if (!canSendChat(lastChatSentAtMs, now)) {
            onError("Wait a moment before sending another message.")
            return
        }
        scope.launch {
            val creds = currentCreds
            if (creds == null) {
                onError("You're not in a Jam.")
                return@launch
            }
            val item = JSONObject()
            item.put("senderUid", creds.uid)
            item.put("senderName", creds.displayName.ifEmpty { "Someone" })
            item.put("text", text)
            item.put("sentAtMs", serverTimestampJson())
            try {
                withToken { c -> rest.postChildItem(code, "messages", item, c.idToken) }
                lastChatSentAtMs = clockMs()
                val pruneKeys = chatKeysToPrune(snapshotFlow.value?.messages.orEmpty())
                for (key in pruneKeys) {
                    runCatching {
                        withToken { c -> rest.deleteNode("jam/$code/messages/$key", c.idToken) }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Jam chat failed: ${e.message}")
                onError(friendlyJamError(e))
            }
        }
    }

    fun setSharedControl(enabled: Boolean, onResult: (String) -> Unit) {
        val code = sessionCode
        if (sessionScope == null || code.isEmpty()) {
            onResult("You're not in a Jam.")
            return
        }
        if (role != JamRole.HOST) {
            onResult("Only the host can change who controls playback.")
            return
        }
        scope.launch {
            try {
                withToken { c ->
                    val body = JSONObject().put("sharedControl", enabled)
                    rest.patchNode("jam/$code", body, c.idToken)
                }
                onResult("")
            } catch (e: Exception) {
                Log.w(TAG, "Jam shared-control write failed: ${e.message}")
                onResult(friendlyJamError(e))
            }
        }
    }

    fun requestPlaybackControl(
        action: JamControlAction,
        positionMs: Long = 0L,
        onResult: (String) -> Unit,
    ) {
        val code = sessionCode
        if (sessionScope == null || code.isEmpty()) {
            onResult("You're not in a Jam.")
            return
        }
        if (role != JamRole.GUEST) {
            onResult("You're not a guest in this Jam.")
            return
        }
        if (snapshotFlow.value?.sharedControl != true) {
            onResult("Only the host can control playback during a Jam.")
            return
        }
        scope.launch {
            val creds = currentCreds
            if (creds == null) {
                onResult("You're not in a Jam.")
                return@launch
            }
            val req = JSONObject()
            req.put("action", action.wireName)
            req.put("positionMs", positionMs)
            req.put("senderUid", creds.uid)
            req.put("senderName", creds.displayName.ifEmpty { "Someone" })
            req.put("sentAtMs", serverTimestampJson())
            try {
                withToken { c -> rest.postChildItem(code, "controlRequests", req, c.idToken) }
                onResult("")
            } catch (e: Exception) {
                Log.w(TAG, "Jam control request failed: ${e.message}")
                onResult(friendlyJamError(e))
            }
        }
    }

    private suspend fun hostControlRequestWatch() {
        snapshotFlow.collect { snap ->
            if (snap == null) return@collect
            val now = clockMs()
            for (req in snap.controlRequests) {
                val fresh = isControlRequestFresh(req, now)
                val allowed = shouldApplyControlRequest(snap.sharedControl, req, now)
                if (!fresh || !allowed) {
                    runCatching {
                        withToken { c ->
                            rest.deleteNode("jam/$sessionCode/controlRequests/${req.key}", c.idToken)
                        }
                    }
                    appliedControlRequestKeys.add(req.key)
                    continue
                }
                if (req.key in appliedControlRequestKeys) continue
                appliedControlRequestKeys.add(req.key)
                val applied = runCatching { applyControlRequest(req) }
                    .onFailure { Log.w(TAG, "Jam control request ${req.key} failed: ${it.message}") }
                    .getOrDefault(false)
                runCatching {
                    withToken { c ->
                        rest.deleteNode("jam/$sessionCode/controlRequests/${req.key}", c.idToken)
                    }
                }
                if (!applied) {
                    Log.w(TAG, "Jam control request ${req.key} could not be applied")
                }
            }
        }
    }

    private suspend fun applyControlRequest(req: JamControlRequest): Boolean {
        if (!sessionActive || role != JamRole.HOST) return false
        withContext(Dispatchers.Main) {
            when (req.action) {
                JamControlAction.TOGGLE -> player.togglePlay()
                JamControlAction.NEXT -> player.next()
                JamControlAction.PREVIOUS -> player.previous()
                JamControlAction.SEEK -> player.seekTo(req.positionMs.coerceAtLeast(0L))
            }
        }
        publishFromPlayer(force = true)
        return true
    }

    private suspend fun hostVoteOrderWatch() {
        snapshotFlow.collect { snap ->
            if (snap == null) return@collect
            val upcoming = upcomingJamQueue(snap.queue, snap.state)
            val effectiveKeys = sortUpcomingByVotes(upcoming, voteCounts(snap.voteMap)).map { it.key }
            runCatching { reorderLocalQueue(effectiveKeys) }
            val stale = staleVoteKeys(
                snap.voteMap,
                upcoming.map { it.key }.toSet(),
                snap.state?.queueKey.orEmpty(),
            )
            for (key in stale) {
                runCatching {
                    withToken { c -> rest.deleteNode("jam/$sessionCode/votes/$key", c.idToken) }
                }
            }
        }
    }


    private fun startSession(code: String, newRole: JamRole, creds: JamCredentials, seedJson: JSONObject? = null) {
        teardown()
        player.clearRadio()
        player.clearAutoplay()
        player.setJamPrivateOverride(true)
        currentCreds = creds
        sessionCode = code
        role = newRole
        endedHandled = false
        hadContent = false
        appendedQueueKeys.clear()
        queueKeyByQueueUid.clear()
        consumedThroughKeyLocal = ""
        sessionPlayedVideoIds.clear()
        appliedJumpRequestKeys.clear()
        appliedReorderRequestKeys.clear()
        appliedControlRequestKeys.clear()
        lastChatSentAtMs = 0L
        autoplayInFlight = false
        lastPublished = null
        lastSnapshotAtMs = 0L
        lastStateVersionKey = ""
        stateReceivedAtMs = 0L
        audiblePublishedKey = null
        publishDegraded = false
        prefetchAttemptAtMs.clear()
        lastReactionSentAtMs = 0L
        followVersionKey = ""
        followAttempts = 0
        followTick = 0L
        followLastAttemptTick = -100L
        followLastPosMs = 0L
        followLastPosAtMs = 0L
        followPrevTickPosMs = 0L
        followBufferingSinceMs = 0L
        followEndedSinceMs = 0L
        followHealthyTicks = 0
        followProblemInternal = null
        clockOffsetMs = runCatching { rest.getServerTimeOffset(creds.idToken) }.getOrDefault(0L)
        val seed = seedJson ?: runCatching {
            rest.getSessionJson(code, creds.idToken)
        }.getOrNull()
        nodeJson = seed ?: JSONObject()
        val snap = parseJamSnapshot(nodeJson)
        snapshotFlow.value = snap
        if (snap != null) {
            hadContent = true
            lastSnapshotAtMs = clockMs()
            snap.state?.videoId?.takeIf { it.isNotEmpty() }?.let { sessionPlayedVideoIds.add(it) }
            val playedMarker = snap.state?.consumedThroughKey.orEmpty()
            if (playedMarker.isNotEmpty()) {
                for (item in snap.queue) {
                    if (item.key <= playedMarker) sessionPlayedVideoIds.add(item.videoId)
                }
            }
            snap.state?.queueKey?.takeIf { it.isNotEmpty() }?.let { qk ->
                snap.queue.firstOrNull { it.key == qk }?.let { sessionPlayedVideoIds.add(it.videoId) }
            }
            val seedMarker = snap.state?.consumedThroughKey.orEmpty()
            if (newRole == JamRole.HOST && seedMarker.isNotEmpty()) {
                consumedThroughKeyLocal = seedMarker
            }
            noteStateReceipt(snap)
        }
        connection = JamConnection.CONNECTING
        transport = ""
        _guestLocked.value = (newRole == JamRole.GUEST)
        publishUi()
        val sScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        sessionScope = sScope
        sessionActive = true
        if (newRole == JamRole.HOST) {
            player.onAudibleStart = { trackId, generation ->
                onAudibleStart(trackId, generation)
            }
            player.onTrackEndedNatural = { endedTrack ->
                onNaturalTrackEnd(endedTrack)
            }
        } else {
            player.onTrackEndedNatural = null
        }
        publishUi()
        sScope.launch { streamLoop() }
        sScope.launch { heartbeatLoop() }
        sScope.launch { presenceTicker() }
        if (newRole == JamRole.HOST) {
            sScope.launch { hostPublishLoop() }
            sScope.launch { hostSeekWatch() }
            sScope.launch { hostQueueWatch() }
            sScope.launch { hostJumpRequestWatch() }
            sScope.launch { hostReorderRequestWatch() }
            sScope.launch { hostControlRequestWatch() }
            sScope.launch { hostVoteOrderWatch() }
        } else {
            sScope.launch { guestApplyLoop() }
            sScope.launch { guestConvergenceTicker() }
            sScope.launch { guestDriftTicker() }
            sScope.launch { guestHoldPauseWatch() }
            sScope.launch { guestFollowWatch() }
            sScope.launch { guestSafetyPoll() }
        }
    }

    private fun teardown() {
        sessionActive = false
        player.onAudibleStart = null
        player.onTrackEndedNatural = null
        player.setJamPrivateOverride(null)
        sessionPlayedVideoIds.clear()
        appliedJumpRequestKeys.clear()
        appliedReorderRequestKeys.clear()
        appliedControlRequestKeys.clear()
        lastChatSentAtMs = 0L
        autoplayInFlight = false
        scope.launch {
            withContext(Dispatchers.Main) {
                runCatching { player.setPlaybackRate(1.0f) }
            }
        }
        prefetchAttemptAtMs.clear()
        lastReactionSentAtMs = 0L
        queueKeyByQueueUid.clear()
        consumedThroughKeyLocal = ""
        followVersionKey = ""
        followAttempts = 0
        followTick = 0L
        followLastAttemptTick = -100L
        followLastPosMs = 0L
        followLastPosAtMs = 0L
        followPrevTickPosMs = 0L
        followBufferingSinceMs = 0L
        followEndedSinceMs = 0L
        followHealthyTicks = 0
        followProblemInternal = null
        rest.cancelStream()
        sessionScope?.cancel()
        sessionScope = null
        sessionCode = ""
        currentCreds = null
        nodeJson = JSONObject()
        snapshotFlow.value = null
        connection = JamConnection.IDLE
        transport = ""
        publishDegraded = false
        _guestLocked.value = false
        _uiState.value = JamUiState()
    }

    private fun onAudibleStart(trackId: String, generation: Int) {
        if (!sessionActive || role != JamRole.HOST) return
        val key = "$trackId@$generation"
        if (key == audiblePublishedKey) return
        audiblePublishedKey = key
        publishFromPlayer(force = true)
    }


    private fun memberJson(creds: JamCredentials): JSONObject {
        val o = JSONObject()
        o.put("name", creds.displayName.ifEmpty { "Someone" })
        o.put("photoUrl", creds.photoUrl)
        o.put("lastSeenMs", serverTimestampJson())
        return o
    }

    private suspend fun <T> withToken(block: (JamCredentials) -> T): T {
        var creds = currentCreds ?: throw SessionGone()
        try {
            return block(creds)
        } catch (e: JamRest.JamRestException) {
            if (e.code != 401) throw e
            creds = try {
                sync.jamCredentialsOrThrow(forceRefresh = true)
            } catch (e: JamAuthInvalid) {
                throw SessionGone()
            } catch (e: JamAuthTransient) {
                throw JamTransient()
            }
            currentCreds = creds
            return block(creds)
        }
    }

    private fun noteStateReceipt(snap: JamSnapshot?) {
        val st = snap?.state ?: return
        if (st.versionKey != lastStateVersionKey) {
            lastStateVersionKey = st.versionKey
            stateReceivedAtMs = clockMs()
        }
    }

    private fun onSseEvent(event: JamRest.SseEvent) {
        if (event.kind != "put" && event.kind != "patch") return
        nodeJson = mergeSseEvent(nodeJson, event.path, event.data, event.kind == "patch")
        val snap = parseJamSnapshot(nodeJson)
        if (snap != null) {
            hadContent = true
            lastSnapshotAtMs = clockMs()
            noteStateReceipt(snap)
            snapshotFlow.value = snap
            publishUi()
        }
        if (connection != JamConnection.LIVE) {
            connection = JamConnection.LIVE
            transport = "SSE"
            publishUi()
        }
    }

    private fun onPolledSnapshot(json: JSONObject?) {
        if (json == null) {
            if (hadContent) onNodeGone()
            return
        }
        nodeJson = json
        val snap = parseJamSnapshot(json)
        if (snap != null) {
            hadContent = true
            lastSnapshotAtMs = clockMs()
            noteStateReceipt(snap)
            snapshotFlow.value = snap
            publishUi()
        }
    }

    private fun onNodeGone() {
        if (role == JamRole.GUEST && !endedHandled) {
            endedHandled = true
            showToast(appContext, "The Jam session has ended.")
            teardown()
        }
    }

    private suspend fun streamLoop() {
        var sseFailures = 0
        while (sessionActive) {
            var streamOk = false
            try {
                connection = JamConnection.CONNECTING
                publishUi()
                withToken { creds ->
                    rest.streamSession(
                        sessionCode,
                        creds.idToken,
                        onConnected = {
                            connection = JamConnection.LIVE
                            transport = "SSE"
                            publishUi()
                        },
                        onEvent = ::onSseEvent,
                    )
                }
                streamOk = true
                sseFailures = 0
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: SessionGone) {
                if (!sessionActive) return
                Log.w(TAG, "Jam session expired")
                showToast(appContext, "Session expired, sign in again.")
                teardown()
                return
            } catch (e: JamRest.SseStalledException) {
                Log.w(TAG, "Jam SSE stalled — falling back to polling")
                pollingFallback()
                sseFailures = 0
                continue
            } catch (e: Exception) {
                Log.w(TAG, "Jam stream failed: ${e.message}")
            }
            if (streamOk) {
                delay(1000L)
                continue
            }
            sseFailures++
            if (sseFailures >= 3) {
                pollingFallback()
                sseFailures = 0
            } else {
                connection = JamConnection.RECONNECTING
                publishUi()
                delay((500L shl sseFailures.coerceAtMost(3)).coerceAtMost(8000L))
            }
        }
    }

    private suspend fun pollingFallback() {
        connection = JamConnection.RECONNECTING
        transport = "Polling"
        publishUi()
        val pollUntil = clockMs() + 30_000L
        while (sessionActive && clockMs() < pollUntil) {
            try {
                val json = withToken { c -> rest.getSessionJson(sessionCode, c.idToken) }
                onPolledSnapshot(json)
                if (connection != JamConnection.LIVE) {
                    connection = JamConnection.LIVE
                    publishUi()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: SessionGone) {
                if (!sessionActive) return
                showToast(appContext, "Session expired, sign in again.")
                teardown()
                return
            } catch (e: Exception) {
                connection = JamConnection.RECONNECTING
                publishUi()
            }
            delay(1500L)
        }
    }

    private suspend fun guestSafetyPoll() {
        while (sessionActive) {
            delay(safetyPollIntervalMs)
            if (!sessionActive || role != JamRole.GUEST) continue
            if (clockMs() - lastSnapshotAtMs < safetyPollIntervalMs) continue
            runCatching {
                val json = withToken { c -> rest.getSessionJson(sessionCode, c.idToken) }
                onPolledSnapshot(json)
            }
        }
    }

    private suspend fun heartbeatLoop() {
        while (sessionActive) {
            delay(10_000L)
            runCatching {
                withToken { c ->
                    rest.patchNode(
                        "jam/$sessionCode/members/${c.uid}",
                        memberJson(c),
                        c.idToken,
                    )
                }
            }
        }
    }

    private suspend fun presenceTicker() {
        while (sessionActive) {
            delay(5_000L)
            publishUi()
        }
    }


    private fun publishFromPlayer(force: Boolean) {
        val sScope = sessionScope ?: return
        val track = player.currentTrack.value ?: return
        track.youtubeVideoId?.takeIf { it.isNotEmpty() }?.let { sessionPlayedVideoIds.add(it) }
        val videoId = track.youtubeVideoId.orEmpty()
        val playing = player.isPlaying.value
        val position = player.positionMs.value
        val now = clockMs()
        val last = lastPublished
        val isNewTrack = last?.videoId != videoId
        val isFlip = last == null || isNewTrack || last.playing != playing
        if (!force && !isNewTrack && last != null &&
            last.playing == playing &&
            abs(last.positionMs - position) < 1500L &&
            now - last.atMs < 3000L
        ) {
            return
        }
        lastPublished = Published(videoId, playing, position, now)
        val snapQueue = snapshotFlow.value?.queue.orEmpty()
        val currentKey = queueKeyByQueueUid[track.queueUid].orEmpty()
        if (currentKey.isNotEmpty()) {
            consumedThroughKeyLocal =
                advanceConsumedThrough(snapQueue, consumedThroughKeyLocal, currentKey)
        }
        val snapshotMarker = snapshotFlow.value?.state?.consumedThroughKey.orEmpty()
        if (snapshotMarker.isNotEmpty()) {
            consumedThroughKeyLocal =
                advanceConsumedThrough(snapQueue, consumedThroughKeyLocal, snapshotMarker)
        }
        val state = JamState(
            videoId = videoId,
            title = track.title,
            artist = track.artist,
            artworkUrl = track.imageUrl.orEmpty(),
            durationMs = player.durationMs.value.takeIf { it > 0 } ?: track.durationMs,
            positionMs = position,
            playing = playing,
            updatedAtMs = 0L, 
            queueKey = currentKey,
            consumedThroughKey = consumedThroughKeyLocal,
        )
        sScope.launch {
            var attempt = 0
            while (true) {
                try {
                    withToken { c ->
                        rest.patchNode(
                            "jam/$sessionCode/state",
                            jamStateToJson(state, includeServerTimestamp = true),
                            c.idToken,
                        )
                    }
                    if (publishDegraded) {
                        publishDegraded = false
                        publishUi()
                    }
                    return@launch
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: SessionGone) {
                    return@launch
                } catch (e: Exception) {
                    attempt++
                    if (!isFlip || attempt > 2 || !sessionActive) {
                        Log.w(TAG, "Jam publish failed after $attempt attempt(s): ${e.message}")
                        val mine = Published(videoId, playing, position, now)
                        if (lastPublished == mine) lastPublished = null
                        if (isFlip && sessionActive) {
                            publishDegraded = true
                            publishUi()
                        }
                        return@launch
                    }
                    delay(300L)
                }
            }
        }
    }

    private suspend fun hostPublishLoop() {
        combine(player.currentTrack, player.isPlaying) { track, _ -> track }
            .collect {
                publishFromPlayer(force = false)
            }
    }

    private suspend fun hostSeekWatch() {
        var lastPos = -1L
        var lastAt = 0L
        var lastPeriodicAtMs = 0L
        var wasPlaying = false
        while (sessionActive) {
            delay(250L)
            val pos = player.positionMs.value
            val now = clockMs()
            val playing = player.isPlaying.value
            if (playing) {
                if (!wasPlaying) {
                    wasPlaying = true
                    lastPeriodicAtMs = now
                } else if (now - lastPeriodicAtMs >= positionPublishIntervalMs) {
                    val videoId = player.currentTrack.value?.youtubeVideoId.orEmpty()
                    if (videoId.isNotEmpty()) {
                        publishFromPlayer(force = true)
                        lastPeriodicAtMs = now
                    }
                }
            } else {
                wasPlaying = false
            }
            if (lastPos >= 0 && playing) {
                val expected = lastPos + (now - lastAt)
                if (abs(pos - expected) > 2000L) {
                    publishFromPlayer(force = true)
                }
            }
            lastPos = pos
            lastAt = now
        }
    }

    private suspend fun hostQueueWatch() {
        snapshotFlow.collect { snap ->
            if (snap == null) return@collect
            for (item in snap.queue) {
                if (item.key in appendedQueueKeys) continue
                appendedQueueKeys.add(item.key)
                val track = item.toTrack()
                val appended = withContext(Dispatchers.Main) { player.addToQueue(track) }
                queueKeyByQueueUid[appended.queueUid] = item.key
            }
        }
    }


    private fun maybePrefetchNext() {
        if (!sessionActive || role != JamRole.GUEST) return
        val snap = snapshotFlow.value ?: return
        val stateVideoId = snap.state?.videoId
        val currentVideoId = player.currentTrack.value?.youtubeVideoId
        if (stateVideoId != null && stateVideoId != currentVideoId) {
            return
        }
        val now = clockMs()
        prefetchAttemptAtMs.entries.removeAll { now - it.value > 60_000L }
        for (videoId in prefetchTargetVideoIds(snap.queue, snap.state, currentVideoId)) {
            if (player.hasPrefetchedStream(videoId)) continue
            val lastAttempt = prefetchAttemptAtMs[videoId] ?: 0L
            if (now - lastAttempt < PREFETCH_COOLDOWN_MS) continue
            prefetchAttemptAtMs[videoId] = now
            runCatching { player.prefetchStream(videoId) }
        }
    }

    private fun applyDriftCorrection(st: JamState) {
        if (player.isBuffering.value || !player.isPlaying.value) return
        if (player.currentTrack.value?.youtubeVideoId != st.videoId) return
        val expected = expectedPositionMs(st, clockMs(), stateReceivedAtMs)
        when (driftCorrection(player.positionMs.value, expected, player.currentPlaybackRate())) {
            DriftCorrection.SEEK -> {
                player.setPlaybackRate(1.0f)
                player.seekTo(expected)
            }
            DriftCorrection.SPEED_UP -> player.setPlaybackRate(DRIFT_RATE_SPEED_UP)
            DriftCorrection.SLOW_DOWN -> player.setPlaybackRate(DRIFT_RATE_SLOW_DOWN)
            DriftCorrection.RESET_RATE -> player.setPlaybackRate(1.0f)
            DriftCorrection.NONE -> Unit
        }
    }

    private suspend fun guestApplyLoop() {
        var lastVersionSeen = ""
        snapshotFlow.collect { snap ->
            if (snap == null) return@collect
            if (snap.ended && !endedHandled) {
                endedHandled = true
                showToast(appContext, "The Jam session has ended.")
                teardown()
                return@collect
            }
            if (snap.hostUid.isEmpty() && hadContent && snap.state == null &&
                snap.members.isEmpty() && snap.queue.isEmpty()
            ) {
                onNodeGone()
                return@collect
            }
            publishUi()
            maybePrefetchNext()
            val st = snap.state ?: return@collect
            if (st.versionKey == lastVersionSeen) return@collect
            lastVersionSeen = st.versionKey
            val newVideoId = st.videoId
            if (newVideoId.isNotBlank() &&
                newVideoId != player.currentTrack.value?.youtubeVideoId
            ) {
                runCatching { player.prefetchStream(newVideoId) }
            }
            withContext(Dispatchers.Main) { applyStateToPlayer(st) }
            publishUi()
        }
    }

    private fun applyStateToPlayer(st: JamState) {
        if (st.videoId.isBlank()) {
            return
        }
        val current = player.currentTrack.value
        if (current?.youtubeVideoId == st.videoId) {
            if (st.playing) {
                if (!player.isPlaying.value) player.resume()
                applyDriftCorrection(st)
            } else {
                if (player.isPlaying.value) player.pause()
                player.setPlaybackRate(1.0f)
                val expected = expectedPositionMs(st, clockMs(), stateReceivedAtMs)
                if (needsSeek(player.positionMs.value, expected)) {
                    player.seekTo(expected)
                }
            }
            return
        }
        val track = Track(
            id = "ytm:${st.videoId}",
            title = st.title,
            artist = st.artist,
            source = Source.YOUTUBE_MUSIC,
            engine = Engine.YOUTUBE,
            durationMs = st.durationMs,
            youtubeVideoId = st.videoId,
            imageUrl = st.artworkUrl.takeIf { it.isNotEmpty() },
        )
        player.playTrack(track)
    }

    private suspend fun guestHoldPauseWatch() {
        player.isPlaying.collect { playing ->
            if (!playing) return@collect
            val st = snapshotFlow.value?.state ?: return@collect
            if (st.videoId.isBlank() || st.playing) return@collect
            val vid = player.currentTrack.value?.youtubeVideoId ?: return@collect
            if (vid == st.videoId) {
                withContext(Dispatchers.Main) {
                    player.pause()
                    player.setPlaybackRate(1.0f)
                }
            }
        }
    }

    private suspend fun guestConvergenceTicker() {
        while (sessionActive) {
            delay(2000L)
            val snap = snapshotFlow.value ?: continue
            val st = snap.state ?: continue
            if (st.videoId.isBlank()) continue
            if (!isSnapshotFresh()) continue
            maybePrefetchNext()
            withContext(Dispatchers.Main) {
                val current = player.currentTrack.value
                if (current?.youtubeVideoId != st.videoId) {
                    applyStateToPlayer(st)
                    return@withContext
                }
                if (player.isBuffering.value) return@withContext
                if (st.playing && !player.isPlaying.value) {
                    player.resume()
                } else if (!st.playing && player.isPlaying.value) {
                    player.pause()
                    player.setPlaybackRate(1.0f)
                    val expected = expectedPositionMs(st, clockMs(), stateReceivedAtMs)
                    if (needsSeek(player.positionMs.value, expected)) {
                        player.seekTo(expected)
                    }
                }
            }
        }
    }

    private suspend fun guestDriftTicker() {
        while (sessionActive) {
            delay(2000L)
            val snap = snapshotFlow.value ?: continue
            val st = snap.state ?: continue
            if (!st.playing || st.videoId.isBlank()) continue
            if (!isSnapshotFresh()) continue
            withContext(Dispatchers.Main) {
                applyDriftCorrection(st)
            }
        }
    }

    private suspend fun guestFollowWatch() {
        while (sessionActive) {
            delay(followWatchIntervalMs)
            followTick++
            if (role != JamRole.GUEST) continue
            val snap = snapshotFlow.value ?: continue
            val st = snap.state
            val now = clockMs()
            if (st == null || st.videoId.isBlank() || !st.playing || !isSnapshotFresh()) {
                followLastPosMs = player.positionMs.value
                followLastPosAtMs = now
                followPrevTickPosMs = player.positionMs.value
                followBufferingSinceMs = 0L
                followEndedSinceMs = 0L
                followHealthyTicks = 0
                if (followProblemInternal != null) setFollowProblem(null)
                continue
            }
            if (st.versionKey != followVersionKey) {
                followVersionKey = st.versionKey
                followAttempts = 0
                followLastAttemptTick = -100L
                followLastPosMs = player.positionMs.value
                followLastPosAtMs = now
                followPrevTickPosMs = player.positionMs.value
                followBufferingSinceMs = 0L
                followEndedSinceMs = 0L
                followHealthyTicks = 0
                if (followProblemInternal != null) setFollowProblem(null)
            }
            val current = player.currentTrack.value
            if (current?.youtubeVideoId != st.videoId) {
                followLastPosMs = player.positionMs.value
                followLastPosAtMs = now
                followPrevTickPosMs = player.positionMs.value
                continue
            }
            val pos = player.positionMs.value
            val dur = player.durationMs.value
            val playing = player.isPlaying.value
            val buffering = player.isBuffering.value
            if (pos != followLastPosMs) {
                followLastPosMs = pos
                followLastPosAtMs = now
            }
            if (buffering) {
                if (followBufferingSinceMs == 0L) followBufferingSinceMs = now
            } else {
                followBufferingSinceMs = 0L
            }
            val atEnd = dur > 0L && pos >= dur - 300L && !playing && !buffering
            if (atEnd) {
                if (followEndedSinceMs == 0L) followEndedSinceMs = now
            } else {
                followEndedSinceMs = 0L
            }
            val endedStuck = atEnd && followEndedSinceMs != 0L &&
                now - followEndedSinceMs >= followWatchIntervalMs
            val stalledClaim = playing && !buffering &&
                now - followLastPosAtMs >= followStallMs
            val bufferingStuck = buffering && followBufferingSinceMs != 0L &&
                now - followBufferingSinceMs >= followBufferStallMs
            val stuck = endedStuck || stalledClaim || bufferingStuck
            val advancing = playing && !buffering && pos > followPrevTickPosMs + 100L
            followPrevTickPosMs = pos
            if (!stuck) {
                if (advancing) {
                    followHealthyTicks++
                    if (followHealthyTicks >= 2) {
                        followAttempts = 0
                        followLastAttemptTick = -100L
                        if (followProblemInternal != null) setFollowProblem(null)
                    }
                } else {
                    followHealthyTicks = 0
                }
                continue
            }
            followHealthyTicks = 0
            if (followAttempts >= 3) {
                setFollowProblem(
                    "Couldn't play the host's song. The Jam is still live — " +
                        "try leaving and rejoining.",
                )
                continue
            }
            val ticksSinceAttempt = followTick - followLastAttemptTick
            val backoffTicks = when (followAttempts) {
                0 -> 0L
                1 -> 3L
                else -> 5L
            }
            if (ticksSinceAttempt < backoffTicks) {
                if (followAttempts > 0) {
                    setFollowProblem(
                        "Having trouble following the host's audio — retrying…",
                    )
                }
                continue
            }
            followAttempts++
            followLastAttemptTick = followTick
            withContext(Dispatchers.Main) { player.playTrack(current) }
            followLastPosMs = player.positionMs.value
            followLastPosAtMs = clockMs()
            followBufferingSinceMs = 0L
            followEndedSinceMs = 0L
        }
    }

    private fun isSnapshotFresh(): Boolean {
        if (lastSnapshotAtMs <= 0L) return false
        return clockMs() - lastSnapshotAtMs < 30_000L
    }


    internal fun currentUidForChatUi(): String = currentCreds?.uid.orEmpty()

    private fun publishUi() {
        val snap = snapshotFlow.value
        val now = clockMs()
        val freshMembers = snap?.members
            ?.filter { isMemberFresh(it.lastSeenMs, now, clockOffsetMs) }
            .orEmpty()
        val shared = snap?.sharedControl == true
        val locked = role == JamRole.GUEST && sessionScope != null && !shared
        if (_guestLocked.value != locked) _guestLocked.value = locked
        val ownUid = currentCreds?.uid.orEmpty()
        val counts = voteCounts(snap?.voteMap.orEmpty())
        val rawUpcoming = upcomingJamQueue(snap?.queue.orEmpty(), snap?.state)
        val votedUpcoming = sortUpcomingByVotes(rawUpcoming, counts)
        val hostMember = snap?.members?.firstOrNull { it.uid == snap.hostUid }
        val hostAway = role == JamRole.GUEST && snap != null &&
            (hostMember == null || !isHostFresh(hostMember.lastSeenMs, now, clockOffsetMs))
        val st = snap?.state
        _uiState.value = JamUiState(
            active = sessionScope != null,
            role = role,
            code = sessionCode,
            hostName = snap?.hostName.orEmpty(),
            connection = if (publishDegraded && sessionScope != null) {
                JamConnection.RECONNECTING
            } else {
                connection
            },
            transport = transport,
            members = freshMembers,
            queue = snap?.queue.orEmpty(),
            upcomingQueue = votedUpcoming,
            nowTitle = st?.title.orEmpty(),
            nowArtist = st?.artist.orEmpty(),
            hostLocalOnly = st != null && st.videoId.isBlank(),
            waitingForHost = sessionScope != null && st == null,
            hostAway = hostAway,
            recentReactions = pruneReactions(snap?.reactions.orEmpty(), now),
            followProblem = followProblemInternal,
            sharedControl = shared,
            canControl = role == JamRole.HOST || shared,
            voteCounts = counts,
            votedKeys = snap?.voteMap.orEmpty()
                .filter { (_, voters) -> ownUid.isNotEmpty() && ownUid in voters }
                .keys,
            messages = snap?.messages.orEmpty(),
            orbitMembers = snap?.members.orEmpty()
                .filter { isOrbitMemberFresh(it.lastSeenMs, now, clockOffsetMs) },
        )
    }

    private fun friendlyJamError(e: Exception): String {
        return when (e) {
            is SessionGone -> "Session expired, sign in again."
            is JamTransient -> "Couldn't reach the Jam session — check your internet and try again."
            is JamRest.JamRestException ->
                when {
                    e.code == 401 -> "Session expired, sign in again."
                    else -> "Couldn't reach the Jam session — check your internet and try again."
                }
            is java.io.IOException -> "No internet — try again later."
            else -> e.message?.takeIf { it.isNotBlank() }
                ?: "Something went wrong — try again."
        }
    }

    companion object {
        private const val TAG = "Jam"
    }
}
