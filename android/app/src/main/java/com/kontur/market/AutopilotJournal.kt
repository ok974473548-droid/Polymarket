package com.kontur.market

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.util.Calendar

private val journalFilters = listOf("" to "Все", "team" to "Состав", "rules" to "Настройки", "risk" to "Вкл. и риск")

@Composable
internal fun PilotJournal(api: Api, signedOut: () -> Unit, uri: Uri, open: (String) -> Unit, revision: JSONObject) {
    val rows = rememberLoad(api.base, onSignedOut = signedOut) { api.arr("/api/autopilot/log").list() }
    // А1: read again when something happened (a copy, a decision, an action), not on each price move
    val events = LocalPilotEvents.current
    var seen by remember { mutableIntStateOf(events) }
    LaunchedEffect(events) { if (events != seen) { seen = events; if (rows.data != null) rows.refresh() } }
    PilotJournalBody(rows.data, rows.error, uri.getQueryParameter("kind").orEmpty(), open) { wallet ->
        rememberLoad(api.base, wallet, onSignedOut = signedOut) {
            api.obj("/api/autopilot/player?wallet=" + Uri.encode(wallet))
        }
    }
}

@Composable
internal fun PilotJournalBody(
    rows: List<JSONObject>?, error: String?, initialFilter: String, open: (String) -> Unit,
    initialExpanded: List<String> = emptyList(), now: Long = System.currentTimeMillis() / 1000,
    loadVerdict: (@Composable (String) -> Loaded<JSONObject>)? = null,
) {
    var filter by rememberSaveable(initialFilter) {
        mutableStateOf(initialFilter.takeIf { key -> journalFilters.any { it.first == key } }.orEmpty())
    }
    var expanded by rememberSaveable { mutableStateOf(initialExpanded) }
    val page = LocalOpenPage.current ?: open
    BackHandler(expanded.isNotEmpty()) { expanded = expanded.dropLast(1) }
    val groups = rows.orEmpty().filter { row ->
        filter.isEmpty() || filter == when (row.optString("kind")) {
            "enable", "disable" -> "risk"
            "settings" -> "rules"
            else -> "team"
        }
    }.groupBy { journalDay(it.optLong("at"), now) }
    // Н4: pinch the journal to fold every «N раз» run, spread to open them
    val runKeys = groups.flatMap { (_, entries) -> journalRuns(entries).filter { it.size >= 3 }
        .map { "journal:run:" + it[0].optString("at") + ":" + it.size } }
    LazyColumn(Modifier.fillMaxSize().pinchFold(runKeys), contentPadding = PaddingValues(12.dp).withPanelInset(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            SiteOptions(journalFilters, filter) { filter = it }
            Gap(8)
            PilotInline("Что и почему сделал автопилот. Нажмите на запись — подробности.")
        }
        when {
            rows == null -> item { if (error == null) Placeholder(225) else PilotLoadError(error) }
            groups.isEmpty() -> item { PilotInline("Решений этого вида пока нет.") }
            // Lab 11 «11б»: a white tile per day — the day and how much happened, then its entries with coloured dots
            else -> groups.forEach { (day, entries) ->
                item(key = "day:$day") {
                    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 3.dp).nbTile(RoundedCornerShape(18.dp))) {
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(day, Modifier.weight(1f), color = Nb.text, fontFamily = Display, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            val moves = entries.count { it.optString("kind") in setOf("promote", "bootstrap", "replace", "rotate", "bench", "ban", "retire", "fail") }
                            Pill(if (moves > 0) "$moves ${pilotPlural(moves, "замена", "замены", "замен")} в составе"
                                else "${entries.size} ${pilotPlural(entries.size, "запись", "записи", "записей")}",
                                if (moves > 0) Nb.brandText else Nb.text2, Nb.well)
                        }
                        val entry: @Composable (JSONObject) -> Unit = { row ->
                            val id = row.optString("id").ifBlank { row.optString("at") + ":" + row.optString("kind") }
                            key(id) {
                        val shown = id in expanded
                                val wallet = row.optString("wallet")
                                val at = row.optLong("at")
                                val (_, color) = journalIcon(row.optString("kind"))
                                Column(Modifier.fillMaxWidth().background(if (shown) Nb.well.copy(alpha = .5f) else Color.Transparent).animateContentSize()) {
                                    Row(Modifier.fillMaxWidth()
                                        .clickable { expanded = if (shown) expanded - id else expanded + id }.padding(9.dp),
                                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Box(Modifier.padding(horizontal = 8.dp).size(9.dp).clip(RoundedCornerShape(50)).background(color))
                                        Text(journalText(row.optString("text")), Modifier.weight(1f), color = Nb.text2, fontSize = 13.sp, lineHeight = 16.sp)
                                        PilotInline(pilotDate(at, "HH:mm"))
                                    }
                                    if (shown) {
                                        if (wallet.isNotBlank() && loadVerdict != null) {
                                            val detail = loadVerdict(wallet)
                                            Column(Modifier.padding(start = 40.dp, end = 9.dp, bottom = 6.dp)) {
                                                val check = detail.data?.optJSONObject("verdict")
                                                when {
                                                    detail.error != null -> PilotInline(detail.error!!)
                                                    detail.data == null -> Placeholder(16)
                                                    check == null -> PilotInline("Оценка игрока ещё считается.")
                                                    else -> JournalVerdict(check)
                                                }
                                            }
                                        }
                                        Column(Modifier.padding(start = 40.dp, end = 9.dp, bottom = 9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            PilotInline(pilotDate(at, "d MMM, HH:mm"))
                                            if (wallet.isNotBlank()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                JournalLink("Профиль игрока", Modifier.traderLinkPreview(wallet)) { page("/traders/$wallet") }
                                                JournalLink("Почему так") { open("/ap/player/$wallet") }
                                            }
                                        }
                                    }
                                }
                            }
                                                }
                        // Lab 13 «В5б»: the same decision repeated in a row is one line «N раз», opened in place
                        journalRuns(entries).forEachIndexed { index, run ->
                            if (index > 0) Box(Modifier.padding(start = 40.dp).fillMaxWidth().height(1.dp).background(Nb.tileLine))
                            if (run.size < 3) run.forEachIndexed { i, row ->
                                if (i > 0) Box(Modifier.padding(start = 40.dp).fillMaxWidth().height(1.dp).background(Nb.tileLine))
                                entry(row)
                            } else key("run:" + run[0].optString("id") + run[0].optString("at")) {
                                var unfolded by rememberListOpen("journal:run:" + run[0].optString("at") + ":" + run.size)
                                val (_, color) = journalIcon(run[0].optString("kind"))
                                Column(Modifier.fillMaxWidth().animateContentSize()) {
                                    Row(Modifier.fillMaxWidth().clickable { unfolded = !unfolded }.padding(9.dp),
                                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Box(Modifier.padding(horizontal = 8.dp).size(9.dp).clip(RoundedCornerShape(50)).background(color))
                                        Column(Modifier.weight(1f)) {
                                            Text(journalText(run[0].optString("text")), color = Nb.text2, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                            Text("и ещё ${run.size - 1} ${pilotPlural(run.size - 1, "такое же", "таких же", "таких же")} · " +
                                                pilotDate(run.last().optLong("at"), "HH:mm") + "–" + pilotDate(run[0].optLong("at"), "HH:mm"),
                                                color = Nb.muted, fontSize = 11.5.sp)
                                        }
                                        Pill("×${run.size}", Nb.brandText, Nb.well)
                                    }
                                    if (unfolded) Column(Modifier.padding(start = 16.dp)) {
                                        run.forEachIndexed { i, row ->
                                            if (i > 0) Box(Modifier.padding(start = 40.dp).fillMaxWidth().height(1.dp).background(Nb.tileLine))
                                            entry(row)
                                        }
                                    }
                                }
                            }
                        }
                        Gap(4)
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun JournalVerdict(verdict: JSONObject) {
    val passed = verdict.optBoolean("passed")
    val failed = verdict.optJSONArray("failed")
    val reasons = if (failed == null) "" else (0 until failed.length()).joinToString(", ") { failed.optString(it).lowercase(pilotLocale) }
    val score = verdict.optDouble("score")
    Text((if (passed) "✓ Проходит отбор" else "× Не проходит: $reasons") +
        (if (score.isFinite()) " · оценка ${Math.round(score)}" else ""), color = if (passed) Nb.green else Nb.red, fontSize = 12.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        verdict.optJSONArray("checks").list().take(6).forEach { check ->
            val ok = check.optBoolean("ok")
            Pill((if (ok) "✓ " else "× ") + check.optString("label").ifBlank { check.optString("name") },
                if (ok) Nb.green else Nb.red)
        }
    }
}

@Composable
private fun JournalLink(title: String, modifier: Modifier = Modifier, open: () -> Unit) {
    Text(title, modifier.clickable(onClick = open).padding(vertical = 5.dp), color = Nb.brand, fontSize = 12.sp)
}

/** Consecutive entries of one kind whose text differs only in numbers and addresses. */
internal fun journalRuns(entries: List<JSONObject>): List<List<JSONObject>> {
    fun shape(row: JSONObject) = row.optString("kind") + "|" +
        row.optString("text").replace(Regex("0x[0-9a-fA-F]+(-\\d+)?"), "#").replace(Regex("[\\d.,$%]+"), "#")
    val runs = mutableListOf<MutableList<JSONObject>>()
    entries.forEach { row ->
        val last = runs.lastOrNull()
        if (last != null && shape(last[0]) == shape(row)) last.add(row) else runs.add(mutableListOf(row))
    }
    return runs
}

private fun journalDay(ts: Long, now: Long): String {
    val date = Calendar.getInstance().apply { timeInMillis = ts * 1000 }
    val today = Calendar.getInstance().apply { timeInMillis = now * 1000 }
    if (date.get(Calendar.YEAR) == today.get(Calendar.YEAR) && date.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)) return "Сегодня"
    today.add(Calendar.DATE, -1)
    if (date.get(Calendar.YEAR) == today.get(Calendar.YEAR) && date.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)) return "Вчера"
    return pilotDate(ts, "d MMMM")
}

private fun journalText(text: String) = Regex("0x([0-9a-f]{4})[0-9a-f]{32}([0-9a-f]{4})(-\\d+)?", RegexOption.IGNORE_CASE)
    .replace(text, "0x$1…$2")
    .replace(Regex(" — в стартовом составе по истории \\(балл (\\d+)\\)"), ": взят в состав по истории, оценка $1")
    .replace(Regex(": начато испытание \\(балл (\\d+)\\)"), ": начато испытание, оценка $1")
    .replace(Regex("\\(балл (\\d+)\\)"), "(оценка $1)")

private fun journalIcon(kind: String): Pair<String, Color> = when (kind) {
    "enable" -> "▷" to Nb.green
    "disable" -> "Ⅱ" to Nb.muted
    "bench" -> "♙" to Nb.brand3
    "promote", "bootstrap" -> "↗" to Nb.brand
    "pass", "unban" -> "✓" to Nb.green
    "fail", "ban", "retire" -> "×" to Nb.red
    "replace", "rotate" -> "⇄" to PilotGold
    "pin", "unpin" -> "⌖" to Nb.muted
    "settings" -> "≡" to Nb.muted
    "manual" -> "+" to Nb.muted
    else -> "ⓘ" to Nb.muted
}
