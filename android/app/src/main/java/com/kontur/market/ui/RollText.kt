package com.kontur.market

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import kotlin.math.roundToInt

private val drumEasing = Easing { t -> 1f - (1f - t) * (1f - t) * (1f - t) }

internal fun nextDrumPosition(current: Float, digit: Int): Int {
    val shown = current.roundToInt()
    val steps = Math.floorMod(digit - shown, 10)
    return shown + if (steps > 5) steps - 10 else steps
}

internal fun drumAnimationTarget(current: Float, digit: Int): Float? {
    val target = nextDrumPosition(current, digit).toFloat()
    return target.takeUnless { it == current }
}

@Composable
internal fun RollText(
    text: String,
    color: Color = Nb.text,
    style: TextStyle = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.ExtraBold),
    rollIn: Boolean = false,
) {
    if (LocalStill.current || DisplayPrefs.hideMoney) {
        Text(text, Modifier.peekAmount(), color = color, style = style)
        return
    }
    val fontSize = style.fontSize.takeIf { it.isSpecified } ?: 17.sp
    val lineHeight = style.lineHeight.takeIf { it.isSpecified } ?: fontSize * 1.35f
    val slot = with(LocalDensity.current) { lineHeight.toDp() }
    Row(Modifier.clipToBounds().clearAndSetSemantics { contentDescription = text }) {
        var place = text.count(Char::isDigit)
        text.forEach { char ->
            if (char.isDigit()) key(--place) { DrumDigit(char.digitToInt(), style, color, slot, rollIn) }
            else Text(char.toString(), color = color, style = style)
        }
    }
}

@Composable
private fun DrumDigit(digit: Int, style: TextStyle, color: Color, slot: Dp, rollIn: Boolean) {
    val position = remember { Animatable(if (rollIn) 0f else digit.toFloat()) }
    LaunchedEffect(digit) {
        drumAnimationTarget(position.value, digit)?.let { target ->
            position.animateTo(target, tween(600, easing = drumEasing))
        }
        if (position.value != digit.toFloat()) position.snapTo(digit.toFloat())
    }
    val current = floor(position.value).toInt()
    val fraction = position.value - current
    Box(Modifier.height(slot).clipToBounds()) {
        Text(Math.floorMod(current, 10).toString(), Modifier.offset(y = slot * -fraction), color = color, style = style)
        if (fraction > 0) Text(Math.floorMod(current + 1, 10).toString(), Modifier.offset(y = slot * (1 - fraction)), color = color, style = style)
    }
}
