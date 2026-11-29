package com.sonara.app.data


fun voteCounts(voteMap: Map<String, Set<String>>): Map<String, Int> =
    voteMap.mapValues { it.value.size }

fun sortUpcomingByVotes(
    upcoming: List<JamQueueItem>,
    counts: Map<String, Int>,
): List<JamQueueItem> {
    if (counts.isEmpty()) return upcoming
    return upcoming.sortedByDescending { counts[it.key] ?: 0 }
}

enum class VoteToggle { ADD, REMOVE }

fun toggleVoteAction(votedByMe: Boolean): VoteToggle =
    if (votedByMe) VoteToggle.REMOVE else VoteToggle.ADD


const val JAM_CHAT_MAX_LENGTH = 500

const val JAM_CHAT_COOLDOWN_MS = 1_000L

const val JAM_CHAT_KEEP_COUNT = 50

const val JAM_CHAT_PRUNE_THRESHOLD = 60

fun sanitizeChatText(raw: String, maxLength: Int = JAM_CHAT_MAX_LENGTH): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    return trimmed.take(maxLength)
}

fun canSendChat(lastSentAtMs: Long, nowMs: Long, cooldownMs: Long = JAM_CHAT_COOLDOWN_MS): Boolean =
    nowMs - lastSentAtMs >= cooldownMs

fun chatKeysToPrune(
    messages: List<JamChatMessage>,
    keep: Int = JAM_CHAT_KEEP_COUNT,
    threshold: Int = JAM_CHAT_PRUNE_THRESHOLD,
): List<String> {
    if (messages.size <= threshold) return emptyList()
    return messages.take(messages.size - keep).map { it.key }
}


const val JAM_CONTROL_REQUEST_TTL_MS = 30_000L

fun isControlRequestFresh(request: JamControlRequest, nowMs: Long): Boolean =
    request.sentAtMs <= 0L || nowMs - request.sentAtMs < JAM_CONTROL_REQUEST_TTL_MS

fun shouldApplyControlRequest(
    sharedControl: Boolean,
    request: JamControlRequest,
    nowMs: Long,
): Boolean = sharedControl && isControlRequestFresh(request, nowMs)


const val JAM_ORBIT_MEMBER_TIMEOUT_MS = 30_000L

fun isOrbitMemberFresh(
    lastSeenMs: Long,
    nowMs: Long,
    clockOffsetMs: Long,
    timeoutMs: Long = JAM_ORBIT_MEMBER_TIMEOUT_MS,
): Boolean {
    if (lastSeenMs <= 0L) return false
    return (nowMs + clockOffsetMs) - lastSeenMs <= timeoutMs
}

fun avatarHueFor(uid: String): Int {
    var h = 0
    for (ch in uid) h = (h * 31 + ch.code) % 360
    return if (h < 0) h + 360 else h
}

fun orbitAngles(count: Int): List<Float> {
    if (count <= 0) return emptyList()
    return List(count) { i -> -90f + i * 360f / count }
}

fun staleVoteKeys(
    voteMap: Map<String, Set<String>>,
    upcomingKeys: Set<String>,
    currentKey: String,
): Set<String> =
    voteMap.keys.filter { it !in upcomingKeys && it != currentKey }.toSet()
