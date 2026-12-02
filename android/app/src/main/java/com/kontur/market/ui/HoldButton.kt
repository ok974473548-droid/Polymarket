package com.kontur.market

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Touch a destructive action long enough to fill the pill. Keyboard and accessibility submit directly. */
@Composable
internal fun HoldButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    durationMs: Int = 1200,
    danger: Boolean = false,
    vibrate: Boolean = true,
    onConfirm: () -> Unit,
) {
    var held by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val confirm by rememberUpdatedState(onConfirm)
    val tactile by rememberUpdatedState(vibrate && DisplayPrefs.vibration)
    val progress by animateFloatAsState(if (held) 1f else 0f,
        tween(if (held) durationMs else if (durationMs == 800) 0 else 210, easing = LinearEasing), label = "hold fill")

    SheetButtonSurface(text, modifier.semantics {
        role = Role.Button
        if (!enabled) disabled()
        else onClick { confirm(); true }
    }.onKeyEvent { event ->
        if (enabled && event.type == KeyEventType.KeyUp &&
            (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar)) {
            confirm()
            true
        } else false
    }.focusable(enabled).pointerInput(enabled, durationMs) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            awaitFirstDown().consume()
            held = true
            try {
                val complete = withTimeoutOrNull(durationMs.toLong()) { waitForUpOrCancellation(); false } ?: true
                if (complete) {
                    if (tactile) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    confirm()
                }
            } finally {
                held = false
            }
        }
    }, enabled, primary = true, danger = danger, progress = progress)
}

@Composable
internal fun NbSheetButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = true,
    danger: Boolean = false,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) = SheetButtonSurface(text, modifier.clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    enabled, primary, danger, icon = icon)

@Composable
internal fun SheetButtonSurface(
    text: String,
    modifier: Modifier,
    enabled: Boolean,
    primary: Boolean,
    danger: Boolean,
    progress: Float = 0f,
    icon: ImageVector? = null,
) {
    Box(modifier.heightIn(min = 44.dp).clip(CircleShape).alpha(if (enabled) 1f else .5f)
        .drawWithCache {
            val background = when {
                danger -> Brush.verticalGradient(listOf(Color(0xFFE95870), Color(0xFFC93F58)))
                primary -> {
                    // CSS linear-gradient(125deg, violet 0%, pink 54%, cyan 118%).
                    val direction = Offset(.819152f, .573576f)
                    val span = (size.width * direction.x + size.height * direction.y) / 2f
                    val center = Offset(size.width / 2f, size.height / 2f)
                    Brush.linearGradient(
                        0f to Nb.brand, .54f to Nb.brand2, 1f to lerp(Nb.brand2, Nb.brand3, .71875f),
                        start = center - direction * span, end = center + direction * span,
                    )
                }
                else -> Brush.verticalGradient(listOf(Color(0x13FFFFFF), Color(0x09FFFFFF)))
            }
            onDrawBehind { drawRect(background) }
        }
        .then(if (primary) Modifier else Modifier.border(1.dp, Color(0x2EEBE0FF), CircleShape)),
        contentAlignment = Alignment.Center) {
        if (progress > 0f) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color.White.copy(alpha = .25f)))
            }
        }
        Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val tint = if (primary) Color.White else Nb.text
            icon?.let { Icon(it, null, Modifier.size(16.dp), tint) }
            Text(text, color = tint, textAlign = TextAlign.Center, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight(610))
        }
    }
}
