package com.kontur.market

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.roundToInt

private data class PlayerDetail(val player: JSONObject, val decisions: JSONArray?)

@Composable
internal fun PilotPlayer(
    api: Api,
    wallet: String,
    signedOut: () -> Unit,
    open: (String) -> Unit,
    onClose: () -> Unit,
    state: JSONObject? = null,
    onDone: () -> Unit = {},
) {
    val pathWallet = Uri.encode(wallet)
    val detail = rememberLoad(api, wallet, everySec = Int.MAX_VALUE, onSignedOut = signedOut) {
        coroutineScope {
            val player = async { api.obj("/api/autopilot/player?wallet=$pathWallet") }
            val decisions = async {
                try {
                    api.arr("/api/autopilot/decisions?wallet=$pathWallet&limit=10")
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
            }
            PlayerDetail(player.await(), decisions.await())
        }
    }
    val context = LocalContext.current
    val board = LocalUndo.current
    val scope = rememberCoroutineScope()
    var restore by remember(wallet) { mutableStateOf(false) }
    var resetRisk by remember(wallet) { mutableStateOf(false) }
    var busy by remember(wallet) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    fun submit(action: String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val result = postPilotPlayerAction(wallet, action, api::post)
                val message = when {
                    action == "bench" -> "Игрок на скамейке"
                    result?.optJSONObject("card")?.optString("state") == "active" -> "Игрок вернулся в состав"
                    else -> "Состав заполнен: игрок на скамейке, войдёт после испытания"
                }
                board.tell(context, message)
                onDone()
                onClose()
            } catch (error: CancellationException) {
                throw error
            } catch (_: SignedOut) {
                signedOut()
            } catch (error: Exception) {
                board.tell(context, error.message, error = true)
                onClose()
            } finally {
                busy = false
            }
        }
    }
    if (restore) {
        val action = teamActions.getValue("restore")
        NbConfirmSheet(action.title, action.message, onClose, action.button, enabled = !busy) { submit("restore") }
    } else {
        PilotPlayerSheet(
            player = detail.data?.player, decisions = detail.data?.decisions, error = detail.error,
            wallet = wallet, state = state, onClose = onClose, open = open, busy = busy,
            onBench = { submit("bench") }, onRestore = { restore = true }, onRiskReset = { resetRisk = true },
            scroll = scroll,
        )
    }
    if (resetRisk) PilotRiskReset(api, wallet, { resetRisk = false }, { onDone(); onClose() }, signedOut)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PilotPlayerSheet(
    player: JSONObject?,
    decisions: JSONArray?,
    error: String?,
    wallet: String,
    state: JSONObject?,
    onClose: () -> Unit,
    open: (String) -> Unit,
    busy: Boolean = false,
    onBench: () -> Unit = {},
    onRestore: () -> Unit = {},
    onRiskReset: () -> Unit = {},
    startExpanded: Boolean = false,
    scroll: ScrollState = rememberScrollState(),
) = NbSheet("Оценка игрока", onClose, tall = true, startExpanded = startExpanded,
    bodyScrollState = scroll, bodySpacing = 16.dp, canDismiss = { !busy }) {
    val dismiss = LocalNbSheetDismiss.current
    if (player == null) {
        if (error == null) Placeholder(320)
        else NbErrorRow(error, null)
        return@NbSheet
    }
    val metrics = player.optJSONObject("metrics")
    val verdict = player.optJSONObject("verdict")
    val card = player.optJSONObject("card")
    val analysis = card?.optJSONObject("analysis") ?: player.optJSONObject("analysis")
        ?: metrics?.optJSONObject("analysis") ?: verdict?.optJSONObject("analysis")
    val profile = { dismiss { open("/traders/$wallet") } }
    val still = LocalStill.current
    val profiled = player.optLong("profiled")
    val now = remember(profiled, still) { if (still) profiled + 300 else System.currentTimeMillis() / 1000 }
    // Lab 11 «6а»: who and how they did, on the dark tile at the top; the details follow on white
    NbCard(Modifier.fillMaxWidth(), hero = true, contentPadding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TeamAvatar(player, 44.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(player.str("name").ifBlank { Fmt.nameOf(null, wallet) },
                    if (metrics != null) Modifier.clickable { profile() } else Modifier,
                    color = Nb.heroText, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                PilotInline(if (metrics == null) Fmt.nameOf(null, wallet)
                    else "${player.str("kind_label")} · проверен ${playerAgo(profiled, now)}" +
                        if (metrics.optBoolean("partial")) " · история прочитана частично" else "", color = Nb.heroMuted)
            }
            if (metrics != null) ScoreRing(verdict?.number("score"), hero = true)
        }
        val lifetime = card?.let { it.optJSONObject("copies_lifetime") ?: it.optJSONObject("copies") }
        if (lifetime != null) {
            Gap(14)
            Text("Ваши копии за всё время", color = Nb.heroMuted, fontSize = 12.sp)
            val value = copyValue(lifetime)
            Text(copyAmount(lifetime), Modifier.peekAmount(), color = when {
                value == null || value == 0.0 -> Nb.heroText; value > 0 -> Nb.heroGreen; else -> Nb.heroRed },
                fontFamily = Display, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.6).sp)
        }
    }
    if (metrics == null) {
        PilotInline("История игрока ещё проверяется в фоне. Обычно это занимает несколько минут.")
        return@NbSheet
    }
    if (card != null) {
        PlayerResults(card)
        card.optJSONObject("risk")?.takeIf { it.number("multiplier") != null }?.let { risk ->
            PlayerRisk(risk, copyStatus(card, state ?: JSONObject()), onRiskReset)
        }
    }
    PlayerVerdict(verdict)
    analysis?.let { PlayerAnalysis(it) }
    val categories = player.optJSONArray("categories").list()
    if (categories.isNotEmpty()) PlayerCategories(categories)
    PlayerMetrics(metrics, analysis?.optInt("selected_days")?.takeIf { it > 0 } ?: 180)
    val months = metrics.optJSONArray("monthly").list()
    if (months.isNotEmpty()) PlayerMonths(months)
    player.optJSONObject("facts")?.takeIf { it.optInt("bets_total") > 0 }?.let { facts ->
        PilotInline("Тип: на краткосрочных крипторынках ${playerPct(facts.number("short_share"))} ставок, " +
            "рынков с позициями на обе стороны ${playerPct(facts.number("both_sides"))}, входов дороже \$0,95 — " +
            "${playerPct(facts.number("sniper_share"))}, сделок в день ${playerNum(facts.number("trades_day"), 1)}, " +
            "продаж ${playerPct(facts.number("sell_share"))}.")
    }
    val bets = player.optJSONArray("recent_bets").list().take(12)
    if (bets.isNotEmpty()) PlayerRecentBets(bets) { route -> dismiss { open(route) } }
    PlayerDecisions(decisions)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (card == null) PilotButton("На скамейку", icon = Ic.Plus, enabled = !busy, onClick = onBench)
        else if (card.str("state") in setOf("banned", "retired")) PilotButton("Вернуть в состав", glyph = "→", onClick = onRestore)
        NbSheetButton("Профиль", Modifier.weight(1f).traderLinkPreview(wallet), primary = false, enabled = !busy, icon = Ic.People, onClick = profile)
        NbSheetButton("Закрыть", Modifier.weight(1f), enabled = !busy) { dismiss(null) }
    }
}

@Composable
private fun PlayerResults(card: JSONObject) {
    val lifetime = card.optJSONObject("copies_lifetime") ?: card.optJSONObject("copies") ?: JSONObject()
    val episode = card.optJSONObject("copies_episode")
    val realized = lifetime.number("realized")
    val unvalued = lifetime.optInt("unvalued_positions")
    val stale = lifetime.optInt("stale_positions")
    val valuation = when {
        unvalued > 0 -> "Открытых позиций без котировки: ${playerNum(unvalued.toDouble())}"
        stale > 0 -> "Позиций с устаревшей котировкой: ${playerNum(stale.toDouble())}. Оценка ожидает обновления"
        !lifetime.optBoolean("valuation_complete", true) -> "Оценка открытых копий неполна"
        else -> "Закрытые копии и текущая оценка открытых · все включения"
    }
    val started = card.optLong("active_since").takeIf { it > 0 } ?: card.optLong("since")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PilotInline(valuation)
        PlayerResult("Зафиксировано", playerMoney(realized, signed = true), "Продажи и разрешённые позиции", realized)
        PlayerResult("Текущее включение", copyAmount(episode), "С ${playerDate(started)}" +
            if (episode?.str("history_quality") == "legacy_aggregate") " · старые агрегированные данные" else "", copyValue(episode))
        if (lifetime.str("history_quality") == "legacy_aggregate") {
            PilotInline("В старой истории покупки одного токена могли объединяться между включениями. Общий финансовый результат сохранён; точность распределения старых копий по эпизодам ограничена.")
        }
    }
}

@Composable
private fun PlayerResult(label: String, value: String, hint: String, tone: Double?) {
    Column(Modifier.fillMaxWidth().padding(bottom = 2.dp).nbTile(RoundedCornerShape(16.dp), edge = 2.dp)
        .padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Color(0xFF5F5676), fontSize = 11.sp)
        Text(value, Modifier.peekAmount(), color = playerTone(tone, 0.0), fontFamily = Display, fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 27.sp)
        Text(hint, color = Color(0xFF5F5676), fontSize = 10.sp, lineHeight = 14.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerRisk(risk: JSONObject, availability: CopyStatus, onRiskReset: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Color(0x0A1C1726)).border(1.dp, playerLine, shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PlayerBadge(availability.label, availability.color)
            if (risk.optBoolean("trial")) PlayerBadge("Испытание с лимитом", Nb.muted)
        }
        Text(availability.reason.ifBlank { "Новые покупки разрешены в пределах действующих лимитов" },
            color = Nb.text, fontSize = 12.sp, lineHeight = 19.sp)
        val policy = when {
            risk.optBoolean("data_paused") -> "Ждём свежую оценку"
            risk.optBoolean("profit_protected") -> "Действует · возврат ${playerNum(risk.number("giveback_pct"), 1)}%"
            else -> "Порог ещё не достигнут"
        }
        Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PlayerMetric("Новые вложения сейчас", "${playerNum(availability.multiplier * 100)}% базового размера", small = true)
            PlayerMetric("База риска игрока", playerMoney(risk.number("baseline")), small = true)
            PlayerMetric("Наблюдаемый пик результата", playerMoney(risk.number("profit_peak") ?: 0.0, signed = true), small = true)
            PlayerMetric("Защита прибыли", policy, small = true)
        }
        Text("Максимум сохраняется по наблюдаемым оценкам; прошлый пик не восстанавливается из сегодняшних цен. Пауза покупок сохраняет сопровождение открытых позиций.",
            color = Color(0xFF5F5676), fontSize = 10.5.sp, lineHeight = 17.sp)
        if (risk.optBoolean("pause_latched") && !risk.optBoolean("data_paused")) {
            PilotButton("Пересмотреть базу риска игрока", onClick = onRiskReset)
        }
    }
}

@Composable
private fun PlayerVerdict(verdict: JSONObject?) {
    val recounting = verdict == null || verdict.optBoolean("recounting")
    val passes = verdict?.optBoolean("passed") == true
    val tint = if (recounting) Nb.text2 else if (passes) Nb.green else Nb.red
    val icon = if (recounting) "◷" else if (passes) "✓" else "×"
    val failed = verdict?.optJSONArray("failed") ?: JSONArray()
    val message = when {
        recounting -> "Оценка пересчитывается по новым правилам отбора — это займёт несколько минут"
        passes -> "Проходит отбор по вашим правилам"
        else -> "Не проходит: " + (0 until failed.length()).joinToString(", ") { failed.optString(it) }.lowercase(pilotLocale)
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = .09f)).padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(icon, color = tint, fontSize = 16.sp)
            Text(message, color = tint, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp)
        }
        verdict?.optJSONArray("checks").list().forEach { check -> PlayerCheck(check) }
    }
}

@Composable
private fun PlayerCheck(check: JSONObject) {
    val role = check.str("role")
    val icon = when {
        check.optBoolean("ok") -> "✓" to Nb.green
        role.isNotBlank() && role != "hard" -> "ⓘ" to PilotGold
        else -> "×" to Nb.red
    }
    val roleLabel = when (role) {
        "hard" -> "Обязательный"
        "ranking" -> "Влияет на оценку"
        "warning" -> "Предупреждение"
        "diagnostic" -> "Для наблюдения"
        else -> role
    }
    val key = check.str("key")
    val value = when {
        check.isNull("value") -> "—"
        key in setOf("wr", "lb", "roi", "top") || (key == "edge" && check.str("group") == "skill") -> check.str("value").replace('.', ',') + "%"
        key == "excess" -> check.str("value").replace('.', ',') + " п. п."
        key == "edge" || key == "slip" -> "$" + playerFixed(check.number("value"), 3)
        else -> check.str("value")
    }
    TeamTooltip(check.str("reason")) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(icon.first, Modifier.width(16.dp), color = icon.second, fontSize = 15.sp)
                Column(Modifier.weight(1f)) {
                    Text(check.str("label"), color = Nb.text, fontSize = 13.sp, lineHeight = 18.sp)
                    if (roleLabel.isNotEmpty()) Text(roleLabel, color = playerMuted, fontSize = 10.sp, lineHeight = 14.sp)
                }
                Text(value, color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(if (key == "type") "" else check.str("need").replaceFirst('.', ','), Modifier.widthIn(min = 62.dp),
                    color = Nb.muted, fontSize = 11.5.sp, textAlign = TextAlign.End)
            }
            PlayerLine()
        }
    }
}

@Composable
private fun PlayerAnalysis(analysis: JSONObject) {
    val days = analysis.optInt("selected_days")
    val windows = analysis.optJSONArray("windows").list()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PlayerHeading("Период анализа: ${playerNum(analysis.number("selected_days"))} дней")
        if (analysis.str("reason").isNotBlank()) Text(analysis.str("reason"), color = Nb.text, fontSize = 12.sp, lineHeight = 19.sp)
        PilotInline("Позиции сгруппированы по дате открытия. Это оценка завершённых позиций выбранного периода, а не прибыль, полученная за эти дни. Окна перекрываются.")
        if (windows.isNotEmpty()) {
            PlayerTable(listOf("Окно", "Позиции", "События", "Модельная доходность", "Данные"), listOf(81, 74, 78, 174, 158),
                numeric = setOf(1, 2, 3), rows = windows.map { w ->
                    val selected = w.optInt("days") == days
                    val available = w.optBoolean("available")
                    val status = if (!available) "Пересчёт" else if (w.optBoolean("sufficient")) "Данных достаточно" else "Недостаточно наблюдений"
                    PlayerTableRow(listOf(
                        PlayerCell("${playerNum(w.number("days"))} дн." + if (selected) " · основное" else "",
                            if (selected) Color(0xFF1D8C9A) else Nb.text),
                        PlayerCell(if (available) playerNum(w.number("bets")) else "—"),
                        PlayerCell(if (available) playerNum(w.number("events")) else "—"),
                        PlayerCell(if (available) playerPct(w.number("roi"), 1, true) else "—", playerTone(w.number("roi"), .0001)),
                        PlayerCell(status),
                    ), selected)
                })
        }
        val label = analysis.optJSONObject("model_costs")?.str("label").orEmpty()
            .ifBlank { "Историческая модель: оценочные комиссии и исполнение" }
        val calculated = analysis.optLong("as_of")
        PilotInline(label + (if (analysis.optBoolean("partial")) ". История прочитана частично." else ".") +
            (if (calculated > 0) " Рассчитано ${playerDate(calculated)}." else ""))
    }
}

@Composable
private fun PlayerCategories(rows: List<JSONObject>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PlayerHeading("По категориям")
        PlayerTable(listOf("Категория", "Ставок", "Событий", "Сверх цены", "Оценка", "Копируем"),
            listOf(112, 68, 78, 95, 120, 93), numeric = setOf(1, 2, 3), rows = rows.map { row ->
                val (verdict, tint) = when (row.str("verdict")) {
                    "strong" -> "Сильная" to Nb.green
                    "neutral" -> "Не доказана" to Nb.muted
                    "weak" -> "Слабая" to Nb.red
                    else -> "Мало данных" to Nb.muted
                }
                val edge = row.number("edge")
                PlayerTableRow(listOf(PlayerCell(row.str("name")), PlayerCell(playerNum(row.number("bets"))),
                    PlayerCell(playerNum(row.number("events"))),
                    PlayerCell(playerPct(edge, 1, true), if (edge == 0.0) Nb.text else playerTone(edge, 0.0)),
                    PlayerCell(verdict, tint, badge = true),
                    PlayerCell(if (row.optBoolean("copied")) "✓" else "—", semantic = if (row.optBoolean("copied")) "Копируется" else "")))
            })
    }
}

private data class PlayerCell(val value: String, val tint: Color = Nb.text, val badge: Boolean = false, val semantic: String = "")
private data class PlayerTableRow(val cells: List<PlayerCell>, val selected: Boolean = false)

@Composable
private fun PlayerTable(headers: List<String>, widths: List<Int>, numeric: Set<Int>, rows: List<PlayerTableRow>) {
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.fillMaxWidth().clip(shape).background(Nb.card).border(1.dp, playerLine, shape)) {
        Column(Modifier.horizontalScroll(rememberScrollState()).width(widths.sum().dp)) {
            Row(Modifier.background(Nb.bg2)) {
                headers.forEachIndexed { index, label ->
                    Text(label.uppercase(pilotLocale), Modifier.width(widths[index].dp).padding(horizontal = 8.dp, vertical = 10.dp),
                        color = Nb.muted, fontSize = 10.5.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold,
                        textAlign = if (index in numeric) TextAlign.End else TextAlign.Start, maxLines = 1, softWrap = false)
                }
            }
            rows.forEach { row ->
                PlayerLine()
                Row(Modifier.heightIn(min = 48.dp).then(if (row.selected) Modifier.background(Color(0x131C1726)) else Modifier),
                    verticalAlignment = Alignment.CenterVertically) {
                    row.cells.forEachIndexed { index, cell ->
                        val modifier = Modifier.width(widths[index].dp).padding(horizontal = 8.dp, vertical = 7.dp)
                            .then(if (cell.semantic.isEmpty()) Modifier else Modifier.semantics { contentDescription = cell.semantic })
                        if (cell.badge) Box(modifier) { PlayerBadge(cell.value, cell.tint) }
                        else Text(cell.value, modifier, color = cell.tint, fontSize = 12.5.sp, lineHeight = 18.sp,
                            textAlign = if (index in numeric) TextAlign.End else TextAlign.Start)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerMetrics(m: JSONObject, days: Int) {
    val roi = m.number("roi")
    val edge = m.number("edge")
    val streak = m.optInt("streak")
    val rows = listOf(
        PlayerStat("Выигрыши", "${m.optInt("wins")} из ${m.optInt("n")}", playerPct(m.number("wr"), 1)),
        PlayerStat("Надёжная граница", playerPct(m.number("lb"), 1)),
        PlayerStat("Доходность на ставку", playerPct(roi, 1, true), tint = playerTone(roi, .0001)),
        PlayerStat("Средний вход", playerPrice(m.number("avg_entry")), "преимущество " + (edge?.let { "$" + playerFixed(it, 3) } ?: "—")),
        PlayerStat("Коэф. прибыли", playerFixed(m.number("pf"), 2)),
        PlayerStat("Макс. модельная просадка", playerFixed(m.number("max_dd"), 1) + " ставки"),
        PlayerStat("Последние ${m.optInt("recent_n")}", playerPct(m.number("recent_wr"))),
        PlayerStat("Серия сейчас", if (streak > 0) "$streak выигр." else if (streak < 0) "${-streak} проигр." else "—",
            tint = playerTone(streak.toDouble(), 0.0)),
        PlayerStat("Удержание", m.number("hold_days")?.let { playerFixed(it, 1) + " дн." } ?: "—"),
        PlayerStat("Новых за 14 / 30 дн.", "${m.optInt("new_14d")} / ${m.optInt("new_30d")}"),
        PlayerStat("Проскальзывание", m.number("slip_measured")?.let(::playerPrice) ?: "не измерено", "${m.optInt("slip_samples")} замеров"),
        PlayerStat("Открыто сейчас", m.optInt("open_n").toString(), playerPct(m.number("open_r"), 1, true)),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PlayerHeading("Историческая модель · $days дней открытия позиций")
        rows.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                pair.forEach { stat ->
                    PlayerMetric(stat.title, stat.value, Modifier.weight(1f), stat.note, stat.tint)
                }
            }
        }
    }
}

private data class PlayerStat(val title: String, val value: String, val note: String = "", val tint: Color = Nb.text)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerMetric(label: String, value: String, modifier: Modifier = Modifier, note: String = "", tint: Color = Nb.text, small: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (small) 4.dp else 2.dp)) {
        Text(label, color = if (small) playerMuted else Nb.muted, fontSize = if (small) 10.sp else 11.5.sp, lineHeight = 15.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.Center) {
            Text(value, color = tint, fontSize = if (small) 12.sp else 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
            if (note.isNotEmpty()) Text(note, color = Nb.muted, fontSize = 11.5.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun PlayerMonths(months: List<JSONObject>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlayerHeading("По месяцам")
        Row(Modifier.fillMaxWidth().height(114.dp).padding(vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            months.forEach { month ->
                val wr = month.optDouble("wr", 0.0)
                val date = month.str("month")
                Column(Modifier.weight(1f).semantics { contentDescription = "${month.optInt("n")} ставок" },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val color = if (wr >= .7) Nb.green else if (wr >= .55) PilotGold else Nb.red
                    Box(Modifier.width(36.dp).height((wr * 85).coerceIn(4.0, 85.0).dp)
                        .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomStart = 2.dp, bottomEnd = 2.dp)).background(color))
                    Text(playerPct(month.number("wr")), color = Nb.text, fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold)
                    Text(if (date.length >= 7) date.substring(5) + "." + date.substring(2, 4) else date,
                        color = Nb.muted, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun PlayerRecentBets(bets: List<JSONObject>, open: (String) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PlayerHeading("Последние ставки игрока")
        PilotInline("Цена за акцию при входе → при выходе. Выход по \$1 — исход сыграл, по \$0 — проиграл.")
        Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, Nb.line, shape)) {
            bets.forEachIndexed { index, bet ->
                val slug = bet.str("event_slug")
                val route = marketRoute(slug)
                val outcome = bet.str("outcome")
                val entry = bet.number("entry")
                val end = bet.number(if (bet.str("state") == "open") "mark" else "exit")
                val returned = if (entry != null && entry != 0.0 && end != null) (end - entry) / entry else null
                val (status, tone) = when {
                    bet.str("state") == "open" -> "идёт" to playerTone(returned, 0.0)
                    end == 1.0 -> "выигрыш" to Nb.green
                    end == 0.0 -> "проигрыш" to Nb.red
                    else -> "продана" to playerTone(returned ?: 0.0, 0.0)
                }
                val change = returned?.let { (if (it < 0) "−" else "+") + playerFixed(abs(it) * 100, if (abs(it) < .1) 1 else 0) + "%" }
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        SiteEllipsisText(bet.str("title"), if (slug.isNotEmpty()) Modifier.eventLinkPreview(route).clickable { open(route) } else Modifier,
                            color = Nb.text, fontSize = 13.5.sp, maxLines = 2)
                        val outcomeText = when (outcome.lowercase()) { "yes" -> "Да"; "no" -> "Нет"; else -> outcome.ifBlank { "—" } }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            PlayerBadge(outcomeText, if (outcome.equals("no", true)) Nb.red else Nb.green)
                            val size = bet.number("size")
                            PilotInline("${playerDate(bet.optLong("opened"), minute = true)} · ${playerMoney(if (entry != null && size != null) entry * size else null, digits = 0)}")
                        }
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${playerPrice(entry)} → ${playerPrice(end)}", color = Nb.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(status + if (change != null) " · $change" else "", color = tone, fontSize = 12.sp)
                    }
                }
                if (index != bets.lastIndex) PlayerLine()
            }
        }
    }
}

@Composable
private fun PlayerDecisions(decisions: JSONArray?) {
    val rows = decisions.list()
    if (rows.isEmpty()) {
        PilotInline(if (decisions == null) "Журнал подробных решений сейчас недоступен."
            else "Подробные решения сохраняются с момента включения новой политики.")
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PlayerHeading("Почему изменилось копирование")
        rows.forEach { item ->
            Column(Modifier.padding(vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(playerDate(item.optLong("at")), color = playerMuted, fontSize = 10.sp)
                    Text("Политика ${playerNum(item.number("policy_version"))}", color = playerMuted, fontSize = 10.sp)
                }
                Text(item.str("reason"), color = Nb.text, fontSize = 12.sp, lineHeight = 19.sp)
            }
            PlayerLine()
        }
    }
}

@Composable
private fun PlayerHeading(title: String) {
    Text(title, color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, lineHeight = 20.sp)
}

@Composable
private fun PlayerLine() = Box(Modifier.fillMaxWidth().height(1.dp).background(playerLine))

@Composable
private fun PlayerBadge(text: String, tint: Color) {
    Text(text, Modifier.clip(CircleShape).background(tint.copy(alpha = .15f)).padding(horizontal = 9.dp, vertical = 3.dp),
        color = tint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, lineHeight = 15.sp)
}

private val playerLine = Color(0x221C1726)
private val playerMuted = Color(0xFF5F5676)
private fun JSONObject.number(key: String) = optDouble(key).takeIf(Double::isFinite)
private fun JSONObject.str(key: String) = if (isNull(key)) "" else optString(key)
private fun playerTone(value: Double?, good: Double) = when {
    value == null -> Nb.text
    value >= good -> Nb.green
    value < 0 -> Nb.red
    else -> Nb.text
}

private fun playerNum(value: Double?, digits: Int = 0, minimum: Int = 0): String = value?.let {
    NumberFormat.getNumberInstance(pilotLocale).apply {
        maximumFractionDigits = digits
        minimumFractionDigits = minimum
        roundingMode = java.math.RoundingMode.HALF_UP
    }.format(it)
} ?: "—"

private fun playerFixed(value: Double?, digits: Int) = value?.let {
    String.format(pilotLocale, "%.${digits}f", it)
} ?: "—"

private fun playerPct(value: Double?, digits: Int = 0, signed: Boolean = false) = value?.let {
    (if (signed && it > 0) "+" else "") + playerFixed(it * 100, digits) + "%"
} ?: "—"

private fun playerMoney(value: Double?, signed: Boolean = false, digits: Int = 2): String = when {
    value == null -> "—"
    DisplayPrefs.masked -> "••••"
    else -> (if (value < 0) "−$" else if (signed) "+$" else "$") + playerNum(abs(value), digits, digits)
}

private fun playerPrice(value: Double?): String {
    if (value == null) return "—"
    val mills = (value * 1000).roundToInt()
    if (value > 0 && mills == 0) return "<\$0,001"
    val digits = if ((mills < 40 || mills > 960) && mills % 10 != 0) 3 else 2
    return "$" + playerNum(mills / 1000.0, digits, digits)
}

private fun playerDate(seconds: Long, minute: Boolean = false) =
    if (seconds > 0) pilotDate(seconds, if (minute) "dd.MM.yyyy, HH:mm" else "dd.MM.yyyy, HH:mm:ss") else "—"

private fun playerAgo(seconds: Long, now: Long): String {
    if (seconds <= 0) return ""
    val remaining = (now - seconds).coerceAtLeast(0)
    return when {
        remaining < 60 -> "меньше минуты назад"
        remaining < 3600 -> "${remaining / 60} мин назад"
        remaining < 86400 -> "${remaining / 3600} ч назад"
        else -> "${remaining / 86400} дн назад"
    }
}
