package com.kontur.market

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty

/**
 * 3.22 (Lottie): the two marks next to the outcome of an action — [Done] (the ring closes, the tick is drawn, sparks
 * fly out, once) and [Wait] (an arc runs round a clock, looped). Both are made by `android/tools/lottie_marks.py`.
 */
internal enum class NbMarkKind(val res: Int, val loop: Boolean, val stillAt: Float) {
    Done(R.raw.nb_done, false, 1f),
    Wait(R.raw.nb_wait, true, .5f),
}

/**
 * A mark in [color] (each part of the animation is recoloured). With motion calmed it is the finished picture.
 * It says nothing to TalkBack: the text beside it does.
 */
@Composable
internal fun NbMark(kind: NbMarkKind, color: Color, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // The JSON is a few kilobytes: read once, at once, so the mark is there in the first frame (and in screenshots)
    val composition = remember(kind) { LottieCompositionFactory.fromRawResSync(context, kind.res).value } ?: return
    val ink = color.toArgb()
    val paint = rememberLottieDynamicProperties(
        rememberLottieDynamicProperty(LottieProperty.STROKE_COLOR, ink, "**"),
        rememberLottieDynamicProperty(LottieProperty.COLOR, ink, "**"),
    )
    val frame = Modifier.size(size).then(modifier).clearAndSetSemantics {}
    if (calmMotion) {
        LottieAnimation(composition, { kind.stillAt }, frame, dynamicProperties = paint)
    } else {
        val progress by animateLottieCompositionAsState(composition,
            iterations = if (kind.loop) LottieConstants.IterateForever else 1)
        LottieAnimation(composition, { progress }, frame, dynamicProperties = paint)
    }
}
