package com.sonara.app.ui

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

enum class HapticKind {
    Tap,
    Confirm,
    Selection,
    LongPress,
}

@Composable
fun rememberHaptic(): (HapticKind) -> Unit {
    val view = LocalView.current
    return remember(view) {
        { kind ->
            val constant = when (kind) {
                HapticKind.Tap -> HapticFeedbackConstants.KEYBOARD_TAP
                HapticKind.Confirm -> HapticFeedbackConstants.CONTEXT_CLICK
                HapticKind.Selection -> HapticFeedbackConstants.VIRTUAL_KEY
                HapticKind.LongPress -> HapticFeedbackConstants.LONG_PRESS
            }
            view.performHapticFeedback(constant)
        }
    }
}

fun View.performHaptic(kind: HapticKind) {
    val constant = when (kind) {
        HapticKind.Tap -> HapticFeedbackConstants.KEYBOARD_TAP
        HapticKind.Confirm -> HapticFeedbackConstants.CONTEXT_CLICK
        HapticKind.Selection -> HapticFeedbackConstants.VIRTUAL_KEY
        HapticKind.LongPress -> HapticFeedbackConstants.LONG_PRESS
    }
    performHapticFeedback(constant)
}
