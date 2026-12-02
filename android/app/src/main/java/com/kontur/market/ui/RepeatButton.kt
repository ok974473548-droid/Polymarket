package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun RepeatButton(label: String, glyph: String, enabled: Boolean, action: (Int) -> Unit) {
    val tick by rememberUpdatedState(action)
    val haptic = LocalHapticFeedback.current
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
            .pointerInput(enabled) {
                if (enabled)
                    detectTapGestures(
                        onPress = {
                            coroutineScope {
                                var count = 0
                                val timer = launch {
                                    delay(380)
                                    while (true) {
                                        count++
                                        tick(if (count > 20) 25 else if (count > 8) 5 else 1)
                                        if (count % 5 == 0 && DisplayPrefs.vibration)
                                            haptic.performHapticFeedback(
                                                HapticFeedbackType.LongPress
                                            )
                                        delay(if (count > 20) 70 else if (count > 8) 110 else 170)
                                    }
                                }
                                try {
                                    if (tryAwaitRelease() && count == 0) tick(1)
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
