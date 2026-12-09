package com.kontur.market

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.*
import org.json.JSONObject

internal fun traderNumber(v: Double?, digits: Int = 0): String =
    v?.let {
        NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU"))
            .apply { maximumFractionDigits = digits }
            .format(it)
    } ?: "—"

internal fun traderValue(d: JSONObject): Double =
    listOf("profile", "overall", "stats").firstNotNullOfOrNull {
        d.optJSONObject(it)?.portfolioValue("pnl")
    } ?: 0.0

internal fun traderName(d: JSONObject): String {
    val name = d.optJSONObject("stats")?.optString("name").orEmpty()
    val w = d.optString("wallet")
    return if (
        name.isBlank() || Regex("^0x[0-9a-f]{16,}", RegexOption.IGNORE_CASE).containsMatchIn(name)
    )
        w.take(6) + "…" + w.takeLast(4)
    else name
}

internal fun traderCapital(d: JSONObject) =
    d.portfolioValue("networth") ?: d.optJSONObject("stats")?.portfolioValue("networth")

internal val traderTags =
    mapOf(
        "whale" to "Кит",
        "sniper" to "Снайпер",
        "active" to "Активный",
        "rookie" to "Новичок",
        "hot" to "В ударе",
        "top10" to "Топ-10",
        "loser" to "Серия убытков",
        "big" to "Крупная сделка",
    )

@Composable
internal fun TraderLead(
    d: JSONObject,
    watch: Watch,
    copy: () -> Unit,
    compare: () -> Unit,
    titleModifier: Modifier = Modifier,
    bets: () -> Unit,
) {
    val s = d.optJSONObject("stats") ?: JSONObject()
    val w = d.optString("wallet")
    val name = traderName(d)
    val short = w.take(6) + "…" + w.takeLast(4)
    val clipboard = LocalClipboardManager.current
    val uri = LocalUriHandler.current
    val rank = d.optJSONObject("overall")?.optInt("rank") ?: 0
    val ready = !s.isNull("stats_at")
    val pnl = traderValue(d)
    val inPlay = traderCapital(d) ?: 0.0
    NbCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 3.22 (Telephoto): the avatar opens full screen
            val image = if (s.isNull("image")) "" else s.optString("image")
            ZoomablePicture(image, name) {
                TeamAvatar(
                    JSONObject().put("wallet", w).put("name", name).put("image", s.optString("image")),
                    58.dp,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        name + (if (rank in 4..100) "  #$rank" else ""),
                        modifier = titleModifier.weight(1f, fill = false),
                        fontSize = 20.sp,
                        fontFamily = Display,
                        fontWeight = FontWeight.Bold,
                        color = Nb.text,
                    )
                    // 3.22 (graphics-shapes): the first three places on their medal
                    if (rank in 1..3) RankBadge(rank, 26.dp, medalColors[rank - 1])
                }
                var copied by remember(w) { mutableStateOf(false) }
                LaunchedEffect(copied) { if (copied) { kotlinx.coroutines.delay(1800); copied = false } }
                Text(
                    if (copied) "Адрес скопирован  ✓" else if (name == short) "Скопировать адрес  ▢" else "$short  ▢",
                    Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "Скопировать адрес") {
                        clipboard.setText(AnnotatedString(w))
                        copied = true
                    }.padding(vertical = 5.dp),
                    fontSize = 12.sp,
                    color = if (copied) Nb.green else Nb.muted,
                )
                val start =
                    d.optJSONObject("profile")?.portfolioValue("join_date")
                        ?: s.portfolioValue("join_date")
                start?.let {
                    Text(
                        "на Polymarket с " + pilotDate(it.toLong(), "MMMM yyyy"),
                        fontSize = 12.sp,
                        color = Nb.muted,
                    )
                }
                Row(
                    Modifier.fadingHorizontalScroll(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    d.optJSONObject("scout")
                        ?.optString("kind_label")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { NbBadge(it, BadgeTone.BRAND) }
                    val tags = s.optJSONArray("tags")
                    repeat(minOf(tags?.length() ?: 0, 3)) {
                        val t = tags!!.optString(it)
                        NbBadge(traderTags[t] ?: t, BadgeTone.SUCCESS)
                    }
                }
            }
        }
        Gap(12)
        NbKey("Копировать сделки", Modifier.fillMaxWidth(), onClick = copy)
        Gap(6)
        // 2.6.3: when «Избранное» and «Сравнить» do not fit whole (narrow screen, large font) the buttons show only
        // their glyphs, with the label as the spoken name, instead of «Избран…»
        val watchLabel = if (watch.on) "В избранном" else "Избранное"
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val buttonStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        val needed = with(androidx.compose.ui.platform.LocalDensity.current) {
            listOf(watchLabel, "Сравнить").maxOf { measurer.measure(it, buttonStyle, softWrap = false).size.width.toDp() } +
                15.sp.toDp() + 5.dp + 24.dp + 4.dp
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val glyphsOnly = (maxWidth - 6.dp * 2 - 44.dp) / 2 < needed
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PilotButton(
                watchLabel,
                Modifier.weight(1f),
                glyph = if (watch.on) "★" else "☆",
                iconOnly = glyphsOnly,
                onClick = watch.toggle,
            )
            PilotButton("Сравнить", Modifier.weight(1f), glyph = "⇆", iconOnly = glyphsOnly, onClick = compare)
            PilotButton("Открыть на Polymarket", glyph = "↗", iconOnly = true) {
                uri.openUri("https://polymarket.com/profile/$w")
            }
        }
        }
        Gap(12)
        // П1: the passport's main figure on a dark hero tile.
        NbCard(hero = true) {
            Text(
                if (pnl < 0) "Потерял за всё время" else "Заработал за всё время",
                fontSize = 12.sp,
                color = Nb.heroMuted,
            )
            RollText(
                if (abs(pnl) >= 1e5) Fmt.wholeMoney(pnl, true) else Fmt.signedUsd(pnl),
                if (pnl < 0) Nb.heroRed else Nb.heroGreen,
                Big.copy(fontSize = 34.sp),
            )
            if (ready && !s.isNull("gains")) {
                TraderWonLost(s.optDouble("gains"), s.optDouble("losses", 0.0), Nb.heroLine)
                Text(
                    "выиграно +" +
                        eventCompact(s.optDouble("gains")).removePrefix("$") +
                        " · проиграно −" +
                        eventCompact(abs(s.optDouble("losses", 0.0))).removePrefix("$"),
                    color = Nb.heroMuted,
                    fontSize = 11.sp,
                )
            } else if (!ready) Text("статистика считается", color = Nb.heroMuted, fontSize = 12.sp)
        }
        Gap(8)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NbCard(Modifier.weight(1f)) {
                val v = s.optDouble("pnl_15d", 0.0)
                Text("За 15 дней", color = Nb.muted, fontSize = 12.sp)
                Text(
                    if (!ready) "считается" else if (v == 0.0) "0" else traderMoney(v, true),
                    color = Nb.sign(v),
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp,
                )
                if (ready)
                    Text(
                        if (v == 0.0) "за 15 дней без изменений"
                        else
                            s.portfolioValue("pct_15d")?.let {
                                (if (it >= 0) "+" else "") + traderNumber(it, 1) + "% к капиталу"
                            } ?: "форма сейчас",
                        color = Nb.muted,
                        fontSize = 11.sp,
                    )
            }
            NbCard(Modifier.weight(1f)) {
                Text("Выигрыши", color = Nb.muted, fontSize = 12.sp)
                val wr = s.portfolioValue("win_rate")
                if (ready && wr != null)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(contentAlignment = Alignment.Center) {
                            RatioRing(wr / 100, Nb.green, 40)
                            Text("${wr.roundToInt()}%", fontSize = 11.sp)
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            traderNumber(s.portfolioValue("wins")) +
                                " из " +
                                traderNumber(
                                    d.optJSONObject("pstats")
                                        ?.optJSONObject("all")
                                        ?.portfolioValue("n") ?: s.portfolioValue("positions")
                                ) +
                                (if (s.optInt("partial") == 1 || s.optBoolean("partial")) "+"
                                else "") +
                                " решённых",
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            color = Nb.muted,
                        )
                    }
                else Text("считается", color = Nb.muted)
            }
        }
        Gap(8)
        NbCard(onClick = bets) {
            Figure("Сейчас в игре", if (inPlay > .5) traderMoney(inPlay) else "$0")
            Text(
                if (inPlay > .5)
                    (if (ready) traderNumber(s.portfolioValue("active")) + " открытых ставок · "
                    else "") + "смотреть"
                else "сейчас ставок нет",
                fontSize = 12.sp,
                color = Nb.muted,
            )
        }
    }
}

internal fun traderWonLostShares(gains: Double, losses: Double): Pair<Float, Float> {
    val positive = gains.coerceAtLeast(0.0)
    val negative = abs(losses)
    val scale = maxOf(negative, positive).takeIf { it > 0.0 } ?: 1.0
    return (positive / scale).toFloat() to (negative / scale).toFloat()
}

internal fun traderWonLostTip(gains: Double, losses: Double): String =
    "Выиграно +${ratingCompact(gains.coerceAtLeast(0.0)).removePrefix("$")} · проиграно −${ratingCompact(abs(losses)).removePrefix("$")}"

@Composable
internal fun TraderWonLost(gains: Double, losses: Double, track: Color = Nb.bg2) {
    if (!gains.isFinite() || !losses.isFinite()) return
    val (positive, negative) = traderWonLostShares(gains, losses)
    val key = remember { "trader-won-lost-${Any().hashCode()}" }
    Row(Modifier.fillMaxWidth().siteDataTip(key, traderWonLostTip(gains, losses))
        .padding(vertical = 5.dp).height(5.dp).background(track)) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Spacer(
                Modifier.fillMaxWidth(negative)
                    .fillMaxHeight()
                    .background(Nb.red)
            )
        }
        Box(Modifier.weight(1f)) {
            Spacer(
                Modifier.fillMaxWidth(positive)
                    .fillMaxHeight()
                    .background(Nb.green)
            )
        }
    }
}

@Composable
internal fun TraderStats(d: JSONObject) {
    if (d.isNull("pstats") && d.isNull("history")) return
    val s = d.optJSONObject("stats") ?: JSONObject()
    val ps = d.optJSONObject("pstats") ?: JSONObject()
    val h = d.optJSONObject("history") ?: JSONObject()
    val p = d.optJSONObject("profile") ?: JSONObject()
    @Composable
    fun stat(label: String, value: String, tone: Color = Nb.text, hint: String = "") {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(label, fontSize = 12.sp, color = Nb.muted)
                if (hint.isNotBlank()) NbHint(label, hint)
            }
            Text(value, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = tone)
        }
    }
    fun cash(x: Double?, signed: Boolean = false) = x?.let { Fmt.wholeMoney(it, signed) } ?: "—"
    val roi = ps.portfolioValue("roi_all")
    val best = ps.portfolioValue("best") ?: p.portfolioValue("biggest_win")
    val worst = ps.portfolioValue("worst")
    // П1: three cards — Result, Risk, Trading — each led by one large figure.
    @Composable
    fun headline(title: String, label: String, value: String, tone: Color = Nb.text, hint: String = "") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = Nb.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (hint.isNotBlank()) NbHint(title, hint)
        }
        Text(value, color = tone, fontFamily = Display, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Nb.muted, fontSize = 12.sp)
        Gap(6)
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        NbCard {
            headline(
                "Результат",
                "ROI за всё время",
                roi?.let { (if (it > 0) "+" else "") + traderNumber(it * 100, 1) + "%" } ?: "—",
                Nb.sign(roi ?: 0.0),
                "Прибыль всех ставок к деньгам, вложенным в них. Открытые ставки — по цене рынка.",
            )
            stat("Лучшая ставка", cash(best, true), Nb.sign(best ?: 0.0))
            stat("Худшая ставка", cash(worst, true), Nb.sign(worst ?: 0.0))
            stat("Объём · всё время", p.portfolioValue("volume")?.let(::eventCompact) ?: "—")
            d.optJSONObject("overall")?.portfolioValue("rank")?.let {
                stat("Место в рейтинге", "#" + traderNumber(it))
            }
        }
        NbCard {
            val dd = h.portfolioValue("max_dd")
            headline("Риск", "самый большой спад итога", cash(dd), if ((dd ?: 0.0) < 0) Nb.red else Nb.text,
                "Самое большое падение итога от лучшего значения до следующего дна.")
            val all = ps.optJSONObject("all")
            val n = all?.optDouble("n", 0.0) ?: 0.0
            val wins = all?.optDouble("wins", 0.0) ?: 0.0
            stat(
                "Победы",
                if (n > 0)
                    "${(100*wins/n).roundToInt()}% · ${traderNumber(wins)} из ${traderNumber(n)}"
                else "—",
            )
            val losses = s.optDouble("losses", 0.0)
            val pf =
                s.portfolioValue("gains")?.takeIf { it != 0.0 && losses != 0.0 }?.div(abs(losses))
            stat(
                "Выигрыш к проигрышу",
                pf?.let { "×" + traderNumber(it, 2) } ?: "—",
                if (pf == null) Nb.text else if (pf >= 1) Nb.green else Nb.red,
                "Сумма выигрышей к сумме проигрышей. Больше 1 — трейдер в плюсе.",
            )
            stat(
                "Месяцев в плюс",
                if (h.optInt("months") > 0) "${h.optInt("months_up")} из ${h.optInt("months")}"
                else "—",
                hint = "Сколько из последних месяцев итог вырос.",
            )
            stat(
                "Средняя цена входа",
                ps.portfolioValue("avg_entry")?.let { "${round(it*100).toInt()}¢" } ?: "—",
                hint =
                    "Средняя цена, по которой трейдер покупает исходы. Около 90¢ — ставит на почти решённое.",
            )
        }
        NbCard {
            headline(
                "Торговля",
                "ставок в неделю",
                ps.portfolioValue("per_week")?.let {
                    "≈ " + traderNumber(it, if (it < 10) 1 else 0)
                } ?: "—",
            )
            stat("Средняя ставка", cash(ps.portfolioValue("avg_bet")))
            stat(
                "Держит ставку",
                ps.portfolioValue("hold_days")?.let {
                    "≈ " + traderNumber(it, if (it < 3) 1 else 0) + " дн."
                } ?: "—",
                hint = "Сколько дней в середине проходит от первой покупки до закрытия ставки.",
            )
            stat(
                "Последняя сделка",
                ps.portfolioValue("last")?.let {
                    historyAgo(it, System.currentTimeMillis() / 1000.0)
                } ?: "—",
            )
            (s.portfolioValue("join_date") ?: p.portfolioValue("join_date"))?.let {
                stat("На Polymarket с", pilotDate(it.toLong(), "LLLL yyyy 'г.'"))
            }
        }
    }
}
