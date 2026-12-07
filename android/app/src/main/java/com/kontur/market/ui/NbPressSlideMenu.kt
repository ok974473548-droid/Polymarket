package com.kontur.market

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

/** Keeps the touch session separate from taps and accessibility actions on the open menu. */
internal class NbPressSlideState {
    private data class Target(val bounds: Rect, val run: () -> Unit)
    private val targets = linkedMapOf<String, Target>()
    private var tracking = false
    var highlighted by mutableStateOf<String?>(null)
        private set

    fun register(key: String, bounds: Rect, run: () -> Unit) { targets[key] = Target(bounds, run) }
    fun forget(key: String) {
        targets.remove(key)
        if (highlighted == key) highlighted = null
    }

    fun begin() { tracking = true; highlighted = null }

    fun move(point: Offset): Boolean {
        if (!tracking) return false
        val next = targets.entries.lastOrNull { it.value.bounds.contains(point) }?.key
        if (next == highlighted) return false
        highlighted = next
        return next != null
    }

    fun release(): (() -> Unit)? {
        val action = highlighted?.let { targets[it]?.run }.takeIf { tracking }
        cancel()
        return action
    }

    fun cancel() { tracking = false; highlighted = null }
}

internal data class NbPressMenuAction(val key: String, val label: String, val icon: ImageVector, val run: () -> Unit)

/** A hold leaves tap and scroll behavior intact until the threshold. A held finger may then choose a menu row. */
@Composable
internal fun Modifier.pressSlideMenu(state: NbPressSlideState, label: String, open: () -> Unit): Modifier {
    val view = androidx.compose.ui.platform.LocalView.current
    val show by rememberUpdatedState(open)
    val origin = remember { arrayOf(Offset.Zero) }
    return onGloballyPositioned { origin[0] = it.positionInRoot() }.semantics {
        onLongClick(label) { state.cancel(); show(); true }
    }.pointerInput(state, view) {
        val slop = 9.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.type != PointerType.Touch) return@awaitEachGesture
            val early = withTimeoutOrNull(480) {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed || change.isConsumed || event.changes.count { it.pressed } > 1 ||
                        (change.position - down.position).getDistance() > slop) return@withTimeoutOrNull true
                    if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.id == down.id && it.isConsumed }) return@withTimeoutOrNull true
                }
                @Suppress("UNREACHABLE_CODE")
                true
            }
            if (early != null) return@awaitEachGesture

            state.begin()
            view.feel(Feel.Press)
            show()
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (event.changes.count { it.pressed } > 1) break
                    if (!change.pressed) {
                        // Android delivers ACTION_CANCEL as an already-consumed release.
                        if (!change.isConsumed) {
                            // A fast lift can land beyond the last move. A stationary hold only opens the menu.
                            if (state.highlighted != null || change.position != change.previousPosition) {
                                state.move(origin[0] + change.position)
                            }
                            change.consume()
                            state.release()?.invoke()
                        }
                        break
                    }
                    change.consume()
                    if (change.position != change.previousPosition && state.move(origin[0] + change.position)) view.feel(Feel.Tick)
                }
            } finally {
                state.cancel()
            }
        }
    }
}

/** The menu shares its coordinate space with the row so the opening touch remains in the original pointer stream. */
@Composable
internal fun NbPressSlideMenu(
    state: NbPressSlideState,
    title: String,
    actions: List<NbPressMenuAction>,
    close: () -> Unit,
    header: @Composable ColumnScope.() -> Unit,
) {
    val still = LocalStill.current
    val progress = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(still) { progress.animateTo(1f, tween(if (still) 0 else 340, easing = siteEnter)) }
    val dismiss by rememberUpdatedState<() -> Unit>({ state.cancel(); close() })
    BackHandler { dismiss() }
    DisposableEffect(state) { onDispose { state.cancel() } }
    Box(Modifier.fillMaxSize().zIndex(4f)) {
        Box(Modifier.matchParentSize().background(Color(0x7308050E)).clickable(onClickLabel = "Закрыть действия") { dismiss() })
        val shape = RoundedCornerShape(20.dp)
        Column(Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 14.dp).widthIn(max = 460.dp).fillMaxWidth()
            .offset { IntOffset(0, (24.dp * (1f - progress.value)).roundToPx()) }
            .graphicsLayer { alpha = progress.value }.shadow(18.dp, shape).clip(shape).background(Color(0xFFE0D8EA)).border(1.dp, Color(0x357048E0), shape)
            .semantics { paneTitle = title }.pointerInput(state) {
                var distance = 0f
                detectVerticalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
                    if (distance > minOf(140.dp.toPx(), size.height * .25f)) dismiss()
                }) { change, dy -> change.consume(); distance += dy }
            }.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            header()
            actions.forEach { action -> key(action.key) { NbPressSlideAction(state, action, dismiss) } }
            Text("Не отпуская палец, ведите к действию и отпустите на нём", Modifier.padding(start = 8.dp, end = 8.dp, top = 5.dp, bottom = 2.dp),
                color = Nb.muted, fontSize = 11.5.sp, lineHeight = 16.sp, letterSpacing = 0.sp)
        }
    }
}

@Composable
private fun NbPressSlideAction(state: NbPressSlideState, action: NbPressMenuAction, dismiss: () -> Unit) {
    val click by rememberUpdatedState<() -> Unit>({ dismiss(); action.run() })
    DisposableEffect(state, action.key) { onDispose { state.forget(action.key) } }
    val highlighted = state.highlighted == action.key
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).onGloballyPositioned { state.register(action.key, it.boundsInRoot()) { click() } }
        .clip(RoundedCornerShape(12.dp)).background(if (highlighted) Nb.brand3.copy(alpha = .18f) else Color.Transparent)
        .semantics { if (highlighted) stateDescription = "Выбрано" }
        .clickable(role = Role.Button) { click() }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(action.icon, null, Modifier.size(16.dp), Nb.brand)
        Text(action.label, color = if (highlighted) Nb.brand3 else Nb.text, fontSize = 15.sp,
            lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
    }
}
