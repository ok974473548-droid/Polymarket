package com.kontur.market

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject

internal fun traderChange(raw: List<JSONObject>, days: Int): Double? {
    val rows = raw.filter { it.optDouble("pnl").isFinite() }
    val last = rows.lastOrNull() ?: return null
    val base = rows.lastOrNull { it.optLong("t") <= last.optLong("t") - days * 86400L } ?: rows.first()
    return last.getDouble("pnl") - base.getDouble("pnl")
}

/**
 * Copy a trader: into which copy profile (an existing one or a new one), how big each copied trade is (a fixed sum or
 * a percent of the trader's trade), limits per trade and per day, a price window. The server checks everything
 * (/api/copy/trade, the same rules as the site's wizard).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CopySheet(api: Api, t: JSONObject, onClose: () -> Unit, onSignedOut: () -> Unit, editing: JSONObject? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val profiles = rememberLoad("copy-profiles", everySec = 600, onSignedOut = onSignedOut) { api.arr("/api/copy/profiles").list() }
    fun initial(key: String, default: String = "", scale: Double = 1.0): String = editing?.optDouble(key)?.takeIf { it.isFinite() }?.let { java.math.BigDecimal.valueOf(it * scale).stripTrailingZeros().toPlainString() } ?: default
    var step by remember { mutableStateOf(if (editing == null) 1 else 2) }
    var low by remember { mutableStateOf(initial("price_min", scale = 100.0)) }
    var high by remember { mutableStateOf(initial("price_max", scale = 100.0)) }
    var slip by remember { mutableStateOf(initial("slippage", scale = 100.0)) }
    var profile by remember { mutableStateOf<Int?>(null) }
    var sizing by remember { mutableStateOf(editing?.optString("sizing") ?: "fixed") }
    var amount by remember { mutableStateOf(initial("amount", "5")) }
    var percent by remember { mutableStateOf(initial("percent", "10")) }
    var perTrade by remember { mutableStateOf(initial("max_per_trade")) }
    var perDay by remember { mutableStateOf(initial("daily_limit")) }
    var notify by remember { mutableStateOf(editing?.optBoolean("notify") ?: true) }
    var error by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    val name = Fmt.nameOf(t.optJSONObject("stats")?.optString("name"), t.optString("wallet"))
    val list = profiles.data.orEmpty()
    val chosen = editing?.optInt("account") ?: profile ?: list.firstOrNull()?.optInt("id")

    fun start() {
        if (sending) return
        sending = true
        error = null
        scope.launch {
            try {
                val values = listOf(low, high, slip, perTrade, perDay)
                fun number(value: String) = value.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
                require(values.all { it.isBlank() || number(it) != null }) { "Проверьте числовые значения." }
                val size = number(if (sizing == "fixed") amount else percent)
                require(size != null && if (sizing == "fixed") size in 1.1..1e7 else size in 1.0..1000.0) { "Проверьте размер сделки." }
                val lower = number(low)
                val upper = number(high)
                require(listOfNotNull(lower, upper).all { it in 0.0..100.0 } && (lower == null || upper == null || lower < upper)) { "Проверьте диапазон цен." }
                require(number(slip)?.let { it in 0.0..50.0 } != false && listOfNotNull(number(perTrade), number(perDay)).all { it > 0 }) { "Проверьте лимиты и проскальзывание." }
                val acc = chosen ?: (api.post("/api/copy/profile", JSONObject().put("name", "Копии: $name")) as JSONObject).getInt("id").also { profile = it }
                val body = JSONObject().put("account", acc).put("leader", t.optString("wallet")).put("nickname", name).put("sizing", sizing)
                    .put("notify", notify).put("slippage", number(slip) ?: "any").put("price_min", lower?.div(100) ?: JSONObject.NULL).put("price_max", upper?.div(100) ?: JSONObject.NULL)
                if (sizing == "fixed") body.put("amount", amount.replace(',', '.').toDoubleOrNull() ?: 0.0)
                else body.put("percent", percent.replace(',', '.').toDoubleOrNull() ?: 0.0)
                body.put("max_per_trade", number(perTrade) ?: JSONObject.NULL).put("daily_limit", number(perDay) ?: JSONObject.NULL)
                if (editing != null) api.post("/api/copy/trade/update", body.put("id", editing.getInt("id"))) else api.post("/api/copy/trade", body)
                Toast.makeText(ctx, if (editing == null) "Копирование запущено" else "Условия сохранены", Toast.LENGTH_LONG).show()
                sheet.hide()
                onClose()
            } catch (e: SignedOut) {
                onSignedOut()
            } catch (e: Exception) {
                error = e.message
            } finally {
                sending = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = Nb.card) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Копировать $name", color = Nb.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("Каждая новая сделка трейдера повторится на вашем виртуальном счёте за ~1 секунду — по живой цене, с комиссией.", color = Nb.text2, fontSize = 13.5.sp)
            Eyebrow("Шаг $step из 3")
            if (step == 1) {
            Text("Профиль копирования", color = Nb.muted, fontSize = 12.5.sp)
            if (list.isEmpty()) Text("Будет создан профиль «Копии: $name». Пополните его в разделе «Копирование».", color = Nb.text2, fontSize = 13.sp)
            list.forEach { p ->
                val on = chosen == p.optInt("id")
                androidx.compose.material3.Surface(
                    onClick = { profile = p.optInt("id") }, shape = RoundedCornerShape(12.dp), color = if (on) Nb.brandSoft else Nb.bg2,
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (on) Nb.brand else Nb.line), modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(12.dp)) {
                        Text(p.optString("name"), color = Nb.text, modifier = Modifier.weight(1f))
                        Text("свободно ${Fmt.usd(p.optDouble("cash", 0.0))}", color = Nb.muted, fontSize = 13.sp)
                    }
                }
            }
            }
            if (step == 2) {
            SiteOptions(listOf("fixed" to "Сумма на сделку", "percent" to "% от сделки"), sizing) { choice -> sizing = choice }
            if (sizing == "fixed") Field(amount, { amount = it }, "Сумма на каждую сделку, $", "От $1,10")
            else Field(percent, { percent = it }, "Процент от сделки трейдера", "От 1 до 1000 %")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box1(Modifier.weight(1f)) { Field(perTrade, { perTrade = it }, "Не больше на сделку, $", "Пусто — без лимита") }
                Box1(Modifier.weight(1f)) { Field(perDay, { perDay = it }, "Не больше в день, $", "Пусто — без лимита") }
            }
            Field(low, { low = it }, "Цена от, ¢", "От 0 до 100")
            Field(high, { high = it }, "Цена до, ¢", "От 0 до 100")
            Field(slip, { slip = it }, "Проскальзывание, %", "От 0 до 50, пусто — любое")
            }
            if (step == 3) {
            Figure("Размер копии", if (sizing == "fixed") "$amount $" else "$percent %")
            Text("Цена ${low.ifBlank { "0" }}–${high.ifBlank { "100" }} ¢ · проскальзывание ${slip.ifBlank { "любое" }}", color = Nb.text2)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Сообщать о каждой копии", color = Nb.text, modifier = Modifier.weight(1f))
                Switch(notify, { notify = it }, colors = SwitchDefaults.colors(checkedTrackColor = Nb.brand))
            }
            }
            error?.let { Text(it, color = Nb.red, fontSize = 13.5.sp) }
            profiles.error?.let { ErrorCard(it, profiles::refresh) }
            BrandButton(if (step < 3) "Далее" else if (sending) "Сохраняем…" else if (editing != null) "Сохранить" else "Начать копировать", Modifier.fillMaxWidth(), enabled = !sending && profiles.data != null) { if (step < 3) step++ else start() }
            if (step > (if (editing == null) 1 else 2)) TextButton({ step-- }) { Text("Назад") }
            TextButton(onClose, Modifier.align(Alignment.CenterHorizontally)) { Text("Отмена", color = Nb.muted) }
        }
    }
}

@Composable
private fun Field(v: String, set: (String) -> Unit, label: String, hint: String) {
    OutlinedTextField(
        v, { s -> set(s.filter { it.isDigit() || it == ',' || it == '.' }.take(9)) }, Modifier.fillMaxWidth(), label = { Text(label, fontSize = 12.sp) },
        singleLine = true, colors = nbFieldColors(), shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        supportingText = { Text(hint, fontSize = 11.sp) },
    )
}

@Composable
private fun Box1(modifier: Modifier, content: @Composable () -> Unit) = Column(modifier) { content() }
