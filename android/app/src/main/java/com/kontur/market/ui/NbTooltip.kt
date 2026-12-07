package com.kontur.market

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal class NbTooltipState(initial: String? = null) {
    var owner by mutableStateOf(initial)
        private set
    var anchor by mutableStateOf<Rect?>(null)
        private set
    var message by mutableStateOf("")
        private set
    var webPlacement by mutableStateOf(false)
        private set
    var deadline by mutableLongStateOf(0L)
        private set

    fun update(key: String, bounds: Rect, text: String) {
        if (owner != key) return
        if (webPlacement && anchor?.let { it.top != bounds.top || it.left != bounds.left } == true) { close(); return }
        anchor = bounds
        message = text
    }

    fun toggle(key: String, bounds: Rect, text: String) {
        if (owner == key) close()
        else show(key, bounds, text)
    }

    fun show(key: String, bounds: Rect, text: String, web: Boolean = false, timed: Boolean = false) {
        owner = key
        anchor = bounds
        message = text
        webPlacement = web
        deadline = if (timed) System.currentTimeMillis() + 3500 else 0L
    }

    fun close() {
        owner = null
        anchor = null
        deadline = 0L
    }
}

internal val LocalNbTooltip = staticCompositionLocalOf<NbTooltipState?> { null }

@Composable
internal fun NbTooltipHost(state: NbTooltipState, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    var bubble by remember { mutableStateOf<Rect?>(null) }
    BackHandler(enabled = state.owner != null) { state.close() }
    LaunchedEffect(state.deadline) {
        if (state.deadline != 0L) {
            delay((state.deadline - System.currentTimeMillis()).coerceAtLeast(0L))
            state.close()
        }
    }
    Box(modifier.onGloballyPositioned { origin = it.positionInRoot() }.pointerInput(state) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val point = origin + down.position
            if (state.anchor?.inflate(10.dp.toPx())?.contains(point) == false && bubble?.contains(point) != true) state.close()
        }
    }) {
        CompositionLocalProvider(LocalNbTooltip provides state, content = content)
        val anchor = state.anchor
        if (anchor != null && state.message.isNotEmpty()) Layout(
            modifier = Modifier.matchParentSize(),
            content = {
                val shape = RoundedCornerShape(12.dp)
                Text(state.message, Modifier.onGloballyPositioned { bubble = it.boundsInRoot() }
                    .pointerInput(Unit) { detectTapGestures(onTap = {}) }.shadow(12.dp, shape).clip(shape).background(Color(0xFFDED6E9))
                    .border(1.dp, Nb.brand.copy(alpha = .46f), shape).padding(horizontal = 12.dp, vertical = 10.dp),
                    color = Nb.text2, fontSize = 12.5.sp, lineHeight = 18.sp, letterSpacing = 0.sp)
            },
        ) { measurables, bounds ->
            val width = bounds.maxWidth
            val height = bounds.maxHeight
            val margin = 10.dp.roundToPx()
            val gap = 8.dp.roundToPx()
            val tooltip = measurables.single().measure(Constraints(maxWidth = (width - margin * 2).coerceIn(0, 290.dp.roundToPx())))
            val local = anchor.translate(-origin)
            val x = (local.center.x - tooltip.width / 2f).roundToInt().coerceIn(margin, (width - tooltip.width - margin).coerceAtLeast(margin))
            val below = local.bottom.roundToInt() + gap
            val y = if (state.webPlacement) {
                siteTipY(local.top.roundToInt(), local.bottom.roundToInt(), tooltip.height, height, gap, 64.dp.roundToPx() - origin.y.roundToInt())
            } else (if (below + tooltip.height > height - 70.dp.roundToPx()) local.top.roundToInt() - tooltip.height - gap else below)
                .coerceIn(0, (height - tooltip.height).coerceAtLeast(0))
            layout(width, height) { tooltip.place(x, y) }
        }
    }
}

@Composable
internal fun NbHint(key: String, message: String) {
    val tooltip = LocalNbTooltip.current
    var anchor by remember { mutableStateOf<Rect?>(null) }
    val expanded = tooltip?.owner == key
    Box(Modifier.size(17.dp).onGloballyPositioned {
        val bounds = it.boundsInRoot()
        anchor = bounds
        tooltip?.update(key, bounds, message)
    }.clip(CircleShape).background(if (expanded) Nb.brandSoft else Color.Transparent)
        .border(1.dp, if (expanded) Nb.brand.copy(alpha = .46f) else Nb.line, CircleShape)
        .clickable(role = Role.Button, onClickLabel = "Как считается") { anchor?.let { tooltip?.toggle(key, it, message) } }
        .semantics {
            contentDescription = "Как считается"
            stateDescription = if (expanded) "Открыто" else "Закрыто"
        }, contentAlignment = Alignment.Center) {
        Text("?", color = if (expanded) Nb.text else Nb.muted, fontSize = 10.5.sp, lineHeight = 11.sp,
            letterSpacing = 0.sp, fontWeight = FontWeight.ExtraBold)
    }
}

internal fun siteTipY(top: Int, bottom: Int, tooltipHeight: Int, hostHeight: Int, gap: Int, topEdge: Int): Int {
    val above = top - tooltipHeight - gap
    return (if (above < topEdge) bottom + gap else above).coerceIn(0, (hostHeight - tooltipHeight).coerceAtLeast(0))
}

/** data-tip supports a mouse pause, keyboard focus and optionally a deliberate touch. */
@Composable
internal fun Modifier.siteDataTip(key: String, message: String, tap: Boolean = true): Modifier {
    val tooltip = LocalNbTooltip.current ?: return this
    if (message.isBlank()) return this
    val source = remember(key) { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val input = LocalInputModeManager.current
    var focused by remember(key) { mutableStateOf(false) }
    val anchor = remember(key) { arrayOfNulls<Rect>(1) }
    val keyboard = focused && input.inputMode == InputMode.Keyboard
    LaunchedEffect(key, hovered, keyboard, message) {
        if (hovered || keyboard) {
            if (hovered && !keyboard) delay(320)
            anchor[0]?.let { tooltip.show(key, it, message, web = true) }
        } else if (tooltip.owner == key && tooltip.deadline == 0L) tooltip.close()
    }
    DisposableEffect(key) { onDispose { if (tooltip.owner == key) tooltip.close() } }
    return hoverable(source).onFocusChanged { focused = it.isFocused }.onGloballyPositioned {
        val bounds = it.boundsInRoot()
        anchor[0] = bounds
        tooltip.update(key, bounds, message)
    }.onKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && tooltip.owner == key) { tooltip.close(); true } else false
    }.then(if (tap) Modifier.clickable(role = Role.Button, onClickLabel = "Подсказка") {
        if (tooltip.owner == key) tooltip.close() else anchor[0]?.let { tooltip.show(key, it, message, web = true, timed = true) }
    } else Modifier.focusable())
}
