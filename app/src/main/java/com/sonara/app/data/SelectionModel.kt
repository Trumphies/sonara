package com.sonara.app.data


data class Selection(val keys: Set<String> = emptySet()) {
    val count: Int get() = keys.size
    val isEmpty: Boolean get() = keys.isEmpty()

    fun toggle(key: String): Selection =
        if (key in keys) Selection(keys - key) else Selection(keys + key)

    fun with(key: String): Selection = Selection(keys + key)

    fun cleared(): Selection = Selection(emptySet())
}

fun selectionKey(scope: String, occurrenceKey: String): String = "$scope#$occurrenceKey"

fun occurrenceKeys(ids: List<String>): List<String> {
    val seen = HashMap<String, Int>()
    return ids.map { id ->
        val n = seen.getOrDefault(id, 0)
        seen[id] = n + 1
        "$id#$n"
    }
}

fun bulkQueueAllowed(jamActive: Boolean): Boolean = !jamActive
