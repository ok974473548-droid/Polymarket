package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The .seg[data-scrub] highlight follows the finger. Only releasing over a new item selects it. */
@Composable
internal fun NbScrubSegment(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    initialDragFraction: Float? = null,
    fillWidth: Boolean = false,
) {
    if (options.isEmpty()) return
    val density = LocalDensity.current
    val feel = rememberFeel()
    val measurer = rememberTextMeasurer()
    val style = androidx.compose.material3.LocalTextStyle.current.copy(
        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp,
    )
    BoxWithConstraints(if (fillWidth) Modifier.fillMaxWidth() else Modifier) {
        val gap = 1.dp
        val widths = if (fillWidth) List(options.size) { (maxWidth - 6.dp - gap * (options.size - 1)) / options.size }
            else options.map { (_, text) -> with(density) {
            (measurer.measure(text, style).size.width.toDp() + 24.dp).coerceAtLeast(40.dp)
        } }
        val starts = widths.runningFold(0.dp) { left, width -> left + width + gap }
        val extent = starts.last() - gap
        var finger by remember(initialDragFraction) { mutableStateOf(initialDragFraction?.let { extent * it }) }
        val current by rememberUpdatedState(selected)
        val select by rememberUpdatedState(onSelect)
        fun under(x: androidx.compose.ui.unit.Dp) = widths.indices.firstOrNull { x in starts[it]..(starts[it] + widths[it]) }
        val hovered = finger?.let(::under)
        val active = hovered ?: options.indexOfFirst { it.first == selected }
        val width = widths.getOrNull(active) ?: 0.dp
        val left = if (hovered != null) (finger!! - width / 2).coerceIn(0.dp, extent - width)
            else starts.getOrNull(active) ?: 0.dp
        val (offset, span) = rememberGlide(left, width, animate = finger == null)
        Box(Modifier.nbWell(RoundedCornerShape(14.dp)).padding(start = 3.dp, end = 3.dp, top = 3.dp, bottom = 5.dp)
            .handlesOwnPull().pointerInput(options, widths) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        ?: return@awaitEachGesture
                    finger = drag.position.x.toDp()
                    try {
                        val released = horizontalDrag(drag.id) { change ->
                            val before = finger?.let(::under)
                            finger = change.position.x.toDp()
                            if (under(finger!!) != before) feel(Feel.Tick)
                            change.consume()
                        }
                        if (released) {
                            val up = currentEvent.changes.firstOrNull { !it.pressed }
                            val key = up?.let { under(it.position.x.toDp()) }?.let { options[it].first }
                            if (key != null && key != current) select(key)
                        }
                    } finally { finger = null }
                }
            }) {
            if (active >= 0) Box(Modifier.offset(x = offset).width(span).height(40.dp).nbTile(RoundedCornerShape(11.dp), edge = 2.dp))
            Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                options.forEachIndexed { i, (key, label) ->
                    Box(Modifier.width(widths[i]).height(40.dp).clip(RoundedCornerShape(11.dp))
                        .selectable(key == selected, role = Role.Tab) { if (key != selected) { feel(Feel.Tick); select(key) } },
                        contentAlignment = Alignment.Center) {
                        Text(label, color = if (active == i) Nb.text else Nb.muted, style = style, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
