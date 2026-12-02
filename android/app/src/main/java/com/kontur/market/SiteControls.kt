package com.kontur.market

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SiteSegment(labels: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    if (labels.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxWidth().clip(CircleShape).background(Nb.bg2)
        .border(1.dp, Nb.line, CircleShape).padding(3.dp)) {
        val width = maxWidth / labels.size
        val target = width * selected.coerceIn(labels.indices)
        val still = LocalStill.current
        val offset by animateDpAsState(target, tween(if (still) 0 else 340, easing = siteEnter), label = "segment")
        Box(Modifier.matchParentSize()) {
            if (selected in labels.indices) Box(Modifier.offset(x = offset).width(width).fillMaxHeight()
                .clip(CircleShape).background(Nb.brandSoft).border(1.dp, Nb.line, CircleShape))
        }
        Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            labels.forEachIndexed { i, label ->
                Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(CircleShape)
                    .selectable(i == selected, role = Role.Tab) { if (DisplayPrefs.vibration && i != selected) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); onSelect(i) }.padding(3.dp), contentAlignment = Alignment.Center) {
                    Text(label, color = if (i == selected) Nb.text else Nb.text2, fontSize = 13.sp,
                        fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}

@Composable
internal fun SiteOptions(options: List<Pair<String, String>>, selected: String, modifier: Modifier = Modifier, select: (String) -> Unit) {
    SiteSegment(options.map { it.second }, options.indexOfFirst { it.first == selected }, modifier) { select(options[it].first) }
}
