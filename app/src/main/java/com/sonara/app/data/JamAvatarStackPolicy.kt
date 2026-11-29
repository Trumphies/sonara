package com.sonara.app.data


const val JAM_STACK_MAX_DEFAULT: Int = 3

const val JAM_STACK_MAX_SENYAP: Int = 2

data class JamAvatarStack(
    val shown: List<JamMember>,
    val extra: Int,
)

fun jamAvatarStack(members: List<JamMember>, maxShown: Int): JamAvatarStack {
    val cap = maxShown.coerceAtLeast(0)
    val shown = members.take(cap)
    return JamAvatarStack(shown = shown, extra = (members.size - shown.size).coerceAtLeast(0))
}

fun jamAvatarStackVisible(active: Boolean, members: List<JamMember>): Boolean =
    active && members.isNotEmpty()
