package com.sonara.app.data

import kotlin.math.PI
import kotlin.math.sin


data class FloatingReaction(
    val key: String,
    val reactionId: String,
    val senderName: String,
    val bornAtMs: Long,
    val seed: Float,
    val slot: Int = 0,
)

const val FLOATING_BURST_SIZE = 14

const val FLOATING_REACTION_MAX = 28

const val FLOATING_REACTION_LIFETIME_MS = 3500L

fun floatingSeedFor(key: String): Float {
    val h = key.hashCode() and 0xFFFF
    return h / 65535f
}

fun floatingSeedFor(key: String, slot: Int): Float {
    val h = "$key#$slot".hashCode() and 0xFFFF
    return h / 65535f
}

fun floatingDriftDp(seed: Float): Float = (seed * 2f - 1f) * 120f

fun floatingRotationDeg(seed: Float): Float = (seed * 2f - 1f) * 40f

fun floatingStartFraction(seed: Float): Float = 0.18f + seed * 0.64f

fun floatingBurstOffsetDp(slot: Int): Float = (slot - 6.5f) * 20f

fun floatingWobbleDeg(seed: Float, progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    val sign = if (seed < 0.5f) -1f else 1f
    return sin(p.toDouble() * PI).toFloat() * 12f * sign
}

fun floatingPopScale(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return when {
        p < 0.10f -> 0.6f + (1.28f - 0.6f) * (p / 0.10f)
        p < 0.22f -> 1.28f + (1f - 1.28f) * ((p - 0.10f) / 0.12f)
        else -> 1f
    }
}

fun floatingReactionProgress(nowMs: Long, bornAtMs: Long): Float {
    val elapsed = nowMs - bornAtMs
    if (elapsed <= 0L) return 0f
    if (elapsed >= FLOATING_REACTION_LIFETIME_MS) return 1f
    return elapsed.toFloat() / FLOATING_REACTION_LIFETIME_MS.toFloat()
}

fun pruneFloatingReactions(
    current: List<FloatingReaction>,
    nowMs: Long,
): List<FloatingReaction> =
    current.filter { nowMs - it.bornAtMs < FLOATING_REACTION_LIFETIME_MS }

fun dropOldestBursts(
    floaters: List<FloatingReaction>,
    max: Int,
): List<FloatingReaction> {
    var result = floaters
    while (result.size > max && result.isNotEmpty()) {
        val oldestKey = result.first().key
        result = result.filter { it.key != oldestKey }
    }
    return result
}

fun spawnFloatingReactions(
    current: List<FloatingReaction>,
    fresh: List<JamReaction>,
    nowMs: Long,
    max: Int = FLOATING_REACTION_MAX,
    animate: Boolean = true,
): List<FloatingReaction> {
    if (!animate || fresh.isEmpty()) return current
    val existingKeys = current.map { it.key }.toSet()
    val pruned = pruneFloatingReactions(current, nowMs)
    val spawned = fresh
        .filter { reaction -> reaction.key !in existingKeys }
        .flatMap { reaction ->
            (0 until FLOATING_BURST_SIZE).map { slot ->
                FloatingReaction(
                    key = reaction.key,
                    reactionId = reaction.reactionId,
                    senderName = reaction.senderName,
                    bornAtMs = nowMs,
                    seed = floatingSeedFor(reaction.key, slot),
                    slot = slot,
                )
            }
        }
    if (spawned.isEmpty()) return pruned
    return dropOldestBursts(pruned + spawned, max)
}
