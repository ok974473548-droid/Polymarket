@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.kontur.market

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val medalColors = listOf(Color(0xFFF2C56A), Color(0xFFACC8EC), Color(0xFFE4A58D))

@Composable
internal fun TraderRow(
    r: JSONObject, place: Int, view: String, topProfit: Double = abs(r.optDouble("pnl", 0.0)).coerceAtLeast(1.0), search: String = "",
    starred: Boolean? = null, onStar: (() -> Unit)? = null, onCopy: (() -> Unit)? = null, onBrief: (() -> Unit)? = null,
    now: Long = System.currentTimeMillis() / 1000L, onHover: ((Rect?) -> Unit)? = null,
    pressSlide: NbPressSlideState? = null, onCompare: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val pnl = traderValue(r, "pnl") ?: 0.0
    val rank = r.optInt("rank", place).takeIf { it > 0 } ?: place
    val ready = !r.isNull("stats_at")
    val roi = traderValue(r, "roi")
    val wins = traderValue(r, "pwin")
    val last = traderValue(r, "last")?.toLong()
    val wallet = r.optString("wallet")
    val name = ratingName(r)
    val nameMatch = search.takeUnless(String::isBlank)?.let { name.indexOf(it, ignoreCase = true) } ?: -1
    val highlighted = buildAnnotatedString {
        if (nameMatch < 0) append(name) else {
            append(name.substring(0, nameMatch))
            withStyle(SpanStyle(background = Color(0xFFCBBC9E), color = Color(0xFFA17B17))) { append(name.substring(nameMatch, nameMatch + search.length)) }
            append(name.substring(nameMatch + search.length))
        }
    }
    val starLabel = if (starred == true) "Убрать из избранного" else "В избранное"
    val actions = listOfNotNull(onStar?.let { CustomAccessibilityAction(starLabel) { it(); true } },
        onCopy?.let { CustomAccessibilityAction("Копировать") { it(); true } },
        onCompare?.let { CustomAccessibilityAction("Сравнить") { it(); true } })
    val face: @Composable () -> Unit = {
        val shape = RoundedCornerShape(14.dp)
        val menu = if (pressSlide != null && onBrief != null) Modifier.pressSlideMenu(pressSlide, "Действия с трейдером", onBrief) else Modifier
        Column(Modifier.fillMaxWidth().then(menu).nbTile(shape, edge = 2.dp)
            .semantics { if (actions.isNotEmpty()) customActions = actions }.padding(horizontal = 10.dp, vertical = if (SettingsDensity.enabled) 6.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (SettingsDensity.enabled) 5.dp else 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val tone = medalColors.getOrNull(rank - 1) ?: Nb.muted
                Box(Modifier.size(26.dp).clip(CircleShape).background(tone.copy(alpha = .13f)), contentAlignment = Alignment.Center) {
                    Text(rank.toString(), color = tone, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                }
                Row(Modifier.weight(1f).traderLinkPreview(wallet, onHover).semantics {
                    if (pressSlide != null && onBrief != null) onLongClick("Действия с трейдером") { pressSlide.cancel(); onBrief(); true }
                }.combinedClickable(onClick = onClick, onLongClick = onBrief.takeIf { pressSlide == null }, onLongClickLabel = "Действия с трейдером"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RatingAvatar(r, 34.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(highlighted, color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = ratingSubline(r, view)
                        if (sub.isNotEmpty()) Text(sub, color = Nb.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // Т10: the Nebula grade first, then one more mark
                        val grade = ratingGrade(r)
                        val tags = listOfNotNull(grade) + ratingTags(r).map { traderTags[it] ?: it }.take(if (grade == null) 2 else 1)
                        if (tags.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            tags.forEach { RatingTag(it) }
                        }
                    }
                }
                // Т2: the figure the list is sorted by, with its bar on the same scale
                val figure = ratingFigure(r, view)
                val amount = figure.value ?: 0.0
                val barTone = if (figure.signed) Nb.sign(amount) else Nb.brand
                val tip = if (view !in ratingFigureViews && abs(pnl) >= 1e4) Modifier.siteDataTip("pnl-$wallet", ratingFull(pnl)) else Modifier
                Column(tip, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(figure.text, Modifier.peekAmount(), color = if (figure.signed) Nb.sign(amount) else Nb.text, fontSize = 14.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.width(72.dp).height(4.dp).clip(CircleShape).background(Nb.line)) {
                        if (figure.value != null) Box(Modifier.fillMaxWidth(ratingPnlFraction(amount, topProfit)).fillMaxHeight().background(barTone))
                    }
                    if (figure.caption.isNotEmpty()) Text(figure.caption, color = Nb.muted, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 34.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                RatingMetric("ROI", if (ready) ratingRoi(roi) else "считается", Modifier.weight(1f), if (!ready || roi == null || roi == 0.0) Nb.text2 else Nb.sign(roi))
                val winText = if (!ready) "считается" else if (r.optInt("settled") == 0) "нет решённых" else wins?.let { "${it.roundToInt()}%" } ?: "—"
                RatingMetric("Победы", winText, Modifier.weight(1f))
                val lastText = if (!ready) "считается" else last?.let { ratingAge(it, now) } ?: "—"
                val lastTip = if (ready && last != null) Modifier.siteDataTip("last-$wallet", SimpleDateFormat("dd.MM.yyyy, HH:mm:ss", Locale.forLanguageTag("ru-RU")).format(Date(last * 1000))) else Modifier
                RatingMetric("Последняя", lastText, Modifier.weight(1.3f).then(lastTip), end = true)
            }
        }
    }
    if (onStar != null && onCopy != null) SwipeRow("Копировать", onCopy, "★ Избранное", onStar, content = face) else face()
}

@Composable
private fun RatingMetric(label: String, value: String, modifier: Modifier, color: Color = Nb.text2, end: Boolean = false) {
    Column(modifier, horizontalAlignment = if (end) Alignment.End else Alignment.Start, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = Nb.muted, fontSize = 11.sp, lineHeight = 13.sp, letterSpacing = 0.sp)
        Text(value, color = color, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, letterSpacing = 0.sp)
    }
}

internal fun ratingAge(last: Long, now: Long): String {
    val seconds = (now - last).coerceAtLeast(0)
    return when {
        seconds < 60 -> "меньше минуты назад"
        seconds < 3600 -> "${seconds / 60} мин назад"
        seconds < 86400 -> "${seconds / 3600} ч назад"
        else -> "${seconds / 86400} дн назад"
    }
}

@Composable
internal fun RatingAvatar(row: JSONObject, size: Dp) {
    val image = ratingText(row, "image")
    if (image.isNotEmpty()) {
        RemoteImage(image, size, size / 2)
    } else {
        val index = row.optString("wallet").drop(2).take(4).toIntOrNull(16) ?: 0
        val palette = listOf(210f, 150f, 280f, 20f, 330f, 190f, 45f, 100f)
        val hue = palette[index % palette.size]
        Box(Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(Color.hsl(hue, .7f, .55f), Color.hsl((hue + 60f) % 360f, .75f, .45f)))))
    }
}

@Composable
private fun RatingTag(title: String) {
    SiteEllipsisText(title, Modifier.clip(CircleShape).background(Nb.brand.copy(alpha = .15f)).padding(horizontal = 5.dp, vertical = 2.dp),
        color = Nb.text2, fontSize = 9.sp, lineHeight = 11.sp, letterSpacing = 0.sp, maxLines = 1)
}

internal data class TraderPulse(val week: List<JSONObject>, val ranked: List<JSONObject>, val whales: List<JSONObject>)

@Composable
internal fun TraderPulseBody(pulse: TraderPulse?, apply: (String) -> Unit, openTrader: (String) -> Unit, copy: (String) -> Unit,
                             profile: (String) -> Unit = openTrader) {
    val faces = remember { mutableStateMapOf<String, Boolean>() }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (pulse == null) {
            Placeholder(390); Placeholder(198); Placeholder(198)
            return@Column
        }
        if (pulse.week.isEmpty()) PulseList("Лучшие за неделю", Ic.Bolt, emptyList(), { apply("week") }, openTrader) { "" }
        else NbCard {
            PulseTitle("Лучшие за неделю", Ic.Bolt) { apply("week") }
            NbDotRail(pulse.week.size, 172.dp, "Трейдер") { index ->
                val row = pulse.week[index]
                val wallet = row.optString("wallet")
                TraderPassport(row, index + 1, faces[wallet] == true, { faces[wallet] = it }, { profile(wallet) }, { copy(wallet) })
            }
        }
        PulseList("Для копирования", Ic.Pilot, pulse.ranked, { apply("score") }, openTrader) { "${it.optDouble("score").roundToInt()}/100" }
        PulseList("Больше всех в игре", Ic.Wallet, pulse.whales, { apply("networth") }, openTrader) { ratingCompact(it.optDouble("networth")) }
    }
}

@Composable
internal fun NbDotRail(count: Int, width: Dp, label: String, content: @Composable (Int) -> Unit) {
    if (count == 0) return
    val pager = rememberPagerState { count }
    val scope = rememberCoroutineScope()
    val still = LocalStill.current
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    fun select(index: Int) {
        val position = index.coerceIn(0, count - 1)
        scope.launch { if (still) pager.scrollToPage(position) else pager.animateScrollToPage(position) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        HorizontalPager(pager, Modifier.fillMaxWidth().onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (event.key) {
                Key.DirectionLeft -> select(pager.currentPage - 1)
                Key.DirectionRight -> select(pager.currentPage + 1)
                else -> return@onKeyEvent false
            }
            true
        }.focusable(), pageSize = PageSize.Fixed(width), pageSpacing = 12.dp) { content(it) }
        if (count > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (keyboard) RailArrow("Назад", Ic.Back) { select(pager.currentPage - 1) }
            repeat(count) { index ->
                val active = pager.currentPage == index
                val dotWidth by animateDpAsState(if (active) 24.dp else 10.dp,
                    tween(if (still) 0 else 340, easing = siteEnter), label = "rail dot")
                Box(Modifier.width(dotWidth + 6.dp).height(28.dp).clip(CircleShape).clickable(role = Role.Tab) { select(index) }.semantics {
                    contentDescription = "$label ${index + 1}"
                    selected = active
                }, contentAlignment = Alignment.Center) {
                    Box(Modifier.width(dotWidth).height(10.dp).clip(CircleShape)
                        .background(if (active) Nb.brand else Color(0xFFB6A5CE)))
                }
            }
            if (keyboard) RailArrow("Вперёд", Ic.Next) { select(pager.currentPage + 1) }
        }
    }
}

@Composable
private fun RailArrow(label: String, glyph: ImageVector, click: () -> Unit) {
    Box(Modifier.size(27.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = click), contentAlignment = Alignment.Center) {
        Icon(glyph, label, Modifier.size(15.dp), Nb.muted)
    }
}

@Composable
private fun PulseTitle(title: String, image: ImageVector, all: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(image, null, Modifier.size(15.dp), Nb.text2)
            Text(title, color = Nb.text2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(Modifier.heightIn(min = 36.dp).clickable(role = Role.Button, onClick = all), verticalAlignment = Alignment.CenterVertically) {
            Text("Все", color = Nb.muted, fontSize = 12.sp)
            Icon(Ic.Next, null, Modifier.size(13.dp), Nb.muted)
        }
    }
}

@Composable
private fun PulseList(title: String, image: ImageVector, rows: List<JSONObject>, all: () -> Unit, open: (String) -> Unit, value: (JSONObject) -> String) {
    NbCard {
        PulseTitle(title, image, all)
        if (rows.isEmpty()) Text("Пока нет данных", color = Nb.muted, fontSize = 12.sp)
        rows.forEachIndexed { index, row ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).traderLinkPreview(row.optString("wallet")).clickable { open(row.optString("wallet")) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${index + 1}", Modifier.width(14.dp), color = Nb.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                RatingAvatar(row, 26.dp)
                SiteEllipsisText(ratingName(row), Modifier.weight(1f), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1)
                Text(value(row), Modifier.peekAmount(), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun TraderPassport(row: JSONObject, rank: Int, flipped: Boolean, change: (Boolean) -> Unit, profile: () -> Unit, copy: () -> Unit) {
    val name = ratingName(row)
    val detail = if (flipped) "Показать лицо карточки" else "Перевернуть карточку"
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlipCard(flipped, change, front = { toggle ->
            Box(PassportSurface().clickable(role = Role.Button, onClickLabel = "$name: $detail", onClick = toggle)) {
                Text("#$rank", Modifier.align(Alignment.TopStart), color = Nb.muted, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                Column(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    RatingAvatar(row, 52.dp)
                    SiteEllipsisText(name, color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    val tag = ratingText(row, "kind_label").ifEmpty { ratingTags(row).firstOrNull()?.let { traderTags[it] ?: it }.orEmpty() }
                    Box(Modifier.height(18.dp), contentAlignment = Alignment.Center) { if (tag.isNotEmpty()) RatingTag(tag) }
                    Text(ratingCompact(row.optDouble("pnl", 0.0), true), Modifier.peekAmount(), color = Nb.green,
                        fontSize = 22.sp, lineHeight = 23.sp, fontWeight = FontWeight.ExtraBold)
                    Text("за неделю", color = Nb.muted, fontSize = 11.sp, lineHeight = 12.sp)
                    val wins = traderValue(row, "pwin")
                    if (wins == null) Text("победы считаются", color = Nb.muted, fontSize = 11.sp)
                    else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            RatioRing(wins / 100, if (wins >= 60) Nb.green else if (wins >= 45) medalColors[0] else Nb.red, 40)
                            Text("${wins.roundToInt()}%", color = Nb.text, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        Text("побед", color = Nb.muted, fontSize = 11.sp)
                    }
                }
            }
        }, back = { toggle ->
            Column(PassportSurface().clickable(role = Role.Button, onClickLabel = detail, onClick = toggle), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("Как играет", color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                val roi = traderValue(row, "roi")
                val weeks = traderValue(row, "per_week")
                val volume = traderValue(row, "volume")?.takeIf { it != 0.0 }
                val score = traderValue(row, "score")?.takeIf { it > 0.0 }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    PassportStat("ROI", ratingRoi(roi, true), Modifier.weight(1f), if (roi != null && roi != 0.0) Nb.sign(roi) else Nb.text)
                    PassportStat("Ставок в неделю", weeks?.let { "≈ ${ratingNumber(it, if (it < 10) 1 else 0)}" } ?: "—", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    PassportStat("Объём", volume?.let { ratingCompact(it) } ?: "—", Modifier.weight(1f))
                    PassportStat("Оценка Nebula", score?.roundToInt()?.toString() ?: "—", Modifier.weight(1f))
                }
            }
        })
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            RatingAction("Профиль", Modifier.weight(1f).traderLinkPreview(row.optString("wallet")), click = profile)
            RatingAction("Копировать", Modifier.weight(1f), selected = true, click = copy)
        }
    }
}

@Composable
private fun PassportSurface(): Modifier {
    val shape = RoundedCornerShape(17.dp)
    return Modifier.fillMaxWidth().height(220.dp).clip(shape).background(Brush.verticalGradient(listOf(Color(0xFFD7CDE4), Color(0xFFDFD7E9), Color(0xFFE3DCEC))))
        .border(1.dp, Nb.line, shape).padding(12.dp)
}

@Composable
private fun PassportStat(label: String, value: String, modifier: Modifier, color: Color = Nb.text) {
    Column(modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x34FFFFFF)).padding(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = Nb.muted, fontSize = 10.sp, lineHeight = 12.sp, letterSpacing = 0.sp)
        Text(value, color = color, fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun RatingAction(text: String, modifier: Modifier = Modifier, selected: Boolean = false, click: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    Box(modifier.heightIn(min = 34.dp).then(if (selected) Modifier.nbTile(shape, edge = 2.dp) else Modifier.nbWell(shape))
        .clickable(role = Role.Button, onClick = click)
        .padding(horizontal = 7.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
        Text(text, color = if (selected) Nb.text else Nb.text2, fontSize = 11.5.sp,
            lineHeight = 14.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
