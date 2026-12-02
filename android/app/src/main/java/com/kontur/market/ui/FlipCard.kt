package com.kontur.market

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.SubcomposeLayout

@Composable
internal fun FlipCard(
    flipped: Boolean,
    turn: (Boolean) -> Unit,
    front: @Composable (toggle: () -> Unit) -> Unit,
    back: @Composable (toggle: () -> Unit) -> Unit,
) {
    val still = LocalStill.current
    val rotation by animateFloatAsState(
        if (flipped) 180f else 0f,
        tween(if (still) 0 else 500, easing = siteEnter),
        label = "flipCard",
    )
    val trackBack = rememberSiteRevealLayer(flipped) { turn(false) }
    val showBack = if (still) flipped else rotation >= 90f
    val toggle = {
        val next = !flipped
        turn(next)
        trackBack(next)
    }
    SubcomposeLayout(Modifier.fillMaxWidth().animateContentSize().graphicsLayer {
        rotationY = if (showBack) rotation - 180f else rotation
        cameraDistance = 12f * density
    }) { constraints ->
        val face = subcompose("front") { Box { front(toggle) } }.single().measure(constraints)
        val visible = if (showBack) subcompose("back") {
            Box(propagateMinConstraints = true) { back(toggle) }
        }.single().measure(constraints.copy(minHeight = face.height)) else face
        layout(visible.width, visible.height) { visible.placeRelative(0, 0) }
    }
}
