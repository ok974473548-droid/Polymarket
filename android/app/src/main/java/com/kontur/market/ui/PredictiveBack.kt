package com.kontur.market

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

/** И10: how far the system back gesture has travelled (0…1) and from which edge. */
@Stable
internal class BackPeek {
    var progress by mutableFloatStateOf(0f)
    var fromLeft by mutableStateOf(true)
}

/** The page follows the finger while the back gesture is held; letting go early leaves it in place. */
@Composable
internal fun rememberPredictiveBack(enabled: Boolean, onBack: () -> Unit): BackPeek {
    val peek = remember { BackPeek() }
    val back by rememberUpdatedState(onBack)
    PredictiveBackHandler(enabled) { events ->
        try {
            events.collect { event ->
                peek.progress = event.progress
                peek.fromLeft = event.swipeEdge == BackEventCompat.EDGE_LEFT
            }
            peek.progress = 0f
            back()
        } catch (cancelled: CancellationException) {
            peek.progress = 0f
            throw cancelled
        }
    }
    return peek
}

/** Material's predictive-back shape: up to 10% smaller, nudged away from the edge, corners rounding in. */
internal fun Modifier.backPeek(peek: BackPeek): Modifier = graphicsLayer {
    val p = siteEnter.transform(peek.progress.coerceIn(0f, 1f))
    if (p == 0f) return@graphicsLayer
    val scale = 1f - .1f * p
    scaleX = scale
    scaleY = scale
    transformOrigin = TransformOrigin(if (peek.fromLeft) 1f else 0f, .5f)
    translationX = (if (peek.fromLeft) 1f else -1f) * 8.dp.toPx() * p
    shape = RoundedCornerShape((28 * p).dp)
    clip = true
}
