package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first

@Composable
internal fun SheetActionFooter(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        content = content)
}

/** Natural width of a segment: every label on one line plus the cell and frame padding (follows the font scale). */
@Composable
internal fun segmentNaturalWidth(labels: List<String>, fontSize: androidx.compose.ui.unit.TextUnit = 13.sp): androidx.compose.ui.unit.Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = TextStyle(fontFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily, fontSize = fontSize, fontWeight = FontWeight.SemiBold)
    // equal cells: every cell is as wide as the widest label needs
    val widest = with(density) { labels.maxOf { measurer.measure(it, style).size.width.toDp() } }
    return (widest + 22.dp) * labels.size + 8.dp
}

/**
 * Web `.seg` with equal cells. 2.6.3: a label is never broken inside a word — when the labels do not fit on one
 * line each, the switch becomes the scrollable one (as the site's segment overflows sideways) instead of squeezing.
 */
@Composable
internal fun SiteSegment(labels: List<String>, selected: Int, modifier: Modifier = Modifier, previewIndex: Float? = null, onSelect: (Int) -> Unit) {
    if (labels.isEmpty()) return
    val natural = segmentNaturalWidth(labels)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (natural > maxWidth) {
            val opts = labels.mapIndexed { i, l -> i.toString() to l }
            SiteScrollableSegment(opts, selected.toString(), previewIndex) { onSelect(it.toInt()) }
            return@BoxWithConstraints
        }
        // Lab 11 «2а»: a well track, the chosen cell a raised white key
        Box(Modifier.fillMaxWidth().nbWell(RoundedCornerShape(14.dp)).padding(start = 3.dp, end = 3.dp, top = 3.dp, bottom = 5.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val width = maxWidth / labels.size
                val target = width * (previewIndex ?: selected.toFloat()).coerceIn(0f, labels.lastIndex.toFloat())
                val (offset, highlightWidth) = rememberGlide(target, width, animate = previewIndex == null)
                Box(Modifier.matchParentSize()) {
                    if (selected in labels.indices) Box(Modifier.offset(x = offset).width(highlightWidth).fillMaxHeight()
                        .nbTile(RoundedCornerShape(11.dp), edge = 2.dp))
                }
                Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                    labels.forEachIndexed { i, label ->
                        Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(11.dp))
                            .selectable(i == selected, role = Role.Tab) { onSelect(i) }.padding(horizontal = 4.dp, vertical = 3.dp),
                            contentAlignment = Alignment.Center) {
                            Text(label, color = if (i == selected) Nb.text else Nb.muted, fontSize = 13.sp,
                                fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SiteOptions(options: List<Pair<String, String>>, selected: String, modifier: Modifier = Modifier,
    previewIndex: Float? = null, select: (String) -> Unit) {
    SiteSegment(options.map { it.second }, options.indexOfFirst { it.first == selected }, modifier, previewIndex) { select(options[it].first) }
}

/** Web `.seg`: individual labels size their buttons, with a shared sliding highlight and horizontal overflow. */
@Composable
internal fun SiteScrollableSegment(options: List<Pair<String, String>>, selected: String, select: (String) -> Unit) {
    SiteScrollableSegment(options, selected, null, select)
}

@Composable
internal fun SiteScrollableSegment(options: List<Pair<String, String>>, selected: String, previewIndex: Float?, select: (String) -> Unit) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = TextStyle(fontFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
    val widths = with(density) { options.map { (_, label) -> textMeasurer.measure(label, style).size.width.toDp() + 26.dp } }
    val index = options.indexOfFirst { it.first == selected }
    val distance = 2.dp
    val target = if (index >= 0) widths.take(index).fold(0.dp) { total, width -> total + width + distance } else 0.dp
    val activeWidth = widths.getOrElse(index) { 0.dp }
    val preview = previewIndex?.coerceIn(0f, options.lastIndex.coerceAtLeast(0).toFloat())
    val lower = preview?.toInt() ?: index
    val blend = if (preview == null) 0f else preview - lower
    val from = widths.getOrElse(lower) { 0.dp }
    val to = widths.getOrElse(lower + 1) { from }
    val left = if (preview == null) target else widths.take(lower).fold(0.dp) { x, w -> x + w + distance } + (from + distance) * blend
    val (offset, width) = rememberGlide(left, from + (to - from) * blend, animate = preview == null)
    val scroll = rememberScrollState()
    val still = LocalStill.current
    LaunchedEffect(index, target, activeWidth, density) {
        if (index < 0) return@LaunchedEffect
        val viewport = snapshotFlow { scroll.viewportSize }.first { it > 0 }
        val (left, right) = with(density) { target.roundToPx() to (target + activeWidth).roundToPx() }
        val next = when {
            left < scroll.value -> left
            right > scroll.value + viewport -> right - viewport
            else -> scroll.value
        }.coerceIn(0, scroll.maxValue)
        if (next != scroll.value) {
            if (still) scroll.scrollTo(next) else scroll.animateScrollTo(next)
        }
    }
    // Lab 11 «4б»: a ruler in a well, the chosen cell raised white
    Box(Modifier.nbWell(RoundedCornerShape(14.dp))
        .padding(start = 3.dp, end = 3.dp, top = 3.dp, bottom = 5.dp).edgeFade(scroll).horizontalScroll(scroll)) {
        if (index >= 0) Box(Modifier.offset(x = offset).width(width).height(40.dp).nbTile(RoundedCornerShape(11.dp), edge = 2.dp))
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(distance)) {
            options.forEachIndexed { i, (key, label) ->
                Box(Modifier.width(widths[i]).height(40.dp).clip(RoundedCornerShape(11.dp)).selectable(i == index, role = Role.Tab) {
                    select(key)
                }, contentAlignment = Alignment.Center) {
                    Text(label, style = style, color = if (i == index) Nb.text else Nb.muted, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

internal data class SiteTabDrag(val indicator: Float, val translation: Float, val opacity: Float)

internal fun siteTabDrag(index: Int, count: Int, distance: Float, width: Float): SiteTabDrag {
    val next = if (distance < 0) index + 1 else index - 1
    val segment = if (next in 0 until count) (kotlin.math.abs(distance) / (width * .55f)).coerceAtMost(1f) else 0f
    val shift = if (next in 0 until count) distance else distance * .25f
    return SiteTabDrag(index + (next - index) * segment, shift * .9f, 1f - (kotlin.math.abs(shift) / width * .6f).coerceAtMost(.5f))
}

internal fun siteTabDragTarget(index: Int, count: Int, distance: Float, width: Float, ms: Long): Int? {
    val next = if (distance < 0) index + 1 else index - 1
    if (next !in 0 until count) return null
    val moved = kotlin.math.abs(distance)
    val fast = moved / ms.coerceAtLeast(1) > .5f
    return next.takeIf { moved > width * .28f || fast && moved > 40f }
}

/**
 * 2.6.3: fades the edge of a horizontally scrolling row on the side that still has content, like the site's
 * `mask-image` on `.seg` and tab rows — so a cut label reads as «there is more», not as a broken layout.
 * Put it before `horizontalScroll` so the fade stays on the viewport.
 */
internal fun Modifier.edgeFade(start: Boolean, end: Boolean, width: Dp = 22.dp): Modifier =
    if (!start && !end) this else this
        .graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            val w = width.toPx().coerceAtMost(size.width / 3)
            if (start) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, w),
                size = androidx.compose.ui.geometry.Size(w, size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
            if (end) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - w, size.width),
                topLeft = androidx.compose.ui.geometry.Offset(size.width - w, 0f),
                size = androidx.compose.ui.geometry.Size(w, size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        }

internal fun Modifier.edgeFade(scroll: androidx.compose.foundation.ScrollState): Modifier =
    edgeFade(scroll.value > 0, scroll.value < scroll.maxValue)

internal fun Modifier.edgeFade(list: androidx.compose.foundation.lazy.LazyListState): Modifier =
    edgeFade(list.canScrollBackward, list.canScrollForward)

/** A horizontally scrolling row with edge fades — the site's scroll rows. */
@Composable
internal fun Modifier.fadingHorizontalScroll(): Modifier {
    val scroll = rememberScrollState()
    return edgeFade(scroll).horizontalScroll(scroll)
}

/**
 * Section tabs as folder ears (Lab 11 «3б»): the chosen tab is white and joins the line under the row (the page it
 * opens), the others sit lower in the well colour. Scrolls sideways when the tabs do not fit; the chosen one is kept
 * in view. [previewIndex] follows a swipe between pages.
 */
@Composable
internal fun NbFolderTabs(
    labels: List<String>, selected: Int, modifier: Modifier = Modifier, previewIndex: Float? = null,
    leading: (@Composable (Int, Boolean) -> Unit)? = null, trailing: (@Composable (Int, Boolean) -> Unit)? = null,
    select: (Int) -> Unit,
) {
    val shown = previewIndex?.let { kotlin.math.round(it).toInt() } ?: selected
    val scroll = rememberScrollState()
    val spans = remember(labels.size) { IntArray(labels.size * 2) }
    val still = LocalStill.current
    LaunchedEffect(shown) {
        if (shown !in labels.indices) return@LaunchedEffect
        val viewport = snapshotFlow { scroll.viewportSize }.first { it > 0 }
        val left = spans[shown * 2]; val right = spans[shown * 2 + 1]
        val next = when {
            left < scroll.value -> left
            right > scroll.value + viewport -> right - viewport
            else -> scroll.value
        }.coerceIn(0, scroll.maxValue)
        if (next != scroll.value) { if (still) scroll.scrollTo(next) else scroll.animateScrollTo(next) }
    }
    val ear = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
    Box(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.dp).background(Nb.tileLine))
        Row(Modifier.edgeFade(scroll).horizontalScroll(scroll).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            labels.forEachIndexed { i, label ->
                val on = i == shown
                Row(Modifier.onGloballyPositioned { c ->
                    val x = c.positionInParent().x.toInt(); spans[i * 2] = x; spans[i * 2 + 1] = x + c.size.width
                }.heightIn(min = if (on) 44.dp else 40.dp)
                    .clip(ear)
                    .background(if (on) Nb.card else Nb.well)
                    .border(1.dp, if (on) Nb.tileLine else Nb.wellLine, ear)
                    .drawWithContent {
                        drawContent()
                        // the chosen ear has no bottom edge: it opens into the page under it
                        if (on) drawRect(Nb.card, androidx.compose.ui.geometry.Offset(1.dp.toPx(), size.height - 1.5.dp.toPx()),
                            androidx.compose.ui.geometry.Size(size.width - 2.dp.toPx(), 1.5.dp.toPx()))
                    }
                    .selectable(i == selected, role = Role.Tab) { select(i) }
                    .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    leading?.invoke(i, on)
                    Text(label, color = if (on) Nb.text else Nb.muted, fontSize = 14.sp, maxLines = 1, softWrap = false,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold)
                    trailing?.invoke(i, on)
                }
            }
        }
    }
}

@Composable
internal fun NbFolderOptions(options: List<Pair<String, String>>, selected: String, modifier: Modifier = Modifier,
    previewIndex: Float? = null, select: (String) -> Unit) {
    NbFolderTabs(options.map { it.second }, options.indexOfFirst { it.first == selected }, modifier, previewIndex) { select(options[it].first) }
}
