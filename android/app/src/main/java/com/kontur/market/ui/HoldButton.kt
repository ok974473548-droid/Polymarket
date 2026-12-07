package com.kontur.market

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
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
    val context = androidx.compose.ui.platform.LocalContext.current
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
                    if (tactile) context.siteHaptic(18)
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
) = SheetButtonSurface(text, modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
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
    // Lab 11 «5а»: sheet actions are keys — accent (or red) for the action, white for the secondary one
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    Box(modifier.heightIn(min = 44.dp).padding(bottom = 4.dp).alpha(if (enabled) 1f else .5f)
        .nbKeyFace(shape, when { danger -> Nb.red; primary -> Nb.brand; else -> null }, edge = 4.dp),
        contentAlignment = Alignment.Center) {
        if (progress > 0f) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color.White.copy(alpha = .25f)))
            }
        }
        Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val tint = if (primary || danger) Color.White else Nb.text
            icon?.let { Icon(it, null, Modifier.size(16.dp), tint) }
            Text(text, color = tint, textAlign = TextAlign.Center, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight(610))
        }
    }
}
