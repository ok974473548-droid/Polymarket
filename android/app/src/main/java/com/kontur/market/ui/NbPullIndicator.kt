package com.kontur.market

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun NbPullIndicator(fraction: Float, refreshing: Boolean, modifier: Modifier = Modifier) {
    val pull = if (refreshing) 66f else (fraction * 72).coerceIn(0f, 120f)
    if (pull <= 6f) return
    val ready = pull >= 72f
    val rotation = if (refreshing && !LocalStill.current) {
        val spinner = rememberInfiniteTransition(label = "refresh")
        val degrees by spinner.animateFloat(0f, 360f, infiniteRepeatable(tween(800, easing = LinearEasing)), label = "rotation")
        degrees
    } else 0f
    Canvas(modifier.offset(y = (pull - 56f).dp).size(40.dp).background(Nb.card, CircleShape).border(1.dp, Nb.line, CircleShape)
        .graphicsLayer { rotationZ = pull * 2.2f + rotation }
        .semantics {
            if (refreshing) {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "Обновляем страницу…"
            }
        },
    ) {
        val radius = 14.dp.toPx()
        val diameter = radius * 2
        val rim = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(Color(0x29C4A5FF), radius, style = rim)
        drawArc(if (ready) Color(0xFFF472B6) else Color(0xFFC4A5FF), -90f,
            360f * if (refreshing) .28f else fraction.coerceIn(0f, 1f), false,
            center - Offset(radius, radius), Size(diameter, diameter), style = rim)
        if (!refreshing) rotate(if (ready) 180f else 0f) {
            val arrow = Path().apply {
                moveTo(center.x, center.y - 7.dp.toPx())
                lineTo(center.x, center.y + 5.dp.toPx())
                moveTo(center.x - 5.dp.toPx(), center.y)
                lineTo(center.x, center.y + 5.dp.toPx())
                lineTo(center.x + 5.dp.toPx(), center.y)
            }
            drawPath(arrow, Color(0xFFEEE8FF), style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
