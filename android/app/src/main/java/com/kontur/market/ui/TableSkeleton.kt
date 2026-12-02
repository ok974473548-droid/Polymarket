package com.kontur.market

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp

@Composable
internal fun TableSkeleton() {
    val shape = RoundedCornerShape(22.dp)
    val still = LocalStill.current
    val sweep = if (still) .15f else {
        val transition = rememberInfiniteTransition(label = "table loading")
        val value by transition.animateFloat(-1f, 2f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "highlight")
        value
    }
    Box(Modifier.fillMaxWidth().height(328.dp).clip(shape).background(Brush.linearGradient(listOf(Nb.cardTop, Nb.bg2)))
        .border(1.dp, Nb.line, shape).padding(14.dp).drawBehind {
            val height = 40.dp.toPx()
            val gap = 16.dp.toPx()
            val first = 40.dp.toPx()
            val brush = Brush.linearGradient(listOf(Nb.brand.copy(alpha = .05f), Nb.brand.copy(alpha = .16f), Nb.brand.copy(alpha = .05f)),
                start = Offset((sweep - .5f) * size.width, 0f), end = Offset((sweep + .5f) * size.width, size.height))
            repeat(6) { index ->
                val top = (height + gap) * index
                for ((left, right) in listOf(0f to first, first + gap to size.width * .58f, size.width * .74f to size.width)) {
                    if (right > left) drawRect(brush, Offset(left, top), Size(right - left, (size.height - top).coerceIn(0f, height)))
                }
            }
        })
}


/** Plain sk-block used while a section is waiting for its first API response. */
@Composable
internal fun SiteLoadingBlock(height: Int) {
    val phase = if (LocalStill.current) 0f else {
        val animation = rememberInfiniteTransition(label = "loading block")
        val progress by animation.animateFloat(-1f, 1f,
            infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "loading highlight")
        progress
    }
    val color = androidx.compose.ui.graphics.Color(0xFF38294E)
    Box(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(8.dp)).drawBehind {
        drawRect(Brush.linearGradient(listOf(color.copy(alpha=.35f),color.copy(alpha=.60f),color.copy(alpha=.35f)),
            start = Offset(size.width * (phase - 1),0f), end = Offset(size.width * (phase + 1),0f)))
    })
}
