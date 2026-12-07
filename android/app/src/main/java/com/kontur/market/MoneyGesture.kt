package com.kontur.market

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun HoldWithdraw(enabled: Boolean, confirm: () -> Unit) {
    var holding by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(confirm)
    val view = androidx.compose.ui.platform.LocalView.current
    val progress by animateFloatAsState(if (holding) 1f else 0f, if (holding) tween(1200, easing = LinearEasing) else snap(), label = "withdraw")
    Box(Modifier.fillMaxWidth().height(50.dp).clip(CircleShape).background(Nb.cardTop)
        .semantics { role = Role.Button; if (!enabled) disabled()
            onClick(label = "Подтвердить вывод") { if (enabled) latest(); enabled } }
        .pointerInput(enabled) { if (enabled) detectTapGestures(onPress = {
            coroutineScope {
                holding = true
                val commit = launch {
                    delay(1200)
                    view.feel(Feel.Confirm)
                    latest()
                }
                try { tryAwaitRelease() } finally { commit.cancel(); holding = false }
            }
        }) }, contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Nb.brandSoft))
        Text("Удерживайте, чтобы вывести", Modifier.align(Alignment.Center), color = if (enabled) Nb.text else Nb.muted)
    }
}


/** A formatted amount retains its gesture when its text changes from a mask to a value. */
internal fun String.isMoneyFigure() = '$' in this || "••••" in this

@Composable
internal fun Modifier.peekMoneyFigure(value: String): Modifier =
    if (value.isMoneyFigure()) peekAmount() else this

internal fun maskedMoneyFigure(value: String): String =
    if (DisplayPrefs.masked && value.isMoneyFigure()) "••••" else value

@Composable
internal fun Modifier.peekAmount(): Modifier {
    val context = LocalContext.current
    if (!DisplayPrefs.hideMoney) return this
    return pointerInput(context) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val ownsReveal = !DisplayPrefs.revealMoney
            if (ownsReveal) {
                DisplayPrefs.revealMoney = true
                context.siteHaptic(8)
            }
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pressed = event.changes.any { it.id == down.id && it.pressed }
                } while (pressed)
            } finally {
                if (ownsReveal) DisplayPrefs.revealMoney = false
            }
        }
    }
}

@Composable
internal fun ResetMoneyPeekOnWindowBlur() {
    val view = LocalView.current
    DisposableEffect(view) {
        val listener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (!focused) DisplayPrefs.revealMoney = false
        }
        view.viewTreeObserver.addOnWindowFocusChangeListener(listener)
        onDispose {
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(listener)
            DisplayPrefs.revealMoney = false
        }
    }
}
