package com.kontur.market

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.launch

internal class Portfolio(val accounts: List<JSONObject>, val autopilotId: Int, val positions: List<JSONObject>, val orders: List<JSONObject> = emptyList()) {
    companion object {
        fun of(summary: JSONObject, positions: JSONArray, orders: JSONArray = JSONArray()) = Portfolio(
            summary.optJSONArray("accounts")?.objects().orEmpty(),
            summary.optInt("autopilot_account_id", -1),
            positions.objects().sortedByDescending { it.optDouble("value", 0.0) },
            orders.objects(),
        )
    }
}

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

/**
 * Native portfolio: the sum of all accounts, each account, and the open positions of the main account. A position
 * opens its event (the web page inside the app). Pull down to refresh; it also refreshes by itself every 30 s.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortfolioScreen(api: Api, onSignedOut: () -> Unit, open: (String) -> Unit) {
    val st = rememberLoad(api.base, onSignedOut = onSignedOut) {
        Portfolio.of(api.obj("/api/accounts/summary"), api.arr("/api/account/positions?status=open"), api.arr("/api/account/orders?status=open"))
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    PortfolioBody(st.data, st.error, st.busy, { st.refresh() }, open) { id ->
        scope.launch {
            try {
                api.post("/api/order/cancel", JSONObject().put("id", id))
                android.widget.Toast.makeText(ctx, "Заявка отменена, деньги вернулись на счёт", android.widget.Toast.LENGTH_SHORT).show()
                st.refresh()
            } catch (e: SignedOut) { onSignedOut() } catch (e: Exception) { android.widget.Toast.makeText(ctx, e.message, android.widget.Toast.LENGTH_LONG).show() }
        }
    }
}

/** What the portfolio shows, drawn from data — also used by the screenshot tests. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PortfolioBody(data: Portfolio?, error: String?, busy: Boolean, refresh: () -> Unit, open: (String) -> Unit, cancel: (Int) -> Unit = {}) {
    PullToRefreshBox(isRefreshing = busy && data != null, onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
            val p = data
            item {
                Eyebrow("Портфель")
                Gap(6)
            }
            if (p == null) {
                item { if (error != null) ErrorCard(error, refresh) else Placeholder(150) }
                if (error == null) item { Placeholder(90) }
                return@LazyColumn
            }
            val total = p.accounts.sumOf { it.optDouble("total", 0.0) }
            val day = p.accounts.sumOf { it.optDouble("day_change", 0.0) }
            val profit = p.accounts.sumOf { it.optDouble("profit", 0.0) }
            item {
                NbCard {
                    Text("Всего на счетах", color = Nb.muted, fontSize = 13.sp)
                    Text(Fmt.usd(total), style = Big, color = Nb.text)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Pill("за день ${Fmt.signedUsd(day)}", Nb.sign(day))
                        Pill("прибыль ${Fmt.signedUsd(profit)}", Nb.sign(profit))
                    }
                }
            }
            items(p.accounts, key = { "a" + it.optInt("id") }) { a -> AccountCard(a, a.optInt("id") == p.autopilotId) }
            if (p.orders.isNotEmpty()) {
                item { SectionTitle("Заявки ждут цену", "${p.orders.size}") }
                items(p.orders, key = { "o" + it.optInt("id") }) { o -> OrderRow(o, { cancel(o.optInt("id")) }) { o.optString("event_slug").takeIf { it.isNotBlank() }?.let { open("/event/$it") } } }
            }
            item { SectionTitle("Открытые позиции", if (p.positions.isEmpty()) null else "${p.positions.size}") }
            if (p.positions.isEmpty()) item { Empty("Открытых позиций нет. Купить можно на странице события — раздел «Рынки».") }
            items(p.positions, key = { "p" + it.optString("token") }) { pos ->
                PositionRow(pos) { pos.optString("event_slug").takeIf { it.isNotBlank() }?.let { open("/event/$it") } }
            }
            item { Spacer(Modifier.padding(bottom = 24.dp)) }
        }
    }
}

@Composable
private fun AccountCard(a: JSONObject, autopilot: Boolean) {
    NbCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (autopilot) "Автопилот" else a.optString("name", "Счёт"), color = Nb.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            if (a.optBoolean("paused")) Pill("пауза", Nb.muted)
        }
        Gap(8)
        Row(Modifier.fillMaxWidth()) {
            Figure("Итого", Fmt.usd(a.optDouble("total", 0.0)), Modifier.weight(1f))
            Figure("Свободно", Fmt.usd(a.optDouble("cash", 0.0)), Modifier.weight(1f))
            val pr = a.optDouble("profit", 0.0)
            Figure("Прибыль", Fmt.signedUsd(pr), Modifier.weight(1f), Nb.sign(pr))
        }
    }
}

@Composable
private fun PositionRow(p: JSONObject, onClick: () -> Unit) {
    val pnl = p.optDouble("pnl", 0.0)
    val cost = p.optDouble("cost", 0.0)
    NbCard(onClick = onClick) {
        Text(p.optString("title"), color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Gap(6)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(p.optString("outcome"), if (p.optString("outcome").equals("No", true)) Nb.red else Nb.green)
            Spacer(Modifier.width(8.dp))
            Text(
                "${Fmt.shares(p.optDouble("shares", 0.0))} акций · ${Fmt.cents(p.optDouble("avg", 0.0))} → ${Fmt.cents(p.optDouble("price", 0.0))}",
                color = Nb.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Gap(8)
        Row(Modifier.fillMaxWidth()) {
            Figure("Стоит сейчас", Fmt.usd(p.optDouble("value", 0.0)), Modifier.weight(1f))
            Figure("При выигрыше", Fmt.usd(p.optDouble("to_win", 0.0)), Modifier.weight(1f))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text("Итог", color = Nb.muted, fontSize = 12.sp)
                Text(Fmt.signedUsd(pnl), color = Nb.sign(pnl), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                if (cost > 0) Text(Fmt.signedPct(pnl / cost), color = Nb.sign(pnl), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun OrderRow(o: JSONObject, cancel: () -> Unit, onClick: () -> Unit) {
    NbCard(onClick = onClick) {
        Text(o.optString("title"), color = Nb.text, fontSize = 14.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Gap(6)
        Row(verticalAlignment = Alignment.CenterVertically) {
            val buy = o.optString("side") == "buy"
            Pill(if (buy) "покупка" else "продажа", if (buy) Nb.green else Nb.red)
            Spacer(Modifier.width(8.dp))
            Text("${Fmt.shares(o.optDouble("shares", 0.0))} акц. «${when (o.optString("outcome")) { "Yes" -> "Да"; "No" -> "Нет"; else -> o.optString("outcome") }}» по ${Fmt.cents(o.optDouble("price", 0.0))}" +
                (if (o.optDouble("filled", 0.0) > 0) " · исполнено ${Fmt.shares(o.optDouble("filled"))}" else ""),
                color = Nb.text2, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
            androidx.compose.material3.TextButton(cancel) { Text("Отменить", color = Nb.red, fontSize = 13.sp) }
        }
    }
}
