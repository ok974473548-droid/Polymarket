package com.kontur.market

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** `holdTo` on the site: a tap runs the primary action and a steady touch opens its second action. */
@Composable
internal fun Modifier.holdToAction(
    enabled: Boolean,
    role: Role,
    clickLabel: String? = null,
    held: (Boolean) -> Unit,
    onTap: () -> Unit,
    onHold: (() -> Unit)?,
): Modifier {
    if (onHold == null) return clickable(enabled = enabled, role = role, onClickLabel = clickLabel, onClick = onTap)
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val pressed by rememberUpdatedState(held)
    val haptic = LocalHapticFeedback.current
    return semantics {
        this.role = role
        if (enabled) {
            onClick(clickLabel) { tap(); true }
            onLongClick("Пауза на время") { hold(); true }
        } else disabled()
    }.onKeyEvent { event ->
        if (!enabled || event.type != KeyEventType.KeyUp || event.key !in setOf(Key.Enter, Key.NumPadEnter, Key.Spacebar)) {
            false
        } else {
            if (event.isShiftPressed && event.key != Key.Spacebar) hold() else tap()
            true
        }
    }.focusable(enabled).pointerInput(enabled) {
        if (!enabled) return@pointerInput
        val slop = 9.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            pressed(true)
            try {
                val result = withTimeoutOrNull(480) {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        if (change == null || change.isConsumed || (change.position - down.position).getDistance() > slop) {
                            return@withTimeoutOrNull false
                        }
                        if (!change.pressed) {
                            change.consume()
                            return@withTimeoutOrNull true
                        }
                        if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.id == down.id && it.isConsumed }) {
                            return@withTimeoutOrNull false
                        }
                    }
                    @Suppress("UNREACHABLE_CODE")
                    false
                }
                if (result == null) {
                    pressed(false)
                    if (DisplayPrefs.vibration) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    hold()
                } else if (result) tap()
            } finally {
                pressed(false)
            }
        }
    }
}
