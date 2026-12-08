@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.kontur.market

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

private val portfolioOutline = Color(0x221C1726)
private val portfolioKicker = Color(0xFF248094)
private val portfolioLocale = Locale.forLanguageTag("ru-RU")
private val portfolioCopy = portfolioLine("copy", "M10 8h9a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-9a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2zM16 8V5a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h3")
internal val portfolioUser = portfolioLine("user", "M12 4a4 4 0 1 0 0 8 4 4 0 1 0 0-8M4 21a8 8 0 0 1 16 0")

private fun portfolioLine(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(addPathNodes(path), fill = null, stroke = SolidColor(Color.White), strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()

internal data class PortfolioAggregate(
    val count: Int,
    val total: Double,
    val cash: Double,
    val positions: Double,
    val invested: Double,
    val unrealized: Double,
    val profit: Double,
)

internal fun aggregatePortfolioAccounts(accounts: List<JSONObject>): PortfolioAggregate {
    val main = accounts.firstOrNull { it.optString("kind") == "main" }
        ?: error("Основной счёт не найден в сводке")
    val fields = listOf("total", "cash", "positions", "invested", "unrealized", "profit")
    val seen = HashSet<String>()
    val totals = DoubleArray(fields.size)
    for (account in listOf(main) + accounts) {
        check(!account.isNull("id")) { "У счёта нет идентификатора" }
        if (!seen.add(account.optString("id"))) continue
        for ((index, field) in fields.withIndex()) {
            val value = account.portfolioValue(field) ?: error("Неизвестный показатель $field счёта ${account.optString("id")}")
            totals[index] += value
        }
    }
    return PortfolioAggregate(seen.size, totals[0], totals[1], totals[2], totals[3], totals[4], totals[5])
}

internal fun JSONObject.portfolioValue(key: String) = optDouble(key).takeIf(Double::isFinite)

internal fun portfolioMoney(value: Double?, signed: Boolean = false): String = when {
    value == null || !value.isFinite() -> "—"
    DisplayPrefs.masked -> "••••"
    else -> (if (value < 0.0) "-" else if (signed) "+" else "") + "$" + portfolioNumber(abs(value), 2, 2)
}

private fun portfolioNumber(value: Double, digits: Int, min: Int = 0): String =
    DecimalFormat("#,##0", DecimalFormatSymbols(portfolioLocale)).apply {
        maximumFractionDigits = digits
        minimumFractionDigits = min
        roundingMode = RoundingMode.HALF_UP
    }.format(BigDecimal.valueOf(value))

internal fun portfolioTone(value: Double?) = when {
    value == null -> Nb.text
    value >= 0 -> Nb.green
    else -> Nb.red
}

internal fun portfolioAccountLabel(account: JSONObject, pilotId: Int) = when {
    account.optString("kind") == "main" -> "Собственные ставки"
    account.optInt("id") == pilotId -> "Автопилот"
    else -> account.optString("name").ifBlank { "Счёт копирования" }
}

@Composable
internal fun PortfolioPageHeader(open: (String) -> Unit, titleModifier: Modifier = Modifier) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        PortfolioKicker("NEBULA / ВИРТУАЛЬНЫЕ СРЕДСТВА")
        Gap(7)
        Text("Портфель", modifier = titleModifier, color = Nb.text, fontSize = 27.sp, lineHeight = 31.sp, letterSpacing = (-1.16).sp, fontWeight = FontWeight(770))
        Gap(9)
        Text("Общий капитал всех счетов и подробности выбранного счёта.", color = Nb.text2, fontSize = 13.sp, lineHeight = 21.sp, letterSpacing = 0.sp)
        Gap(24)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            PortfolioLink("Профили копирования", Modifier.weight(1f)) { open("/copy-trading") }
            PortfolioLink("Автопилот", Modifier.weight(1f)) { open("/autopilot") }
        }
        Gap(23)
        Box(Modifier.fillMaxWidth().height(1.dp).background(portfolioOutline))
    }
}

@Composable
private fun PortfolioKicker(text: String) {
    Text(text, color = portfolioKicker, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight(780), letterSpacing = 1.3.sp)
}

@Composable
private fun PortfolioLink(text: String, modifier: Modifier, action: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    Box(modifier.heightIn(min = 44.dp).clip(shape).background(Nb.card)
        .border(1.dp, Color(0x371C1726), shape).clickable(role = Role.Button, onClick = action).padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center) {
        Text(text, color = Nb.text2, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp, fontWeight = FontWeight(630), textAlign = TextAlign.Center)
    }
}

@Composable
internal fun PortfolioAggregateCard(accounts: List<JSONObject>, initiallyExpanded: Boolean = false) {
    val aggregate = remember(accounts) { runCatching { aggregatePortfolioAccounts(accounts) } }
    val shape = RoundedCornerShape(19.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(Color(0xFAFFFFFF), Color(0xFAFFFFFF))))
        .border(1.dp, Color(0x3D7048E0), shape)) {
        val totals = aggregate.getOrNull()
        if (totals == null) {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Alert, null, Modifier.size(16.dp), Color(0xFF956923))
                Text("Сводка недоступна: ${aggregate.exceptionOrNull()?.message}. Ниже показан основной счёт.", color = Color(0xFF956923), fontSize = 13.sp)
            }
            return@Column
        }
        Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PortfolioKicker("ВСЕ ВИРТУАЛЬНЫЕ СЧЕТА")
            Text("${totals.count} счет(а) · внутренние переводы не прибавляются повторно", color = Color(0xFF5F5676), fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp)
        }
        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 13.dp)) {
            PortfolioAmount("Капитал сейчас", portfolioMoney(totals.total), "Деньги, резервы и оценка позиций",
                Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(9.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0x0D1DB9CD), Color.Transparent))).padding(horizontal = 6.dp),
                animated = true, size = 36, initiallyExpanded = initiallyExpanded, formula = "Капитал = свободные деньги + резерв заявок + стоимость открытых позиций по рынку, по всем счетам. Переводы между своими счетами не считаются дважды.")
            Row(Modifier.height(IntrinsicSize.Min)) {
                PortfolioAmount("Вложено", portfolioMoney(totals.invested), "Себестоимость открытых позиций", Modifier.weight(1f).fillMaxHeight())
                PortfolioDivider()
                PortfolioAmount("Стоимость позиций", portfolioMoney(totals.positions), "По рыночной оценке", Modifier.weight(1f).fillMaxHeight())
            }
            Row(Modifier.height(IntrinsicSize.Min)) {
                PortfolioAmount("Свободные средства", portfolioMoney(totals.cash), "На всех доступных счетах", Modifier.weight(1f).fillMaxHeight())
                PortfolioDivider()
                PortfolioAmount("Результат", portfolioMoney(totals.profit, signed = true), "Из них открытый: ${portfolioMoney(totals.unrealized, signed = true)}",
                    Modifier.weight(1f).fillMaxHeight(), color = portfolioTone(totals.profit), animated = true)
            }
        }
    }
}

@Composable
private fun PortfolioAmount(
    label: String,
    value: String,
    note: String,
    modifier: Modifier,
    color: Color = Nb.text,
    animated: Boolean = false,
    size: Int = 18,
    formula: String? = null,
    initiallyExpanded: Boolean = false,
) {
    val style = LocalTextStyle.current.copy(fontSize = size.sp, lineHeight = (size * 1.2f).sp, letterSpacing = (-size * .035f).sp, fontWeight = FontWeight(780))
    var expanded by remember(formula) { mutableStateOf(initiallyExpanded) }
    Column(modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Color(0xFF5F5676), fontSize = 11.5.sp, lineHeight = 15.sp, letterSpacing = 0.sp)
        Box(if (formula != null) Modifier.clickable(role = Role.Button) { expanded = !expanded } else Modifier) {
            if (animated) RollText(value, color, style, rollIn = formula != null) else Text(value, Modifier.peekAmount(), color = color, style = style)
        }
        if (expanded && formula != null) {
            val shape = RoundedCornerShape(10.dp)
            Text(formula, Modifier.fillMaxWidth().clip(shape).background(Nb.bg2).border(1.dp, portfolioOutline, shape).padding(horizontal = 10.dp, vertical = 8.dp),
                color = Nb.text2, fontSize = 12.5.sp, lineHeight = 18.sp, letterSpacing = 0.sp)
        }
        Text(note, color = Color(0xFF5F5676), fontSize = 10.2.sp, lineHeight = 14.sp, letterSpacing = 0.sp)
    }
}

@Composable
private fun PortfolioDivider() = Box(Modifier.fillMaxHeight().width(1.dp).background(portfolioOutline))

@Composable
internal fun PortfolioAccountSelector(accounts: List<JSONObject>, account: JSONObject, pilotId: Int, select: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 5.dp)) {
        PortfolioKicker("ВЫБРАННЫЙ СЧЁТ")
        Gap(4)
        Text(portfolioAccountLabel(account, pilotId), color = Nb.text, fontSize = 23.sp, lineHeight = 28.sp, letterSpacing = (-.58).sp, fontWeight = FontWeight(730))
        Gap(6)
        Text("График, позиции, заявки и история ниже — по выбранному счёту.", color = Nb.muted, fontSize = 12.sp, lineHeight = 18.sp, letterSpacing = 0.sp)
        if (accounts.size > 1) {
            Gap(16)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (chunk in accounts.chunked(2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (choice in chunk) {
                        val id = choice.optInt("id")
                        val current = id == account.optInt("id")
                        val shape = RoundedCornerShape(14.dp)
                        Column(Modifier.weight(1f).clip(shape).background(Brush.verticalGradient(if (current) {
                            listOf(Nb.brand.copy(alpha = .42f), Nb.brand2.copy(alpha = .24f))
                        } else listOf(Color(0x051C1726), Color(0x051C1726))))
                            .border(1.dp, Color(0xFF5A36C8).copy(alpha = if (current) .6f else .16f), shape)
                            .selectable(current, role = Role.Tab) { if (id > 0) select(id) }.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(portfolioAccountLabel(choice, pilotId), color = if (current) Color(0xFF1C1726) else Color(0xFF5F5676),
                                fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.sp, fontWeight = FontWeight(640))
                            Text(portfolioMoney(choice.portfolioValue("total")), Modifier.peekAmount(), color = Nb.text,
                                fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight(720), letterSpacing = (-.15).sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PortfolioCapitalCard(account: JSONObject, pilotId: Int, points: List<Pair<Long, Double>>?, money: (String) -> Unit, open: (String) -> Unit,
    period: String = "1w", onPeriod: ((String) -> Unit)? = null, initialScrub: Pair<Long, Double>? = null,
    pilotTotal: Double? = null, initialFlipped: Boolean = false) {
    // Ж3: a tap on the card turns it over to what the capital is made of
    var flipped by rememberSaveable(account.optInt("id")) { mutableStateOf(initialFlipped) }
    FlipCard(flipped, { flipped = it }, front = { toggle ->
        PortfolioCapitalFace(account, pilotId, points, money, open, period, onPeriod, initialScrub, toggle)
    }, back = { toggle -> PortfolioCapitalBack(account, if (account.optInt("id") == pilotId) null else pilotTotal, toggle) })
}

@Composable
private fun PortfolioCapitalFace(account: JSONObject, pilotId: Int, points: List<Pair<Long, Double>>?, money: (String) -> Unit, open: (String) -> Unit,
    period: String, onPeriod: ((String) -> Unit)?, initialScrub: Pair<Long, Double>?, turn: () -> Unit) {
    val isMain = account.optString("kind") == "main"
    val isPilot = account.optInt("id") == pilotId
    val selected = portfolioAccountLabel(account, pilotId)
    val shape = RoundedCornerShape(18.dp)
    // Ж2 + Н1: hold the capital and slide — it rolls back through the chosen period; a quick swipe changes the period
    val scrub = rememberMoneyScrub()
    LaunchedEffect(initialScrub) { if (initialScrub != null) scrub.point = initialScrub }
    val total = account.portfolioValue("total")
    val shown = scrub.point
    val periodLabel = portfolioPeriodLabels.firstOrNull { it.first == period }?.second
    Column(Modifier.fillMaxWidth().nbTile(shape)
        .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = "Из чего капитал", onClick = turn)
        .padding(22.dp)) {
      Column(Modifier.fillMaxWidth()
        .then(if (onPeriod != null) Modifier.periodSwipe(portfolioPeriodLabels, period, onPeriod) else Modifier)
        .moneyScrub(scrub, points)) {
        Text("Капитал · $selected" + (periodLabel?.takeIf { onPeriod != null }?.let { " · $it" } ?: ""),
            color = Nb.muted, fontSize = 11.5.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
        Gap(2)
        RollText(portfolioMoney(shown?.second ?: total), Nb.text,
            LocalTextStyle.current.copy(fontSize = 33.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.65).sp), rollIn = true)
        PortfolioCapitalSpark(points.orEmpty())
        if (shown != null) {
            val span = points?.let { moneyScrubMillis(it.last().first) - moneyScrubMillis(it.first().first) } ?: 0L
            val gap = (total ?: shown.second) - shown.second
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(moneyScrubDate(shown.first, span), color = Nb.text2, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(if (gap == 0.0) "как сейчас" else "сейчас " + portfolioMoney(gap, signed = true), color = portfolioTone(gap),
                    fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
            }
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val change = account.portfolioValue("day_change")
            Text(portfolioMoney(change, signed = true), color = portfolioTone(change), fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
            account.portfolioValue("day_change_pct")?.let { PortfolioDelta(it) }
            Text("за сутки", color = Nb.muted, fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
        }
      }
        Gap(22)
        Box(Modifier.fillMaxWidth().height(1.dp).background(portfolioOutline))
        Gap(14)
        Text("Доступно для торговли", color = Nb.muted, fontSize = 11.5.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
        Text(portfolioMoney(account.portfolioValue("cash")), Modifier.peekAmount(), color = Nb.text,
            fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
        account.portfolioValue("reserved")?.takeIf { it != 0.0 }?.let { reserved ->
            Text("${portfolioMoney(reserved)} в заявках", color = Nb.muted, fontSize = 11.5.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
        }
        Gap(15)
        PortfolioAccountActions(account, isPilot, money, open, stretch = true)
        Gap(14)
        Text("Виртуальный счёт в долларах. Цены и комиссии — с живых рынков Polymarket." +
            if (isMain) "" else " Переводы — на странице управления.",
            color = Nb.muted, fontSize = 12.5.sp, lineHeight = 19.sp, letterSpacing = 0.sp)
    }
}

@Composable
private fun PortfolioDelta(change: Double) {
    val tint = if (change == 0.0) Nb.muted else portfolioTone(change)
    Row(Modifier.clip(CircleShape).background(tint.copy(alpha = .09f)).padding(horizontal = 4.dp, vertical = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(9.dp)) {
            val triangle = Path().apply {
                moveTo(size.width / 2f, if (change >= 0) 0f else size.height)
                lineTo(size.width, if (change >= 0) size.height else 0f)
                lineTo(0f, if (change >= 0) size.height else 0f)
                close()
            }
            drawPath(triangle, tint)
        }
        Text("${portfolioNumber(abs(change), 2)}%", color = tint, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.sp)
    }
}

@Composable
internal fun PortfolioFloatingActions(account: JSONObject, pilotId: Int, money: (String) -> Unit, open: (String) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(24.dp)
    Box(modifier.clip(shape).background(Color(0xDBFFFFFF)).border(1.dp, Color(0x297048E0), shape).padding(6.dp)) {
        PortfolioAccountActions(account, account.optInt("id") == pilotId, money, open, stretch = false)
    }
}

@Composable
private fun PortfolioAccountActions(account: JSONObject, isPilot: Boolean, money: (String) -> Unit, open: (String) -> Unit, stretch: Boolean) {
    if (account.optString("kind") == "main") {
        Row(if (stretch) Modifier.fillMaxWidth() else Modifier, horizontalArrangement = Arrangement.spacedBy(if (stretch) 8.dp else 6.dp)) {
            PortfolioAction("Пополнить", Ic.Plus, true, if (stretch) Modifier.weight(1f) else Modifier) { money("in") }
            PortfolioAction("Вывести", Ic.Bank, false, if (stretch) Modifier.weight(1f) else Modifier) { money("out") }
        }
    } else {
        PortfolioAction(if (isPilot) "Управление автопилотом" else "Профиль копирования", if (isPilot) Ic.Pilot else portfolioCopy,
            true, if (stretch) Modifier.fillMaxWidth() else Modifier) {
            open(if (isPilot) "/autopilot" else "/copy-trading?profile=${account.optInt("id")}")
        }
    }
}

@Composable
private fun PortfolioAction(text: String, icon: ImageVector, primary: Boolean, modifier: Modifier, action: () -> Unit) =
    NbSheetButton(text, modifier, primary = primary, icon = icon, onClick = action)

@Composable
internal fun PortfolioScreenError(message: String, retry: () -> Unit) {
    NbErrorRow(message, retry)
}

@Composable
internal fun PortfolioScreenLoading() {
    // Lab 11 «7в»: skeleton tiles in the shape of what is coming
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().height(150.dp).shimmerWell(RoundedCornerShape(20.dp)))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).height(72.dp).shimmerWell(RoundedCornerShape(16.dp)))
            Box(Modifier.weight(1f).height(72.dp).shimmerWell(RoundedCornerShape(16.dp)))
        }
        Box(Modifier.fillMaxWidth().height(76.dp).shimmerWell(RoundedCornerShape(16.dp)))
    }
}


@Composable
internal fun PortfolioNextHeader(open: (String) -> Unit, titleModifier: Modifier = Modifier) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Портфель", titleModifier, color = Nb.text, fontFamily = Display, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.5).sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NbKey("Копирование", Modifier.weight(1f), tone = Nb.card, ink = Nb.text, small = true) { open("/copy-trading") }
            NbKey("Автопилот", Modifier.weight(1f), tone = Nb.card, ink = Nb.text, small = true) { open("/autopilot") }
            // 3.20: позиции на Polymarket и Limitless по адресу — рядом с виртуальными счетами
            NbKey("Кошельки", Modifier.weight(1f), tone = Nb.card, ink = Nb.text, small = true) { open("/wallets") }
        }
    }
}

/** Ф2: everything on all accounts, on the dark hero tile. */
@Composable
internal fun PortfolioTotalHero(accounts: List<JSONObject>) {
    val totals = remember(accounts) { runCatching { aggregatePortfolioAccounts(accounts) }.getOrNull() } ?: return
    NbCard(Modifier.fillMaxWidth(), hero = true, contentPadding = PaddingValues(18.dp)) {
        Text("Всего на ${totals.count} ${if (totals.count == 1) "счёте" else "счетах"}", color = Nb.heroMuted, fontSize = 12.5.sp)
        RollText(portfolioMoney(totals.total), Nb.heroText, TextStyle(fontFamily = Display, fontSize = 34.sp, fontWeight = FontWeight.Bold), rollIn = true)
        Gap(10)
        Row(Modifier.fillMaxWidth()) {
            listOf(
                Triple("Свободно", portfolioMoney(totals.cash), Nb.heroText),
                Triple("В позициях", portfolioMoney(totals.positions), Nb.heroText),
                Triple("Результат", portfolioMoney(totals.profit, signed = true), if (totals.profit < 0) Nb.heroRed else Nb.heroGreen),
            ).forEach { (label, value, tone) ->
                Column(Modifier.weight(1f)) {
                    Text(label, color = Nb.heroMuted, fontSize = 11.sp)
                    Text(value, Modifier.peekAmount(), color = tone, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}

/**
 * Ф2: the accounts as a stack of cards. The others peek out as strips (a tap chooses one); the chosen account lies
 * on top, whole, with its money and actions.
 */
@Composable
internal fun PortfolioStack(accounts: List<JSONObject>, account: JSONObject, pilotId: Int, select: (Int) -> Unit, chosen: @Composable () -> Unit) {
    val others = accounts.filter { it.optInt("id") != account.optInt("id") }
    val tones = listOf(Nb.brand, Nb.brand2, Nb.brand3, Nb.gold)
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy((-20).dp)) {
        others.forEachIndexed { i, choice ->
            val id = choice.optInt("id")
            val inset = ((others.size - i) * 6).coerceAtMost(18).dp
            val tone = tones[accounts.indexOf(choice).coerceAtLeast(0) % tones.size]
            Row(Modifier.fillMaxWidth().padding(horizontal = inset).height(74.dp).nbTile(RoundedCornerShape(18.dp))
                .selectable(false, role = Role.Tab) { if (id > 0) select(id) }.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.padding(top = 4.dp).size(10.dp).clip(CircleShape).background(tone))
                Text(portfolioAccountLabel(choice, pilotId), Modifier.weight(1f), color = Nb.text2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(portfolioMoney(choice.portfolioValue("total")), Modifier.peekAmount(), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        chosen()
    }
}

/** Ж3: the back of the capital card — free money, positions at market and money held by orders, as one bar. */
@Composable
internal fun PortfolioCapitalBack(account: JSONObject, pilotTotal: Double?, turn: () -> Unit) {
    val parts = portfolioCapitalParts(account)
    val sum = parts.sumOf { it.second }.takeIf { it > 0 } ?: 1.0
    val tones = listOf(Nb.brand, Nb.brand3, Nb.gold)
    Column(Modifier.fillMaxWidth().nbTile(RoundedCornerShape(18.dp))
        .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = "Вернуть капитал", onClick = turn)
        .padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Из чего капитал", color = Nb.muted, fontSize = 11.5.sp, lineHeight = 17.sp)
        // Н8: hold the total to see it added up from its parts
        Text(portfolioMoney(account.portfolioValue("total")), Modifier.peekAmount().howCounted(turn) {
            HowCounted("Капитал счёта", portfolioMoney(account.portfolioValue("total")),
                parts.joinToString(" + ") { portfolioMoney(it.second) } + " = " + portfolioMoney(parts.sumOf { it.second }),
                parts.map { it.first to portfolioMoney(it.second) },
                "Позиции оценены по текущей цене рынка; в заявках — деньги, отложенные под лимитные покупки.")
        }, color = Nb.text, fontSize = 26.sp,
            fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp)
        Row(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(Nb.line), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            parts.forEachIndexed { i, (_, value) ->
                if (value > 0) Box(Modifier.weight((value / sum).toFloat().coerceAtLeast(.01f)).fillMaxHeight().background(tones[i]))
            }
        }
        parts.forEachIndexed { i, (label, value) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(tones[i]))
                Text(label, Modifier.weight(1f), color = Nb.text2, fontSize = 13.5.sp)
                Text("${(value / sum * 100).roundToInt()}%", color = Nb.muted, fontSize = 12.5.sp)
                Text(portfolioMoney(value), Modifier.peekAmount(), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        // П1: what used to be a separate block under the card — the cost, the market value and the two results
        Box(Modifier.fillMaxWidth().height(1.dp).background(portfolioOutline))
        portfolioBreakdown(account).chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { (label, value, signed) ->
                    Column(Modifier.weight(1f)) {
                        Text(label, color = Nb.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(portfolioMoney(value, signed), Modifier.peekAmount(), color = if (signed) portfolioTone(value) else Nb.text,
                            fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
        if (pilotTotal != null && pilotTotal > 0) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(portfolioOutline))
            Text("У автопилота отдельный счёт: ${portfolioMoney(pilotTotal)}", Modifier.peekAmount(), color = Nb.muted, fontSize = 12.5.sp)
        }
        Text("Нажмите, чтобы вернуть", color = Nb.muted, fontSize = 11.5.sp)
    }
}

/** Cost of the open positions, their market value, the open result and the result without revaluation. */
internal fun portfolioBreakdown(account: JSONObject): List<Triple<String, Double?, Boolean>> {
    val open = account.portfolioValue("unrealized")
    val booked = account.portfolioValue("profit")?.let { profit -> open?.let { profit - it } }
    return listOf(
        Triple("Вложено", account.portfolioValue("invested"), false),
        Triple("Стоит сейчас", account.portfolioValue("positions"), false),
        Triple("Открытый результат", open, true),
        Triple("Без переоценки", booked, true),
    )
}

/** Free money, open positions at market price and the reserve of open orders: together they are the capital. */
internal fun portfolioCapitalParts(account: JSONObject): List<Pair<String, Double>> = listOf(
    "Свободно" to (account.portfolioValue("cash") ?: 0.0).coerceAtLeast(0.0),
    "В позициях" to (account.portfolioValue("positions") ?: 0.0).coerceAtLeast(0.0),
    "В заявках" to (account.portfolioValue("reserved") ?: 0.0).coerceAtLeast(0.0),
)
