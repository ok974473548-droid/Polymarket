package com.kontur.market

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun TraderInsights(api: Api, wallet: String, signedOut: () -> Unit, event: (String) -> Unit) {
    var section by rememberSaveable(wallet) { mutableStateOf("player") }
    var side by rememberSaveable(wallet) { mutableStateOf("") }
    var cursor by rememberSaveable(wallet, side) { mutableStateOf("") }
    var previous by remember(wallet, side) { mutableStateOf(emptyList<JSONObject>()) }
    var acting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val state = rememberLoad(wallet, section, cursor, side, everySec = 120, onSignedOut = signedOut) {
        when (section) {
            "player" -> api.obj("/api/autopilot/player?wallet=$wallet")
            "categories" -> api.obj("/api/trader/categories?wallet=$wallet")
            else -> api.obj("/api/trader/trades?wallet=$wallet&side=$side&cursor=" + android.net.Uri.encode(cursor)).getJSONObject("data")
        }
    }
    Column(verticalArrangement = rowGap) {
        SiteOptions(listOf("player" to "В автопилоте", "categories" to "Категории", "trades" to "Сделки"), section) { section = it }
        val d = state.data
        if (d == null) { if (state.error != null) ErrorCard(state.error!!, state::refresh) else Placeholder(100); return@Column }
        when (section) {
            "player" -> NbCard {
                val status = d.optJSONObject("card")?.optString("state")
                Text(when (status) { "active" -> "В составе автопилота"; "bench" -> "На скамейке"; "banned" -> "Исключён"; "retired" -> "Выбыл из автопилота"; else -> "Вне состава" })
                val verdict = d.optJSONObject("verdict")
                if (verdict != null) {
                    if (verdict.optBoolean("passed")) Text("Подходит для копирования по вашим настройкам.") else {
                        val failed = verdict.optJSONArray("failed")
                        if (failed != null) for (i in 0 until failed.length()) Text(failed.optString(i), color = Nb.muted)
                    }
                }
                if (status == null || status in setOf("banned", "retired")) TextButton({
                    acting = true
                    scope.launch { try { api.post("/api/autopilot/action", JSONObject().put("wallet", wallet).put("action", if (status == null) "bench" else "restore")); state.refresh(); error = null }
                        catch (_: SignedOut) { signedOut() } catch (e: Exception) { error = e.message } finally { acting = false } }
                }, enabled = !acting) { Text(if (status == null) "На скамейку" else "Вернуть") }
                error?.let { Text(it, color = Nb.red) }
            }
            "categories" -> {
                val rows = d.optJSONArray("rows").list()
                if (rows.isEmpty()) Empty("Нет данных по категориям.")
                for (row in rows) NbCard {
                    val category = row.optString("category")
                    SectionTitle(CATEGORIES.find { it.first == category }?.second ?: category)
                    Figure("Прибыль", row.amount("pnl", Fmt::signedUsd)); Figure("Оборот", row.amount("volume", Fmt::compact))
                }
            }
            else -> {
                SiteOptions(listOf("" to "Все", "BUY" to "Покупки", "SELL" to "Продажи"), side) { side = it }
                val rows = previous + d.optJSONArray("rows").list()
                if (rows.isEmpty()) Empty("Сделок пока нет.")
                for (row in rows) NbCard(onClick = row.optString("event_slug").takeIf(String::isNotBlank)?.let { { event(it) } }) {
                    Text(row.optString("title")); Text(row.optString("outcome"), color = Nb.text2)
                    Figure(if (row.optString("side") == "BUY") "Покупка" else "Продажа", row.amount("price", Fmt::cents))
                }
                val next = if (d.isNull("next")) "" else d.optString("next")
                if (next.isNotBlank() && next != cursor) TextButton({ previous = rows; cursor = next }) { Text("Показать ещё") }
            }
        }
    }
}
