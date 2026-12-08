package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * What the ticket is about: an event, one of its contracts and the outcome picked (0 — «Да», 1 —
 * «Нет»).
 */
class TicketFor(val event: JSONObject, val contract: JSONObject, val outcome: Int)

/** 3.7: the page asks the open ticket for a side, an outcome and an account (С5 «Продать», «Докупить»). */
internal class TicketRequest(val condition: String, val outcome: Int, val side: String, val account: Int?, val shares: Double? = null)

/** С1: what came of the last order, kept in the sheet until the person moves on. */
internal class TicketResult(val title: String, val detail: String, val ok: Boolean, val bought: Boolean)

internal fun ticketResult(result: JSONObject, buy: Boolean): TicketResult {
    val filled = result.optDouble("filled", 0.0)
    val avg = result.portfolioValue("avg")
    val spent = if (avg != null) filled * avg else null
    return when (result.optString("status")) {
        "filled" -> TicketResult(
            (if (buy) "Куплено " else "Продано ") + "${Fmt.shares(filled)} акц. по ${portfolioPrice(avg)}",
            spent?.let { (if (buy) "Потрачено " else "Получено ") + Fmt.usd(it) + (result.portfolioValue("fees")?.takeIf { f -> f > 0 }
                ?.let { f -> " · комиссия " + Fmt.usd(f) } ?: "") }.orEmpty(),
            true, buy,
        )
        "open" -> TicketResult(
            "Заявка размещена",
            if (filled > 0) "Сразу исполнено ${Fmt.shares(filled)} акц. по ${portfolioPrice(avg)}, остальное ждёт своей цены"
            else "Ждёт своей цены. Её видно на странице события и в портфеле, там же — отмена",
            true, buy && filled > 0,
        )
        else -> TicketResult("Заявка: " + result.optString("status"), result.optString("reason"), false, false)
    }
}

/** С12: a large purchase is confirmed by holding the key — from $100, or from half of the free money. */
internal fun ticketNeedsHold(buy: Boolean, cost: Double?, balance: Double?): Boolean =
    buy && cost != null && (cost >= 100 || (balance != null && balance > 0 && cost >= balance * .5))

private val expiries =
    listOf(
        "" to "Без срока",
        "3600" to "1 час",
        "21600" to "6 часов",
        "86400" to "24 часа",
        "604800" to "7 дней",
        "eod" to "До конца дня",
    )

internal fun expiresAt(value: String, now: java.time.ZonedDateTime): Long? =
    when (value) {
        "eod" -> now.withHour(23).withMinute(59).withSecond(59).withNano(0).toEpochSecond()
        else -> value.toLongOrNull()?.let { now.toEpochSecond() + it }
    }

internal fun outcomeName(o: JSONObject?) =
    when (o?.optString("name")) {
        "Yes" -> "Да"
        "No" -> "Нет"
        "Up" -> "Вверх"
        "Down" -> "Вниз"
        null -> ""
        else -> o.optString("name")
    }

private fun num(s: String): Double? = s.replace(',', '.').replace(" ", "").toDoubleOrNull()

internal fun ticketAmountStep(text: String, step: Int): String {
    val value = num(text)?.takeIf(Double::isFinite) ?: 0.0
    return portfolioDecimal((floor((value + step) * 100 + .5) / 100).coerceAtLeast(0.0))
}

internal fun ticketPriceStep(text: String, tick: Double, direction: Int): String {
    val value = num(text)?.takeIf(Double::isFinite) ?: 0.0
    val next = (value + tick * direction).coerceIn(tick, 1 - tick)
    return String.format(java.util.Locale.US, if (tick < .01) "%.3f" else "%.2f", next)
}

/**
 * 2.1: the native order ticket — a market order on the live book with the real fees, like the
 * site's ticket. Buy: a sum in dollars; sell: shares (25 % / 50 % / all of the position). Before
 * the tap the server's own preview (/api/quote) shows the average price, shares, fee and the
 * payout; one tap sends /api/order (a second tap while it is sending does nothing).
 */
@Composable
internal fun TicketSheet(
    api: Api,
    t: TicketFor,
    onClose: () -> Unit,
    onSignedOut: () -> Unit,
    guest: Boolean = false,
    login: () -> Unit = {},
    layout: (@Composable (@Composable (Boolean) -> Unit, (JSONObject, Int) -> Unit) -> Unit)? = null,
    request: TicketRequest? = null,
    mine: EventMine? = null,
    afterOrder: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val feel = rememberFeel()
    val scope = rememberCoroutineScope()
    var condition by
        rememberSaveable(t.contract.optString("condition")) {
            mutableStateOf(t.contract.optString("condition"))
        }
    val contract =
        t.event.optJSONArray("contracts").list().find { it.optString("condition") == condition }
            ?: t.contract
    val outs = contract.optJSONArray("outcomes").list()
    var outcome by
        rememberSaveable(t.outcome, t.contract.optString("condition")) {
            mutableIntStateOf(t.outcome)
        }
    val chosen = outcome.coerceIn(0, (outs.size - 1).coerceAtLeast(0))
    val current = TicketFor(t.event, contract, chosen)
    val token = outs.getOrNull(chosen)?.optString("token").orEmpty()
    var side by rememberSaveable { mutableStateOf("buy") }
    var type by rememberSaveable { mutableStateOf("market") }
    var amount by rememberSaveable { mutableStateOf("") }
    var shares by rememberSaveable { mutableStateOf("") }
    var expiry by rememberSaveable { mutableStateOf("") }
    var price by
        rememberSaveable(token) {
            mutableStateOf(
                "%.2f"
                    .format(
                        java.util.Locale.US,
                        outs.getOrNull(chosen)?.portfolioValue("price") ?: .5,
                    )
            )
        }
    // С10: the account the order goes to; null — the main one, as the server decides
    var account by rememberSaveable { mutableStateOf<Int?>(null) }
    // 3.16: the same copy as the portfolio and the header — the cash shown is the one just checked
    val accounts = rememberRepo(api, { it.accounts }, everySec = 60, onSignedOut = onSignedOut, enabled = !guest) { it.raw }
        .takeUnless { guest }
    var result by remember { mutableStateOf<TicketResult?>(null) }
    var sendError by remember(condition, side, type, amount, shares, price, account) { mutableStateOf<String?>(null) }
    var bookOpen by rememberSaveable { mutableStateOf(false) }
    var alert by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    LaunchedEffect(request) {
        val r = request ?: return@LaunchedEffect
        if (sending) return@LaunchedEffect
        condition = r.condition
        outcome = r.outcome
        side = r.side
        account = r.account
        type = "market"
        result = null
        shares = r.shares?.let { portfolioDecimal(floor(it * 100) / 100) } ?: ""
    }
    val useAmount = type == "market" && side == "buy"
    val text = if (useAmount) amount else shares
    val live = !contract.optBoolean("closed") && contract.optBoolean("accepting", true)
    fun body(quantity: Double) =
        JSONObject()
            .put("condition", condition)
            .put("token", token)
            .put("side", side)
            .put("type", type)
            .apply {
                account?.let { put("account", it) }
                put(if (useAmount) "amount" else "shares", quantity)
                if (type == "limit") {
                    put("price", num(price) ?: 0.0)
                    expiresAt(expiry, java.time.ZonedDateTime.now())?.let { put("expires", it) }
                }
            }
    val book =
        if (bookOpen && live && token.isNotBlank())
            rememberLoad(token, everySec = 4, onSignedOut = onSignedOut) {
                api.obj("/api/book?token=" + android.net.Uri.encode(token))
            }
        else null
    var quote by
        remember(condition, token, side, type, text, price, expiry, account) {
            mutableStateOf<JSONObject?>(null)
        }
    var error by
        remember(condition, token, side, type, text, price, expiry, account) {
            mutableStateOf<String?>(null)
        }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(condition, token, side, type, text, price, expiry, revision, guest, live, account) {
        if (
            guest ||
                !live ||
                token.isBlank() ||
                (type == "limit" && (num(price) ?: 0.0) !in 0.001..0.999)
        )
            return@LaunchedEffect
        delay(300)
        while (true) {
            try {
                quote =
                    api.post("/api/quote", body(num(text)?.takeIf { it > 0 } ?: 1.0)) as? JSONObject
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignedOut) {
                onSignedOut()
                return@LaunchedEffect
            } catch (e: Exception) {
                error = e.message
                quote = null
            }
            delay(5000)
        }
    }
    fun submit() {
        val value = num(text) ?: return
        if (guest || !live || sending || result != null || value <= 0 || quote == null || error != null)
            return
        val payload = body(value)
        sending = true
        sendError = null
        scope.launch {
            try {
                val answer = api.post("/api/order", payload) as? JSONObject ?: JSONObject()
                val made = ticketResult(answer, side == "buy")
                feel(if (made.ok) Feel.Confirm else Feel.Tick)
                if (useAmount) ticketRememberAmount(ctx, amount)
                result = made
                amount = ""
                shares = ""
                revision++
                afterOrder()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignedOut) {
                onSignedOut()
            } catch (e: Exception) {
                feel(Feel.Reject)
                // С1: the reason stays in the sheet until the person changes the order
                sendError = e.message ?: "Заявка не отправлена — проверьте связь и попробуйте ещё раз"
            } finally {
                sending = false
            }
        }
    }
    val form: @Composable (Boolean) -> Unit = { sheet ->
        TicketBody(
            current,
            chosen,
            { outcome = it },
            side,
            {
                side = it
                shares = ""
            },
            text,
            { if (useAmount) amount = it else shares = it },
            quote,
            error,
            sending,
            ::submit,
            type,
            { type = it },
            price,
            { price = it },
            book?.data,
            expiry,
            { expiry = it },
            result != null,
            bookOpen,
            { bookOpen = !bookOpen },
            bookError = book?.error,
            selectContract = { condition = it },
            alert = { alert = true },
            guest = guest,
            login = login,
            sheetClose = if (sheet) onClose else null,
            onAmountStep = { step -> amount = ticketAmountStep(amount, step) },
            onPriceStep = { tick, direction -> price = ticketPriceStep(price, tick, direction) },
            result = result,
            again = { result = null },
            sendError = sendError,
            accounts = ticketAccounts(accounts?.data, mine, token, side, account),
            account = account,
            setAccount = { account = it },
            holding = mine?.held(token).orEmpty(),
            pickLevel = { level ->
                type = "limit"
                price = portfolioDecimal(level)
                if ((num(shares) ?: 0.0) <= 0 && (num(amount) ?: 0.0) > 0)
                    shares = portfolioDecimal(floor(num(amount)!! / level * 100) / 100)
            },
        )
    }
    if (layout == null) form(true)
    else
        layout(form) { market, index ->
            if (!sending) {
                condition = market.getString("condition")
                outcome = index
                side = "buy"
            }
        }
    if (alert) PriceAlertSheet(api, current, { alert = false }, onSignedOut)
}

/** С10: an account the order can go to, with what is free on it and the shares of this outcome it holds. */
internal class TicketAccount(val id: Int, val name: String, val cash: Double?, val shares: Double)

/** Buying goes to the main account; selling — to any account that holds the outcome (the main one when none does). */
internal fun ticketAccounts(summary: JSONObject?, mine: EventMine?, token: String, side: String, chosen: Int?): List<TicketAccount> {
    val all = summary?.optJSONArray("accounts").list()
    if (all.isEmpty()) return emptyList()
    val autopilot = summary?.optInt("autopilot_account_id")?.takeIf { it > 0 }
    val held = mine?.held(token).orEmpty().groupBy { it.accountId }.mapValues { (_, rows) -> rows.sumOf { it.row.optDouble("shares") } }
    val main = all.firstOrNull { it.optString("kind") == "main" } ?: all.first()
    val pick = if (side == "sell") all.filter { (held[it.optInt("id")] ?: 0.0) > 1e-6 }.ifEmpty { listOf(main) } else listOf(main)
    val shown = if (chosen != null && pick.none { it.optInt("id") == chosen }) pick + all.filter { it.optInt("id") == chosen } else pick
    return shown.map {
        TicketAccount(it.optInt("id"), mineAccountName(it, autopilot), it.portfolioValue("cash"), held[it.optInt("id")] ?: 0.0)
    }
}

/** The ticket drawn from its state — also used by the screenshot tests. */
@Composable
internal fun TicketBody(
    t: TicketFor,
    outcome: Int,
    setOutcome: (Int) -> Unit,
    side: String,
    setSide: (String) -> Unit,
    text: String,
    setText: (String) -> Unit,
    quote: JSONObject?,
    quoteError: String?,
    sending: Boolean,
    send: () -> Unit,
    type: String = "market",
    setType: (String) -> Unit = {},
    priceText: String = "",
    setPrice: (String) -> Unit = {},
    book: JSONObject? = null,
    expiry: String = "",
    setExpiry: (String) -> Unit = {},
    done: Boolean = false,
    bookOpen: Boolean = false,
    toggleBook: () -> Unit = {},
    bookError: String? = null,
    selectContract: (String) -> Unit = {},
    alert: () -> Unit = {},
    guest: Boolean = false,
    login: () -> Unit = {},
    pickLevel: (Double) -> Unit = {},
    sheetClose: (() -> Unit)? = null,
    expanded: Boolean = false,
    scrollPosition: Int = 0,
    onAmountStep: (Int) -> Unit = { setText(ticketAmountStep(text, it)) },
    onPriceStep: (Double, Int) -> Unit = { tick, direction -> setPrice(ticketPriceStep(priceText, tick, direction)) },
    result: TicketResult? = null,
    again: () -> Unit = {},
    sendError: String? = null,
    accounts: List<TicketAccount> = emptyList(),
    account: Int? = null,
    setAccount: (Int?) -> Unit = {},
    holding: List<MineRow> = emptyList(),
) {
    val isLimit = type == "limit"
    val lp = num(priceText)
    val outs = t.contract.optJSONArray("outcomes").list()
    val value = num(text)
    val buy = side == "buy"
    val held = quote?.optDouble("available_shares", 0.0) ?: 0.0
    val balance = quote?.optDouble("balance", 0.0)
    val minSize = quote?.optDouble("min_size", 0.0) ?: 0.0
    val got = quote?.optDouble("shares", 0.0) ?: 0.0
    val problem =
        when {
            isLimit && priceText.isNotBlank() && (lp == null || lp <= 0 || lp >= 1) ->
                "Цена — от 0,1 до 99,9 ¢"
            value == null || value <= 0 -> null
            quoteError != null -> quoteError
            isLimit &&
                buy &&
                balance != null &&
                (quote?.optDouble("cost", 0.0) ?: 0.0) > balance + 1e-9 ->
                "На счёте ${Fmt.usd(balance)} — меньше суммы заявки"
            isLimit && !buy && value > held + 1e-9 -> "У вас ${Fmt.shares(held)} акций этого исхода"
            isLimit && quote != null && value < minSize ->
                "Polymarket принимает от ${Fmt.shares(minSize)} акций"
            isLimit -> null
            buy && balance != null && value > balance + 1e-9 ->
                "На счёте ${Fmt.usd(balance)} — меньше суммы"
            !buy && value > held + 1e-9 -> "У вас ${Fmt.shares(held)} акций этого исхода"
            quote != null && got + 1e-9 < value.let { if (buy) 0.0 else it } ->
                "В стакане не хватает покупателей на весь объём"
            quote != null && got > 0 && got < minSize ->
                "Polymarket принимает от ${Fmt.shares(minSize)} акций"
            else -> null
        }
    val editable = !sending && !done
    val live = !t.contract.optBoolean("closed") && t.contract.optBoolean("accepting", true)
    val choices =
        t.event.optJSONArray("contracts").list().filter {
            !it.optBoolean("closed") && it.optJSONArray("outcomes").list().isNotEmpty()
        }
    val name = outcomeName(outs.getOrNull(outcome))
    val ready =
        live &&
            value != null &&
            value > 0 &&
            problem == null &&
            quoteError == null &&
            quote != null &&
            (got > 0 || isLimit) &&
            editable
    // С2: an amount is typed and the price is still being counted — say so instead of a silent grey key
    val waiting = !guest && live && value != null && value > 0 && quote == null && quoteError == null && problem == null
    val cost = if (buy && !isLimit) value else quote?.optDouble("cost")?.takeIf { it > 0 }
    val hold = !guest && ready && ticketNeedsHold(buy, cost, balance)
    val action: @Composable () -> Unit = action@{
        val label =
            when {
                guest -> "Войдите, чтобы торговать"
                sending -> "Отправка…"
                waiting -> "Считаем цену…"
                else -> (if (buy) "Купить " else "Продать ") + name
            }
        if (result != null) {
            // С1: the outcome stays here; the person decides what is next
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NbKey(if (result.bought && sheetClose != null) "К позиции" else "Готово", Modifier.weight(1f), tone = Nb.card,
                    ink = Nb.text) { (sheetClose ?: again)() }
                NbKey("Ещё ставка", Modifier.weight(1f), onClick = again)
            }
            return@action
        }
        // Т2: one big key; «▾» beside it switches market / limit and opens the order book.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // С12: a large purchase is confirmed by holding, a small one by a tap
            if (hold) HoldButton("Удерживайте: купить $name на ${Fmt.usd(cost!!)}", Modifier.weight(1f).heightIn(min = 52.dp),
                enabled = ready, durationMs = 800, onConfirm = send)
            else NbKey(label, Modifier.weight(1f), tone = if (buy) Nb.brand else Nb.red, enabled = guest || ready, onClick = if (guest) login else send)
            if (!guest && live) Box {
                var menu by remember { mutableStateOf(false) }
                NbKey("▾", Modifier.width(56.dp), tone = Nb.card, ink = Nb.text, enabled = editable) { menu = true }
                val ctx = LocalContext.current
                val last = remember(menu) { ticketLastAmount(ctx) }
                val best = if (outcome == 0) t.contract.portfolioValue("best_ask")
                    else t.contract.portfolioValue("best_bid")?.let { 1 - it }
                // И6: the split key's menu — market, a limit at the best price, the last amount
                DropdownMenu(menu, { menu = false }, containerColor = Nb.card) {
                    DropdownMenuItem({ Text(if (isLimit) "Рыночная заявка" else "Лимитная заявка — своя цена", color = Nb.text) },
                        { menu = false; setType(if (isLimit) "market" else "limit") })
                    if (buy && best != null && best > 0 && best < 1)
                        DropdownMenuItem({ Text("Лимит по лучшей цене · " + portfolioPrice(best), color = Nb.text) },
                            { menu = false; setType("limit"); setPrice(portfolioDecimal(best)) })
                    if (buy && !isLimit && last != null && last != text)
                        DropdownMenuItem({ Text("Последняя сумма · $" + last, color = Nb.text) },
                            { menu = false; setText(last) })
                    DropdownMenuItem({ Text(if (bookOpen) "Скрыть стакан" else "Стакан «$name»", color = Nb.text) },
                        { menu = false; toggleBook() })
                }
            }
        }
    }
    val fields: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RemoteImage(
                    t.contract.optString("image").ifBlank { t.event.optString("image") },
                    36.dp,
                )
                if (
                    choices.size > 1 &&
                        choices.any {
                            it.optString("condition") == t.contract.optString("condition")
                        }
                )
                    NbSelect(
                        choices.map {
                            it.optString("condition") to
                                it.optString("label").ifBlank { it.optString("question") }
                        },
                        t.contract.optString("condition"),
                        selectContract,
                        Modifier.weight(1f),
                        enabled = editable,
                        label = "Исход",
                        searchable = true,
                        preferBelow = true,
                    )
                else
                    Text(
                        if (choices.size <= 1) t.event.optString("title")
                        else t.contract.optString("label"),
                        color = Nb.text,
                        fontWeight = FontWeight.SemiBold,
                    )
            }
            result?.let { r ->
                Column(Modifier.fillMaxWidth().nbWell(RoundedCornerShape(14.dp)).padding(12.dp)) {
                    Text((if (r.ok) "✓ " else "") + r.title, color = if (r.ok) Nb.green else Nb.text, fontSize = 16.sp,
                        fontWeight = FontWeight.Bold)
                    if (r.detail.isNotBlank()) Text(r.detail, color = Nb.text2, fontSize = 13.sp)
                }
            }
            if (result != null) {
                // С1: after an order only its outcome and the way on; the form returns with «Ещё ставка»
                if (sheetClose == null) action()
                return@Column
            }
            SiteSegment(listOf("Купить", "Продать"), if (buy) 0 else 1, Modifier.fillMaxWidth()) { if (editable) setSide(if (it == 0) "buy" else "sell") }
            TicketAccountLine(accounts, account, buy, editable, setAccount)
            if (!buy && live && !guest) {
                // С11: what there is to sell, before any number is typed
                val mineShares = holding.sumOf { it.row.optDouble("shares") }
                val mineValue = holding.sumOf { it.row.portfolioValue("value") ?: 0.0 }
                val shown = if (quote != null) held else mineShares
                if (shown > 1e-6) {
                    val worth = if (mineShares > 1e-6) mineValue * shown / mineShares else null
                    Text("У вас ${Fmt.shares(shown)} акц. «$name»" + (worth?.takeIf { it > 0 }?.let { " · стоят ${Fmt.usd(it)}" } ?: ""),
                        color = Nb.text2, fontSize = 13.sp)
                }
                else if (quote != null || accounts.isNotEmpty() && holding.isEmpty() && quoteError == null)
                    Text("Акций «$name» у вас нет — продавать нечего. Чтобы купить, переключитесь на «Купить».",
                        color = Nb.muted, fontSize = 13.sp)
            }
            if (isLimit) Text("Лимитная заявка — своя цена · «▾» вернёт рыночную", color = Nb.brandText, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                outs.take(2).forEachIndexed { i, o ->
                    val color = if (i == 0) Nb.green else Nb.red
                    NbKey(outcomeName(o) + " " + marketCents(o.portfolioValue("price")), Modifier.weight(1f),
                        tone = if (i == outcome) color else Nb.card, ink = if (i == outcome) Color.White else Nb.text2,
                        enabled = editable) { setOutcome(i) }
                }
            }
            if (!live) Text("Рынок закрыт для торговли.", color = Nb.muted)
            else {
                if (isLimit) {
                    Text("Лимитная цена", color = Nb.text2, fontSize = 13.sp)
                    val tick =
                        t.contract.portfolioValue("tick")?.takeIf { it > 0 && it < .5 } ?: .01
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RepeatButton("Уменьшить цену", "−", editable) { onPriceStep(tick, -1) }
                        RuleInput(
                            priceText,
                            setPrice,
                            editable,
                            Modifier.weight(1f),
                            "Цена в долларах",
                            keyboard = KeyboardType.Decimal,
                            numeric = true,
                            prefix = "$",
                        )
                        RepeatButton("Увеличить цену", "+", editable) { onPriceStep(tick, 1) }
                    }
                    NbSlider(
                        ((lp ?: .5) * 100).toFloat(),
                        1f..99f,
                        "Лимитная цена",
                        { setPrice(portfolioDecimal(it.roundToInt() / 100.0)) },
                        enabled = editable,
                        step = 1f,
                    )
                    val ask =
                        if (outcome == 0) t.contract.portfolioValue("best_ask")
                        else t.contract.portfolioValue("best_bid")?.let { 1 - it }
                    if (buy && ask != null)
                        Text(
                            (if ((lp ?: 0.0) >= ask) "исполнится сразу: лучшая цена продажи "
                            else "встанет в стакан и подождёт: сейчас продают по ") +
                                portfolioPrice(ask),
                            color = Nb.muted,
                            fontSize = 12.sp,
                        )
                }
                val dollars = buy && !isLimit
                val field = if (dollars) "Сумма" else "Акции"
                Text(field, color = Nb.text2, fontSize = 13.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (dollars)
                        RepeatButton("Меньше на $1 (удерживайте — быстрее)", "−", editable) {
                            onAmountStep(-it)
                        }
                    RuleInput(
                        text,
                        {
                            if (
                                it.length <= 16 &&
                                    it.all { c -> c.isDigit() || c == ',' || c == '.' }
                            )
                                setText(it)
                        },
                        editable,
                        Modifier.weight(1f),
                        field,
                        "0",
                        KeyboardType.Decimal,
                        numeric = true,
                        prefix = if (dollars) "$" else null,
                    )
                    if (dollars)
                        RepeatButton("Больше на $1 (удерживайте — быстрее)", "+", editable) {
                            onAmountStep(it)
                        }
                }
                if (dollars || !buy)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (if (dollars) listOf(10, 50, 100) else listOf(25, 50, 75)).forEach { n ->
                            EventChip(if (dollars) "+$" + n else "$n%") {
                                if (editable)
                                    setText(
                                        portfolioDecimal(
                                            if (dollars) (value ?: 0.0) + n
                                            else floor(held * n) / 100
                                        )
                                    )
                            }
                        }
                        EventChip("Макс.") {
                            if (editable)
                                setText(
                                    portfolioDecimal(
                                        floor((if (dollars) balance ?: 0.0 else held) * 100) / 100
                                    )
                                )
                        }
                    }
                if (dollars && balance != null && balance > 1) {
                    val share = ((value ?: 0.0) / balance * 100).roundToInt().coerceIn(0, 100)
                    NbSlider(
                        share.toFloat(),
                        0f..100f,
                        "Доля свободных денег",
                        { setText(portfolioDecimal(floor(balance * it.roundToInt()) / 100)) },
                        enabled = editable,
                        step = 1f,
                    )
                    Text("$share% свободных денег", color = Nb.muted, fontSize = 12.sp)
                }
                if (isLimit) {
                    Text("Срок действия", color = Nb.text2, fontSize = 13.sp)
                    NbSelect(
                        expiries,
                        expiry,
                        setExpiry,
                        enabled = editable,
                        label = "Срок действия",
                    )
                }
            }
            TicketSummary(t, outcome, buy, isLimit, value, lp, quote, guest)
            (sendError ?: problem ?: quoteError)?.let { Text(it, color = Nb.red, fontSize = 13.sp) }
            if (sheetClose == null) action()
            if (!guest) EventChip("Оповестить о цене") { if (editable) alert() }
            if (live && outs.getOrNull(outcome)?.optString("token").orEmpty().isNotBlank()) {
                EventChip("Стакан «$name» · глубина и уровни цены", bookOpen, toggle = true, action = toggleBook)
                if (bookOpen) {
                    if (book != null)
                        EventBook(book, lp.takeIf { isLimit }) { if (editable) pickLevel(it) }
                    else if (bookError != null)
                        Text("Стакан не загрузился: $bookError", color = Nb.muted)
                    else Placeholder(90)
                }
            }
            val rate = t.contract.optDouble("fee_rate", 0.0)
            Text(
                "Виртуальная торговля по живому стакану Polymarket. " +
                    (if (rate == 0.0) "На этом рынке нет комиссии."
                    else
                        "Комиссия тейкера по формуле Polymarket (ставка %.2f%%)."
                            .format(java.util.Locale.US, rate * 100)),
                color = Nb.muted,
                fontSize = 12.sp,
            )
        }
    }
    if (sheetClose == null) NbTooltipHost(remember { NbTooltipState() }) { NbCard { fields() } }
    else
        NbSheet(
            "Ставка",
            sheetClose,
            tall = true,
            startExpanded = expanded,
            ticketDetents = true,
            canDismiss = { !sending },
            bodyScrollState = rememberScrollState(scrollPosition),
            footer = {
                Box(
                    Modifier.fillMaxWidth()
                        .background(Nb.card)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    action()
                }
            },
        ) {
            NbTooltipHost(remember { NbTooltipState() }) { fields() }
        }
}

private const val TICKET_LAST = "ticket_last_amount"

/** И6: the last amount bought with, offered again from the split key. */
internal fun ticketLastAmount(ctx: android.content.Context): String? =
    ctx.getSharedPreferences("kontur", 0).getString(TICKET_LAST, null)?.takeIf { it.isNotBlank() }

internal fun ticketRememberAmount(ctx: android.content.Context, amount: String) {
    if (amount.isNotBlank()) ctx.getSharedPreferences("kontur", 0).edit().putString(TICKET_LAST, amount.trim()).apply()
}

/** С10: which account the order goes to; a choice only when the outcome sits on more than one. */
@Composable
private fun TicketAccountLine(accounts: List<TicketAccount>, chosen: Int?, buy: Boolean, editable: Boolean, set: (Int?) -> Unit) {
    if (accounts.isEmpty()) return
    val current = accounts.firstOrNull { it.id == chosen } ?: accounts.first()
    fun about(a: TicketAccount) = if (buy) a.cash?.let { "${Fmt.usd(it)} свободно" }.orEmpty()
        else "${Fmt.shares(a.shares)} акц."
    if (accounts.size == 1)
        Text("Счёт: ${current.name}" + about(current).takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
            color = Nb.muted, fontSize = 12.5.sp)
    else
        NbSelect(accounts.map { it.id.toString() to it.name + " · " + about(it) }, current.id.toString(),
            { id -> set(id.toIntOrNull()) }, Modifier.fillMaxWidth(), enabled = editable, label = "Счёт")
}
