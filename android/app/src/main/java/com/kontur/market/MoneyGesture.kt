package com.kontur.market

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun HoldWithdraw(enabled: Boolean, confirm: () -> Unit) {
    var holding by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(confirm)
    val haptics = LocalHapticFeedback.current
    val progress by animateFloatAsState(if (holding) 1f else 0f, if (holding) tween(1200, easing = LinearEasing) else snap(), label = "withdraw")
    Box(Modifier.fillMaxWidth().height(50.dp).clip(CircleShape).background(Nb.cardTop)
        .semantics { role = Role.Button; if (!enabled) disabled()
            onClick(label = "Подтвердить вывод") { if (enabled) latest(); enabled } }
        .pointerInput(enabled) { if (enabled) detectTapGestures(onPress = {
            coroutineScope {
                holding = true
                val commit = launch { delay(1200); if (DisplayPrefs.vibration) haptics.performHapticFeedback(HapticFeedbackType.LongPress); latest() }
                try { tryAwaitRelease() } finally { commit.cancel(); holding = false }
            }
        }) }, contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Nb.brandSoft))
        Text("Удерживайте, чтобы вывести", Modifier.align(Alignment.Center), color = if (enabled) Nb.text else Nb.muted)
    }
}


internal fun Modifier.peekAmount(): Modifier = if (!DisplayPrefs.hideMoney) this else pointerInput(Unit) {
    detectTapGestures(onPress = {
        coroutineScope {
            val reveal = launch { delay(450); DisplayPrefs.revealMoney = true }
            try { tryAwaitRelease() } finally { reveal.cancel(); DisplayPrefs.revealMoney = false }
        }
    })
}
