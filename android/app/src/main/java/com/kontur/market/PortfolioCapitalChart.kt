package com.kontur.market


import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ceil

private val portfolioPeriods = listOf("1d" to "1Д", "1w" to "7Д", "1m" to "1М", "ytd" to "YTD", "all" to "Всё")
internal val portfolioPeriodLabels get() = portfolioPeriods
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
    val trackExplanation = rememberSiteRevealLayer(expanded) { expanded = false }
    NbCard {
        Column(Modifier.padding(7.dp).animateContentSize()) {
            val profit = account.optDouble("profit")
            Text("Финансовый результат · $accountLabel", color = Nb.muted, fontSize = 11.5.sp, letterSpacing = 0.sp)
            Box(Modifier.clickable(role = Role.Button, onClickLabel = "Как считается") {
                expanded = !expanded
                trackExplanation(expanded)
            }.padding(vertical = 3.dp)) {
                RollText(portfolioSigned(profit), Nb.sign(profit), Big.copy(fontSize = 29.sp), rollIn = true)
            }
            if (expanded) PortfolioHowBox(profitExplanation)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("↗ Поделиться", Modifier.clickable(role = Role.Button, onClick = onShare).padding(vertical = 6.dp),
                    color = Nb.brand, fontSize = 12.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Text("В позициях ${account.amount("positions")} · нереализовано", color = Nb.muted, fontSize = 11.5.sp)
            Text(account.amount("unrealized", ::portfolioSigned), Modifier.peekAmount(), color = Nb.sign(account.optDouble("unrealized")), fontSize = 11.5.sp)
            Gap(12)
            NbScrubSegment(portfolioPeriods, period, onPeriod)
            Gap(14)
            Text("График показывает стоимость счёта, включая денежные переводы. Не является графиком торговой доходности.",
                color = Nb.muted, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.sp)
            Gap(8)
            MoneyHistoryPlot(history, period, selectedPoint)
        }
    }
}

@Composable
internal fun PortfolioHowBox(text: String) {
    val shape = RoundedCornerShape(12.dp)
    Text(text, Modifier.fillMaxWidth().clip(shape).background(Color(0xFFDED6E9))
        .border(1.dp, Nb.brand.copy(alpha = .37f), shape).padding(10.dp),
        color = Nb.text2, fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable
internal fun PortfolioCapitalSpark(points: List<Pair<Long, Double>>?) {
    val values = points.orEmpty().map { it.second }.filter(Double::isFinite)
    if (values.size < 2) return
    val lo = values.min()
    val span = (values.max() - lo).takeIf { it > 0 } ?: 1.0
    val step = ceil(values.size / 80.0).toInt()
    val samples = values.filterIndexed { index, _ -> index % step == 0 || index == values.lastIndex }
    val tint = if (values.last() >= values.first()) Color(0xFF18A059) else Color(0xFFA1172B)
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

internal fun axisMoney(value: Double): String {
    if (DisplayPrefs.masked) return Fmt.usd(value)
    val magnitude = abs(value)
    val (scale, suffix) = when {
        magnitude >= 1e9 -> 1e9 to "B"
        magnitude >= 1e6 -> 1e6 to "M"
        magnitude >= 1e5 -> 1e3 to "K"
        else -> 1.0 to ""
    }
    return (if (value < 0) "−$" else "$") + (if (suffix.isEmpty()) Fmt.shares(magnitude) else Fmt.oneDecimal(magnitude / scale)) + suffix
}

internal fun portfolioSigned(value: Double): String = when {
    !value.isFinite() -> "—"
    DisplayPrefs.masked -> Fmt.usd(value)
    value < 0 -> Fmt.usd(value)
    else -> "+" + Fmt.usd(value)
}

@Composable
internal fun PortfolioCapsule(amount: String?, label: String = "Портфель", toTop: () -> Unit) {
    val pill = RoundedCornerShape(40.dp)
    // Lab 11 «8б»: the same white capsule as the search one, now with the screen's name and figure
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 5.dp, top = 3.dp).height(44.dp).padding(bottom = 2.dp)
        .nbTile(pill, edge = 2.dp)
        .clickable(role = Role.Button, onClickLabel = "Наверх", onClick = toTop).padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(Nb.green))
        Text(label, Modifier.weight(1f), color = Nb.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        if (amount != null) Text(amount, Modifier.peekAmount(), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}
