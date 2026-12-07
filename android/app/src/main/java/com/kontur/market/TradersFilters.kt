package com.kontur.market

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun TradersFilterSheet(
    query: TraderQuery,
    board: TraderBoard?,
    focusField: String,
    close: () -> Unit,
    submit: (Map<String, String>) -> Unit,
) {
    val draft = remember(query.filters) { mutableStateMapOf<String, String>().apply { putAll(query.filters) } }
    var low by remember(query.filters) { mutableIntStateOf(query.filters["win_min"]?.toIntOrNull()?.coerceIn(0, 100) ?: 0) }
    var high by remember(query.filters) { mutableIntStateOf(query.filters["win_max"]?.toIntOrNull()?.coerceIn(0, 100) ?: 100) }
    val bounds = boundedTraderWins(low, high)
    val startFocus = remember(focusField) { FocusRequester() }
    val tags = listOf("" to "Любая") + board?.tags.orEmpty()
    NbSheet("Фильтры", close, bodySpacing = 14.dp, footer = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NbSheetButton("Показать", Modifier.weight(1f), icon = Ic.Check) { submit(traderFilterValues(draft, bounds)) }
            NbSheetButton("Сбросить", Modifier.weight(1f), primary = false) { submit(emptyMap()) }
        }
    }) {
        BoardFieldName("Метка")
        NbSelect(tags, draft["tag"].orEmpty(), { draft["tag"] = it }, label = "Метка", initiallyOpen = focusField == "tag")
        val checked = draft["active"] == "1"
        Row(Modifier.fillMaxWidth().heightIn(min = 42.dp).then(if (focusField == "active") Modifier.focusRequester(startFocus) else Modifier)
            .toggleable(checked, role = Role.Switch) { draft["active"] = if (it) "1" else "" },
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(40.dp).height(23.dp).clip(CircleShape).background(if (checked) Nb.brand else Nb.bg)
                .border(1.dp, if (checked) Color(0x557048E0) else Nb.line, CircleShape).padding(3.dp),
                contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart) {
                Box(Modifier.width(17.dp).height(17.dp).clip(CircleShape).background(if (checked) Nb.text else Nb.muted))
            }
            BoardFieldName("Только с открытыми ставками")
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            BoardFieldName("Доля выигрышей, %")
            val bins = board?.hist.orEmpty()
            TraderWinSlider(low, high, { low = it }, { high = it }, bins,
                if (focusField.startsWith("win_")) Modifier.focusRequester(startFocus) else Modifier)
            val count = traderWinCount(bins, bounds)
            BoardFieldName("${bounds.first}% – ${bounds.last}%" + if (bins.isEmpty()) "" else " · ${ratingNumber(count.toDouble())} ${traderCountName(count)}")
        }
        for ((key, label) in traderRanges.filterNot { it.first == "win" }) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                BoardFieldName(label)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    for (minimum in listOf(true, false)) {
                        val field = key + if (minimum) "_min" else "_max"
                        val placeholder = board?.placeholder(key, minimum) ?: if (minimum) "от" else "до"
                        TraderRangeInput(draft[field].orEmpty(), { draft[field] = it }, "$label ${if (minimum) "от" else "до"}", placeholder,
                            Modifier.weight(1f).then(if (focusField == field) Modifier.focusRequester(startFocus) else Modifier))
                    }
                }
            }
        }
        LaunchedEffect(focusField) {
            if (focusField.isNotEmpty() && focusField != "tag" && focusField != "search") {
                withFrameNanos { }
                runCatching { startFocus.requestFocus() }
            }
        }
    }
}

@Composable
private fun BoardFieldName(value: String) {
    Text(value, color = Nb.text2, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp)
}

@Composable
private fun TraderRangeInput(value: String, change: (String) -> Unit, label: String, placeholder: String, modifier: Modifier) {
    val shape = RoundedCornerShape(9.dp)
    BasicTextField(value, { if (it.matches(Regex("[-+]?[0-9]*[.,]?[0-9]*"))) change(it) }, modifier.height(43.dp)
        .clip(shape).background(Nb.well).border(1.dp, Nb.wellLine, shape).semantics { contentDescription = label },
        singleLine = true, textStyle = LocalTextStyle.current.copy(color = Nb.text, fontSize = 14.sp, letterSpacing = 0.sp),
        cursorBrush = SolidColor(Nb.brand), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        decorationBox = { field -> Box(Modifier.fillMaxSize().padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, color = Nb.muted, fontSize = 13.sp, letterSpacing = 0.sp)
            field()
        } })
}

@Composable
private fun TraderWinSlider(low: Int, high: Int, onLow: (Int) -> Unit, onHigh: (Int) -> Unit, bins: List<Int>, lowFocus: Modifier) {
    val bounds = boundedTraderWins(low, high)
    val maximum = bins.maxOrNull()?.takeIf { it > 0 }
    val lo by rememberUpdatedState(low)
    val hi by rememberUpdatedState(high)
    val changeLow by rememberUpdatedState(onLow)
    val changeHigh by rememberUpdatedState(onHigh)
    if (maximum != null) Canvas(Modifier.fillMaxWidth().height(45.dp)) {
        val slot = size.width / bins.size
        bins.forEachIndexed { index, count ->
            val height = size.height * (count.toFloat() / maximum).coerceAtLeast(.03f)
            drawRoundRect(Nb.brand.copy(alpha = if (traderWinBinInRange(index, bounds)) .77f else .19f),
                Offset(index * slot, size.height - height), Size((slot - 2.dp.toPx()).coerceAtLeast(0f), height), CornerRadius(2.dp.toPx()))
        }
    }
    Box(Modifier.fillMaxWidth().height(35.dp).pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val margin = 10.dp.toPx()
            val length = (size.width - 2 * margin).coerceAtLeast(1f)
            fun percent(x: Float) = (((x - margin) / length) * 100).roundToInt().coerceIn(0, 100)
            val value = percent(down.position.x)
            val lower = abs(value - lo) < abs(value - hi) || (lo == hi && value < lo)
            val change = if (lower) changeLow else changeHigh
            val thumb = margin + length * (if (lower) lo else hi) / 100
            val grabOffset = (down.position.x - thumb).takeIf { abs(it) < margin } ?: 0f
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { move, _ -> move.consume() }
            if (drag == null) {
                val up = currentEvent.changes.firstOrNull { it.id == down.id && it.changedToUp() }
                if (up != null) { change(percent(up.position.x - grabOffset)); up.consume() }
            } else {
                change(percent(drag.position.x - grabOffset))
                horizontalDrag(drag.id) { move -> change(percent(move.position.x - grabOffset)); move.consume() }
            }
        }
    }) {
        Canvas(Modifier.fillMaxSize()) {
            val margin = 10.dp.toPx()
            val length = (size.width - 2 * margin).coerceAtLeast(1f)
            val l = margin + length * bounds.first / 100
            val h = margin + length * bounds.last / 100
            val y = size.height / 2f
            drawRoundRect(Nb.line, Offset(margin, y - 3.dp.toPx()), Size(length, 6.dp.toPx()), CornerRadius(3.dp.toPx()))
            if (h > l) drawRoundRect(Brush.horizontalGradient(listOf(Nb.brand, Nb.brand2), l, h), Offset(l, y - 3.dp.toPx()),
                Size(h - l, 6.dp.toPx()), CornerRadius(3.dp.toPx()))
            for (x in listOf(l, h)) {
                drawCircle(Nb.brand.copy(alpha = .25f), 12.dp.toPx(), Offset(x, y))
                drawCircle(Nb.text, 8.dp.toPx(), Offset(x, y))
            }
        }
        Row(Modifier.fillMaxSize()) {
            TraderThumb("Выигрыши от", low, onLow, Modifier.weight(1f).then(lowFocus))
            TraderThumb("Выигрыши до", high, onHigh, Modifier.weight(1f))
        }
    }
}

@Composable
private fun TraderThumb(label: String, value: Int, change: (Int) -> Unit, modifier: Modifier) {
    Box(modifier.height(35.dp).semantics {
        contentDescription = label
        progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 0f..100f, 99)
        setProgress { change(it.roundToInt().coerceIn(0, 100)); true }
    }.onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        val next = when (event.key) {
            Key.DirectionLeft, Key.DirectionDown -> value - 1
            Key.DirectionRight, Key.DirectionUp -> value + 1
            Key.MoveHome -> 0
            Key.MoveEnd -> 100
            else -> return@onKeyEvent false
        }
        change(next.coerceIn(0, 100)); true
    }.focusable())
}
