package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first

@Composable
internal fun SheetActionFooter(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        content = content)
}

@Composable
internal fun SiteSegment(labels: List<String>, selected: Int, modifier: Modifier = Modifier, previewIndex: Float? = null, onSelect: (Int) -> Unit) {
    if (labels.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxWidth().clip(CircleShape).background(Nb.bg2)
        .border(1.dp, Nb.line, CircleShape).padding(3.dp)) {
        val width = maxWidth / labels.size
        val target = width * (previewIndex ?: selected.toFloat()).coerceIn(0f, labels.lastIndex.toFloat())
        val (offset, highlightWidth) = rememberGlide(target, width, animate = previewIndex == null)
        Box(Modifier.matchParentSize()) {
            if (selected in labels.indices) Box(Modifier.offset(x = offset).width(highlightWidth).fillMaxHeight()
                .clip(CircleShape).background(Nb.brandSoft).border(1.dp, Nb.line, CircleShape))
        }
        Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            labels.forEachIndexed { i, label ->
                Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(CircleShape)
                    .selectable(i == selected, role = Role.Tab) { onSelect(i) }.padding(3.dp), contentAlignment = Alignment.Center) {
                    SiteEllipsisText(label, color = if (i == selected) Nb.text else Nb.text2, fontSize = 13.sp,
                        fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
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
    Box(Modifier.clip(CircleShape).background(Color(0xB30C0A10)).border(1.dp, Nb.line, CircleShape)
        .padding(3.dp).horizontalScroll(scroll)) {
        if (index >= 0) Box(Modifier.offset(x = offset).width(width).height(40.dp).clip(CircleShape)
            .background(Brush.linearGradient(listOf(Nb.brand.copy(alpha = .44f), Nb.brand2.copy(alpha = .26f))))
            .border(1.dp, Color(0x57C4A5FF), CircleShape))
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(distance)) {
            options.forEachIndexed { i, (key, label) ->
                Box(Modifier.width(widths[i]).height(40.dp).clip(CircleShape).selectable(i == index, role = Role.Tab) {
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
