package com.kontur.market

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

private val portfolioPeriods = listOf("1d" to "1Д", "1w" to "7Д", "1m" to "1М", "ytd" to "YTD", "all" to "Всё")
private val plotText = Color(0xFF8696B0)
private val plotGrid = Color(0x8C29374E)
private const val profitExplanation = "Результат = капитал сейчас − всё, что внесли, + всё, что вывели. Капитал — деньги, резерв заявок и стоимость позиций по рынку."

@Composable
internal fun PortfolioCapitalChart(
    account: JSONObject,
    accountLabel: String,
    period: String,
    onPeriod: (String) -> Unit,
    history: List<Pair<Long, Double>>?,
    onShare: () -> Unit,
    initiallyExplained: Boolean = false,
    selectedPoint: Int? = null,
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExplained) }
    BackHandler(expanded) { expanded = false }
    NbCard {
        Column(Modifier.padding(7.dp).animateContentSize()) {
            val profit = account.optDouble("profit")
            Text("Финансовый результат · $accountLabel", color = Nb.muted, fontSize = 11.5.sp, letterSpacing = 0.sp)
            Box(Modifier.clickable(role = Role.Button, onClickLabel = "Как считается") { expanded = !expanded }.padding(vertical = 3.dp)) {
                RollText(portfolioSigned(profit), Nb.sign(profit), Big.copy(fontSize = 29.sp))
            }
            if (expanded) PortfolioHowBox(profitExplanation)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("↗ Поделиться", Modifier.clickable(role = Role.Button, onClick = onShare).padding(vertical = 6.dp),
                    color = Nb.brand, fontSize = 12.5.sp, maxLines = 1)
            }
            Text("В позициях ${account.amount("positions")} · нереализовано", color = Nb.muted, fontSize = 11.5.sp)
            Text(account.amount("unrealized", ::portfolioSigned), Modifier.peekAmount(), color = Nb.sign(account.optDouble("unrealized")), fontSize = 11.5.sp)
            Gap(12)
            PortfolioPeriodBar(period, onPeriod)
            Gap(14)
            Text("График показывает стоимость счёта, включая денежные переводы. Не является графиком торговой доходности.",
                color = Nb.muted, fontSize = 10.5.sp, lineHeight = 15.sp, letterSpacing = 0.sp)
            Gap(8)
            MoneyHistoryPlot(history, period, selectedPoint)
        }
    }
}

@Composable
internal fun PortfolioHowBox(text: String) {
    val shape = RoundedCornerShape(12.dp)
    Text(text, Modifier.fillMaxWidth().clip(shape).background(Color(0xFF241C33))
        .border(1.dp, Nb.brand.copy(alpha = .37f), shape).padding(10.dp),
        color = Nb.text2, fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable
private fun PortfolioPeriodBar(period: String, select: (String) -> Unit) {
    val bounds = remember { mutableStateMapOf<String, Rect>() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var hover by remember { mutableStateOf<String?>(null) }
    val onChange by rememberUpdatedState(select)
    Row(Modifier.clip(CircleShape).background(Color(0xFF111019)).border(1.dp, Nb.line, CircleShape)
        .onGloballyPositioned { origin = it.positionInRoot() }
        .pointerInput(Unit) {
            fun at(x: Float) = bounds.entries.firstOrNull { x >= it.value.left && x <= it.value.right }?.key
            detectHorizontalDragGestures(onDragStart = { hover = at(it.x) },
                onDragEnd = { hover?.let(onChange); hover = null }, onDragCancel = { hover = null }) { change, _ ->
                change.consume()
                hover = at(change.position.x)
            }
        }.padding(3.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        portfolioPeriods.forEach { (value, label) ->
            val active = (hover ?: period) == value
            Box(Modifier.onGloballyPositioned { bounds[value] = it.boundsInRoot().translate(-origin) }
                .height(40.dp).widthIn(min = 40.dp).clip(CircleShape)
                .then(if (active) Modifier.background(Brush.linearGradient(listOf(Nb.brand.copy(alpha = .40f), Nb.brand2.copy(alpha = .25f))))
                    .border(1.dp, Color(0x63C4A5FF), CircleShape) else Modifier)
                .selectable(period == value, role = Role.Tab) { select(value) }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(label, color = if (active) Nb.text else Nb.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
            }
        }
    }
}

@Composable
internal fun MoneyHistoryPlot(
    raw: List<Pair<Long, Double>>?, period: String, initialPoint: Int? = null,
    label: String = "Стоимость", empty: String = "История появится после первых сделок",
    height: androidx.compose.ui.unit.Dp = 200.dp, tint: Color = Nb.brand,
    description: String = "График стоимости счёта",
) {
    val points = remember(raw) { raw.orEmpty().filter { it.second.isFinite() }.associate { it }.toSortedMap().toList() }
    if (points.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            Text(if (raw == null) "Загрузка графика…" else empty, color = Nb.muted, fontSize = 12.sp)
        }
        return
    }
    var cursor by remember(period, initialPoint) { mutableStateOf(initialPoint) }
    val axes = rememberTextMeasurer()
    val decimals = TextStyle(color = plotText, fontSize = 11.sp)
    val low = points.minOf { it.second }
    val high = points.maxOf { it.second }
    val span = (high - low).coerceAtLeast(.04)
    val step = tickStep(span / 3)
    val bottom = floor((low - span * .09) / step) * step
    val top = ceil((high + span * .08) / step) * step
    val count = ((top - bottom) / step).roundToInt()
    val selected = cursor?.coerceIn(points.indices)
    BackHandler(selected != null) { cursor = null }
    BoxWithConstraints(Modifier.fillMaxWidth().height(height)) {
        val chartWidth = maxWidth - 49.dp
        val plotWidth = (chartWidth - 31.dp).coerceAtLeast(1.dp)
        fun pick(x: Float, total: Int): Int = (((x - total * .05f) / (total * .80f).coerceAtLeast(1f)) * points.lastIndex)
            .roundToInt().coerceIn(points.indices)
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = description }
            .pointerInput(points) {
                detectTapGestures(onTap = { cursor = pick(it.x, size.width).takeIf { p -> p != cursor } },
                    onLongPress = { cursor = pick(it.x, size.width) })
            }.pointerInput(points) {
                detectHorizontalDragGestures(onDragStart = { cursor = pick(it.x, size.width) }) { change, _ ->
                    change.consume()
                    cursor = pick(change.position.x, size.width)
                }
            }) {
            val width = chartWidth.toPx().coerceAtLeast(1f)
            val chartTop = 16.dp.toPx()
            val chartBottom = size.height - 27.dp.toPx()
            fun y(value: Double) = chartBottom - ((value - bottom) / (top - bottom)).toFloat() * (chartBottom - chartTop)
            fun x(index: Int) = 16.dp.toPx() + (plotWidth.toPx() * index / points.lastIndex.coerceAtLeast(1))
            repeat(count + 1) { i ->
                val value = bottom + step * i
                val dy = y(value)
                drawLine(plotGrid, Offset(0f, dy), Offset(width, dy))
                drawText(axes, axisMoney(value), topLeft = Offset(width + 10.dp.toPx(), dy - 7.dp.toPx()), style = decimals)
            }
            val distinct = listOf(0, points.lastIndex / 2, points.lastIndex).distinct()
            distinct.forEach { i ->
                val t = points[i].first
                val label = pilotDate(t, if (period == "1d") "HH:mm" else if (period == "1w") "d" else "d MMM")
                drawText(axes, label, topLeft = Offset((x(i) - 6.dp.toPx()).coerceAtLeast(0f), size.height - 17.dp.toPx()), style = decimals)
            }
            val line = Path()
            points.forEachIndexed { i, (_, value) -> if (i == 0) line.moveTo(x(i), y(value)) else line.lineTo(x(i), y(value)) }
            val area = Path().apply { addPath(line); lineTo(x(points.lastIndex), chartBottom); lineTo(x(0), chartBottom); close() }
            drawPath(area, Brush.verticalGradient(listOf(tint.copy(alpha = .25f), tint.copy(alpha = .02f)), startY = chartTop, endY = chartBottom))
            drawPath(line, tint, style = Stroke(2.dp.toPx()))
            drawCircle(tint, 6.dp.toPx(), Offset(x(points.lastIndex), y(points.last().second)))
            if (selected != null) {
                val sx = x(selected)
                drawLine(Color(0xFF415473), Offset(sx, 0f), Offset(sx, chartBottom))
                drawCircle(Nb.bg2, 6.dp.toPx(), Offset(sx, y(points[selected].second)))
                drawCircle(tint, 4.dp.toPx(), Offset(sx, y(points[selected].second)))
            }
        }
        if (selected != null) {
            val cardWidth = 156.dp
            val x = 16.dp + plotWidth * (selected.toFloat() / points.lastIndex.coerceAtLeast(1))
            val left = (if (x + cardWidth + 16.dp > maxWidth) x - cardWidth - 16.dp else x + 16.dp)
                .coerceIn(0.dp, (maxWidth - cardWidth).coerceAtLeast(0.dp))
            val item = points[selected]
            Column(Modifier.offset(x = left, y = 8.dp).width(cardWidth).clip(RoundedCornerShape(10.dp)).background(Nb.bg2)
                .border(1.dp, Nb.line, RoundedCornerShape(10.dp)).padding(9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(pilotDate(item.first, "d MMM yyyy, HH:mm"), color = Nb.muted, fontSize = 10.sp)
                Text("●  $label   ${axisMoney(item.second)}", Modifier.peekAmount(), color = Nb.text2, fontSize = 11.sp)
            }
        }
    }
}

@Composable
internal fun PortfolioCapitalSpark(points: List<Pair<Long, Double>>?) {
    val values = points.orEmpty().map { it.second }.filter(Double::isFinite)
    if (values.size < 2) return
    val lo = values.min()
    val span = (values.max() - lo).takeIf { it > 0 } ?: 1.0
    val step = ceil(values.size / 80.0).toInt()
    val samples = values.filterIndexed { index, _ -> index % step == 0 || index == values.lastIndex }
    val tint = if (values.last() >= values.first()) Color(0xFF5EE7A0) else Color(0xFFFF7186)
    Canvas(Modifier.width(172.dp).height(30.dp)) {
        val path = Path()
        samples.forEachIndexed { i, value ->
            val x = i * size.width / samples.lastIndex
            val y = ((29 - (value - lo) / span * 24) / 30).toFloat() * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val area = Path().apply {
            addPath(path)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(area, Brush.verticalGradient(listOf(tint.copy(alpha = .32f), Color.Transparent)))
        drawPath(path, tint, style = Stroke(1.7.dp.toPx()))
    }
}

private fun tickStep(base: Double): Double {
    val unit = 10.0.pow(floor(log10(base)))
    val multiple = base / unit
    return unit * when {
        multiple <= 1 -> 1.0
        multiple <= 2 -> 2.0
        multiple <= 5 -> 5.0
        else -> 10.0
    }
}

private fun axisMoney(value: Double): String {
    if (DisplayPrefs.masked) return Fmt.usd(value)
    val magnitude = abs(value)
    val (scale, suffix) = when {
        magnitude >= 1e9 -> 1e9 to "B"
        magnitude >= 1e6 -> 1e6 to "M"
        magnitude >= 1e5 -> 1e3 to "K"
        else -> 1.0 to ""
    }
    return (if (value < 0) "-$" else "$") + Fmt.shares(magnitude / scale) + suffix
}

internal fun portfolioSigned(value: Double): String = when {
    !value.isFinite() -> "—"
    DisplayPrefs.masked -> Fmt.usd(value)
    value < 0 -> Fmt.usd(value).replace("−", "-")
    else -> "+" + Fmt.usd(value)
}

@Composable
internal fun PortfolioCapsule(amount: String?, label: String = "Портфель", toTop: () -> Unit) {
    val pill = RoundedCornerShape(40.dp)
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 5.dp, top = 3.dp).height(42.dp).clip(pill)
        .background(Color(0xFF07050D)).border(1.dp, Nb.line, pill)
        .clickable(role = Role.Button, onClickLabel = "Наверх", onClick = toTop).padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(Nb.green))
        Text(label, Modifier.weight(1f), color = Nb.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        if (amount != null) Text(amount, Modifier.peekAmount(), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}
