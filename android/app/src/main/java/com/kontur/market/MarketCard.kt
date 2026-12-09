package com.kontur.market

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

private val marketOutcomeTouchSize = 48.dp

private class CardWatches {
    var saved by mutableStateOf(emptySet<Pair<String, String>>())
    val pending = mutableStateMapOf<Pair<String, String>, Boolean>()
    val removed = mutableStateListOf<CardWatchUndo>()
    var toggle: (String, String, String, String, () -> Unit) -> Unit = { _, _, _, _, _ -> }
}

private class CardWatchUndo(val restore: () -> Unit)

private val LocalCardWatches = staticCompositionLocalOf<CardWatches?> { null }

private data class MarketPressRequest(
    val slide: NbPressSlideState,
    val title: String,
    val image: String,
    val subtitle: String,
    val actions: State<List<NbPressMenuAction>>,
)

private class MarketPressHost {
    var active by mutableStateOf<MarketPressRequest?>(null)

    fun dismiss(slide: NbPressSlideState) {
        if (active?.slide === slide) active = null
    }
}

private val LocalMarketPressHost = staticCompositionLocalOf<MarketPressHost?> { null }

internal fun marketCardPressActions(watch: Watch, open: () -> Unit, share: () -> Unit) = listOf(
    NbPressMenuAction("open", "Открыть рынок", Ic.Next, open),
    NbPressMenuAction("star", if (watch.on) "Убрать из избранного" else "В избранное", Ic.Star, watch.toggle),
    NbPressMenuAction("share", "Поделиться", Ic.Arrow, share),
)

@Composable
internal fun MarketCardHost(api: Api?, guest: Boolean, onSignedOut: () -> Unit, content: @Composable () -> Unit) {
    val existing = LocalCardWatches.current
    val existingPressHost = LocalMarketPressHost.current
    val pressHost = remember(existingPressHost) { existingPressHost ?: MarketPressHost() }
    val tooltip = LocalNbTooltip.current
    val cardTip = remember { NbTooltipState() }
    val marketPins = LocalSitePinCache.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val watch = remember(api, guest) { CardWatches() }
    val undoBoard = LocalUndo.current
    val version = remember { mutableIntStateOf(0) }
    if (existing == null && api != null && !guest) {
        LaunchedEffect(api.base, version.intValue) {
            try {
                val saved = api.arr("/api/watchlist").list().map { it.optString("kind") to it.optString("key") }.toSet()
                if (watch.pending.isEmpty()) watch.saved = saved
            } catch (error: CancellationException) {
                throw error
            } catch (_: SignedOut) {
                onSignedOut()
            } catch (_: ApiError) {
                // A failure reading stars leaves the last known state visible.
            }
        }
        SideEffect {
            watch.toggle = { kind, key, label, image, updated ->
                val id = kind to key
                if (key.isNotBlank() && !watch.pending.containsKey(id)) {
                    val want = id !in watch.saved
                    watch.pending[id] = want
                    scope.launch {
                        try {
                            val payload = JSONObject().put("kind", kind).put("key", key).put("label", label).put("image", image).put("on", want)
                            val result = api.post("/api/watchlist", payload) as? JSONObject
                            val starred = result?.optBoolean("on", want) ?: want
                            watch.saved = if (starred) watch.saved + id else watch.saved - id
                            if (kind == "event") marketPins?.watchChanged()
                            // 3.14 (Р21): adding is confirmed in the same strip where removing offers «Вернуть»
                            if (starred) undoBoard?.say("Добавлено в избранное")
                            if (!starred) {
                                val restore = { if (id !in watch.saved) watch.toggle(kind, key, label, image, updated) }
                                val board = undoBoard
                                // И2: one «Вернуть» strip above the dock for the whole app
                                if (board != null) board.offer("Убрано из избранного", restore)
                                else {
                                    val notice = CardWatchUndo(restore)
                                    watch.removed.add(notice)
                                    scope.launch {
                                        delay(5000)
                                        watch.removed.remove(notice)
                                    }
                                }
                            }
                            updated()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: SignedOut) {
                            onSignedOut()
                        } catch (error: ApiError) {
                            undoBoard.tell(context, error.message, error = true)
                        } finally {
                            watch.pending.remove(id)
                            version.intValue++
                        }
                    }
                }
            }
        }
    }
    CompositionLocalProvider(
        LocalCardWatches provides (if (guest) null else existing ?: watch.takeIf { api != null }),
        LocalMarketPressHost provides pressHost,
    ) {
        Box(Modifier.fillMaxSize()) {
            if (tooltip == null) NbTooltipHost(cardTip, Modifier.fillMaxSize(), content) else content()
            if (existingPressHost == null) pressHost.active?.let { request ->
                NbPressSlideMenu(request.slide, request.title, request.actions.value, { pressHost.dismiss(request.slide) }) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        if (request.image.isNotBlank() && request.image != "null") RemoteImage(request.image, 40.dp, 12.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            SiteEllipsisText(request.title, color = Nb.text, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                            Text(request.subtitle, Modifier.peekAmount(), color = Nb.muted, fontSize = 12.sp)
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
                }
            }
            if (existing == null && watch.removed.isNotEmpty()) {
                Column(Modifier.align(Alignment.BottomCenter).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    watch.removed.forEach { notice ->
                        val shape = RoundedCornerShape(14.dp)
                        Row(Modifier.clip(shape).background(Nb.cardTop).border(1.dp, Nb.line, shape)
                            .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 12.dp, end = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Убрано из избранного", color = Nb.text2, fontSize = 13.sp)
                            Text("Вернуть", Modifier.clickable(role = Role.Button) {
                                watch.removed.remove(notice)
                                notice.restore()
                            }.padding(10.dp), color = Nb.brand3, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun marketWatch(kind: String, key: String, label: String, image: String, onLogin: () -> Unit, onChanged: () -> Unit = {}): Watch {
    val watches = LocalCardWatches.current
    return Watch(watches?.saved?.contains(kind to key) == true) {
        if (watches == null) onLogin() else watches.toggle(kind, key, label, image, onChanged)
    }
}

@Composable
internal fun MarketCard(
    event: JSONObject, api: Api?, guest: Boolean, open: (String) -> Unit, onLogin: () -> Unit, onSignedOut: () -> Unit,
    onSessionChanged: () -> Unit = {}, modifier: Modifier = Modifier,
) {
    val slug = event.optString("slug")
    val title = event.optString("title")
    val image = event.optString("image")
    val contractSet = marketCardContracts(event)
    val first = contractSet.first
    val token = contractSet.bookToken
    var flipped by rememberSaveable(slug, token) { mutableStateOf(false) }
    var requestedBook by remember(slug, token) { mutableStateOf(false) }
    var book by remember(slug, token) { mutableStateOf<MarketBook?>(null) }
    var bookError by remember(slug, token) { mutableStateOf<String?>(null) }
    var ticket by remember(slug) { mutableStateOf(CardTicket()) }
    var hoverSide by remember(slug) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val noticeBoard = LocalUndo.current
    val star = marketWatch("event", slug, title, image, onLogin, onSessionChanged)
    val pressHost = LocalMarketPressHost.current
    val tooltip = LocalNbTooltip.current
    val hero = LocalMarketHero.current?.journey
    val slide = remember(slug) { NbPressSlideState() }
    val volume = "${event.optDouble("volume").takeIf(Double::isFinite)?.let(::eventCompact) ?: "—"} объём"
    fun go(contract: JSONObject? = null, outcome: Int = 0) = open(marketRoute(slug, contract?.optString("condition"), outcome))
    fun goFromHead() {
        hero?.prepare(MarketHeroPreview(slug, title, image))
        go()
    }
    val page = LocalOpenPage.current ?: open
    val pressActions = rememberUpdatedState(marketCardPressActions(star, { page(marketRoute(slug)) }) {
        val base = api?.base ?: Prefs.server(context) ?: Prefs.DEFAULT_SERVER
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .putExtra(Intent.EXTRA_TEXT, base.trimEnd('/') + marketRoute(slug))
        context.startActivity(Intent.createChooser(intent, null))
    })
    val press: @Composable (Modifier) -> Modifier = { target ->
        if (pressHost == null || slug.isBlank()) target else target.pressSlideMenu(slide, "Действия с рынком") {
            tooltip?.close()
            pressHost.active = MarketPressRequest(slide, title, image, volume, pressActions)
        }
    }
    DisposableEffect(pressHost, slide) { onDispose { pressHost?.dismiss(slide) } }
    LaunchedEffect(api, token, requestedBook) {
        if (!requestedBook || api == null || token.isBlank()) return@LaunchedEffect
        try {
            book = marketBook(api.obj("/api/book?token=" + marketEncode(token)))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            bookError = error.message ?: "Не удалось загрузить стакан"
        }
    }
    fun turn(back: Boolean) {
        if (back) requestedBook = true
        flipped = back
    }
    fun buy(contract: JSONObject, outcome: JSONObject, index: Int) {
        if (api != null && marketOpensInline(guest, outcome.optString("token"))) ticket = ticket.select(index) else go(contract, index)
    }
    fun submit() {
        val side = ticket.side ?: return
        val contract = first ?: return
        val outcome = contract.optJSONArray("outcomes")?.optJSONObject(side) ?: return
        if (api == null || !ticket.canSubmit) return
        val request = marketOrderPayload(contract.optString("condition"), outcome.optString("token"), ticket.amount)
        ticket = ticket.copy(sending = true)
        scope.launch {
            try {
                val result = api.post("/api/order", request) as? JSONObject ?: throw ApiError("Не получен ответ на заявку")
                val status = result.optString("status")
                val caption = if (status == "filled") "Куплено: ${Fmt.shares(result.optDouble("filled", 0.0))} акц. «${eventOutcome(outcome.optString("name"))}» по ${marketCents(result.optDouble("avg"))}"
                    else "Заявка: $status"
                noticeBoard.tell(context, caption)
                ticket = ticket.copy(sending = false, done = true)
                onSessionChanged()
                delay(1100)
                ticket = CardTicket()
            } catch (error: CancellationException) {
                throw error
            } catch (_: SignedOut) {
                ticket = ticket.copy(sending = false)
                onSignedOut()
            } catch (error: ApiError) {
                ticket = ticket.copy(sending = false)
                noticeBoard.tell(context, error.message, error = true)
            }
        }
    }
    val front: @Composable (() -> Unit) -> Unit = { toggle ->
        MarketSurface(modifier, title, token.isNotBlank(), false, toggle, press) {
            MarketCardHead(event, press(Modifier), ::goFromHead)
            if (contractSet.single && first != null) {
                MarketSingle(first, ticket, hoverSide, { hoverSide = it }, { outcome, index -> buy(first, outcome, index) },
                    { ticket = ticket.choose(it) }, ::submit, { go(first, it) })
            } else if (first != null) MarketMultiple(event, contractSet.open, press, ::go)
            Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(volume, Modifier.weight(1f).peekAmount(), color = Nb.muted, fontSize = 12.sp)
                marketThinReason(event)?.let { reason ->
                    MarketTip("market:$slug:thin", reason, press(Modifier)) { Text("мало сделок", color = PilotGold, fontSize = 11.sp) }
                }
                MarketStar(star)
            }
        }
    }
    if (token.isBlank()) front({})
    else FlipCard(flipped, ::turn, front) { toggle ->
        MarketSurface(modifier, title, true, true, toggle, press) {
            MarketCardHead(event, press(Modifier), ::goFromHead)
            when {
                bookError != null -> Text(bookError.orEmpty(), color = Nb.muted, fontSize = 12.sp)
                book == null -> { Placeholder(12); Placeholder(12) }
                else -> MarketBookBody(book!!)
            }
            Text("Стакан «${eventOutcome(first?.optJSONArray("outcomes")?.optJSONObject(0)?.optString("name").orEmpty())}»",
                color = Nb.muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun MarketSurface(
    modifier: Modifier, title: String, turnable: Boolean, back: Boolean, turn: () -> Unit,
    press: @Composable (Modifier) -> Modifier, content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(15.dp)
    var pointer by remember { mutableStateOf<Offset?>(null) }
    val fill = Color(0xBFFFFFFF)
    Box(modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(Color(0xD1FFFFFF), fill)))
        .then(if (pointer != null) Modifier.background(Brush.radialGradient(listOf(Nb.brand.copy(alpha = .12f), Color.Transparent),
            center = pointer!!, radius = 380f)) else Modifier)
        .border(1.dp, if (pointer == null) Nb.line else Nb.brand.copy(alpha = .31f), shape)
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type == PointerEventType.Exit) pointer = null
                    else if (event.type == PointerEventType.Move && event.changes.firstOrNull()?.type == PointerType.Mouse) pointer = event.changes.first().position
                }
            }
        }.then(if (!turnable) Modifier else Modifier.clickable(role = Role.Button, onClick = turn)
            .semantics { contentDescription = title; stateDescription = if (back) "Стакан открыт" else "Нажмите, чтобы увидеть стакан" })) {
        // Outcome, ticket and star controls have their own hit targets above the holding surface.
        Box(press(Modifier.matchParentSize()))
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp), content = content)
    }
}

@Composable
private fun MarketCardHead(event: JSONObject, modifier: Modifier, go: () -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.marketHero(event.optString("slug")).clickable(role = Role.Button, onClick = go)) {
            RemoteImage(event.optString("image"), 36.dp, 9.dp, label = event.optString("title"))
        }
        SiteEllipsisText(event.optString("title"), Modifier.weight(1f).clickable(role = Role.Button, onClick = go), color = Nb.text, fontSize = 14.sp,
            lineHeight = 19.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        if (event.optBoolean("live")) {
            val still = LocalStill.current
            val pulse = if (still) null else androidx.compose.animation.core.rememberInfiniteTransition(label = "market live")
                .animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(1600)), label = "market live dot")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Canvas(Modifier.size(9.dp)) {
                    val age = pulse?.value ?: 0f
                    drawCircle(Nb.red.copy(alpha = .6f * (1 - age)), (3 + 4 * age).dp.toPx())
                    drawCircle(Nb.red, 3.dp.toPx())
                }
                Text("Идёт", color = Nb.red, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
        } else MarketCountdown(event.optString("slug"), event.optString("end"))
    }
}

@Composable
private fun MarketCountdown(slug: String, end: String) {
    val deadline = remember(end) { marketDeadline(end, System.currentTimeMillis() / 1000L) } ?: return
    var seconds by remember(end) { mutableLongStateOf(deadline.secondsLeft) }
    val still = LocalStill.current
    LaunchedEffect(end, deadline.live, still) {
        if (deadline.live && !still) while (seconds > 0) {
            delay(1000)
            seconds = deadline.expiresAt - System.currentTimeMillis() / 1000L
        }
    }
    MarketTip("market:$slug:deadline", "До окончания: ${deadline.initialText}") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Canvas(Modifier.size(18.dp)) {
                val s = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
                val pad = Offset(s.width / 2, s.width / 2)
                val bounds = Size(size.width - s.width, size.height - s.width)
                drawArc(Color(0x1F1C1726), -90f, 360f, false, pad, bounds, style = s)
                drawArc(if (deadline.secondsLeft < 86400) PilotGold else Nb.brand, -90f, deadline.share * 360, false, pad, bounds, style = s)
            }
            Text(if (deadline.live) marketUntil(seconds) else deadline.initialText, color = Nb.muted, fontSize = 11.sp, letterSpacing = 0.sp)
        }
    }
}

@Composable
private fun MarketSingle(
    contract: JSONObject, ticket: CardTicket, hover: Int?, setHover: (Int) -> Unit, select: (JSONObject, Int) -> Unit,
    choose: (Int) -> Unit, submit: () -> Unit, more: (Int) -> Unit,
) {
    val outcomes = contract.optJSONArray("outcomes").list().take(2)
    val price = marketPrice(outcomes.firstOrNull())
    val change = contract.optDouble("change24h")
    val shifted = change.isFinite() && abs(change) >= .005
    if (price != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RollText(eventPercent(price), style = TextStyle(fontSize = 30.sp, lineHeight = 32.sp, letterSpacing = (-.7).sp, fontWeight = FontWeight.ExtraBold))
        Column {
            if (shifted) {
                val points = marketJsRound(change * 100)
                Text(if (points > 0) "+$points п." else "−${abs(points)} п.", color = if (points > 0) Nb.green else Nb.red,
                    fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
            Text("шанс «${eventOutcome(outcomes.first().optString("name"))}»" + if (shifted) " · за сутки" else "", color = Nb.muted, fontSize = 12.sp)
        }
    }
    val still = LocalStill.current
    val weights = outcomes.map { outcome ->
        animateFloatAsState(marketJsRound((marketPrice(outcome) ?: .5) * 100).coerceAtLeast(18).toFloat(),
            tween(if (still) 0 else 600, easing = siteEnter), label = "market width")
    }
    Layout(modifier = Modifier.fillMaxWidth(), content = {
        outcomes.forEachIndexed { index, outcome ->
            MarketOutcome(outcome, marketPrice(outcome), index, ticket.side, { setHover(index) }) { select(outcome, index) }
        }
    }) { measurables, constraints ->
        val target = marketOutcomeTouchSize.roundToPx()
        val preferredGap = if (measurables.size == 2) 3.dp.roundToPx() else 0
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else {
            (preferredGap + measurables.sumOf { maxOf(target, it.maxIntrinsicWidth(constraints.maxHeight)) })
                .coerceAtLeast(constraints.minWidth)
        }
        // Give up the visual gap first when two minimum touch targets just fit.
        val gap = preferredGap.coerceAtMost((width - target * measurables.size).coerceAtLeast(0))
        val available = width - gap
        val firstWidth = if (measurables.size == 2) {
            val second = weights[1].value
            val share = second / (weights[0].value + second)
            val minimum = target.coerceAtMost(available / 2)
            available - (available * share).roundToInt().coerceIn(minimum, available - minimum)
        } else available
        val buttons = measurables.mapIndexed { index, button ->
            val buttonWidth = if (index == 0) firstWidth else available - firstWidth
            button.measure(constraints.copy(minWidth = buttonWidth, maxWidth = buttonWidth, minHeight = 0))
        }
        val height = (buttons.maxOfOrNull { it.height } ?: 0).coerceAtLeast(constraints.minHeight)
        layout(width, height) {
            buttons.forEachIndexed { index, button ->
                button.placeRelative(if (index == 0) 0 else firstWidth + gap, 0)
            }
        }
    }
    AnimatedVisibility(ticket.side != null, enter = fadeIn(tween(500, easing = siteEnter)) + slideInVertically(tween(500, easing = siteEnter)) { -6 }) {
        ticket.side?.let { index -> outcomes.getOrNull(index)?.let { outcome ->
            MarketInlineTicket(outcome, index, ticket, choose, submit) { more(index) }
        } }
    }
    val shown = hover?.let(outcomes::getOrNull)
    val hoverPrice = marketPayout(marketPrice(shown))
    Text(buildAnnotatedString {
        if (shown != null && hoverPrice != null) {
            append("«${eventOutcome(shown.optString("name"))}»: ${Fmt.usd(10.0)} → ")
            withStyle(SpanStyle(color = Nb.green, fontWeight = FontWeight.Bold)) { append(Fmt.usd(hoverPrice.win)) }
            append(" при выигрыше · ×${Fmt.shares(hoverPrice.multiple)}")
            if (!hoverPrice.ok) withStyle(SpanStyle(color = PilotGold)) { append(" ниже ×1,5") }
        }
    }, Modifier.heightIn(min = 18.dp).peekAmount(), color = Nb.text2, fontSize = 12.5.sp, letterSpacing = 0.sp)
}

@Composable
private fun MarketOutcome(
    outcome: JSONObject, price: Double?, index: Int, selected: Int?,
    preview: () -> Unit, tap: () -> Unit,
) {
    val tint = if (index == 0) Nb.green else Nb.red
    val shape = if (index == 0) RoundedCornerShape(12.dp, 4.dp, 4.dp, 12.dp) else RoundedCornerShape(4.dp, 12.dp, 12.dp, 4.dp)
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val still = LocalStill.current
    val latestPreview by rememberUpdatedState(preview)
    LaunchedEffect(hover) { if (hover) latestPreview() }
    val flash = remember { Animatable(0f) }
    var last by remember { mutableStateOf(price) }
    var rose by remember { mutableStateOf(true) }
    LaunchedEffect(price) {
        val direction = marketPriceFlash(last, price)
        last = price
        if (!still && direction != null) {
            rose = direction
            flash.snapTo(.42f)
            flash.animateTo(0f, tween(650))
        }
    }
    Column(Modifier.heightIn(min = marketOutcomeTouchSize).alpha(if (selected == null || selected == index) 1f else .5f)
        .clip(shape).background(tint.copy(alpha = if (hover) .20f else .13f))
        .background((if (rose) Nb.green else Nb.red).copy(alpha = flash.value))
        .border(if (selected == index) 2.dp else 1.dp, tint.copy(alpha = if (selected == index) 1f else .28f), shape)
        .hoverable(source).onFocusChanged { if (it.isFocused) latestPreview() }
        .clickable(role = Role.Button, onClick = tap).padding(horizontal = 10.dp, vertical = 5.dp)) {
        SiteEllipsisText(eventOutcome(outcome.optString("name")), color = tint, fontSize = 11.5.sp, letterSpacing = 0.sp,
            maxLines = 1, fontWeight = FontWeight.Medium)
        RollText(marketCents(price), style = TextStyle(fontSize = 17.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun MarketInlineTicket(outcome: JSONObject, side: Int, ticket: CardTicket, choose: (Int) -> Unit, submit: () -> Unit, more: () -> Unit) {
    val tint = if (side == 0) Nb.green else Nb.red
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Color(0x091C1726)).border(1.dp, Nb.line, shape).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            cardAmounts.forEach { amount ->
                val chosen = ticket.amount == amount
                Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape)
                    .background(if (chosen) Color(0x387048E0) else Nb.bg2)
                    .border(1.dp, if (chosen) Color(0x807048E0) else Nb.line, CircleShape)
                    .selectable(chosen, enabled = !ticket.sending && !ticket.done, role = Role.RadioButton) { choose(amount) },
                    contentAlignment = Alignment.Center) { Text("$$amount", color = Nb.text, fontSize = 13.sp, letterSpacing = 0.sp) }
            }
        }
        val name = eventOutcome(outcome.optString("name"))
        val win = marketPayout(marketPrice(outcome), ticket.amount)?.let { Fmt.usd(it.win) } ?: "$—"
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(CircleShape).background(tint.copy(alpha = .13f))
            .clickable(enabled = !ticket.sending && !ticket.done, role = Role.Button, onClick = submit).padding(horizontal = 10.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center) {
            val ink = if (side == 0) Nb.green else Color(0xFFA1172D)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                // 3.22: the tick draws itself (Lottie)
                if (ticket.done) NbMark(NbMarkKind.Done, ink, 22.dp)
                Text(when {
                    ticket.done -> "Готово"
                    ticket.sending -> "Куплю…"
                    else -> "Купить «$name» · $${ticket.amount} → $win"
                }, color = ink, fontSize = 14.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text("Подробнее о рынке ›", Modifier.clickable(role = Role.Button, onClick = more).padding(3.dp), color = Nb.muted, fontSize = 12.5.sp)
    }
}

@Composable
private fun MarketMultiple(event: JSONObject, contracts: List<JSONObject>, press: @Composable (Modifier) -> Modifier, go: (JSONObject, Int) -> Unit) {
    if (event.optBoolean("neg_risk") && contracts.size > 1) {
        val top = contracts.sortedByDescending { yesPrice(it) }.take(4)
        val colors = listOf(Nb.brand, Nb.brand2, Nb.brand3, PilotGold)
        val other = (1 - top.sumOf(::yesPrice)).coerceAtLeast(0.0)
        Row(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape)) {
            top.forEachIndexed { index, c ->
                val share = yesPrice(c)
                if (share > 0) MarketTip("market:${event.optString("slug")}:share:$index", "${marketContractName(event, c)} · ${eventPercent(share)}",
                    press(Modifier.weight(share.toFloat()))) { Box(Modifier.fillMaxSize().background(colors[index])) }
            }
            if (other > .01) MarketTip("market:${event.optString("slug")}:other", "Остальные · ${eventPercent(other)}", press(Modifier.weight(other.toFloat()))) {
                Box(Modifier.fillMaxSize().background(Color(0xFFCCC6D6)))
            }
        }
    }
    // Lab 13 «В9а»: the other outcomes open inside the card
    var more by rememberListOpen("market:outcomes:" + event.optString("slug"))
    Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        (if (more) contracts.take(12) else contracts.take(2)).forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SiteEllipsisText(marketContractName(event, c), Modifier.weight(1f), color = Nb.text2, fontSize = 13.sp,
                    maxLines = 1)
                RollText(eventPercent(marketPrice(c.optJSONArray("outcomes")?.optJSONObject(0))),
                    style = TextStyle(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold))
                listOf("Да" to Nb.green, "Нет" to Nb.red).forEachIndexed { i, (name, color) ->
                    Box(
                        Modifier.sizeIn(minWidth = marketOutcomeTouchSize, minHeight = marketOutcomeTouchSize)
                            .clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = .13f))
                            .clickable(role = Role.Button, onClickLabel = "Выбрать $name") { go(c, i) },
                        contentAlignment = Alignment.Center,
                    ) { Text(name, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
    if (contracts.size > 2) NbListToggle(more, if (more) "Свернуть" else
        "Ещё ${contracts.size - 2} ${pilotPlural(contracts.size - 2, "исход", "исхода", "исходов")}") { more = !more }
}

@Composable
internal fun MarketStar(watch: Watch, text: Boolean = true, modifier: Modifier = Modifier) {
    val tag = if (watch.on) "Убрать из избранного" else "В избранное"
    val burst = remember { Animatable(1f) }
    val still = LocalStill.current
    var previous by remember { mutableStateOf(watch.on) }
    LaunchedEffect(watch.on) {
        val changed = previous != watch.on
        previous = watch.on
        if (changed && watch.on && !still) {
            burst.snapTo(1.27f)
            burst.animateTo(1f, tween(500, easing = siteEnter))
        }
    }
    Row(modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = watch.toggle)
        .semantics { contentDescription = tag; stateDescription = if (watch.on) "В избранном" else "Не в избранном" }
        .padding(horizontal = if (text) 8.dp else 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
        Text(if (watch.on) "★" else "☆", Modifier.graphicsLayer { scaleX = burst.value; scaleY = burst.value },
            color = if (watch.on) PilotGold else Nb.muted, fontSize = 17.sp)
        if (text) Text(if (watch.on) "В избранном" else "Избранное", color = if (watch.on) PilotGold else Nb.muted, fontSize = 12.sp)
    }
}

@Composable
private fun MarketBookBody(book: MarketBook) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(Triple("Продают", book.asks, Nb.red), Triple("Покупают", book.bids, Nb.green)).forEach { (label, rows, color) ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, color = Nb.muted, fontSize = 12.sp)
                if (rows.isEmpty()) Text("нет", color = Nb.muted, fontSize = 12.sp)
                rows.forEach { row ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = .08f)).padding(5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${Fmt.shares(marketJsRound(row.price * 1000) / 10.0)}¢", color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("${Fmt.shares(marketJsRound(row.shares).toDouble())} акц.", color = Nb.text2, fontSize = 12.sp)
                    }
                }
            }
        }
    }
    val spread = book.spread
    Text(if (spread == null) "Стакан пуст с одной стороны"
    else "Спред ${Fmt.shares(marketJsRound(spread * 1000) / 10.0)}¢ · середина ${eventPercent(book.middle)}",
        color = Nb.muted, fontSize = 12.sp)
}

@Composable
private fun MarketTip(key: String, message: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.siteDataTip(key, message).semantics { contentDescription = message }) { content() }
}
