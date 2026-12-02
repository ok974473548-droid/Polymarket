package com.kontur.market

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.numeric(key: String) = optDouble(key).takeIf { it.isFinite() }
private fun normalizeRuleText(text: String) = text.lowercase().replace('ё', 'е').trim()
private fun ruleString(value: Any?): String = when (value) {
    null, JSONObject.NULL -> ""
    is Number -> java.math.BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
    else -> value.toString()
}
private fun JSONObject.value(raw: String): Any? = when (optString("unit")) {
    "bool" -> raw.toBooleanStrictOrNull()
    "select" -> raw.takeIf { it.isNotEmpty() }
    else -> raw.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
}
private fun JSONObject.problem(raw: String): String? {
    val number = value(raw) ?: return "Введите значение."
    if (number !is Double) return null
    val limits = getJSONArray("range")
    return when {
        optBoolean("integer") && number % 1 != 0.0 -> "Введите целое число."
        number < limits.getDouble(0) || number > limits.getDouble(1) -> "Допустимо от ${limits[0]} до ${limits[1]}."
        else -> null
    }
}
private fun JSONObject.applies(read: (String) -> String): Boolean = when (optString("dependency")) {
    "skill", "winrate" -> read("selection") == optString("dependency")
    "limit", "market" -> read("copy_mode") == optString("dependency")
    "early" -> read("allow_early") == "true"
    "rotation" -> read("rotation") == "true"
    "category" -> read("cat_mode") != "off"
    else -> true
}

@Composable
internal fun RulesScreen(api: Api, signedOut: () -> Unit, close: () -> Unit) {
    val state = rememberLoad("ap-rules", everySec = 3600, onSignedOut = signedOut) { api.obj("/api/autopilot") }
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    RulesBody(state.data, state.error, state::refresh, saving, failure, close) { patch ->
        if (!saving) {
            saving = true
            scope.launch {
                try {
                    api.post("/api/autopilot/settings", patch)
                    close()
                } catch (_: SignedOut) { signedOut() }
                catch (e: Exception) { failure = e.message }
                finally { saving = false }
            }
        }
    }
}

@Composable
internal fun RulesBody(state: JSONObject?, error: String?, retry: () -> Unit, saving: Boolean,
    failure: String?, close: () -> Unit, submit: (JSONObject) -> Unit) {
    val ctx = LocalContext.current
    val groups = remember { JSONArray(ctx.assets.open("autopilot-rules.json").bufferedReader().use { it.readText() }).list() }
    val fields = remember(groups) { groups.flatMap { it.getJSONArray("fields").list() } }
    val defaults = state?.optJSONObject("defaults") ?: JSONObject()
    val saved = state?.optJSONObject("settings") ?: JSONObject()
    fun original(key: String) = ruleString(saved.opt(key) ?: defaults.opt(key))
    var changesJson by rememberSaveable { mutableStateOf("{}") }
    val changes = remember(changesJson) { JSONObject(changesJson) }
    fun read(key: String) = if (changes.has(key)) changes.getString(key) else original(key)
    fun change(field: JSONObject, raw: String) {
        val key = field.getString("key")
        val changed = JSONObject(changesJson)
        val value = field.value(raw)
        if (raw == original(key) || (value != null && value == field.value(original(key)))) changed.remove(key)
        else changed.put(key, raw)
        changesJson = changed.toString()
    }
    var filter by rememberSaveable { mutableStateOf("") }
    var all by rememberSaveable { mutableStateOf(false) }
    var group by rememberSaveable { mutableIntStateOf(0) }
    var discard by remember { mutableStateOf(false) }
    val cancel = { if (!saving) { if (changes.length() > 0) discard = true else close() } }
    BackHandler(onBack = cancel)
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("Отменить изменения?") },
        confirmButton = { TextButton(close) { Text("Отменить изменения") } },
        dismissButton = { TextButton({ discard = false }) { Text("Продолжить настройку") } })
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(cancel) { Icon(Ic.Back, "Назад") }
            SectionTitle("Управление правилами")
        }
        if (state == null) {
            if (error != null) ErrorCard(error, retry) else Placeholder(300)
            return@Column
        }
        val query = normalizeRuleText(filter)
        val visible = groups.map { section -> section.getJSONArray("fields").list().filter { f ->
            f.applies(::read) && (all || f.optBoolean("primary") || query.isNotEmpty()) &&
                (query.isEmpty() || query in normalizeRuleText(f.optString("key") + " " + f.optString("label") + " " + f.optString("hint")))
        } }
        val activeGroup = if (visible[group].isNotEmpty() || query.isEmpty()) group else visible.indexOfFirst { it.isNotEmpty() }.coerceAtLeast(0)
        val problems = fields.mapNotNull { f -> f.problem(read(f.getString("key")))?.let { f.getString("key") to it } }.toMap().toMutableMap()
        val price = read("price_min").replace(',', '.').toDoubleOrNull()
        val payout = read("min_payout").replace(',', '.').toDoubleOrNull()
        if (price != null && payout != null && payout > 0 && price + .05 * price * (1 - price) >= 1 / payout)
            problems["price_min"] = "Нижняя граница цены слишком высока для выбранной выплаты."
        LazyColumn(Modifier.weight(1f), verticalArrangement = rowGap) {
            item {
                Text("Параметры влияют на новые копии и пересмотр состава. Существующие позиции не продаются автоматически из-за изменения настроек.", color = Nb.text2)
                Gap()
                NbCard {
                    val total = state.optJSONObject("account")?.numeric("total")
                    val share = state.numeric("share")
                    fun preview(key: String, amount: Double?) = read(key).replace(',', '.').toDoubleOrNull()?.let { v -> amount?.let { Fmt.usd(it * v / 100) } } ?: "—"
                    Figure("Капитал автопилота", total?.let(Fmt::usd) ?: "—")
                    Figure("Размер новой копии", if (read("active_count") == original("active_count")) preview("copy_pct", share) else "После пересчёта доли")
                    Figure("Предел на событие", preview("event_cap_pct", total))
                    Figure("Бюджет испытания", preview("trial_budget_pct", total))
                }
            }
            item { OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), label = { Text("Поиск по настройкам") }, singleLine = true) }
            item { SiteSegment(listOf("Основные", "Все параметры"), if (all) 1 else 0) { all = it == 1 } }
            item { LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(groups) { i, g -> if (query.isEmpty() || visible[i].isNotEmpty())
                    FilterChip(i == activeGroup, { group = i }, { Text(g.getString("label")) }) }
            } }
            item { SectionTitle(groups[activeGroup].getString("title")) }
            if (visible[activeGroup].isEmpty()) item { Empty("Нет подходящих параметров.") }
            items(visible[activeGroup], key = { it.getString("key") }) { f ->
                val key = f.getString("key")
                val diagnostic = key in setOf("loss_streak", "recent_min_wr") && read("retention_mode") != "legacy"
                NbCard {
                    Text(f.getString("label"), color = Nb.text)
                    Text(f.getString("hint"), color = Nb.muted, fontSize = 13.sp)
                    if (diagnostic) Text("Применяется в прежней политике удержания", color = Nb.muted, fontSize = 12.sp)
                    when (f.optString("unit")) {
                        "bool" -> Switch(read(key) == "true", { change(f, it.toString()) }, enabled = !saving)
                        "select" -> {
                            val choices = f.getJSONArray("choices")
                            val selected = read(key)
                            var expanded by remember { mutableStateOf(false) }
                            val opts = (0 until choices.length()).map { choices.getJSONArray(it) }
                            val current = opts.find { it.getString(0) == selected }
                            Box {
                                TextButton({ expanded = true }, enabled = !saving) { Text(current?.getString(1) ?: "Выбрать") }
                                DropdownMenu(expanded, { expanded = false }) { opts.forEach { opt ->
                                    DropdownMenuItem({ Text(opt.getString(1)) }, { expanded = false; change(f, opt.getString(0)) })
                                } }
                            }
                            current?.let { Text(it.getString(2), color = Nb.muted, fontSize = 12.sp) }
                        }
                        else -> {
                            val msg = problems[key]
                            OutlinedTextField(read(key), { change(f, it) }, Modifier.fillMaxWidth(), enabled = !saving,
                                singleLine = true, label = { Text(f.getString("label")) },
                                suffix = { Text(f.getString("unit")) }, isError = msg != null,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                            if (msg != null) Text(msg, color = Nb.red)
                        }
                    }
                }
            }
            item { TextButton({
                val next = JSONObject()
                fields.forEach { f ->
                    val key = f.getString("key")
                    if (defaults.has(key) && f.value(original(key)) != f.value(ruleString(defaults.opt(key)))) next.put(key, ruleString(defaults.opt(key)))
                }
                changesJson = next.toString()
            }, enabled = !saving && defaults.length() > 0) { Text("По умолчанию") } }
        }
        failure?.let { Text(it, color = Nb.red) }
        if (problems.isNotEmpty() && changes.length() > 0) Text(problems.values.first(), color = Nb.red)
        BrandButton(if (saving) "Сохраняем…" else "Сохранить" + (if (changes.length() > 0) " (${changes.length()})" else ""),
            Modifier.fillMaxWidth().padding(vertical = 8.dp), !saving && changes.length() > 0 && problems.isEmpty()) {
            val patch = JSONObject()
            fields.filter { changes.has(it.getString("key")) }.forEach { f ->
                val key = f.getString("key")
                patch.put(key, f.value(read(key)))
            }
            submit(patch)
        }
    }
}
