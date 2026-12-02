package com.kontur.market

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal data class GlideBounds(val left: Float, val width: Float) {
    val right: Float get() = left + width
}

private val glideEase = CubicBezierEasing(.3f, .9f, .3f, 1f)

internal fun glideBounds(from: GlideBounds, to: GlideBounds, progress: Float): GlideBounds {
    val t = progress.coerceIn(0f, 1f)
    if (t == 0f) return from
    if (t == 1f) return to
    val spread = if (to.left > from.left) GlideBounds(from.left, to.right - from.left)
    else GlideBounds(to.left, from.right - to.left)
    val (start, end, fraction) = if (t <= .42f) Triple(from, spread, t / .42f) else Triple(spread, to, (t - .42f) / .58f)
    return GlideBounds(start.left + (end.left - start.left) * fraction, start.width + (end.width - start.width) * fraction)
}

/** Share the mobile web indicator's 460 ms leading-edge motion between segmented controls. */
@Composable
internal fun rememberGlide(left: Dp, width: Dp, animate: Boolean = true): Pair<Dp, Dp> {
    val target = GlideBounds(left.value, width.value)
    val motion = animate && !LocalStill.current
    var start by remember { mutableStateOf(target) }
    var end by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(target, motion) {
        val current = glideBounds(start, end, progress.value)
        val glide = motion && current.width > 0 && target.width > 0 && current != target
        progress.snapTo(0f)
        start = if (glide) current else target
        end = target
        if (glide) progress.animateTo(1f, tween(460, easing = glideEase)) else progress.snapTo(1f)
    }
    val shown = if (motion) glideBounds(start, end, progress.value) else target
    return shown.left.dp to shown.width.dp
}
