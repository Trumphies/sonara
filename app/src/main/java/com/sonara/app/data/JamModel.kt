package com.sonara.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom


private const val JAM_CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
const val JAM_CODE_LENGTH = 6

fun generateJamCode(random: SecureRandom = SecureRandom()): String {
    val sb = StringBuilder(JAM_CODE_LENGTH)
    repeat(JAM_CODE_LENGTH) {
        sb.append(JAM_CODE_ALPHABET[random.nextInt(JAM_CODE_ALPHABET.length)])
    }
    return sb.toString()
}

fun normalizeJamCode(raw: String): String =
    raw.uppercase().filter { it.isLetterOrDigit() && it != ' ' && it != '-' }

fun isValidJamCode(code: String): Boolean =
    code.length == JAM_CODE_LENGTH && code.all { it in JAM_CODE_ALPHABET }


const val JAM_DEEP_LINK_SCHEME = "sonara"

const val JAM_DEEP_LINK_SCHEME_LEGACY = "mixtune"
const val JAM_DEEP_LINK_HOST = "jam"

const val JAM_BRIDGE_HOST = "trumphies.github.io"

const val JAM_BRIDGE_HOST_LEGACY = "moloqo.github.io"

const val JAM_BRIDGE_PATH_PREFIX = "/sonara/jam/"

const val JAM_BRIDGE_PATH_PREFIX_LEGACY = "/mixtune/jam/"

fun jamDeepLinkUrl(code: String): String =
    "$JAM_DEEP_LINK_SCHEME://$JAM_DEEP_LINK_HOST/${normalizeJamCode(code)}"

fun jamShareUrl(code: String): String =
    "https://$JAM_BRIDGE_HOST$JAM_BRIDGE_PATH_PREFIX${normalizeJamCode(code)}"

fun isJamBridgeUri(raw: String?): Boolean {
    if (raw.isNullOrBlank()) return false
    val lower = raw.trim().lowercase()
    if (!lower.startsWith("https://")) return false
    val afterScheme = lower.substringAfter("://", "")
    val authority = afterScheme.substringBefore('/', "")
    if (authority != JAM_BRIDGE_HOST && authority != JAM_BRIDGE_HOST_LEGACY) return false
    val path = "/" + afterScheme.substringAfter('/', "")
        .substringBefore('?')
        .substringBefore('#')
    return path == "/sonara/jam" || path.startsWith(JAM_BRIDGE_PATH_PREFIX) ||
        path == "/mixtune/jam" || path.startsWith(JAM_BRIDGE_PATH_PREFIX_LEGACY)
}

fun isJamDeepLinkUri(raw: String?): Boolean {
    if (raw.isNullOrBlank()) return false
    val lower = raw.trim().lowercase()
    val custom = lower == "$JAM_DEEP_LINK_SCHEME://$JAM_DEEP_LINK_HOST" ||
        lower.startsWith("$JAM_DEEP_LINK_SCHEME://$JAM_DEEP_LINK_HOST/") ||
        lower == "$JAM_DEEP_LINK_SCHEME_LEGACY://$JAM_DEEP_LINK_HOST" ||
        lower.startsWith("$JAM_DEEP_LINK_SCHEME_LEGACY://$JAM_DEEP_LINK_HOST/")
    return custom || isJamBridgeUri(raw)
}

fun parseJamDeepLink(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val trimmed = raw.trim()
    if (!isJamDeepLinkUri(trimmed)) return null
    val lower = trimmed.lowercase()
    if (lower.startsWith("https://")) {
        val afterScheme = trimmed.substringAfter("://", "")
        val path = afterScheme.substringAfter('/', "")
            .substringBefore('?')
            .substringBefore('#')
        val segments = path.split('/').filter { it.isNotEmpty() }
        if (segments.size != 3) return null
        if (!segments[0].equals("sonara", ignoreCase = true) &&
            !segments[0].equals("mixtune", ignoreCase = true)
        ) return null
        if (!segments[1].equals("jam", ignoreCase = true)) return null
        val code = normalizeJamCode(segments[2])
        return if (isValidJamCode(code)) code else null
    }
    val afterScheme = trimmed.substringAfter("://", "")
    val path = afterScheme.substringAfter('/', "")
        .substringBefore('?')
        .substringBefore('#')
    val segments = path.split('/').filter { it.isNotEmpty() }
    if (segments.size != 1) return null
    val code = normalizeJamCode(segments[0])
    return if (isValidJamCode(code)) code else null
}

data class JamState(
    val videoId: String,
    val title: String,
    val artist: String,
    val artworkUrl: String,
    val durationMs: Long,
    val positionMs: Long,
    val playing: Boolean,
    val updatedAtMs: Long,
    val queueKey: String = "",
    val consumedThroughKey: String = "",
) {
    val versionKey: String get() = "$videoId@$updatedAtMs"
}

data class JamQueueItem(
    val key: String,
    val videoId: String,
    val title: String,
    val artist: String,
    val artworkUrl: String,
    val addedBy: String,
    val addedByName: String,
    val addedAtMs: Long,
)

data class JamMember(
    val uid: String,
    val name: String,
    val photoUrl: String,
    val lastSeenMs: Long,
)


data class JamJumpRequest(
    val key: String,
    val queueKey: String,
    val videoId: String,
    val senderUid: String,
    val senderName: String,
    val sentAtMs: Long,
)

const val JAM_JUMP_REQUEST_TTL_MS = 30_000L

fun isJumpRequestFresh(request: JamJumpRequest, nowMs: Long): Boolean =
    request.sentAtMs <= 0L || nowMs - request.sentAtMs < JAM_JUMP_REQUEST_TTL_MS

fun resolveJumpTarget(
    queue: List<JamQueueItem>,
    queueKey: String,
    videoId: String,
): JamQueueItem? {
    if (queueKey.isNotEmpty()) {
        queue.firstOrNull { it.key == queueKey }?.let { return it }
    }
    if (videoId.isNotEmpty()) {
        queue.firstOrNull { it.videoId == videoId }?.let { return it }
    }
    return null
}


data class JamReorderRequest(
    val key: String,
    val orderedKeys: List<String>,
    val senderUid: String,
    val senderName: String,
    val sentAtMs: Long,
)

const val JAM_REORDER_REQUEST_TTL_MS = 30_000L

fun isReorderRequestFresh(request: JamReorderRequest, nowMs: Long): Boolean =
    request.sentAtMs <= 0L || nowMs - request.sentAtMs < JAM_REORDER_REQUEST_TTL_MS

fun parseOrderedKeys(obj: JSONObject?, field: String): List<String> {
    if (obj == null) return emptyList()
    val raw = obj.opt(field) ?: return emptyList()
    val out = mutableListOf<String>()
    when (raw) {
        is JSONArray -> {
            for (i in 0 until raw.length()) {
                val v = raw.opt(i)
                if (v is String && v.isNotEmpty()) out.add(v)
            }
        }
        is JSONObject -> {
            val numericKeys = raw.keys().asSequence().toList()
                .mapNotNull { it.toIntOrNull()?.let { n -> n to it } }
                .sortedBy { it.first }
            for ((_, k) in numericKeys) {
                val v = raw.opt(k)
                if (v is String && v.isNotEmpty()) out.add(v)
            }
        }
        else -> Unit
    }
    return out
}

fun parseQueueOrder(json: JSONObject?): List<String> =
    parseOrderedKeys(json, "queueOrder")

fun applyQueueOrder(queue: List<JamQueueItem>, queueOrder: List<String>): List<JamQueueItem> {
    if (queueOrder.isEmpty()) return queue
    val byKey = queue.associateBy { it.key }
    val seen = LinkedHashSet<String>()
    val out = ArrayList<JamQueueItem>(queue.size)
    for (k in queueOrder) {
        val item = byKey[k] ?: continue
        if (seen.add(k)) out.add(item)
    }
    for (item in queue) {
        if (seen.add(item.key)) out.add(item)
    }
    return out
}

fun validateReorderKeys(currentUpcomingKeys: List<String>, requestedKeys: List<String>): Boolean {
    if (requestedKeys.size != currentUpcomingKeys.size) return false
    return requestedKeys.toSet() == currentUpcomingKeys.toSet()
}

fun buildReorderedQueueOrder(
    fullQueue: List<JamQueueItem>,
    currentUpcomingKeys: List<String>,
    newUpcomingKeys: List<String>,
): List<String>? {
    if (!validateReorderKeys(currentUpcomingKeys, newUpcomingKeys)) return null
    val upcomingSet = currentUpcomingKeys.toSet()
    val prefix = fullQueue.map { it.key }.filter { it !in upcomingSet }
    return prefix + newUpcomingKeys
}

fun reorderPlan(current: List<String>, target: List<String>): List<Pair<Int, Int>> {
    val model = current.toMutableList()
    val plan = mutableListOf<Pair<Int, Int>>()
    for (i in model.indices) {
        if (i >= target.size) break
        if (model[i] == target[i]) continue
        var j = -1
        for (k in i + 1 until model.size) {
            if (model[k] == target[i]) {
                j = k
                break
            }
        }
        if (j < 0) continue
        val x = model.removeAt(j)
        model.add(i, x)
        plan.add(j to i)
    }
    return plan
}


const val JAM_AUTOPLAY_MAX_RESOLVE_TRIES = 5

fun pickAutoplayTrack(
    candidates: List<Track>,
    playedVideoIds: Set<String>,
    queuedVideoIds: Set<String>,
    currentVideoId: String?,
    dislikedTrackIds: Set<String> = emptySet(),
    hiddenArtistKeys: Set<String> = emptySet(),
    hiddenTrackIds: Set<String> = emptySet(),
    recentTrackIds: Set<String> = emptySet(),
): Track? {
    val filter = JamFilterInputs(
        dislikedTrackIds = dislikedTrackIds,
        hiddenArtistKeys = hiddenArtistKeys,
        hiddenTrackIds = hiddenTrackIds,
        recentTrackIds = recentTrackIds,
    )
    for (track in candidates) {
        if (jamCandidateAllowed(track, playedVideoIds, queuedVideoIds, currentVideoId, filter)) {
            return track
        }
    }
    return null
}


const val JAM_REACTION_HEART = "heart"
const val JAM_REACTION_FIRE = "fire"
const val JAM_REACTION_CLAP = "clap"
const val JAM_REACTION_WOW = "wow"

val JAM_REACTION_IDS = listOf(
    JAM_REACTION_HEART,
    JAM_REACTION_FIRE,
    JAM_REACTION_CLAP,
    JAM_REACTION_WOW,
)

fun isValidReactionId(id: String): Boolean = id in JAM_REACTION_IDS

fun reactionEmoji(id: String): String = when (id) {
    JAM_REACTION_HEART -> "❤️"
    JAM_REACTION_FIRE -> "🔥"
    JAM_REACTION_CLAP -> "👏"
    JAM_REACTION_WOW -> "😮"
    else -> ""
}

data class JamReaction(
    val key: String,
    val reactionId: String,
    val senderUid: String,
    val senderName: String,
    val sentAtMs: Long,
)

const val JAM_REACTION_TTL_MS = 60_000L

fun pruneReactions(reactions: List<JamReaction>, nowMs: Long): List<JamReaction> =
    reactions.filter { it.sentAtMs > 0L && nowMs - it.sentAtMs < JAM_REACTION_TTL_MS }

const val JAM_REACTION_COOLDOWN_MS = 2_000L

fun canSendReaction(lastSentAtMs: Long, nowMs: Long, cooldownMs: Long = JAM_REACTION_COOLDOWN_MS): Boolean =
    nowMs - lastSentAtMs >= cooldownMs

data class JamChatMessage(
    val key: String,
    val senderUid: String,
    val senderName: String,
    val text: String,
    val sentAtMs: Long,
)


enum class JamControlAction(val wireName: String) {
    TOGGLE("toggle"),
    NEXT("next"),
    PREVIOUS("previous"),
    SEEK("seek"),
}

fun controlActionFromName(name: String): JamControlAction? =
    JamControlAction.entries.firstOrNull { it.wireName == name }

data class JamControlRequest(
    val key: String,
    val action: JamControlAction,
    val positionMs: Long,
    val senderUid: String,
    val senderName: String,
    val sentAtMs: Long,
)

data class JamSnapshot(
    val hostUid: String = "",
    val hostName: String = "",
    val state: JamState? = null,
    val queue: List<JamQueueItem> = emptyList(),
    val members: List<JamMember> = emptyList(),
    val reactions: List<JamReaction> = emptyList(),
    val jumpRequests: List<JamJumpRequest> = emptyList(),
    val reorderRequests: List<JamReorderRequest> = emptyList(),
    val voteMap: Map<String, Set<String>> = emptyMap(),
    val messages: List<JamChatMessage> = emptyList(),
    val sharedControl: Boolean = false,
    val controlRequests: List<JamControlRequest> = emptyList(),
    val ended: Boolean = false,
    val createdAtMs: Long = 0L,
) {
    val host: JamMember? get() = members.firstOrNull { it.uid == hostUid }
}

fun parseJamSnapshot(json: JSONObject?): JamSnapshot? {
    if (json == null) return null
    val hostObj = json.optJSONObject("host")
    val stateObj = json.optJSONObject("state")
    val state = stateObj?.let {
        JamState(
            videoId = it.optString("videoId"),
            title = it.optString("title"),
            artist = it.optString("artist"),
            artworkUrl = it.optString("artworkUrl"),
            durationMs = it.optLong("durationMs", 0L),
            positionMs = it.optLong("positionMs", 0L),
            playing = it.optBoolean("playing", false),
            updatedAtMs = it.optLong("updatedAtMs", 0L),
            queueKey = it.optString("queueKey", ""),
            consumedThroughKey = it.optString("consumedThroughKey", ""),
        )
    }
    val queue = mutableListOf<JamQueueItem>()
    val queueObj = json.optJSONObject("queue")
    if (queueObj != null) {
        val keys = queueObj.keys().asSequence().toList().sorted()
        for (key in keys) {
            val item = queueObj.optJSONObject(key) ?: continue
            queue.add(
                JamQueueItem(
                    key = key,
                    videoId = item.optString("videoId"),
                    title = item.optString("title"),
                    artist = item.optString("artist"),
                    artworkUrl = item.optString("artworkUrl"),
                    addedBy = item.optString("addedBy"),
                    addedByName = item.optString("addedByName"),
                    addedAtMs = item.optLong("addedAtMs", 0L),
                ),
            )
        }
    }
    val orderedQueue = applyQueueOrder(queue, parseQueueOrder(json))
    val members = mutableListOf<JamMember>()
    val membersObj = json.optJSONObject("members")
    if (membersObj != null) {
        for (uid in membersObj.keys()) {
            val m = membersObj.optJSONObject(uid) ?: continue
            members.add(
                JamMember(
                    uid = uid,
                    name = m.optString("name"),
                    photoUrl = m.optString("photoUrl"),
                    lastSeenMs = m.optLong("lastSeenMs", 0L),
                ),
            )
        }
    }
    val reactions = mutableListOf<JamReaction>()
    val reactionsObj = json.optJSONObject("reactions")
    if (reactionsObj != null) {
        val keys = reactionsObj.keys().asSequence().toList().sorted()
        for (key in keys) {
            val r = reactionsObj.optJSONObject(key) ?: continue
            val reactionId = r.optString("reactionId")
            if (!isValidReactionId(reactionId)) continue
            reactions.add(
                JamReaction(
                    key = key,
                    reactionId = reactionId,
                    senderUid = r.optString("senderUid"),
                    senderName = r.optString("senderName"),
                    sentAtMs = r.optLong("sentAtMs", 0L),
                ),
            )
        }
    }
    val jumpRequests = mutableListOf<JamJumpRequest>()
    val jumpRequestsObj = json.optJSONObject("jumpRequests")
    if (jumpRequestsObj != null) {
        val keys = jumpRequestsObj.keys().asSequence().toList().sorted()
        for (key in keys) {
            val r = jumpRequestsObj.optJSONObject(key) ?: continue
            jumpRequests.add(
                JamJumpRequest(
                    key = key,
                    queueKey = r.optString("queueKey"),
                    videoId = r.optString("videoId"),
                    senderUid = r.optString("senderUid"),
                    senderName = r.optString("senderName"),
                    sentAtMs = r.optLong("sentAtMs", 0L),
                ),
            )
        }
    }
    val reorderRequests = mutableListOf<JamReorderRequest>()
    val reorderRequestsObj = json.optJSONObject("reorderRequests")
    if (reorderRequestsObj != null) {
        val keys = reorderRequestsObj.keys().asSequence().toList().sorted()
        for (key in keys) {
            val r = reorderRequestsObj.optJSONObject(key) ?: continue
            val orderedKeys = parseOrderedKeys(r, "orderedKeys")
            if (orderedKeys.isEmpty()) continue
            reorderRequests.add(
                JamReorderRequest(
                    key = key,
                    orderedKeys = orderedKeys,
                    senderUid = r.optString("senderUid"),
                    senderName = r.optString("senderName"),
                    sentAtMs = r.optLong("sentAtMs", 0L),
                ),
            )
        }
    }
    return JamSnapshot(
        hostUid = hostObj?.optString("uid").orEmpty(),
        hostName = hostObj?.optString("name").orEmpty(),
        state = state,
        queue = orderedQueue,
        members = members,
        reactions = reactions,
        jumpRequests = jumpRequests,
        reorderRequests = reorderRequests,
        voteMap = parseVoteMap(json),
        messages = parseChatMessages(json),
        sharedControl = json.optBoolean("sharedControl", false),
        controlRequests = parseControlRequests(json),
        ended = json.optBoolean("ended", false),
        createdAtMs = json.optLong("createdAtMs", 0L),
    )
}

private fun parseVoteMap(json: JSONObject): Map<String, Set<String>> {
    val votesObj = json.optJSONObject("votes") ?: return emptyMap()
    val out = LinkedHashMap<String, Set<String>>()
    for (key in votesObj.keys()) {
        val votersObj = votesObj.optJSONObject(key) ?: continue
        val voters = LinkedHashSet<String>()
        for (uid in votersObj.keys()) {
            if (votersObj.optBoolean(uid, false)) voters.add(uid)
        }
        if (voters.isNotEmpty()) out[key] = voters
    }
    return out
}

private fun parseChatMessages(json: JSONObject): List<JamChatMessage> {
    val messagesObj = json.optJSONObject("messages") ?: return emptyList()
    val keys = messagesObj.keys().asSequence().toList().sorted()
    val out = ArrayList<JamChatMessage>(keys.size)
    for (key in keys) {
        val m = messagesObj.optJSONObject(key) ?: continue
        val text = m.optString("text")
        if (text.isEmpty()) continue
        out.add(
            JamChatMessage(
                key = key,
                senderUid = m.optString("senderUid"),
                senderName = m.optString("senderName"),
                text = text,
                sentAtMs = m.optLong("sentAtMs", 0L),
            ),
        )
    }
    return out
}

private fun parseControlRequests(json: JSONObject): List<JamControlRequest> {
    val reqObj = json.optJSONObject("controlRequests") ?: return emptyList()
    val keys = reqObj.keys().asSequence().toList().sorted()
    val out = ArrayList<JamControlRequest>(keys.size)
    for (key in keys) {
        val r = reqObj.optJSONObject(key) ?: continue
        val action = controlActionFromName(r.optString("action")) ?: continue
        out.add(
            JamControlRequest(
                key = key,
                action = action,
                positionMs = r.optLong("positionMs", 0L),
                senderUid = r.optString("senderUid"),
                senderName = r.optString("senderName"),
                sentAtMs = r.optLong("sentAtMs", 0L),
            ),
        )
    }
    return out
}

fun expectedPositionMs(state: JamState, nowMs: Long, receivedAtMs: Long): Long {
    if (!state.playing) return state.positionMs.coerceAtLeast(0L).capAtDuration(state.durationMs)
    val elapsed = (nowMs - receivedAtMs).coerceAtLeast(0L)
    return (state.positionMs + elapsed).capAtDuration(state.durationMs)
}

private fun Long.capAtDuration(durationMs: Long): Long =
    if (durationMs > 0L) coerceAtMost(durationMs) else this

fun needsSeek(localMs: Long, expectedMs: Long, thresholdMs: Long = 750L): Boolean {
    val diff = localMs - expectedMs
    return diff > thresholdMs || diff < -thresholdMs
}


const val DRIFT_RATE_SPEED_UP = 1.02f

const val DRIFT_RATE_SLOW_DOWN = 0.98f

const val DRIFT_RATE_SETTLED_BELOW_MS = 250L

const val DRIFT_RATE_SEEK_ABOVE_MS = 2000L

enum class DriftCorrection {
    NONE,
    SPEED_UP,
    SLOW_DOWN,
    RESET_RATE,
    SEEK,
}

fun driftCorrection(localMs: Long, expectedMs: Long, currentRate: Float): DriftCorrection {
    val diff = localMs - expectedMs
    if (diff > DRIFT_RATE_SEEK_ABOVE_MS || diff < -DRIFT_RATE_SEEK_ABOVE_MS) return DriftCorrection.SEEK
    if (diff > 750L) return DriftCorrection.SLOW_DOWN
    if (diff < -750L) return DriftCorrection.SPEED_UP
    if (currentRate != 1.0f && (diff < DRIFT_RATE_SETTLED_BELOW_MS && diff > -DRIFT_RATE_SETTLED_BELOW_MS)) {
        return DriftCorrection.RESET_RATE
    }
    return DriftCorrection.NONE
}

fun upcomingJamQueue(queue: List<JamQueueItem>, currentVideoId: String?): List<JamQueueItem> =
    upcomingJamQueue(queue, null, currentVideoId)

fun upcomingJamQueue(queue: List<JamQueueItem>, state: JamState?): List<JamQueueItem> =
    upcomingJamQueue(queue, state, state?.videoId)

private fun upcomingJamQueue(
    queue: List<JamQueueItem>,
    state: JamState?,
    currentVideoId: String?,
): List<JamQueueItem> {
    val marker = state?.consumedThroughKey.orEmpty()
    if (marker.isNotEmpty()) {
        val idx = queue.indexOfFirst { it.key == marker }
        if (idx >= 0) return queue.drop(idx + 1)
        return queue.filter { it.key > marker }
    }
    val currentKey = state?.queueKey.orEmpty()
    if (currentKey.isNotEmpty()) {
        val idx = queue.indexOfFirst { it.key == currentKey }
        if (idx >= 0) return queue.drop(idx + 1)
    }
    if (currentVideoId.isNullOrBlank()) return queue
    val idx = queue.indexOfFirst { it.videoId == currentVideoId }
    if (idx < 0) return queue
    return queue.drop(idx + 1)
}

fun advanceConsumedThrough(
    queue: List<JamQueueItem>,
    currentMarker: String,
    candidateKey: String,
): String {
    if (candidateKey.isEmpty()) return currentMarker
    if (currentMarker.isEmpty()) return candidateKey
    if (currentMarker == candidateKey) return currentMarker
    val curIdx = queue.indexOfFirst { it.key == currentMarker }
    val candIdx = queue.indexOfFirst { it.key == candidateKey }
    return if (curIdx >= 0 && candIdx >= 0) {
        if (candIdx > curIdx) candidateKey else currentMarker
    } else {
        if (candidateKey > currentMarker) candidateKey else currentMarker
    }
}


const val PREFETCH_TARGET_COUNT = 3

const val PREFETCH_COOLDOWN_MS = 10_000L

fun prefetchTargetVideoIds(
    queue: List<JamQueueItem>,
    state: JamState?,
    currentVideoId: String?,
    maxTargets: Int = PREFETCH_TARGET_COUNT,
): List<String> {
    if (maxTargets <= 0) return emptyList()
    val seen = LinkedHashSet<String>()
    for (item in upcomingJamQueue(queue, state)) {
        val vid = item.videoId
        if (vid.isBlank() || vid == currentVideoId || !seen.add(vid)) continue
        if (seen.size >= maxTargets) break
    }
    return seen.toList()
}

fun JamQueueItem.toTrack(): Track = Track(
    id = "ytm:$videoId",
    title = title,
    artist = artist,
    source = Source.YOUTUBE_MUSIC,
    engine = Engine.YOUTUBE,
    youtubeVideoId = videoId,
    imageUrl = artworkUrl.takeIf { it.isNotEmpty() },
)

fun isMemberFresh(lastSeenMs: Long, nowMs: Long, clockOffsetMs: Long, timeoutMs: Long = 90_000L): Boolean {
    if (lastSeenMs <= 0L) return false
    return (nowMs + clockOffsetMs) - lastSeenMs <= timeoutMs
}

fun isHostFresh(lastSeenMs: Long, nowMs: Long, clockOffsetMs: Long): Boolean =
    isMemberFresh(lastSeenMs, nowMs, clockOffsetMs, 60_000L)


fun mergeSseEvent(root: JSONObject, path: String, data: Any?, isPatch: Boolean): JSONObject {
    val copy = JSONObject(root.toString())
    val cleanPath = path.trim('/').takeIf { it.isNotEmpty() }
    if (cleanPath == null) {
        if (isPatch && data is JSONObject) {
            for (key in data.keys()) copy.put(key, data.get(key))
        } else if (data is JSONObject) {
            for (key in copy.keys().asSequence().toList()) copy.remove(key)
            for (key in data.keys()) copy.put(key, data.get(key))
        } else if (data == null || data == JSONObject.NULL) {
            for (key in copy.keys().asSequence().toList()) copy.remove(key)
        }
        return copy
    }
    val segments = cleanPath.split("/")
    if (isPatch && data is JSONObject) {
        val target = navigateTo(copy, segments, create = true) ?: return copy
        for (key in data.keys()) target.put(key, data.get(key))
    } else {
        setNested(copy, segments, data)
    }
    return copy
}

private fun navigateTo(root: JSONObject, segments: List<String>, create: Boolean): JSONObject? {
    var current = root
    for (segment in segments) {
        val next = current.optJSONObject(segment)
        if (next != null) {
            current = next
        } else if (create) {
            val created = JSONObject()
            current.put(segment, created)
            current = created
        } else {
            return null
        }
    }
    return current
}

private fun setNested(root: JSONObject, segments: List<String>, data: Any?) {
    if (segments.isEmpty()) return
    val parent = navigateTo(root, segments.dropLast(1), create = true) ?: return
    val last = segments.last()
    if (data == null || data == JSONObject.NULL) {
        parent.remove(last)
    } else {
        parent.put(last, data)
    }
}

fun jamStateToJson(state: JamState, includeServerTimestamp: Boolean = true): JSONObject {
    val o = JSONObject()
    o.put("videoId", state.videoId)
    o.put("title", state.title)
    o.put("artist", state.artist)
    o.put("artworkUrl", state.artworkUrl)
    o.put("durationMs", state.durationMs)
    o.put("positionMs", state.positionMs)
    o.put("playing", state.playing)
    o.put("queueKey", state.queueKey)
    o.put("consumedThroughKey", state.consumedThroughKey)
    if (includeServerTimestamp) {
        o.put("updatedAtMs", JSONObject().put(".sv", "timestamp"))
    } else {
        o.put("updatedAtMs", state.updatedAtMs)
    }
    return o
}

fun serverTimestampJson(): JSONObject = JSONObject().put(".sv", "timestamp")
