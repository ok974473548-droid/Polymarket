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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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

private val portfolioOutline = Color(0x22ADA4D9)
private val portfolioKicker = Color(0xFF97D8E6)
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
    Text(text, color = portfolioKicker, fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight(780), letterSpacing = 1.3.sp)
}

@Composable
private fun PortfolioLink(text: String, modifier: Modifier, action: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    Box(modifier.heightIn(min = 44.dp).clip(shape).background(Color.White.copy(alpha = .025f))
        .border(1.dp, Color(0x37ADA4D9), shape).clickable(role = Role.Button, onClick = action).padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center) {
        Text(text, color = Nb.text2, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp, fontWeight = FontWeight(630), textAlign = TextAlign.Center)
    }
}

@Composable
internal fun PortfolioAggregateCard(accounts: List<JSONObject>, initiallyExpanded: Boolean = false) {
    val aggregate = remember(accounts) { runCatching { aggregatePortfolioAccounts(accounts) } }
    val shape = RoundedCornerShape(19.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(Color(0xFA261D35), Color(0xFA16101F))))
        .border(1.dp, Color(0x3DA585DD), shape)) {
        val totals = aggregate.getOrNull()
        if (totals == null) {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Alert, null, Modifier.size(16.dp), Color(0xFFE7C999))
                Text("Сводка недоступна: ${aggregate.exceptionOrNull()?.message}. Ниже показан основной счёт.", color = Color(0xFFE7C999), fontSize = 13.sp)
            }
            return@Column
        }
        Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PortfolioKicker("ВСЕ ВИРТУАЛЬНЫЕ СЧЕТА")
            Text("${totals.count} счет(а) · внутренние переводы не прибавляются повторно", color = Color(0xFF948DA7), fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 0.sp)
        }
        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 13.dp)) {
            PortfolioAmount("Капитал сейчас", portfolioMoney(totals.total), "Деньги, резервы и оценка позиций",
                Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(9.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0x0D67E8F9), Color.Transparent))).padding(horizontal = 6.dp),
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
        Text(label, color = Color(0xFFBBB0CE), fontSize = 11.5.sp, lineHeight = 15.sp, letterSpacing = 0.sp)
        Box(if (formula != null) Modifier.clickable(role = Role.Button) { expanded = !expanded } else Modifier) {
            if (animated) RollText(value, color, style, rollIn = formula != null) else Text(value, Modifier.peekAmount(), color = color, style = style)
        }
        if (expanded && formula != null) {
            val shape = RoundedCornerShape(10.dp)
            Text(formula, Modifier.fillMaxWidth().clip(shape).background(Nb.bg2).border(1.dp, portfolioOutline, shape).padding(horizontal = 10.dp, vertical = 8.dp),
                color = Nb.text2, fontSize = 12.5.sp, lineHeight = 18.sp, letterSpacing = 0.sp)
        }
        Text(note, color = Color(0xFF9B92B0), fontSize = 10.2.sp, lineHeight = 14.sp, letterSpacing = 0.sp)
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
                        } else listOf(Color(0x05FFFFFF), Color(0x05FFFFFF))))
                            .border(1.dp, Color(0xFFB69ED5).copy(alpha = if (current) .6f else .16f), shape)
                            .selectable(current, role = Role.Tab) { if (id > 0) select(id) }.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(portfolioAccountLabel(choice, pilotId), color = if (current) Color(0xFFE9DDFF) else Color(0xFFB7B0C9),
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
internal fun PortfolioCapitalCard(account: JSONObject, pilotId: Int, points: List<Pair<Long, Double>>?, money: (String) -> Unit, open: (String) -> Unit) {
    val isMain = account.optString("kind") == "main"
    val isPilot = account.optInt("id") == pilotId
    val selected = portfolioAccountLabel(account, pilotId)
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(Color(0xE6241C39), Color(0xF716111E))))
        .border(1.dp, Color(0x33A891C9), shape).padding(24.dp)) {
        Text("Капитал · $selected", color = Nb.muted, fontSize = 11.5.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
        Gap(2)
        RollText(portfolioMoney(account.portfolioValue("total")), Nb.text,
            LocalTextStyle.current.copy(fontSize = 33.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.65).sp), rollIn = true)
        PortfolioCapitalSpark(points.orEmpty())
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val change = account.portfolioValue("day_change")
            Text(portfolioMoney(change, signed = true), color = portfolioTone(change), fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
            account.portfolioValue("day_change_pct")?.let { PortfolioDelta(it) }
            Text("за сутки", color = Nb.muted, fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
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
    Box(modifier.clip(shape).background(Color(0xDB181226)).border(1.dp, Color(0x29E5E0FF), shape).padding(6.dp)) {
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
internal fun PortfolioBreakdown(account: JSONObject) {
    val shape = RoundedCornerShape(15.dp)
    val openValue = account.portfolioValue("unrealized")
    val booked = account.portfolioValue("profit")?.let { profit -> openValue?.let { profit - it } }
    Column(Modifier.fillMaxWidth().clip(shape).background(Color(0xC21A1523)).border(1.dp, portfolioOutline, shape)) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            PortfolioAmount("Вложено", portfolioMoney(account.portfolioValue("invested")), "Себестоимость открытых позиций",
                Modifier.weight(1f).fillMaxHeight().background(Color(0x1367E8F9)), size = 19)
            PortfolioDivider()
            PortfolioAmount("Стоимость сейчас", portfolioMoney(account.portfolioValue("positions")), "Оценка открытых позиций", Modifier.weight(1f), size = 19)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(portfolioOutline))
        Row(Modifier.height(IntrinsicSize.Min)) {
            PortfolioAmount("Открытый результат", portfolioMoney(openValue, signed = true), "Пока не зафиксирован", Modifier.weight(1f), color = portfolioTone(openValue), size = 19)
            PortfolioDivider()
            PortfolioAmount("Результат без переоценки", portfolioMoney(booked, signed = true), "Общий результат − открытый", Modifier.weight(1f), color = portfolioTone(booked), size = 19)
        }
        Box(Modifier.fillMaxWidth(.5f).height(1.dp).background(portfolioOutline))
        PortfolioAmount("Резерв заявок", portfolioMoney(account.portfolioValue("reserved") ?: 0.0), "Не доступен для новых входов", Modifier.fillMaxWidth(.5f), size = 19)
    }
}

@Composable
internal fun PortfolioScreenError(message: String, retry: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(Nb.red.copy(alpha = .16f)).border(1.dp, Nb.red.copy(alpha = .35f), shape).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Icon(Ic.Alert, null, Modifier.padding(top = 2.dp).size(18.dp), tint = Nb.red)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Не удалось загрузить данные", color = Nb.text, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
            Text(message, color = Nb.text2, fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.sp)
        }
        NbSheetButton("Повторить", primary = false, onClick = retry)
    }
}

@Composable
internal fun PortfolioScreenLoading() {
    Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(8.dp))
        .background(Brush.verticalGradient(listOf(Color(0x1A9F7AEA), Color(0x0F9F7AEA)))))
}
