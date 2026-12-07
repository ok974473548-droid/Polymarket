package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal data class RepeatStage(val multiplier: Int, val waitMs: Long, val haptic: Boolean)

internal fun repeatStage(count: Int): RepeatStage {
    val haptic = count % 5 == 0
    return when {
        count > 20 -> RepeatStage(25, 70, haptic)
        count > 8 -> RepeatStage(5, 110, haptic)
        else -> RepeatStage(1, 170, haptic)
    }
}

internal suspend fun repeatWhilePressed(tick: (RepeatStage) -> Unit) {
    delay(380)
    var count = 0
    while (true) {
        val stage = repeatStage(++count)
        tick(stage)
        delay(stage.waitMs)
    }
}

@Composable
internal fun RepeatButton(label: String, glyph: String, enabled: Boolean, action: (Int) -> Unit) {
    val tick by rememberUpdatedState(action)
    val view = androidx.compose.ui.platform.LocalView.current
    Box(
        Modifier.size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Nb.bg2)
            .semantics {
                role = Role.Button
                contentDescription = label
                if (enabled)
                    onClick {
                        tick(1)
                        true
                    }
                else disabled()
            }
            .onKeyEvent { event ->
                if (enabled && event.type == KeyEventType.KeyUp && event.key in setOf(Key.Enter, Key.NumPadEnter, Key.Spacebar)) {
                    tick(1)
                    true
                } else false
            }
            .focusable(enabled)
            .pointerInput(enabled) {
                if (enabled)
                    detectTapGestures(
                        onPress = {
                            coroutineScope {
                                val timer = launch {
                                    repeatWhilePressed { stage ->
                                        tick(stage.multiplier)
                                        if (stage.haptic) view.feel(Feel.FrequentTick)
                                    }
                                }
                                try {
                                    if (tryAwaitRelease()) tick(1)
                                } finally {
                                    timer.cancel()
                                }
                            }
                        }
                    )
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, color = Nb.text)
    }
}
