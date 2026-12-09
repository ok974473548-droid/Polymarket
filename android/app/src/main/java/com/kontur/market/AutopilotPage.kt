package com.kontur.market

import androidx.compose.ui.text.rememberTextMeasurer

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

@Composable
internal fun AutopilotScreen(
    api: Api, onSignedOut: () -> Unit, open: (String) -> Unit, section: String, select: (String) -> Unit,
    route: String = "/autopilot", sessionAccount: JSONObject? = null, revision: Int = 0, onSnapshot: (JSONObject) -> Unit = {},
    otherSection: @Composable (String, JSONObject, () -> Unit, (String) -> Unit) -> Unit,
) {
    val ctx = LocalContext.current
    val board = LocalUndo.current
    val scope = rememberCoroutineScope()
    val state = rememberRepo(api, { it.autopilotState }, onSignedOut = onSignedOut) { it }
    val data = state.data
    LaunchedEffect(revision) { if (state.data != null) state.refresh() }
    LaunchedEffect(data) { data?.let(onSnapshot) }
    if (data == null) {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            // 3.21: if/else, not ?: — the Kotlin 2.3 compiler gives a composable call after ?: no group of its own
            val error = state.error
            if (error != null) PilotLoadError(error, state::refresh) else Placeholder(300)
        }
        return
    }
    val account = data.optJSONObject("account")
    if (account == null) {
        PilotIntro(api, data, sessionAccount, state::refresh, onSignedOut)
        return
    }

    var pause by remember { mutableStateOf(false) }
    var money by rememberSaveable { mutableStateOf<String?>(null) }
    var riskReset by remember { mutableStateOf(false) }
    var selling by remember { mutableStateOf<JSONObject?>(null) }
    val sell: (JSONObject) -> Unit = { bet -> pilotSaleRow(bet)?.let { selling = it } }
    var sending by remember { mutableStateOf(false) }
    var requested by remember { mutableStateOf<Boolean?>(null) }
    var requestedResumeAt by remember { mutableStateOf<Long?>(null) }
    var pauseMessage by remember { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf<Boolean?>(null) }
    var undoSeconds by remember { mutableIntStateOf(0) }
    var summaryRefresh by remember { mutableIntStateOf(0) }
    var events by remember { mutableIntStateOf(0) }
    fun refreshQuiet() { state.refresh(); summaryRefresh++ }
    fun refresh() { refreshQuiet(); events++ }
    val enabled = requested ?: data.optBoolean("enabled")
    LaunchedEffect(data) { requested = null; requestedResumeAt = null }
    LaunchedEffect(pauseMessage) {
        if (pauseMessage != null) {
            delay(4200)
            pauseMessage = null
        }
    }
    LaunchedEffect(undo) {
        when (undo) {
            true -> { delay(3200); undo = null }
            false -> {
                undoSeconds = 5
                repeat(5) { delay(1000); undoSeconds-- }
            }
            else -> Unit
        }
    }

    fun setEnabled(on: Boolean, hours: Double? = null, timed: Boolean = false) {
        if (sending) return
        sending = true
        scope.launch {
            try {
                val body = JSONObject().put("on", on)
                hours?.takeIf { it > 0 }?.let { body.put("hours", it) }
                val result = api.post("/api/autopilot/enable", body) as? JSONObject
                requested = on
                requestedResumeAt = result?.optLong("resume_at", 0L) ?: 0L
                if (timed) {
                    pause = false
                    val until = requestedResumeAt ?: 0L
                    pauseMessage = if (until > 0) "Пауза до " + pilotDate(until, "EEE HH:mm")
                        else "Автопилот на паузе, пока вы его не включите"
                } else {
                    pauseMessage = null
                    if (!on) undoSeconds = 5
                    undo = on
                }
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                onSignedOut()
            } catch (e: Exception) {
                board.tell(ctx, e.message ?: "Не удалось " + if (on) "включить автопилот" else "выключить автопилот", error = true)
            } finally {
                sending = false
            }
        }
    }

    val pageIndex = pilotTabs.indexOfFirst { it.first == section }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = pageIndex) { pilotTabs.size }
    // Tab links and swipes share the same route. Ignore intermediate pages during a tab click.
    LaunchedEffect(pageIndex) {
        if (pager.currentPage != pageIndex) pager.scrollToPage(pageIndex)
        snapshotFlow { pager.settledPage }.collect { page ->
            if (page != pageIndex) select(pilotTabs[page].first)
        }
    }
    val players = data.optJSONObject("players")
    val count = players?.optJSONArray("active").list().size + players?.optJSONArray("bench").list().size
    val chrome = LocalPilotChrome.current
    val externalModalOpen = LocalPilotModalOpen.current
    val density = LocalDensity.current.density
    val wideBridge = LocalConfiguration.current.screenWidthDp > 760
    val pageScroll = remember(wideBridge) { PilotPageScroll() }
    val nested = remember(pageScroll) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0f) return Offset.Zero
                val consumed = pageScroll.movePrefix(available.y)
                return Offset(0f, consumed)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                pageScroll.bodyOffset = (pageScroll.bodyOffset - consumed.y).coerceAtLeast(0f)
                val restored = if (available.y > 0f) {
                    pageScroll.bodyOffset = 0f
                    pageScroll.movePrefix(available.y)
                } else 0f
                return Offset(0f, restored)
            }
        }
    }
    val prefixDrag = rememberScrollableState { delta -> pageScroll.movePrefix(delta) }
    val risk = data.optJSONObject("risk")
    val overviewScroll = rememberLazyListState()
    val initialPeriod = Uri.parse(route).getQueryParameter("p") ?: "all"
    var period by remember(initialPeriod) { mutableStateOf(initialPeriod) }
    var latestSummary by remember { mutableStateOf<JSONObject?>(null) }
    var capsuleOpen by remember(section) { mutableStateOf(false) }
    val siteFeed = LocalSiteLiveFeed.current
    val still = LocalStill.current
    val recentCopy = siteFeed?.copy
    // 3.0.1: the summary is read in place. Keyed on every refresh it used to start empty on each live price event,
    // so the overview flashed its skeleton and the list jumped back to the top while being scrolled.
    val summary = rememberRepo(api, { it.autopilotSummary }, onSignedOut = onSignedOut) { it }
    LaunchedEffect(siteFeed, api.base, still) {
        if (still || siteFeed == null) return@LaunchedEffect
        var lastRefresh = 0L
        var lastPrices = 0L
        siteFeed.events.collect { event ->
            val now = android.os.SystemClock.elapsedRealtime()
            // А1: a price move only revalues the summary, at most every 5 s; the whole state (and with it the
            // journal and the bets) is read again only when something happened — a copy, a fill, money, a decision
            when (pilotLiveAction(event.kind, now - lastRefresh, now - lastPrices)) {
                PilotLive.Full -> {
                    lastRefresh = now; lastPrices = now
                    if (event.kind == "prices") refreshQuiet() else refresh()
                }
                PilotLive.Summary -> { lastPrices = now; summary.refresh() }
                PilotLive.None -> Unit
            }
        }
    }
    var summarySeen by remember { mutableStateOf(revision to summaryRefresh) }
    LaunchedEffect(revision, summaryRefresh) {
        if (summarySeen != (revision to summaryRefresh)) { summarySeen = revision to summaryRefresh; summary.refresh() }
    }
    LaunchedEffect(summary.data) { summary.data?.let { latestSummary = it } }
    val showCap = recentCopy != null || (!wideBridge && pageScroll.offset > 120 * density)
    LaunchedEffect(showCap) { if (!showCap) capsuleOpen = false }
    BackHandler(capsuleOpen) { capsuleOpen = false }
    val capsule = if (showCap) PilotCapsulePresentation(latestSummary.takeIf { section == "overview" }, period, account,
        capsuleOpen, recentCopy) else null
    fun jumpToTop() {
        capsuleOpen = false
        scope.launch {
            overviewScroll.scrollToItem(0)
            val hidden = pageScroll.hiddenPrefix
            animate(hidden, 0f, animationSpec = tween(if (still) 0 else 340, easing = siteEnter)) { value, _ ->
                pageScroll.hiddenPrefix = value.coerceAtMost(pageScroll.prefixHeight.toFloat())
            }
            pageScroll.bodyOffset = 0f
        }
    }
    DisposableEffect(chrome) {
        onDispose { chrome?.capsule = null }
    }
    SideEffect {
        chrome?.capsule = capsule
        chrome?.toggleCapsule = { capsuleOpen = !capsuleOpen }
        chrome?.scrollToTop = ::jumpToTop
    }
    SiteTourHost(SiteTour.Autopilot, !pause && money == null && !riskReset && !externalModalOpen) {
        val tourAnchors = LocalSiteTour.current
        SideEffect {
            tourAnchors?.scrollTo = { _ ->
                if (pageScroll.hiddenPrefix > 0f) {
                    val hidden = pageScroll.hiddenPrefix
                    animate(hidden, 0f, animationSpec = tween(340, easing = siteEnter)) { value, _ ->
                        pageScroll.hiddenPrefix = value.coerceAtMost(pageScroll.prefixHeight.toFloat())
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                if (chrome == null && capsule != null) AutopilotCapsule(capsule.summary, period, account, capsuleOpen,
                    capsule.copy, { capsuleOpen = !capsuleOpen }, ::jumpToTop)
                Column(Modifier.fillMaxWidth().clipToBounds().layout { child, constraints ->
                    val content = child.measure(constraints.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
                    pageScroll.measurePrefix(if (wideBridge) 160.dp.roundToPx() else content.height)
                    val offset = if (wideBridge) 0 else pageScroll.hiddenPrefix.roundToInt()
                    layout(content.width, (content.height - offset).coerceIn(0, constraints.maxHeight)) {
                        content.placeRelative(0, -offset)
                    }
                }.scrollable(prefixDrag, Orientation.Vertical)) {
                    Box(Modifier.fillMaxWidth().siteTourAnchor("bridge")) {
                        PilotHeader(data, null, sending, { setEnabled(it) }, { money = "in" }, { open("/ap/rules") },
                            enabledOverride = enabled, bridgeScrollDp = if (wideBridge) pageScroll.offset / density else null,
                            pause = { pause = true }, resumeAt = requestedResumeAt ?: data.optLong("resume_at"))
                    }
                    undo?.let { on -> PilotUndoNotice(on, undoSeconds, sending) { setEnabled(true) } }
                    Box(Modifier.fillMaxWidth().siteTourAnchor("tabs")) {
                        PilotTabs(pager.currentPage, count, swipeFraction = pager.currentPageOffsetFraction.takeIf { pager.isScrollInProgress }) {
                            select(pilotTabs[it].first)
                        }
                    }
                    if (risk != null && (risk.optBoolean("buy_paused") || risk.optBoolean("data_paused") ||
                            risk.optBoolean("drawdown_latched") || pilotTrialFull(data))) {
                        PilotRisk(data) { riskReset = true }
                    }
                }
                FloatingPanelLayout(Modifier.weight(1f), panel = {
                    if (!pause && money == null && !riskReset && !externalModalOpen) {
                        PilotToolbar(enabled, sending, { setEnabled(!enabled) }, { pause = true }, { open("/ap/rules") }, { money = "in" },
                            Modifier.padding(bottom = 6.dp))
                    }
                }) {
                    HorizontalPager(pager, userScrollEnabled = !wideBridge, modifier = Modifier.fillMaxSize().nestedScroll(nested)) { index ->
                      // А1/А4: the journal and the bets read again on things that happened, not on price moves
                      androidx.compose.runtime.CompositionLocalProvider(LocalPilotEvents provides events, LocalPilotSell provides sell) {
                        val page = pilotTabs[index].first
                        if (page == "overview") {
                            AutopilotBody(summary.data?.let { Pilot(it, data) }, summary.error, summary.busy,
                                ::refresh, open, includeHeader = false, initialPeriod = initialPeriod, api = api, signedOut = onSignedOut,
                                listState = overviewScroll, onPeriodChange = { period = it }, loadedAt = summary.loadedAt)
                        } else otherSection(page, data, ::refresh) { money = it }
                      }
                    }
                }
            }
            pauseMessage?.let { PilotPauseNotice(it, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalPanelInset.current + 66.dp)) }
        }
    }
    if (pause) PilotPauseSheet(sending, onClose = { pause = false }) { setEnabled(false, it, timed = true) }
    money?.let { mode -> PilotMoneySheet(api, account, sessionAccount, mode, { money = null }, ::refresh, onSignedOut) }
    if (riskReset) PilotRiskReset(api, null, { riskReset = false }, ::refresh, onSignedOut)
    selling?.let { row ->
        androidx.compose.runtime.key(row.optString("token")) {
            PortfolioSale(api, account.optInt("id"), row, { selling = null }, ::refresh, onSignedOut, open = open)
        }
    }
}

private class PilotPageScroll {
    var prefixHeight = 0
        private set
    var hiddenPrefix by mutableFloatStateOf(0f)
    var bodyOffset by mutableFloatStateOf(0f)
    val offset get() = hiddenPrefix + bodyOffset

    fun measurePrefix(height: Int) {
        prefixHeight = height
        if (hiddenPrefix > height) hiddenPrefix = height.toFloat()
    }

    fun movePrefix(delta: Float): Float {
        val previous = hiddenPrefix
        hiddenPrefix = (previous - delta).coerceIn(0f, prefixHeight.toFloat())
        return previous - hiddenPrefix
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PilotButton(
    label: String, modifier: Modifier = Modifier, icon: ImageVector? = null, glyph: String? = null, iconOnly: Boolean = false,
    primary: Boolean = false, enabled: Boolean = true, onHold: (() -> Unit)? = null, labelLines: Int = 1, onClick: () -> Unit,
) {
    val context = LocalContext.current
    // Lab 11 «5а»: a white tactile key (the primary one is the accent key) that sinks onto its lip when pressed
    val shape = RoundedCornerShape(12.dp)
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val sink by animateFloatAsState(if (pressed && enabled) 1f else 0f, tween(if (LocalStill.current) 0 else 90), label = "pilot key")
    // 2.6.3: a label that does not fit whole is not cut («Избранн») — the button keeps its icon and the label
    // becomes its spoken name; a button without an icon shows the label with an ellipsis
    var clipped by remember(label) { mutableStateOf(false) }
    val hideLabel = clipped && (icon != null || glyph != null)
    // the touch target includes the lip under the key, so the key keeps its full height for a finger
    Row(modifier.heightIn(min = 36.dp)
        .combinedClickable(interactionSource = press, indication = null, enabled = enabled, role = Role.Button, onClick = onClick,
            onLongClick = onHold?.let { action ->
                { context.siteHaptic(18); action() }
            })
        .padding(bottom = 3.dp)
        .nbKeyFace(shape, if (primary && enabled) Nb.brand else null, sink)
        .padding(horizontal = if (iconOnly) 10.dp else 12.dp),
        horizontalArrangement = if (hideLabel || iconOnly) Arrangement.Center else Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val color = if (!enabled) Nb.muted else if (primary) Color.White else Nb.text
        val spoken = if (iconOnly || hideLabel) label else null
        icon?.let { Icon(it, spoken, Modifier.size(15.dp), color) }
        glyph?.let { Text(it, color = color, fontSize = 15.sp, modifier = if (spoken != null && icon == null) Modifier.semantics { contentDescription = spoken } else Modifier) }
        if (!iconOnly) Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = labelLines,
            softWrap = labelLines > 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = if (hideLabel) Modifier.width(0.dp) else Modifier,
            onTextLayout = { if (!clipped && (it.hasVisualOverflow || (it.lineCount > 0 && it.isLineEllipsized(it.lineCount - 1)))) clipped = true })
    }
}

@Composable
internal fun PilotTabs(selected: Int, count: Int, swipeFraction: Float? = null, select: (Int) -> Unit) {
    // Lab 11 «3б»: folder ears; the page under them is the chosen section
    val icons = listOf(Ic.Helm, Ic.Trend, Ic.People, Ic.Clock, Ic.Sliders)
    NbFolderTabs(pilotTabs.map { it.second }, selected, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
        previewIndex = swipeFraction?.let { selected + it },
        leading = { i, on -> Icon(icons[i], null, Modifier.size(15.dp), if (on) Nb.brand else Nb.muted) },
        trailing = { i, on ->
            if (i == 2) Box(Modifier.clip(CircleShape).background(if (on) Nb.brandSoft else Color(0x267048E0))
                .padding(horizontal = 7.dp, vertical = 2.dp)) {
                Text(count.toString(), color = Nb.text2, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
            }
        }, select = select)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PilotHeader(
    state: JSONObject, summary: JSONObject?, switching: Boolean, toggle: (Boolean) -> Unit, money: () -> Unit, rules: () -> Unit,
    enabledOverride: Boolean = state.optBoolean("enabled"), compact: Boolean = false, pause: (() -> Unit)? = null,
    resumeAt: Long = state.optLong("resume_at"), holdPreview: Boolean = false, bridgeScrollDp: Float? = null,
) {
    val shrink = if (compact) 1f else ((bridgeScrollDp ?: 0f) / 160f).coerceIn(0f, 1f)
    val statusAlpha = if (compact) 0f else (1f - ((bridgeScrollDp ?: 0f) - 40f) / 100f).coerceIn(0f, 1f)
    val count = state.optJSONObject("players")?.optJSONArray("active").list().size
    val waiting = state.optJSONObject("risk")?.optBoolean("buy_paused") == true
    val status = when {
        !enabledOverride -> if (resumeAt > 0) "Пауза до ${pilotDate(resumeAt, "EEE HH:mm")} · включится сам" else "Выключен · новые копии не делаются"
        waiting -> "Покупки на паузе · сопровождает открытые"
        else -> "Включён · $count ${pilotPlural(count, "игрок", "игрока", "игроков")}"
    }
    val shape = RoundedCornerShape(22.dp)
    val still = LocalStill.current
    var held by remember { mutableStateOf(false) }
    val pressed = held || holdPreview
    val pressScale by animateFloatAsState(if (pressed) .95f else 1f, tween(if (still) 0 else 500, easing = siteEnter), label = "switch hold")
    val knobWidth by animateDpAsState(if (pressed) 24.dp else 19.dp, tween(if (still) 0 else 210), label = "switch knob width")
    val knob by animateDpAsState(if (!enabledOverride) 3.dp else if (pressed) 15.dp else 20.dp,
        tween(if (still) 0 else 500, easing = siteEnter), label = "autopilot switch")
    val beam = if (enabledOverride) {
        val rotation = if (still) null else rememberInfiniteTransition(label = "autopilot beam").animateFloat(
            0f, 360f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "autopilot beam angle")
        Modifier.drawWithCache {
            val center = Offset(size.width / 2f, size.height / 2f)
            val shader = android.graphics.SweepGradient(center.x, center.y,
                intArrayOf(Color.Transparent.toArgb(), Color.Transparent.toArgb(), Nb.brand.toArgb(), Nb.brand2.toArgb(),
                    Nb.brand3.toArgb(), Color.Transparent.toArgb()), floatArrayOf(0f, .68f, .8f, .88f, .94f, 1f))
            val matrix = android.graphics.Matrix()
            val brush = ShaderBrush(shader)
            val thickness = 1.5.dp.toPx()
            onDrawWithContent {
                drawContent()
                matrix.setRotate((rotation?.value ?: 7f) - 45f, center.x, center.y)
                shader.setLocalMatrix(matrix)
                drawRoundRect(brush, Offset(thickness / 2, thickness / 2),
                    Size(size.width - thickness, size.height - thickness), CornerRadius(22.dp.toPx()), style = Stroke(thickness))
            }
        }
    } else Modifier
    // Lab 11 «9а»: the pult — a dark tile with the state, capital and a big switch
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 16.dp)
        .nbTile(shape, hero = true).then(beam)
        .animateContentSize(tween(if (still) 0 else 340, easing = siteEnter))
        .padding(horizontal = 14.dp, vertical = (if (bridgeScrollDp != null) 12f - 4f * shrink else 15f - 7f * shrink).dp)) {
        // 2.6.3: the name is never cut — when it and the three controls do not fit one row, the controls go to the
        // second row next to «Капитал» (360 dp phones, large system font)
        val titleWidth = with(LocalDensity.current) {
            rememberTextMeasurer().measure("Автопилот", androidx.compose.ui.text.TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold)).size.width.toDp()
        }
        val pilotControls = @Composable {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val switchShape = RoundedCornerShape(10.dp)
                Box(Modifier.size(68.dp, 44.dp).siteTourAnchor("switch").graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                    .clip(switchShape)
                    .holdToAction(!switching, Role.Switch, if (enabledOverride) "Работает" else "Выключен", { held = it },
                        { toggle(!enabledOverride) }, pause.takeIf { enabledOverride })
                    .semantics { toggleableState = if (enabledOverride) ToggleableState.On else ToggleableState.Off },
                    contentAlignment = Alignment.Center) {
                    if (enabledOverride) Box(Modifier.size(60.dp, 36.dp).clip(CircleShape).background(Nb.heroGreen.copy(alpha = .18f)))
                    Box(Modifier.size(54.dp, 32.dp).clip(CircleShape)
                        .then(if (enabledOverride) Modifier.background(Nb.heroGreen) else Modifier.background(Color(0x33FFFFFF))),
                        contentAlignment = Alignment.CenterStart) {
                        Box(Modifier.offset(x = knob * 1.25f).size(knobWidth * 1.3f, 25.dp).clip(CircleShape).background(Color.White))
                    }
                }
                PilotHeaderButton("Деньги автопилота: пополнить или вывести", Ic.Wallet, 38.dp, money)
                PilotHeaderButton("Настроить", Ic.Sliders, 40.dp, rules)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
        val inline = maxWidth >= titleWidth + 52.dp + 12.dp + 172.dp
        Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(if (bridgeScrollDp != null) (48f * (1f - .28f * shrink)).dp else if (compact) 30.dp else 40.dp).clip(RoundedCornerShape(13.dp)).background(Nb.grad),
                contentAlignment = Alignment.Center) { Icon(Ic.Helm, null, Modifier.size(22.dp), Color.White) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Автопилот", color = Nb.heroText, fontSize = if (bridgeScrollDp != null) (20f - 2f * shrink).sp else 18.sp, lineHeight = if (bridgeScrollDp != null) (26f - 4f * shrink).sp else 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (statusAlpha > 0f) Row(Modifier.graphicsLayer { alpha = statusAlpha }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (!enabledOverride) Color(0xFF9C95A7) else if (waiting) PilotGold else Nb.green))
                    Text(status, color = Nb.heroMuted, fontSize = 11.5.sp, lineHeight = 17.sp, letterSpacing = 0.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (inline) pilotControls()
        }
        Row(Modifier.fillMaxWidth().padding(start = if (compact) 42.dp else 52.dp, top = if (compact) 4.dp else 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Капитал", Modifier.alignByBaseline(), color = Nb.heroMuted, fontSize = 11.5.sp)
            val total = state.optJSONObject("account")?.amount("total") ?: summary?.amount("equity") ?: "—"
            Box(Modifier.alignByBaseline()) { RollText(total, color = Nb.heroText,
                style = androidx.compose.ui.text.TextStyle(fontFamily = Display, fontSize = if (compact) 17.sp else 22.sp, fontWeight = FontWeight.Bold)) }
        }
        if (!inline) Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) { pilotControls() }
        }
        }
    }
}

@Composable
private fun PilotHeaderButton(label: String, icon: ImageVector, width: Dp, click: () -> Unit) {
    Box(Modifier.size(width, 44.dp).padding(bottom = 3.dp).nbKeyFace(RoundedCornerShape(12.dp), edge = 3.dp)
        .clickable(role = Role.Button, onClick = click),
        contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(15.dp), Nb.text)
    }
}

@Composable
internal fun PilotRisk(state: JSONObject, reset: () -> Unit) {
    val risk = state.optJSONObject("risk") ?: return
    val trial = risk.optJSONObject("trial") ?: JSONObject()
    val waiting = risk.optBoolean("data_paused") && !risk.optBoolean("drawdown_latched")
    val paused = risk.optBoolean("buy_paused")
    val updated = risk.optDouble("updated", 0.0) > 0
    val limit = risk.optDouble("limit_pct").takeIf(Double::isFinite)
    val drawdown = if (updated && !risk.optBoolean("data_paused")) risk.optDouble("drawdown_pct").takeIf(Double::isFinite) else null
    val limitLabel = limit?.roundToInt()?.let { "$it%" } ?: "—"
    val shape = RoundedCornerShape(13.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 10.dp).clip(shape)
        .background(if (paused) Color(0x1AB85333) else Color(0x0E1C1726))
        .border(1.dp, if (paused) Color(0x66CD4B1D) else Color(0x3B3C9CAE), shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(if (paused) Ic.Pause else Ic.Shield, null, Modifier.padding(top = 2.dp).size(18.dp),
                tint = if (paused) Color(0xFFA15617) else Color(0xFF2C7B8C))
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(when {
                    waiting -> "Новые покупки ждут котировки"
                    paused -> "Новые покупки остановлены"
                    updated -> "Контроль риска включён"
                    else -> "Ожидается первая оценка риска"
                }, color = Nb.text, fontSize = 13.sp, lineHeight = 19.5.sp, fontWeight = FontWeight.Bold)
                Text(when {
                    waiting -> "Нужна свежая оценка открытых позиций. После обновления котировок риск проверится автоматически; сбрасывать базу не нужно."
                    paused -> risk.optString("reason").ifBlank { "Достигнут предел просадки" } + ". Открытые позиции сопровождаются; их убытки могут увеличить просадку."
                    else -> "При просадке $limitLabel новые покупки останавливаются. Открытые позиции сопровождаются и могут увеличить просадку."
                }, color = Color(0xFF5F5676), fontSize = 11.sp, lineHeight = 16.5.sp)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PilotRiskRing("Просадка", (drawdown?.let { "${Fmt.shares((it * 10).roundToInt() / 10.0)}%" } ?: "—") + " из $limitLabel",
                limit?.takeIf { it > 0 }?.let { drawdown?.div(it) })
            val budget = trial.optDouble("budget")
            PilotRiskRing("Испытание", trial.amount("used") + " из " + trial.amount("budget"),
                trial.optDouble("used").takeIf { it.isFinite() && budget > 0 }?.div(budget))
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Максимум с поправкой на переводы", color = Color(0xFF5F5676), fontSize = 11.sp, lineHeight = 15.sp)
            Text(if (updated && risk.optBoolean("initialized", true)) risk.amount("high_water") else "—", color = Nb.text,
                fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
        }
        if (risk.optBoolean("drawdown_latched") && !risk.optBoolean("data_paused")) {
            NbSheetButton("Пересмотреть базу риска", Modifier.fillMaxWidth(), primary = false, onClick = reset)
        }
    }
}

@Composable
private fun PilotRiskRing(label: String, value: String, ratio: Double?) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            val share = ratio?.coerceIn(0.0, 1.0)
            val arc by animateFloatAsState((360 * (share ?: 0.0)).toFloat(), tween(if (LocalStill.current) 0 else 900, easing = siteEnter), label = "risk ring")
            val color = when { share == null || share < .6 -> Nb.green; share < .85 -> PilotGold; else -> Nb.red }
            Canvas(Modifier.size(56.dp)) {
                val stroke = Stroke(6.dp.toPx(), cap = StrokeCap.Round)
                val pad = Offset(stroke.width / 2, stroke.width / 2)
                val bounds = Size(size.width - stroke.width, size.height - stroke.width)
                drawArc(Color(0x121C1726), -90f, 360f, false, pad, bounds, style = stroke)
                if (arc > 0f) drawArc(color, -90f, arc, false, pad, bounds, style = stroke)
            }
            Text(share?.let { "${(it * 100).roundToInt()}%" } ?: "—", color = Nb.text, fontSize = 12.5.sp,
                lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = Nb.text2, fontSize = 13.sp, lineHeight = 19.5.sp)
            Text(value, color = Nb.text, fontSize = 13.sp, lineHeight = 19.5.sp, fontWeight = FontWeight.Bold)
            Text(if (ratio == null) "ждём оценку" else "использовано от предела", color = Nb.muted, fontSize = 11.5.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
internal fun PilotRiskReset(api: Api, wallet: String?, onClose: () -> Unit, onDone: () -> Unit, signedOut: () -> Unit) {
    val ctx = LocalContext.current
    val board = LocalUndo.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val message = if (wallet == null)
        "Текущий капитал станет новой базой отсчёта просадки. Это снимет общую паузу новых покупок. Прошлый убыток и история операций сохранятся; лимит просадки начнёт действовать от новой базы."
    else "Новый отсчёт результата начнётся от текущей точки; базовая доля будет пересчитана. Прежний убыток и история копий сохранятся. Другие лимиты и общая пауза автопилота продолжают действовать."
    NbConfirmSheet("Начать отсчёт риска заново?", message, onClose, "Принять новую базу", danger = true, enabled = !busy) {
        if (busy) return@NbConfirmSheet
        busy = true
        scope.launch {
            try {
                postPilotRiskReset(wallet, api::post)
                board.tell(ctx, "Новая база риска сохранена. Следующие покупки проверяются по действующим ограничениям.")
                onClose()
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                board.tell(ctx, e.message ?: "Не удалось сохранить новую базу риска", error = true)
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun PilotPauseSheet(busy: Boolean, onClose: () -> Unit, pause: (Double) -> Unit) {
    val hours = remember {
        val now = System.currentTimeMillis()
        val morning = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1)
        }
        (morning.timeInMillis - now) / 3600000.0
    }
    NbSheet("Пауза автопилота", onClose, canDismiss = { !busy }) {
        Text("Новые копии не делаются, открытые ставки сопровождаются. По сроку автопилот включится сам.",
            color = Nb.muted, fontSize = 14.sp, lineHeight = 21.sp, letterSpacing = 0.sp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf(1.0 to "На час", 4.0 to "На 4 часа", hours to "До утра (09:00)", 24.0 to "На сутки", 0.0 to "Пока не включу").forEach { (h, label) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !busy, role = Role.Button) { pause(h) }.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (h == 0.0) Ic.Pause else Ic.Clock, null, Modifier.size(15.dp), Nb.text)
                    Text(label, Modifier.weight(1f), color = Nb.text, fontSize = 14.sp, lineHeight = 21.sp)
                    Icon(Ic.Next, null, Modifier.size(13.dp), Nb.muted)
                }
            }
        }
    }
}

internal enum class PilotLive { Full, Summary, None }

/** Grows on every live event that is not a price move and on every refresh after an action. */
internal val LocalPilotEvents = androidx.compose.runtime.compositionLocalOf { 0 }

/** А1: what a live event asks of the autopilot page, given the time since the last full read and the last price read. */
internal fun pilotLiveAction(kind: String, sinceFull: Long, sincePrices: Long): PilotLive = when (kind) {
    "copy" -> PilotLive.Full
    "fill", "account", "autopilot", "resync" -> if (sinceFull >= 1200) PilotLive.Full else PilotLive.None
    // the capital in the header comes with the whole state: it follows prices too, but only every 30 s
    "prices" -> if (sinceFull >= 30000) PilotLive.Full else if (sincePrices >= 5000) PilotLive.Summary else PilotLive.None
    else -> PilotLive.None
}

internal val PilotGold = Color(0xFFA17517)
internal val pilotLocale = Locale.forLanguageTag("ru-RU")
internal fun pilotDate(seconds: Long, pattern: String) = SimpleDateFormat(pattern, pilotLocale).format(Date(seconds * 1000))
internal fun pilotPlural(n: Int, one: String, few: String, many: String): String = when {
    n % 10 == 1 && n % 100 != 11 -> one
    n % 10 in 2..4 && n % 100 !in 12..14 -> few
    else -> many
}

internal fun pilotTrialFull(state: JSONObject): Boolean {
    val trial = state.optJSONObject("risk")?.optJSONObject("trial") ?: return false
    val remaining = trial.optDouble("remaining")
    if (!remaining.isFinite()) return false
    val minimum = trial.optDouble("minimum_copy", 1.0)
    val headroom = trial.optDouble("pct", 0.0)
    return floor((remaining / (1 + headroom / 100)).coerceAtLeast(0.0) * 100 + 1e-7) / 100 < minimum
}
