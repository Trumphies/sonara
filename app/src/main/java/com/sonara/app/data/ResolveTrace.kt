package com.sonara.app.data

data class ResolveAttempt(
    val step: String,
    val detail: String,
)

data class ResolveTrace(val attempts: List<ResolveAttempt>) {
    fun toDisplayLines(): List<String> = attempts.map { "${it.step} — ${it.detail}" }

    companion object {
        val EMPTY = ResolveTrace(emptyList())
    }
}
