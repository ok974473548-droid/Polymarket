package com.kontur.market

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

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
    var preview by remember { mutableStateOf<String?>(null) }
    val onSelect by rememberUpdatedState(select)
    val onHold by rememberUpdatedState(hold)
    Row(
        Modifier.clip(CircleShape)
            .background(Nb.bg2)
            .onGloballyPositioned { origin = it.positionInRoot() }
            .pointerInput(Unit) {
                fun at(x: Float) =
                    cells.entries.firstOrNull { x in it.value.left..it.value.right }?.key
                detectHorizontalDragGestures(
                    onDragStart = { preview = at(it.x) },
                    onDragEnd = {
                        preview?.let(onSelect)
                        preview = null
                    },
                    onDragCancel = { preview = null },
                ) { change, _ ->
                    preview = at(change.position.x)
                    change.consume()
                }
            }
            .padding(3.dp)
    ) {
        options.forEach { (id, label) ->
            val active = (preview ?: period) == id
            Text(
                label,
                Modifier.onGloballyPositioned { cells[id] = it.boundsInRoot().translate(-origin) }
                    .clip(CircleShape)
                    .background(
                        if (active) Nb.brandSoft else androidx.compose.ui.graphics.Color.Transparent
                    )
                    .semantics {
                        role = Role.Tab
                        selected = active
                        onClick {
                            onSelect(id)
                            true
                        }
                    }
                    .pointerInput(id) {
                        detectTapGestures(
                            onTap = { onSelect(id) },
                            onLongPress = { if (id != "max") onHold(id) },
                            onPress = {
                                try {
                                    tryAwaitRelease()
                                } finally {
                                    onHold(null)
                                }
                            },
                        )
                    }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                color = if (active) Nb.text else Nb.text2,
                fontSize = 12.sp,
            )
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
