package com.kontur.market

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

private const val settingsHealthPath = "/api/admin/health"
private const val settingsRumPath = "/api/admin/rum"
internal const val settingsMoneyCheckPath = "/api/admin/money-check?run=1"
private val settingsLocales = Locale("ru", "RU")

internal fun settingsAgo(epoch: Double?, now: Double = System.currentTimeMillis() / 1000.0): String {
    if (epoch == null || epoch <= 0) return "—"
    val seconds = (now - epoch).coerceAtLeast(0.0)
    return when {
        seconds < 60 -> "меньше минуты назад"
        seconds < 3600 -> "${(seconds / 60).toInt()} мин назад"
        seconds < 86400 -> "${(seconds / 3600).toInt()} ч назад"
        else -> "${(seconds / 86400).toInt()} дн назад"
    }
}

internal fun settingsDuration(seconds: Double?): String = when {
    seconds == null -> "—"
    seconds < 1 -> "${(seconds * 1000).roundToInt()} мс"
    seconds < 10 -> String.format(Locale.ROOT, "%.2f с", seconds)
    seconds < 120 -> "${seconds.roundToInt()} с"
    else -> "${(seconds / 60).roundToInt()} мин"
}

internal data class SettingsServiceTile(val label: String, val value: String, val note: String, val bad: Boolean = false)

internal fun settingsServiceTiles(health: JSONObject, money: JSONObject?, now: Double): List<SettingsServiceTile> {
    val stream = health.optJSONObject("stream") ?: JSONObject()
    val running = stream.optBoolean("running")
    val connected = stream.optBoolean("connected")
    val leaders = stream.optInt("leaders")
    val copy = health.optJSONObject("copy_delay")?.optJSONObject("stream")
    val jobs = health.optJSONArray("jobs").list()
    val failing = jobs.count { it.settingsMessage("failing") != null }
    val csp = health.optJSONObject("csp")
    return listOf(
        SettingsServiceTile("Поток сделок", when {
            !running -> "не запущен"
            leaders == 0 -> "ждёт"
            connected -> "на связи"
            else -> "нет связи"
        }, when {
            !running -> "фоновые задачи выключены"
            leaders == 0 -> "копировать пока некого"
            else -> "тишина ${settingsDuration(stream.portfolioValue("silent"))} · лидеров $leaders"
        }, running && leaders > 0 && !connected),
        SettingsServiceTile("Копия через поток", settingsDuration(copy?.portfolioValue("total_s")),
            if (copy == null) "копий ещё не было" else "p90 ${settingsDuration(copy.portfolioValue("total_p90_s"))} · ${copy.optInt("copies")} копий",
            (copy?.optDouble("total_p90_s", 0.0) ?: 0.0) > 1.5),
        SettingsServiceTile("Проверка денег", when {
            money == null -> "не запускалась"
            money.optBoolean("ok") -> "сходится"
            else -> "${money.optInt("errors")} расхожд."
        }, if (money == null) "раз в 6 часов" else {
            val drifts = money.optInt("drifts")
            "${money.optInt("accounts")} счетов · ${settingsAgo(money.portfolioValue("at"), now)}" + if (drifts > 0) " · $drifts мелких" else ""
        }, money != null && !money.optBoolean("ok")),
        SettingsServiceTile("Фоновые задачи", if (failing > 0) "$failing с ошибкой" else "в порядке",
            "${jobs.size} задач · потоков ${health.optInt("threads")}", failing > 0),
        SettingsServiceTile("Защита страниц (CSP)", if (csp?.optString("mode") == "enforce") "включена" else "наблюдение",
            "${csp?.optInt("reports") ?: 0} сообщений о блокировке"),
        SettingsServiceTile("Версия", health.optString("version"), "работает ${settingsDuration(health.portfolioValue("uptime"))}"),
    )
}

internal fun settingsJobsExpanded(jobs: List<JSONObject>) = jobs.any {
    it.settingsMessage("failing") != null || it.optDouble("overdue", 0.0) > 0
}

private fun JSONObject.settingsMessage(key: String) = optString(key).takeUnless { it.isBlank() || it == "null" || it == "false" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsService(api: Api, signedOut: () -> Unit) {
    val health = rememberLoad(settingsHealthPath, everySec = 60, onSignedOut = signedOut) { api.obj(settingsHealthPath) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var cash by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun checkMoney() {
        if (checking) return
        checking = true
        error = null
        scope.launch {
            try {
                val result = api.obj(settingsMoneyCheckPath)
                cash = result
                val message = if (result.optBoolean("ok")) "Деньги сходятся: ${result.optInt("accounts")} счетов, ${result.optInt("ledger")} записей журнала"
                    else "Расхождений: ${result.optInt("errors")}"
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                health.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                error = e.message
            } finally {
                checking = false
            }
        }
    }

    NbCard {
        SettingsSection(Ic.Shield, "Состояние сервиса")
        NbSheetButton(if (checking) "Проверяем…" else "Проверить деньги", enabled = !checking, primary = false, icon = Ic.Check, onClick = ::checkMoney)
        error?.let { Text(it, color = Nb.red, fontSize = 13.sp) }
        Gap(10)
        val data = health.data
        if (data == null) {
            if (health.error == null) Placeholder(94) else ErrorCard(health.error.orEmpty(), health::refresh)
        } else {
            val previous = data.optJSONObject("money")
            val money = cash?.takeIf { it.optDouble("at", 0.0) >= (previous?.optDouble("at", 0.0) ?: 0.0) } ?: previous
            val now = System.currentTimeMillis() / 1000.0
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 2) {
                settingsServiceTiles(data, money, now).forEach { tile ->
                    Column(Modifier.weight(1f).heightIn(min = 84.dp).background(Nb.bg2)
                        .border(1.dp, if (tile.bad) Nb.red.copy(alpha = .5f) else Nb.line).padding(9.dp)) {
                        Text(tile.label, color = Nb.muted, fontSize = 11.sp)
                        Text(tile.value, color = if (tile.bad) Nb.red else Nb.text, fontWeight = FontWeight.SemiBold)
                        Text(tile.note, color = Nb.muted, fontSize = 11.sp)
                    }
                }
            }
            money?.optJSONArray("issues").list().take(8).forEach { issue ->
                HorizontalDivider(color = Nb.line, modifier = Modifier.padding(top = 6.dp))
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Счёт ${issue.optInt("account_id")}: ${issue.optString("detail")}", color = Nb.text2, fontWeight = FontWeight.Medium)
                        val level = if (issue.optString("level") == "error") "ошибка" else "погрешность округления"
                        Text("${issue.optString("check")} · $level", color = Nb.muted, fontSize = 12.sp)
                    }
                    Text(portfolioMoney(issue.portfolioValue("diff")), color = Nb.text2, fontSize = 13.sp)
                }
            }
            SettingsJobs(data.optJSONArray("jobs").list(), data.optJSONArray("failures").list(), now)
        }
    }
}

@Composable
private fun SettingsJobs(jobs: List<JSONObject>, failures: List<JSONObject>, now: Double) {
    val arrivedWithErrors = settingsJobsExpanded(jobs)
    var expanded by rememberSaveable { mutableStateOf(arrivedWithErrors) }
    LaunchedEffect(arrivedWithErrors) { if (arrivedWithErrors) expanded = true }
    NbSheetButton("Фоновые задачи (${jobs.size}) ${if (expanded) "⌃" else "⌄"}",
        Modifier.fillMaxWidth().padding(top = 8.dp).semantics { stateDescription = if (expanded) "Развёрнуто" else "Свёрнуто" },
        primary = false,
    ) { expanded = !expanded }
    if (!expanded) return

    val columns = listOf("Задача", "Раз в", "Запусков", "Среднее", "p95", "Последний успех", "Следующий", "Ошибки")
    val widths = listOf(220.dp, 78.dp, 78.dp, 82.dp, 72.dp, 134.dp, 120.dp, 70.dp)
    Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        Row(Modifier.background(Nb.bg2)) {
            columns.forEachIndexed { index, label -> SettingsDataCell(label, widths[index], title = true) }
        }
        jobs.forEach { job ->
            val failing = job.settingsMessage("failing")
            val doc = job.settingsMessage("doc")
            val overdue = job.optDouble("overdue", 0.0) > 0
            val failed = failing != null || overdue
            val next = job.portfolioValue("next_due")?.takeIf { it > 0.0 }
            Row(Modifier.background(if (failed) Nb.red.copy(alpha = .08f) else Color.Transparent)) {
                TeamTooltip(doc) {
                    Column(Modifier.width(widths.first()).padding(horizontal = 8.dp, vertical = if (SettingsDensity.enabled) 5.dp else 8.dp)) {
                        Text(job.optString("job"), color = Nb.text2, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        if (overdue) Pill("отстаёт", Nb.red)
                        if (doc != null) Text(doc, color = Nb.muted, fontSize = 11.sp)
                        if (failing != null) {
                            val fails = job.optInt("fails")
                            Text((if (fails > 1) "$fails раза подряд: " else "") + failing, color = Nb.red, fontSize = 11.sp)
                        }
                    }
                }
                val values = listOf(
                    settingsDuration(job.portfolioValue("every")?.takeIf { it > 0 }),
                    job.optInt("runs").toString(),
                    settingsDuration(job.portfolioValue("avg")),
                    settingsDuration(job.portfolioValue("p95")),
                    settingsAgo(job.portfolioValue("last_ok"), now),
                    if (next == null) "—" else if (next <= now) "сейчас" else "через ${settingsDuration(next - now)}",
                    job.optInt("errors").toString(),
                )
                values.forEachIndexed { index, value -> SettingsDataCell(value, widths[index + 1], color = if (failed) Nb.red else Nb.text2) }
            }
            HorizontalDivider(color = Nb.line)
        }
    }
    if (failures.isNotEmpty()) {
        SectionTitle("Последние сбои")
        failures.take(8).forEach { failure ->
            Text("${failure.optString("job")}: ${failure.settingsMessage("error") ?: failure.optString("result")}", color = Nb.text2, fontWeight = FontWeight.Medium)
            Text("${settingsAgo(failure.portfolioValue("at"), now)} · ${settingsDuration(failure.portfolioValue("seconds"))}",
                color = Nb.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 7.dp))
        }
    }
}

internal val settingsRumMetrics = listOf("inp" to "Ответ на нажатие", "nav" to "Переход", "lcp" to "Первая страница",
    "cls" to "Сдвиг вёрстки", "loaf" to "Долгие кадры")
private val settingsRumDevices = listOf("mobile" to "телефон", "desktop" to "компьютер")
private val settingsRumPages = mapOf(
    "home" to "Главная", "traders" to "Трейдеры", "trader" to "Трейдер", "markets" to "Рынки", "event" to "Событие",
    "tags" to "Теги", "watchlist" to "Избранное", "search" to "Поиск", "copy-trading" to "Копирование",
    "portfolio" to "Портфель", "autopilot" to "Автопилот", "api" to "API", "admin" to "Пользователи",
    "join" to "Регистрация", "settings" to "Настройки", "other" to "Другое",
)

internal fun settingsRumValue(data: JSONObject): String {
    if (data.optBoolean("over")) return "дольше 12 с"
    val value = data.portfolioValue("p75") ?: return "—"
    return when {
        data.optString("metric") == "cls" -> portfolioDecimal(value).replace('.', ',')
        value >= 1000 -> String.format(settingsLocales, "%.1f с", value / 1000)
        else -> "${portfolioDecimal(value)} мс"
    }
}

internal data class SettingsRumCell(val value: String, val samples: Int, val good: Boolean)
internal data class SettingsRumRow(val label: String, val cells: List<SettingsRumCell?>)

internal fun settingsRumRows(source: JSONObject): List<SettingsRumRow> {
    val overall = source.optJSONArray("overall").list()
    if (overall.isEmpty()) return emptyList()
    val pages = source.optJSONArray("pages").list().groupBy { it.optString("page") }
    val earlier = source.optJSONArray("before").list()
    val groups = buildList {
        add("Все страницы" to overall)
        if (earlier.isNotEmpty()) add("Неделей раньше" to earlier)
        pages.forEach { (code, rows) -> add((settingsRumPages[code] ?: code) to rows) }
    }
    return groups.map { (label, data) ->
        SettingsRumRow(label, settingsRumMetrics.flatMap { (metric, _) ->
            settingsRumDevices.map { (device, _) ->
                data.firstOrNull { it.optString("metric") == metric && it.optString("device") == device }?.let {
                    SettingsRumCell(settingsRumValue(it), it.optInt("n"), it.optBoolean("good"))
                }
            }
        })
    }
}

@Composable
internal fun SettingsRum(api: Api, signedOut: () -> Unit) {
    val stats = rememberLoad(settingsRumPath, everySec = 120, onSignedOut = signedOut) { api.obj(settingsRumPath) }
    NbCard {
        SettingsSection(Ic.Chart, "Скорость у людей за 7 дней")
        Text("75-й процентиль: три из четырёх открытий были не медленнее. Цели: ответ на нажатие (INP) до 200 мс, первая страница (LCP) до 2,5 с, переход до 1 с, сдвиг вёрстки (CLS) до 0,1.",
            color = Nb.muted, fontSize = 13.sp)
        Gap(10)
        val data = stats.data
        if (data == null) {
            if (stats.error == null) Placeholder(86) else ErrorCard(stats.error.orEmpty(), stats::refresh)
            return@NbCard
        }
        val rows = settingsRumRows(data)
        if (rows.isEmpty()) {
            Text("Замеров пока нет: они приходят, когда люди закрывают или сворачивают вкладку.", color = Nb.muted, fontSize = 13.sp)
            return@NbCard
        }
        val labelWidth = 146.dp
        val cellWidth = 102.dp
        Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Row(Modifier.background(Nb.bg2)) {
                SettingsDataCell("", labelWidth, title = true)
                settingsRumMetrics.forEach { (_, title) -> SettingsDataCell(title, cellWidth * 2, title = true) }
            }
            Row(Modifier.background(Nb.bg2)) {
                SettingsDataCell("", labelWidth, title = true)
                settingsRumMetrics.forEach { _ -> settingsRumDevices.forEach { (_, device) -> SettingsDataCell(device, cellWidth, title = true) } }
            }
            rows.forEachIndexed { index, row ->
                HorizontalDivider(color = Nb.line)
                Row(Modifier.background(if (index == 0) Nb.brandSoft else Color.Transparent)) {
                    SettingsDataCell(row.label, labelWidth, title = index == 0)
                    row.cells.forEach { cell ->
                        SettingsDataCell(cell?.value ?: "—", cellWidth, color = when (cell?.good) {
                            true -> Nb.green
                            false -> Nb.red
                            else -> Nb.muted
                        }, note = cell?.samples?.toString())
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsDataCell(text: String, width: Dp, title: Boolean = false, color: Color = Nb.text2, note: String? = null) {
    Column(Modifier.width(width).padding(horizontal = 8.dp, vertical = if (SettingsDensity.enabled) 5.dp else 8.dp)) {
        Text(text, fontSize = 12.sp, fontWeight = if (title) FontWeight.SemiBold else FontWeight.Normal, color = if (title) Nb.text else color)
        if (note != null) Text(note, color = Nb.muted, fontSize = 11.sp)
    }
}
