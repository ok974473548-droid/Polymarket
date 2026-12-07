package com.kontur.market

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.gestures.snapTo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class SwipeReveal { Left, Right }

private enum class SwipeAnchor { Rest, OpenLeft, OpenRight, CommitLeft, CommitRight }

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SwipeRow(
    leftLabel: String,
    onLeft: () -> Unit,
    rightLabel: String,
    onRight: () -> Unit,
    enabled: Boolean = true,
    initialReveal: SwipeReveal? = null,
    backClosesReveal: Boolean = true,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val still = LocalStill.current
    val scope = rememberCoroutineScope()
    val view = androidx.compose.ui.platform.LocalView.current
    val left by rememberUpdatedState(onLeft)
    val right by rememberUpdatedState(onRight)
    val openWidth = with(density) { 116.dp.toPx() }
    val threshold = with(density) { 64.dp.toPx() }
    val row = remember(density, still) {
        AnchoredDraggableState(
            initialValue = when (initialReveal) {
                SwipeReveal.Left -> SwipeAnchor.OpenLeft
                SwipeReveal.Right -> SwipeAnchor.OpenRight
                null -> SwipeAnchor.Rest
            },
            positionalThreshold = { distance -> if (distance > openWidth) distance * .35f else threshold.coerceAtMost(distance * .8f) },
            velocityThreshold = { Float.POSITIVE_INFINITY },
            snapAnimationSpec = tween(if (still) 0 else 340, easing = siteEnter),
            decayAnimationSpec = androidx.compose.animation.core.exponentialDecay(),
        )
    }
    var rowWidth by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(row, enabled) {
        if (!enabled) row.snapTo(SwipeAnchor.Rest)
    }
    val settled = row.settledValue
    val open = enabled && (settled == SwipeAnchor.OpenLeft || settled == SwipeAnchor.OpenRight)
    BackHandler(open && backClosesReveal) { scope.launch { row.animateTo(SwipeAnchor.Rest) } }
    // И2: every swipe action is also a TalkBack action, so the gesture is never the only way in.
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).semantics {
        if (enabled) customActions = listOfNotNull(
            CustomAccessibilityAction(leftLabel) { left(); true },
            if (rightLabel.isNotEmpty()) CustomAccessibilityAction(rightLabel) { right(); true } else null,
        )
    }.onSizeChanged { measured ->
        if (measured.width <= 1 || measured.width.toFloat() == rowWidth) return@onSizeChanged
        val width = measured.width.toFloat()
        rowWidth = width
        val reveal = openWidth.coerceAtMost(width * .34f)
        row.updateAnchors(DraggableAnchors {
            SwipeAnchor.CommitLeft at -width
            SwipeAnchor.OpenLeft at -reveal
            SwipeAnchor.Rest at 0f
            if (rightLabel.isNotEmpty()) {
                SwipeAnchor.OpenRight at reveal
                SwipeAnchor.CommitRight at width
            }
        })
    }.pointerInput(enabled, rowWidth) {
        if (!enabled || rowWidth <= 0) return@pointerInput
        detectHorizontalDragGestures(
            onDragCancel = { scope.launch { row.animateTo(SwipeAnchor.Rest) } },
            onDragEnd = {
                val x = row.offset
                val target = when {
                    x < -rowWidth * .35f -> SwipeAnchor.CommitLeft
                    x > rowWidth * .35f -> SwipeAnchor.CommitRight
                    x < -threshold -> SwipeAnchor.OpenLeft
                    x > threshold -> SwipeAnchor.OpenRight
                    else -> SwipeAnchor.Rest
                }
                scope.launch {
                    if (target == SwipeAnchor.CommitLeft || target == SwipeAnchor.CommitRight) {
                        view.feel(Feel.Confirm)
                        row.animateTo(target)
                        row.snapTo(SwipeAnchor.Rest)
                        if (target == SwipeAnchor.CommitLeft) left() else right()
                    } else {
                        row.animateTo(target)
                    }
                }
            },
        ) { change, delta ->
            change.consume()
            val before = row.offset
            row.dispatchRawDelta(delta)
            if (abs(before) <= rowWidth * .35f && abs(row.offset) > rowWidth * .35f) view.feel(Feel.Tick)
        }
    }) {
        val offset = row.offset.takeIf(Float::isFinite) ?: 0f
        if (offset != 0f) {
            val rightward = offset > 0
            val armed = abs(offset) > rowWidth * .35f
            val tint = if (rightward) Color(0xFFA17517) else Nb.red
            Box(Modifier.matchParentSize(), contentAlignment = if (rightward) Alignment.CenterStart else Alignment.CenterEnd) {
                Box(Modifier.width(with(density) { abs(offset).toDp() }).fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (armed) tint else tint.copy(alpha = .16f))
                    .then(if (open) Modifier.clickable(role = Role.Button) {
                        scope.launch {
                            row.animateTo(SwipeAnchor.Rest)
                            view.feel(Feel.Confirm)
                            if (rightward) right() else left()
                        }
                    } else Modifier), contentAlignment = Alignment.Center) {
                    Text(if (rightward) rightLabel else leftLabel, color = if (armed) Color(0xFF1B0B12) else if (rightward) tint else Color(0xFFA1172B),
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Box(Modifier.offset { IntOffset((row.offset.takeIf(Float::isFinite) ?: 0f).roundToInt(), 0) }) { content() }
    }
}
