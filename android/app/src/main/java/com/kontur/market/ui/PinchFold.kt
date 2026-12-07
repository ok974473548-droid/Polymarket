package com.kontur.market

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics

/** Н4: what a pinch does to grouped rows — fold every group (fingers together) or open every group (apart). */
internal fun pinchFoldVerdict(zoom: Float): Boolean? = when {
    zoom < .8f -> false
    zoom > 1.25f -> true
    else -> null
}

internal fun foldAll(keys: List<String>, open: Boolean) { keys.forEach { ListMemory.open[it] = open } }

/**
 * Н4: pinch a list of groups to fold them all, spread two fingers to open them all. One finger still scrolls;
 * the same two commands are TalkBack actions.
 */
@Composable
internal fun Modifier.pinchFold(keys: List<String>): Modifier {
    val feel = rememberFeel()
    val latest by rememberUpdatedState(keys)
    if (keys.isEmpty()) return this
    return semantics {
        customActions = listOf(
            CustomAccessibilityAction("Свернуть все группы") { foldAll(latest, false); true },
            CustomAccessibilityAction("Раскрыть все группы") { foldAll(latest, true); true },
        )
    }.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var zoom = 1f
            var done = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) break
                if (pressed.size < 2 || done) continue
                zoom *= event.calculateZoom()
                event.changes.forEach { it.consume() }
                pinchFoldVerdict(zoom)?.let { open ->
                    foldAll(latest, open)
                    feel(if (open) Feel.Confirm else Feel.Tick)
                    done = true
                }
            }
        }
    }
}
