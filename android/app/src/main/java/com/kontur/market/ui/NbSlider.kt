package com.kontur.market

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp

@Composable
internal fun NbSlider(
    value: Float,
    limits: ClosedFloatingPointRange<Float>,
    label: String,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    step: Float = (limits.endInclusive - limits.start) / 100f,
) {
    val span = limits.endInclusive - limits.start
    val bounded = value.coerceIn(limits)
    val fraction = if (span > 0f) (bounded - limits.start) / span else 0f
    val latest by rememberUpdatedState(onValueChange)
    var pressed by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    val thumbScale by animateFloatAsState(if (pressed || dragging) 1.15f else 1f,
        tween(if (LocalStill.current) 0 else 210, easing = siteEnter), label = "slider thumb")
    val gesture = if (enabled && span > 0f) {
        Modifier.pointerInput(limits) {
            detectTapGestures(
                onPress = {
                    pressed = true
                    try { tryAwaitRelease() } finally { pressed = false }
                },
                onTap = { point ->
                    val margin = 10.dp.toPx()
                    val travel = (size.width - 2 * margin).coerceAtLeast(1f)
                    latest(limits.start + (point.x - margin).div(travel).coerceIn(0f, 1f) * span)
                },
            )
        }.pointerInput(limits) {
            detectHorizontalDragGestures(
                onDragStart = { dragging = true },
                onDragEnd = { dragging = false },
                onDragCancel = { dragging = false },
            ) { change, _ ->
                val margin = 10.dp.toPx()
                val travel = (size.width - 2 * margin).coerceAtLeast(1f)
                latest(limits.start + (change.position.x - margin).div(travel).coerceIn(0f, 1f) * span)
            }
        }
    } else Modifier

    Canvas(modifier.fillMaxWidth().height(28.dp).then(gesture)
        .semantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(bounded, limits)
            if (enabled) setProgress { requested ->
                val next = requested.coerceIn(limits)
                if (next == bounded) false else { onValueChange(next); true }
            } else disabled()
        }
        .onKeyEvent { event ->
            if (!enabled || event.type != KeyEventType.KeyDown) return@onKeyEvent false
            val next = when (event.key) {
                Key.DirectionLeft, Key.DirectionDown -> bounded - step
                Key.DirectionRight, Key.DirectionUp -> bounded + step
                Key.MoveHome -> limits.start
                Key.MoveEnd -> limits.endInclusive
                else -> return@onKeyEvent false
            }
            onValueChange(next.coerceIn(limits))
            true
        }
        .focusable(enabled)) {
        val trackHeight = 6.dp.toPx()
        val track = Offset(0f, (size.height - trackHeight) / 2f)
        val ends = CornerRadius(trackHeight / 2f)
        val alpha = if (enabled) 1f else .45f
        drawRoundRect(Color.White.copy(alpha = .09f * alpha), track, Size(size.width, trackHeight), ends)
        val fill = size.width * fraction
        if (fill > 0f) drawRoundRect(
            Brush.horizontalGradient(listOf(Nb.brand.copy(alpha = alpha), Nb.brand2.copy(alpha = alpha)), endX = fill),
            track, Size(fill, trackHeight), ends,
        )
        val thumb = 10.dp.toPx()
        val center = Offset(thumb + (size.width - 2 * thumb).coerceAtLeast(0f) * fraction, size.height / 2f)
        drawCircle(Nb.brand.copy(alpha = .30f * alpha), (thumb + 4.dp.toPx()) * thumbScale, center)
        drawCircle(Color.White.copy(alpha = alpha), thumb * thumbScale, center)
    }
}
