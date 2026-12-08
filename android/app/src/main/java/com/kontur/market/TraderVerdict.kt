package com.kontur.market

import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.*
import kotlinx.coroutines.delay
import org.json.JSONObject

@Composable
internal fun TraderVerdict(
    d: JSONObject,
    player: JSONObject?,
    guest: Boolean,
    busy: Boolean = false,
    why: () -> Unit = {},
    act: (String) -> Unit = {},
    initialStake: Int = 20,
    pilot: () -> Unit = {},
) {
    val sc = d.optJSONObject("scout")
    val m = player?.optJSONObject("metrics")
    val v = player?.optJSONObject("verdict")
    val score = v?.portfolioValue("score") ?: sc?.portfolioValue("score")
    val n = m?.portfolioValue("n") ?: sc?.portfolioValue("n")
    val wins = m?.portfolioValue("wins") ?: sc?.portfolioValue("wins")
    val roi = m?.portfolioValue("roi") ?: sc?.portfolioValue("roi")
    val wr = m?.portfolioValue("wr") ?: sc?.portfolioValue("wr")
    val status = player?.optJSONObject("card")?.optString("state")
    var amount by rememberSaveable(d.optString("wallet")) { mutableIntStateOf(initialStake) }
    val passed = v?.optBoolean("passed") == true
    val label =
        mapOf(
            "active" to "В составе автопилота",
            "bench" to "На скамейке",
            "retired" to "Выбыл из автопилота",
            "banned" to "Исключён",
        )[status]
    NbCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScoreRing(score)
            Spacer(Modifier.width(12.dp))
            Column {
                SectionTitle("Оценка Nebula")
                label?.let { NbBadge(it, BadgeTone.SUCCESS) }
                if (v != null)
                    Pill(
                        if (passed) "проходит отбор" else "не проходит",
                        if (passed) Nb.green else Nb.muted,
                    )
            }
        }
        Gap(8)
        Text(
            when {
                sc == null && m == null -> "Nebula ещё не проверяла этого игрока."
                v != null && passed -> "Подходит для копирования по вашим настройкам автопилота."
                v != null -> {
                    val f = v.optJSONArray("failed")
                    "Не подходит: " +
                        (0 until min(2, f?.length() ?: 0)).joinToString(", ") {
                            f!!.optString(it).lowercase()
                        } +
                        "."
                }
                (score ?: 0.0) >= 60 -> "Сильный кандидат для копирования."
                (score ?: 0.0) >= 40 -> "Средний кандидат: смотрите на форму и категории."
                else -> "Слабый кандидат для копирования."
            },
            color = Nb.text,
            fontSize = 14.sp,
        )
        if (n != null && n > 0) {
            Gap(7)
            Text(
                "Копии его ставок за 180 дней: ${traderNumber(wins)} из ${traderNumber(n)} в плюс" +
                    (wr?.let { " (${(it*100).roundToInt()}%)" } ?: ""),
                fontSize = 13.sp,
                color = Nb.text2,
            )
            roi?.let {
                Text(
                    "отдача на ставку " +
                        (if (it >= 0) "+" else "") +
                        String.format(java.util.Locale.forLanguageTag("ru-RU"), "%.1f", it * 100) +
                        "%",
                    fontSize = 13.sp,
                    color = Nb.sign(it),
                )
                Gap(8)
                Text("Если бы копировали по $$amount на ставку", color = Nb.text2, fontSize = 13.sp)
                NbSlider(
                    amount.toFloat(),
                    5f..100f,
                    "Сумма копии",
                    { amount = (it / 5).roundToInt() * 5 },
                    step = 5f,
                )
                val result = (amount * n * it)
                val rounded = floor(result + .5)
                Text(
                    "за 180 дней ≈ " +
                        (if (result < 0) "−" else "+") +
                        Fmt.wholeMoney(abs(rounded)) +
                        " · ${traderNumber(n)} копий, комиссия учтена",
                    color = Nb.sign(result),
                    fontSize = 13.sp,
                )
            }
        }
        if (guest)
            Text(
                "Войдите, чтобы автопилот проверил игрока под ваши настройки.",
                fontSize = 12.sp,
                color = Nb.muted,
            )
        else
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (m != null) PilotButton("Почему так", onClick = why)
                when (status) {
                    // Т11: a bench takes a hold, as other changes to the team do
                    null -> HoldButton("Удерживайте: на скамейку", Modifier.weight(1f), enabled = !busy) { act("bench") }
                    "retired",
                    "banned" ->
                        PilotButton("Вернуть в состав", primary = true, enabled = !busy) {
                            act("restore")
                        }
                    else -> PilotButton("Автопилот", onClick = pilot)
                }
            }
    }
}

@Composable
internal fun TraderCompare(api: Api, me: JSONObject, signedOut: () -> Unit, close: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) {
        delay(300)
        filter = query.trim()
    }
    val hits =
        rememberLoad(filter, everySec = Int.MAX_VALUE, onSignedOut = signedOut) {
            api.obj(
                    "/api/traders?size=10" +
                        if (filter.isBlank()) "&sort=score" else "&search=" + Uri.encode(filter)
                )
                .optJSONArray("rows")
                .list()
                .filter { it.optString("wallet") != me.optString("wallet") }
                .take(8)
        }
    val pick =
        rememberLoad(selected, everySec = Int.MAX_VALUE, onSignedOut = signedOut) {
            if (selected.isEmpty()) null else api.obj("/api/trader?wallet=" + Uri.encode(selected))
        }
    TraderCompareBody(
        me,
        hits.data.orEmpty(),
        query,
        { query = it },
        pick.data,
        selected.isNotBlank() && pick.busy,
        pick.error,
        { selected = it },
        close,
    )
}

private data class CompareMetric(
    val title: String,
    val field: String,
    val format: (Double?) -> String,
)

private val compareMetrics =
    listOf(
        CompareMetric("Результат", "pnl") {
            (if ((it ?: 0.0) >= 0) "+" else "−") + eventCompact(abs(it ?: 0.0))
        },
        CompareMetric("15 дней", "d15") {
            (if ((it ?: 0.0) >= 0) "+" else "−") + eventCompact(abs(it ?: 0.0))
        },
        CompareMetric("ROI", "roi") {
            it?.let { v -> (if (v > 0) "+" else "") + traderNumber(v) + "%" } ?: "—"
        },
        CompareMetric("Выигрыши", "win") { it?.let { v -> traderNumber(v) + "%" } ?: "—" },
        CompareMetric("Решённых ставок", "n") { traderNumber(it) },
        CompareMetric("Средняя ставка", "bet") { it?.let(::eventCompact) ?: "—" },
        CompareMetric("Цена входа", "entry") { it?.let { v -> traderNumber(v) + "¢" } ?: "—" },
        CompareMetric("Держит ставку", "hold") {
            it?.let { v -> traderNumber(v, if (v < 10) 1 else 0) + " дн." } ?: "—"
        },
        CompareMetric("Ставок в неделю", "week") { traderNumber(it, 1) },
        CompareMetric("Сейчас в игре", "play") { eventCompact(it ?: 0.0) },
        CompareMetric("Оценка Nebula", "score") { traderNumber(it) },
    )

private fun profileMetrics(d: JSONObject): Map<String, Double?> {
    val ps = d.optJSONObject("pstats")
    val s = d.optJSONObject("stats")
    val all = ps?.optJSONObject("all")
    val n = all?.portfolioValue("n")
    return mapOf(
        "pnl" to traderValue(d),
        "d15" to s?.portfolioValue("pnl_15d"),
        "roi" to ps?.portfolioValue("roi_all")?.times(100),
        "win" to
            (if (n != null && n > 0) all.portfolioValue("wins")?.times(100)?.div(n)
            else s?.portfolioValue("win_rate")),
        "n" to (n ?: s?.portfolioValue("positions")),
        "bet" to ps?.portfolioValue("avg_bet"),
        "entry" to ps?.portfolioValue("avg_entry")?.times(100),
        "hold" to ps?.portfolioValue("hold_days"),
        "week" to ps?.portfolioValue("per_week"),
        "play" to traderCapital(d),
        "score" to d.optJSONObject("scout")?.portfolioValue("score"),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TraderCompareBody(
    me: JSONObject,
    rows: List<JSONObject>,
    q: String,
    setQ: (String) -> Unit,
    other: JSONObject?,
    loading: Boolean,
    error: String?,
    pick: (String) -> Unit,
    close: () -> Unit,
    initiallyDiff: Boolean = false,
) {
    var diff by remember(other) { mutableStateOf(initiallyDiff) }
    NbSheet("Сравнить игроков", close, tall = true) {
        TraderSearch(q, setQ, "Имя или адрес второго игрока")
        if (rows.isEmpty()) Text("Никого не нашли", fontSize = 13.sp, color = Nb.muted)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            rows.forEach { r ->
                PilotButton(Fmt.nameOf(r.optString("name"), r.optString("wallet"))) {
                    pick(r.optString("wallet"))
                }
            }
        }
        if (loading) Placeholder(80)
        if (error != null) Text("Не удалось загрузить игрока.", color = Nb.muted)
        if (other != null) {
            val a = profileMetrics(me)
            val b = profileMetrics(other)
            fun same(x: Double?, y: Double?) =
                (x == null && y == null) ||
                    (x != null && y != null && abs(x - y) <= .15 * maxOf(abs(x), abs(y), 1e-9))
            val differences = compareMetrics.count { !same(a[it.field], b[it.field]) }
            PilotButton(
                "Только различия   $differences из ${compareMetrics.size}",
                glyph = if (diff) "☑" else "☐",
            ) {
                diff = !diff
            }
            Row {
                Text(
                    traderName(me),
                    Modifier.weight(1f),
                    color = Nb.brand,
                    fontWeight = FontWeight.Bold,
                )
                Text(traderName(other), color = Nb.brand3, fontWeight = FontWeight.Bold)
            }
            compareMetrics
                .filter { !diff || !same(a[it.field], b[it.field]) }
                .forEach { m ->
                    val x = a[m.field]
                    val y = b[m.field]
                    val scale = maxOf(x ?: 0.0, y ?: 0.0, 1e-9)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text(m.format(x), fontSize = 12.sp, color = Nb.text2)
                            Spacer(
                                Modifier.height(5.dp)
                                    .fillMaxWidth(((x ?: 0.0).coerceAtLeast(0.0) / scale).toFloat())
                                    .background(Nb.brand)
                            )
                        }
                        Text(
                            m.title,
                            Modifier.padding(horizontal = 5.dp),
                            fontSize = 12.sp,
                            color = Nb.muted,
                        )
                        Column(Modifier.weight(1f)) {
                            Text(m.format(y), fontSize = 12.sp, color = Nb.text2)
                            Spacer(
                                Modifier.height(5.dp)
                                    .fillMaxWidth(((y ?: 0.0).coerceAtLeast(0.0) / scale).toFloat())
                                    .background(Nb.brand3)
                            )
                        }
                    }
                }
            Text(
                "Полосы — на одной шкале для каждой строки; минус показан нулевой полосой. «Похожи» — разница меньше 15%.",
                fontSize = 12.sp,
                color = Nb.muted,
            )
        }
    }
}
