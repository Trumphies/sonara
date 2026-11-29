package com.sonara.app.ui.screens

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonara.app.R
import com.sonara.app.data.JAM_STACK_MAX_DEFAULT
import com.sonara.app.data.JamConnection
import com.sonara.app.data.JamMember
import com.sonara.app.data.JamUiState
import com.sonara.app.data.jamAvatarStack
import com.sonara.app.ui.SonaraState
import com.sonara.app.ui.showToast
import com.sonara.app.ui.theme.AccentFill
import com.sonara.app.ui.theme.BottomCluster
import com.sonara.app.ui.theme.OnAccent
import com.sonara.app.ui.theme.StageBg
import com.sonara.app.ui.theme.Corners
import com.sonara.app.ui.theme.CurrentTokens
import com.sonara.app.ui.theme.InkBlack
import com.sonara.app.ui.theme.InkMuted


@Composable
fun rememberGuestLocked(state: SonaraState): Boolean {
    val locked by state.jam.guestLocked.collectAsState()
    return locked
}

fun jamHostOnlyToast(context: Context) {
    showToast(context, "Only the host can control playback during a Jam.")
}

@Composable
fun JamMemberStack(
    members: List<JamMember>,
    maxShown: Int = JAM_STACK_MAX_DEFAULT,
    avatarSize: Dp = 18.dp,
    borderColor: Color,
    extraBackground: Color = InkBlack,
    extraTextColor: Color = Color.White,
    modifier: Modifier = Modifier,
) {
    val stack = jamAvatarStack(members, maxShown)
    if (stack.shown.isEmpty() && stack.extra == 0) return
    val step = avatarSize * 0.55f
    val slots = stack.shown.size + if (stack.extra > 0) 1 else 0
    val totalWidth = avatarSize + step * (slots - 1).coerceAtLeast(0)
    Box(modifier.size(totalWidth, avatarSize)) {
        stack.shown.forEachIndexed { index, member ->
            JamMemberAvatar(
                member = member,
                size = avatarSize,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = step * index),
                ringColor = borderColor,
            )
        }
        if (stack.extra > 0) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = step * stack.shown.size)
                    .size(avatarSize)
                    .clip(CircleShape)
                    .background(extraBackground)
                    .border(1.5.dp, borderColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "+${stack.extra}",
                    fontSize = (avatarSize.value * 0.42f).sp,
                    fontWeight = FontWeight.Black,
                    color = extraTextColor,
                )
            }
        }
    }
}

@Composable
fun JamEntryPill(
    state: SonaraState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val jamState by state.jam.uiState.collectAsState()
    val active = jamState.active
    val members = jamState.members
    val darkGround = CurrentTokens.background.luminance() < 0.5f
    val lightDisc = AccentFill.luminance() >= 0.35f
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = if (active) "Open Jam session" else "Open Jam", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (active) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(AccentFill),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(
                        id = if (lightDisc) R.drawable.ic_jam_broadcast_light
                        else R.drawable.ic_jam_broadcast_on_orange,
                    ),
                    contentDescription = null,
                    tint = Color.Unspecified,
                    modifier = Modifier.size(22.dp),
                )
            }
        } else {
            Icon(
                painter = painterResource(
                    id = if (darkGround) R.drawable.ic_jam_broadcast_dark
                    else R.drawable.ic_jam_broadcast_light,
                ),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(28.dp),
            )
        }
        if (active && members.isNotEmpty()) {
            JamMemberStack(
                members = members,
                avatarSize = 18.dp,
                borderColor = CurrentTokens.background,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

internal fun jamStatusText(jamState: JamUiState): String {
    val base = when (jamState.connection) {
        JamConnection.CONNECTING -> "Connecting…"
        JamConnection.LIVE ->
            if (jamState.transport == "Polling") "Live • polling" else "Live • in sync"
        JamConnection.RECONNECTING -> "Connection lost — retrying…"
        JamConnection.OFFLINE -> "Offline"
        JamConnection.IDLE -> "Live"
    }
    return base + if (jamState.hostAway) " • Host away" else ""
}

internal fun shareJamCode(context: Context, state: SonaraState, code: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, state.jam.shareText(code))
    }
    context.startActivity(Intent.createChooser(send, "Share Jam code"))
}


@Composable
fun JamStatusChip(
    state: SonaraState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val jamState by state.jam.uiState.collectAsState()
    if (!jamState.active) return
    val currentTrack by state.player.currentTrack.collectAsState()
    val nowTitle = jamState.nowTitle.ifNotEmpty { currentTrack?.title ?: "" }
    val text = buildString {
        append("LIVE • ")
        append(jamState.code)
        append(" • ")
        append(jamState.members.size)
        append(" listening")
        if (nowTitle.isNotEmpty()) {
            append(" • ")
            append(nowTitle)
        }
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(BottomCluster.jamChipHeight)
            .clip(RoundedCornerShape(Corners.miniPlayer))
            .background(StageBg)
            .clickable(onClickLabel = "Open Jam session", onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(id = R.drawable.ic_jam_broadcast_dark),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(BottomCluster.jamChipIcon),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun JamSheetOverlay(
    state: SonaraState,
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    BackHandler(enabled = true, onBack = onDismiss)
    var dragY by remember { mutableStateOf(0f) }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(onClickLabel = "Close Jam session", onClick = onDismiss),
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.75f)
                .clip(RoundedCornerShape(topStart = Corners.sheet, topEnd = Corners.sheet))
                .background(MaterialTheme.colorScheme.background)
                .pointerInput(onDismiss) {
                    detectVerticalDragGestures(
                        onDragStart = { dragY = 0f },
                        onVerticalDrag = { _, dy -> dragY += dy },
                        onDragEnd = {
                            if (dragY > 100f) onDismiss()
                            dragY = 0f
                        },
                    )
                },
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(width = 40.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(InkMuted.copy(alpha = 0.5f)),
                )
            }
            JamSessionSheetContent(
                state = state,
                onClose = onDismiss,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
fun JamSessionSheetContent(
    state: SonaraState,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val jamState by state.jam.uiState.collectAsState()
    Column(modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        ) {
            Text(
                jamState.code,
                fontSize = 30.sp,
                fontWeight = FontWeight.Black,
                color = InkBlack,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Filled.ExpandMore,
                    contentDescription = "Collapse Jam session",
                    tint = InkBlack,
                )
            }
        }
        JamSessionBody(
            state = state,
            onOpenDetail = {},
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun JamLivePill(
    state: SonaraState,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val jamState by state.jam.uiState.collectAsState()
    if (!jamState.active) return
    val count = jamState.members.size
    val boxModifier = if (onClick != null) {
        modifier.clickable(onClickLabel = "Open Jam session", onClick = onClick)
    } else {
        modifier
    }
    Box(
        boxModifier
            .clip(RoundedCornerShape(Corners.pill))
            .background(AccentFill)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(id = R.drawable.ic_jam_broadcast_on_orange),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (count > 0) "LIVE • $count listening" else "LIVE",
                color = OnAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

private enum class PendingJamAction { CREATE, JOIN }


private fun String.ifNotEmpty(fallback: () -> String): String =
    if (isNotEmpty()) this else fallback()
