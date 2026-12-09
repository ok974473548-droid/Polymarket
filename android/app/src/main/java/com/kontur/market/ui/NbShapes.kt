package com.kontur.market

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath

/**
 * 3.22 (graphics-shapes): soft polygons of the app — the badges of the first three places in the rating and the
 * loading mark, whose shape flows from a scallop to a pinwheel while it turns. All are in a 0…1 square.
 */
internal object NbShapes {
    /** 1st place — a sun of eight soft rays */
    val sun: RoundedPolygon = RoundedPolygon.star(8, 1f, .78f, CornerRounding(.16f, .4f), CornerRounding(.16f, .4f)).normalized()
    /** 2nd place — a six-petal cookie */
    val cookie: RoundedPolygon = RoundedPolygon.star(6, 1f, .8f, CornerRounding(.34f, .6f), CornerRounding(.2f)).normalized()
    /** 3rd place — a soft pentagon */
    val pentagon: RoundedPolygon = RoundedPolygon(5, 1f, rounding = CornerRounding(.34f, .7f)).normalized()
    /** the loading mark flows between these two */
    val scallop: RoundedPolygon = RoundedPolygon.star(9, 1f, .84f, CornerRounding(.42f), CornerRounding(.18f)).normalized()
    val pinwheel: RoundedPolygon = RoundedPolygon.star(4, 1f, .5f, CornerRounding(.26f, .5f), CornerRounding(.1f)).normalized()
}

/** A [RoundedPolygon] as a Compose shape, stretched to the element. */
internal class PolygonShape(private val polygon: RoundedPolygon) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = polygon.toPath().asComposePath()
        path.transform(Matrix().apply { scale(size.width, size.height) })
        return Outline.Generic(path)
    }
}

private val rankShapes = listOf(PolygonShape(NbShapes.sun), PolygonShape(NbShapes.cookie), PolygonShape(NbShapes.pentagon))

/** The shape of a place in a rating: the first three get their own, the rest a circle. */
internal fun rankShape(rank: Int): Shape = rankShapes.getOrNull(rank - 1) ?: CircleShape

/** The place in a rating: the number on its shape, the medal colour for the first three. */
@Composable
internal fun RankBadge(rank: Int, size: Dp, tone: Color, modifier: Modifier = Modifier) {
    val top = rank in 1..3
    Box(modifier.size(size).clip(rankShape(rank)).background(tone.copy(alpha = if (top) .85f else .13f)), contentAlignment = Alignment.Center) {
        Text(rank.toString(), Modifier.padding(top = if (top) 1.dp else 0.dp), color = if (top) rankInk(tone) else tone,
            fontSize = if (rank >= 100) 10.sp else 12.sp, fontWeight = FontWeight.ExtraBold)
    }
}

/** The medal colours are light — the number on them is drawn darker, so it reads. */
internal fun rankInk(tone: Color): Color = androidx.compose.ui.graphics.lerp(tone, Nb.text, .78f)

/**
 * The loading mark: a scallop that turns and flows into a pinwheel and back. With motion calm it is the still part of a
 * ring, as before (screenshots stay the same).
 */
@Composable
internal fun MorphSpinner(size: Dp, color: Color, modifier: Modifier = Modifier) {
    val morph = remember { Morph(NbShapes.scallop, NbShapes.pinwheel) }
    val turns = rememberInfiniteTransition(label = "spinner")
    val flow by turns.animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "flow")
    val turn by turns.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "turn")
    val path = remember { android.graphics.Path() }
    val scale = remember { Matrix() }
    Canvas(modifier.size(size).semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
        path.rewind()
        morph.toPath(flow, path)
        val shape = path.asComposePath()
        scale.reset()
        scale.scale(this.size.width, this.size.height)
        shape.transform(scale)
        rotate(turn) { drawPath(shape, color) }
    }
}
