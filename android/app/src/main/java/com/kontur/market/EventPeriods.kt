package com.kontur.market

import android.app.DatePickerDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

internal fun eventHistoryRange(
    window: String,
    from: String,
    to: String,
    created: String,
    now: Long = System.currentTimeMillis() / 1000,
): String {
    val zone = ZoneId.systemDefault()
    val start = runCatching { LocalDate.parse(from).atStartOfDay(zone).toEpochSecond() }.getOrNull()
    if (start != null) {
        val end =
            runCatching { LocalDate.parse(to).plusDays(1).atStartOfDay(zone).toEpochSecond() - 1 }
                .getOrDefault(now)
        return "&start=$start&end=$end"
    }
    val since = runCatching { Instant.parse(created).epochSecond }.getOrDefault(0)
    return if (window == "max" && since > 0) "&since=$since" else ""
}

@Composable
internal fun EventPeriods(
    options: List<Pair<String, String>>,
    period: String,
    select: (String) -> Unit,
    hold: (String?) -> Unit,
) {
    val cells = remember { mutableStateMapOf<String, Rect>() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var finger by remember { mutableStateOf<Float?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current by rememberUpdatedState(period)
    val onSelect by rememberUpdatedState(select)
    val onHold by rememberUpdatedState(hold)
    fun at(x: Float) = options.firstOrNull { (id, _) ->
        cells[id]?.let { x + origin.x in it.left..it.right } == true
    }?.first
    val hovered = finger?.let(::at)
    val active = hovered ?: period
    Box(Modifier.clip(CircleShape).background(Nb.bg2).padding(3.dp)) {
        Box(
            Modifier.onGloballyPositioned {
                coordinates = it
                origin = it.positionInRoot()
            }
                .handlesOwnPull().pointerInput(options, lifecycle) {
                    val slop = 8.dp.toPx()
                    val holdDelay = viewConfiguration.longPressTimeoutMillis
                    coroutineScope {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val pressed = at(down.position.x) ?: return@awaitEachGesture
                            down.consume()
                            var dragging = false
                            var held = false
                            val press = if (pressed == "max") null else launch {
                                delay(holdDelay)
                                held = true
                                onHold(pressed)
                            }
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.singleOrNull()?.takeIf { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        // Compose delivers Android's ACTION_CANCEL as a consumed release.
                                        val onPage = coordinates?.isAttached == true &&
                                            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                                        val choice = when {
                                            !onPage -> null
                                            dragging -> at(change.position.x) ?: finger?.let(::at)
                                            !held && !change.isConsumed -> pressed
                                            else -> null
                                        }
                                        choice?.takeUnless { it == current }?.let(onSelect)
                                        change.consume()
                                        break
                                    }
                                    if (change.isConsumed) break
                                    if (!dragging) {
                                        val movement = change.position - down.position
                                        if (abs(movement.y) >= slop && abs(movement.y) > abs(movement.x)) break
                                        if (abs(movement.x) < slop) continue
                                        press?.cancel()
                                        if (held) onHold(null)
                                        held = false
                                        dragging = true
                                    }
                                    finger = change.position.x
                                    change.consume()
                                }
                            } finally {
                                press?.cancel()
                                if (held) onHold(null)
                                finger = null
                            }
                        }
                    }
                }
        ) {
            Canvas(Modifier.matchParentSize()) {
                val cell = cells[active]?.translate(-origin) ?: return@Canvas
                val left = finger?.takeIf { hovered != null }?.let {
                    (it - cell.width / 2).coerceIn(0f, (size.width - cell.width).coerceAtLeast(0f))
                } ?: cell.left
                drawRoundRect(Nb.brandSoft, Offset(left, cell.top), Size(cell.width, cell.height), CornerRadius(cell.height / 2))
            }
            Row {
                options.forEach { (id, label) ->
                    Text(
                        label,
                        Modifier.onGloballyPositioned { cells[id] = it.boundsInRoot() }
                            .semantics {
                                role = Role.Tab
                                selected = period == id
                                onClick {
                                    if (id != current) onSelect(id)
                                    true
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        color = if (active == id) Nb.text else Nb.text2,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
internal fun EventRange(
    range: Pair<String, String>,
    setRange: (String, String) -> Unit,
    initiallyExpanded: Boolean = false,
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    var from by rememberSaveable(range.first) { mutableStateOf(range.first) }
    var to by rememberSaveable(range.second) { mutableStateOf(range.second) }
    val ctx = LocalContext.current
    fun pick(value: String, set: (String) -> Unit) {
        val day = runCatching { LocalDate.parse(value) }.getOrElse { LocalDate.now() }
        DatePickerDialog(
                ctx,
                { _, year, month, date -> set(LocalDate.of(year, month + 1, date).toString()) },
                day.year,
                day.monthValue - 1,
                day.dayOfMonth,
            )
            .show()
    }
    EventChip(
        if (range.first.isBlank()) "Диапазон"
        else range.first + " — " + range.second.ifBlank { "сегодня" }
    ) {
        expanded = !expanded
    }
    if (expanded) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            EventChip("С " + from.ifBlank { "…" }) { pick(from) { from = it } }
            EventChip("По " + to.ifBlank { "…" }) { pick(to) { to = it } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PilotButton("Показать", enabled = from.isNotBlank() && (to.isBlank() || to >= from)) {
                setRange(from, to)
                expanded = false
            }
            if (range.first.isNotBlank())
                PilotButton("Сбросить") {
                    setRange("", "")
                    expanded = false
                }
        }
    }
}
