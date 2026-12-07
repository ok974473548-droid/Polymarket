package com.kontur.market

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale

internal val emptyOrbitTiming = tween<Float>(durationMillis = 14_000, easing = LinearEasing)

@Composable
internal fun EmptyNebula(modifier: Modifier = Modifier) {
    val angle = if (LocalStill.current) null else rememberInfiniteTransition(label = "Орбита")
        .animateFloat(0f, 360f, infiniteRepeatable(emptyOrbitTiming), label = "Звёзды")
    val star = Color(0xFF1C1726)
    Canvas(modifier) {
        // Coordinates match the 116 × 84 viewBox of EMPTY_ART in core.js.
        val factor = minOf(size.width / 116f, size.height / 84f)
        val middle = Offset(58f, 42f)
        translate((size.width - 116f * factor) / 2f, (size.height - 84f * factor) / 2f) {
            scale(factor, Offset.Zero) {
                drawCircle(Brush.radialGradient(0f to Color(0xFFF5D0FE), .45f to Nb.brand,
                    1f to Nb.brand.copy(alpha = 0f), center = middle, radius = 22f), 22f, middle)
                rotate(-16f, middle) {
                    drawOval(Color(0x597048E0), Offset(12f, 27f), Size(92f, 30f), style = Stroke(1.2f))
                }
                rotate(angle?.value ?: 0f, middle) {
                    drawCircle(star, 2.4f, Offset(104f, 36f))
                    drawCircle(star.copy(alpha = .7f), 1.6f, Offset(14f, 48f))
                }
                drawCircle(star.copy(alpha = .6f), 1.2f, Offset(22f, 14f))
                drawCircle(star.copy(alpha = .5f), 1f, Offset(96f, 70f))
                drawCircle(star.copy(alpha = .6f), .9f, Offset(84f, 10f))
            }
        }
    }
}
