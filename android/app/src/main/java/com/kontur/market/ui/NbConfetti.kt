package com.kontur.market

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import kotlinx.coroutines.delay
import nl.dionsegijn.konfetti.compose.KonfettiView
import nl.dionsegijn.konfetti.compose.rememberKonfettiState
import nl.dionsegijn.konfetti.core.Party
import nl.dionsegijn.konfetti.core.Position
import nl.dionsegijn.konfetti.core.emitter.Emitter
import nl.dionsegijn.konfetti.core.models.Shape
import java.util.concurrent.TimeUnit

/**
 * 3.22 (Konfetti): a burst of confetti for a win. Every window has its own layer — the app and each sheet (a sheet is
 * a dialog window of its own), so the burst is drawn above whatever the person is looking at. Nothing is drawn while
 * motion is calm ([calmMotion]) or in previews and snapshots.
 */
internal val LocalCelebrate = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
internal fun CelebrateLayer(content: @Composable () -> Unit) {
    val state = rememberKonfettiState()
    val still = calmMotion
    val inspection = LocalInspectionMode.current
    val burst: () -> Unit = remember(state, still, inspection) { { if (!still && !inspection) state.start(winParties()) } }
    CompositionLocalProvider(LocalCelebrate provides burst) {
        Box {
            content()
            if (!still && !inspection) KonfettiView(state, Modifier.matchParentSize())
        }
    }
}

/** A win is celebrated once — [key] is kept, so the event page does not burst again every time it is opened. */
@Composable
internal fun CelebrateOnce(key: String, after: Long = 450) {
    val context = LocalContext.current
    val celebrate = LocalCelebrate.current
    val still = calmMotion
    val inspection = LocalInspectionMode.current
    val latest by rememberUpdatedState(celebrate)
    LaunchedEffect(key, still, inspection) {
        if (still || inspection || Prefs.celebrated(context, key)) return@LaunchedEffect
        delay(after)
        Prefs.markCelebrated(context, key)
        latest()
    }
}

/** Two cannons from the lower corners of the screen, in the «Полутень» colours. */
internal fun winParties(): List<Party> = listOf(confettiCannon(0.0, 300), confettiCannon(1.0, 240))

internal val CONFETTI_COLOURS = listOf(0x7048E0, 0xC2307A, 0x0E7C93, 0x4FDF9C, 0xE8B23A, 0xB9A6F5)

private fun confettiCannon(x: Double, angle: Int) = Party(
    angle = angle,
    spread = 42,
    speed = 22f,
    maxSpeed = 52f,
    damping = .9f,
    colors = CONFETTI_COLOURS,
    shapes = listOf(Shape.Square, Shape.Circle, Shape.Rectangle(.42f)),
    timeToLive = 2600,
    position = Position.Relative(x, .78),
    emitter = Emitter(duration = 260, TimeUnit.MILLISECONDS).max(70),
)

/** 3.22: how a sale went against the average buying price; null — not a filled sale or nothing to compare with. */
internal fun saleGain(done: TicketResult, buyAvg: Double?): Double? {
    val avg = done.avg
    if (!done.ok || done.bought || done.filled <= 0 || avg == null || buyAvg == null) return null
    return done.filled * (avg - buyAvg) - done.fees
}
