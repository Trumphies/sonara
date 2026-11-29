package com.sonara.app.data

data class HeaderIdentity(
    val displayText: String,
    val initial: String?,
    val photoUrl: String?,
)

fun resolveHeaderIdentity(
    signedIn: Boolean,
    displayName: String,
    photoUrl: String,
): HeaderIdentity {
    val name = displayName.trim()
    if (!signedIn || name.isEmpty()) {
        return HeaderIdentity(displayText = "friend 👋", initial = null, photoUrl = null)
    }
    return HeaderIdentity(
        displayText = "$name 👋",
        initial = name.first().uppercaseChar().toString(),
        photoUrl = photoUrl.takeIf { it.isNotBlank() },
    )
}
