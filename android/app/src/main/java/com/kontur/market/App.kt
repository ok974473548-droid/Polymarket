package com.kontur.market

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import org.json.JSONObject
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

enum class Stage { CHECKING, OFFLINE, LOGIN, SERVER, MAIN }

/** Everything the app frame keeps: who is signed in, the lock, the open tab and a site page opened over the tabs. */
class AppState {
    var stage by mutableStateOf(Stage.CHECKING)
    var setup by mutableStateOf(false)
    var admin by mutableStateOf(false)
    var account by mutableStateOf<JSONObject?>(null)
    var unread by mutableStateOf(0)
    var user by mutableStateOf("")
    var offline by mutableStateOf("")
    var locked by mutableStateOf(false)
    var overlay by mutableStateOf<String?>(null)

    fun replacePage(current: String, next: String) {
        // An outgoing screen can still receive a response during the crossfade.
        if ((overlay ?: "/") == current) overlay = next
    }
}

/**
 * [lastUser] — who was signed in on this server last time: 3.16, with no answer from the server the app opens for them
 * with the copies kept on the phone (the money of the last minutes, marked «Не обновилось»), instead of a dead end.
 * [remember] keeps the person who signed in now.
 */
internal suspend fun checkStartupSession(st: AppState, lastUser: String? = null, remember: (String?) -> Unit = {},
    load: suspend () -> JSONObject) {
    if (st.stage != Stage.CHECKING) return
    val session = try {
        load()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        if (st.stage == Stage.CHECKING) {
            st.offline = e.message ?: "Нет связи"
            if (e !is SignedOut && !lastUser.isNullOrBlank()) {
                st.user = lastUser
                st.stage = Stage.MAIN
            } else st.stage = Stage.OFFLINE
        }
        return
    }
    currentCoroutineContext().ensureActive()
    // The server shortcut can change the stage before Compose disposes the checking screen.
    if (st.stage != Stage.CHECKING) return
    val user = session.optJSONObject("user")
    st.account = session.optJSONObject("account")
    st.unread = session.optInt("unread")
    st.setup = user == null && session.optBoolean("setup")
    remember(user?.optString("username")?.takeIf(String::isNotBlank))
    if (user == null) {
        st.stage = Stage.LOGIN
    } else {
        st.user = user.optString("username")
        st.admin = sessionAdmin(user)
        st.stage = Stage.MAIN
    }
}

/** 3.19: the server sent «is_admin» as 1 before 1.50 — optBoolean(1) is false, so the admin lost «Пользователи». */
internal fun sessionAdmin(user: JSONObject): Boolean =
    user.optBoolean("is_admin") || user.optInt("is_admin", 0) == 1

/** Native navigation, session and device lock. */
@Composable
fun NebulaApp(activity: FragmentActivity, st: AppState) {
    val api = remember(activity) { DisplayPrefs.load(activity); SettingsDensity.load(activity); Api(activity) }
    val sessionCommands = remember(api) { SiteSessionCommands(api) }
    val check = { st.stage = Stage.CHECKING }
    val forgetScope = rememberCoroutineScope()
    val signedOut: () -> Unit = {
        // 3.16: the money of the person who left does not stay on the phone
        if (st.user.isNotEmpty()) forgetScope.launch { Repos.forget() }
        Prefs.setLastUser(activity, null)
        st.user = ""
        st.admin = false
        st.unread = 0
        st.account = null
        st.stage = Stage.LOGIN
    }

    NebulaTheme {
        EventLinkPreviewHost(api) {
            NbTooltipHost(remember { NbTooltipState() }, Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().background(Nb.bg)) {
                    SiteSky(st.account?.portfolioValue("day_change"), Modifier.matchParentSize())
                    when {
                        st.stage == Stage.MAIN && st.locked -> LockedSessionScreen(
                            sessionCommands, { ok, fail -> Lock.request(activity, "Nebula", ok, fail) },
                            onUnlocked = { st.locked = false },
                            onPassword = {
                                Prefs.setLock(activity, false)
                                st.overlay = null
                                st.locked = false
                                signedOut()
                            },
                        )
                        st.stage == Stage.CHECKING -> {
                            LaunchedEffect(api, st) {
                                checkStartupSession(st, Prefs.lastUser(activity), {
                                    Prefs.setLastUser(activity, it)
                                    // 3.18: signed in — the «войдите снова» note goes, the widget shows this person
                                    if (it != null) NotifyWorker.signedIn(activity)
                                    Thread { CapitalWidget.refresh(activity) }.start()
                                }) { api.obj("/api/session") }
                            }
                            CheckingScreen { st.stage = Stage.SERVER }
                        }
                        st.stage == Stage.OFFLINE -> OfflineScreen(st.offline, check, changeServer = { st.stage = Stage.SERVER })
                        st.stage == Stage.LOGIN && st.setup -> InitialAccountScreen(api) {
                            st.overlay = null
                            check()
                        }
                        st.stage == Stage.LOGIN -> GuestRoutes(api, st, signedIn = check)
                        st.stage == Stage.SERVER -> LoginScreen(api, onSignedIn = check, editAddress = true, onCancel = check)
                        else -> {
                            val undoScope = rememberCoroutineScope()
                            val undoBoard = remember(api.base) { UndoBoard(undoScope) }
                            CompositionLocalProvider(LocalUndo provides undoBoard, LocalRepos provides remember(api.base, st.user) { Repos.session(api.base, st.user) }) { HowCountedHost {
                                SignedInRoutes(api, st, sessionCommands, signedOut) { open ->
                                    NativeSettingsScreen(activity, api, signedOut, st.admin, open,
                                        changeServer = { st.overlay = null; st.stage = Stage.SERVER })
                                } }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp).background(Nb.bg2), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Ic.Back, "Назад", tint = Nb.text) }
        Text(title, color = Nb.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@Composable
internal fun SignedInRoutes(
    api: Api, st: AppState, sessionCommands: SiteSessionCommands, signedOut: () -> Unit,
    settings: @Composable ((String) -> Unit) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var palette by rememberSaveable { mutableStateOf(false) }
    var paletteText by rememberSaveable { mutableStateOf("") }
    var accountMenu by rememberSaveable { mutableStateOf(false) }
    var bell by rememberSaveable { mutableStateOf(false) }
    val searchSession = rememberSearchSession()
    val shellCapsule = remember { SitePageCapsuleState() }
    val marketPins = remember(api.base, st.user) { SitePinCache() }
    var portfolioRoute by rememberSaveable { mutableStateOf("/portfolio") }
    var portfolioHeader by remember { mutableStateOf<String?>(null) }
    var portfolioTop by rememberSaveable { mutableStateOf(0) }
    var portfolioVisit by rememberSaveable { mutableStateOf(0) }
    val portfolioState = rememberSaveableStateHolder()
    var pilotRoute by rememberSaveable { mutableStateOf("/autopilot") }
    var pilotRevision by remember { mutableStateOf(0) }
    var pilotSnapshot by remember { mutableStateOf<JSONObject?>(null) }
    val pilotChrome = remember { PilotChrome() }
    val pilotSheet = st.overlay?.takeIf { it.substringBefore('?') == "/ap/rules" || it.startsWith("/ap/player/") }
    val pageOverlay = st.overlay.takeUnless { it == pilotSheet }
    var homeTraders by rememberSaveable { mutableStateOf(false) }
    var homeTop by rememberSaveable { mutableStateOf(0) }
    var marketsTop by rememberSaveable { mutableStateOf(0) }
    var marketsRoute by rememberSaveable { mutableStateOf("/markets") }
    var tradersRoute by rememberSaveable { mutableStateOf("/traders") }
    val pilotModalOpen = pilotSheet != null || menu || accountMenu || palette || bell
    val overlayPath = pageOverlay?.substringBefore('?')
    val onAutopilot = tab == Tab.AUTOPILOT && overlayPath == null
    val dockSection = if (overlayPath != null) siteDockSection(overlayPath) else tab
    // 3.18: the app's log notes on which screen a slowdown or a crash happened
    SideEffect { Health.screen = pageOverlay ?: tab.name.lowercase() }
    val pilotCapsule = pilotChrome.capsule.takeIf { tab == Tab.AUTOPILOT && pageOverlay == null }
    val portfolioCapsule = portfolioHeader.takeIf { tab == Tab.PORTFOLIO && pageOverlay == null }
    val refreshes = remember(api) { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    val repos = remember(api.base, st.user) { Repos.session(api.base, st.user) }
    fun refreshAccount() { refreshes.tryEmit(Unit); repos.moneyChanged() }
    val siteFeed = rememberSiteLiveFeed(api, ::refreshAccount)
    val pulse = if (onAutopilot) null else siteFeed.copy?.let(::siteCopyMessage)
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val board = LocalUndo.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // 3.17: money actions whose screen was closed tell their outcome here; one left on the way when the app was closed
    // is checked once at the start
    LaunchedEffect(api.base, st.user) {
        launch {
            try {
                MoneySend.recover(api.base + "|" + st.user, api::get).forEach { board.tell(ctx, it); delay(UNDO_MILLIS) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
        }
        MoneySend.late.collect { text ->
            board.tell(ctx, text, error = text.startsWith("Связь") || text.contains(" не "))
            refreshAccount()
        }
    }
    LaunchedEffect(api, st.user, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val periodic = flow { while (true) { delay(30_000); emit(Unit) } }
            merge(periodic, refreshes).conflate().collect {
                try {
                    val session = api.obj("/api/session")
                    if (session.optJSONObject("user") == null) signedOut()
                    else {
                        st.account = session.optJSONObject("account")
                        st.unread = session.optInt("unread")
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: SignedOut) { signedOut() }
                catch (_: ApiError) { /* Keep the last known balance through a transient outage. */ }
            }
        }
    }
    var trail by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    fun back() {
        st.overlay = trail.lastOrNull()
        trail = ArrayList(trail.dropLast(1))
    }
    val open: (String) -> Unit = { route ->
        if (st.overlay != null && route != st.overlay) trail = ArrayList(trail + st.overlay!!)
        st.overlay = route
    }
    val headerOpen: (String) -> Unit = { path ->
        when (path) {
            "/search" -> palette = true
            "/notify", "/notifications" -> bell = true
            else -> open(path)
        }
    }
    SiteKeyHost(enabled = !pilotModalOpen, openSearch = { palette = true }, open = open)
    fun logout() {
        scope.launch {
            try {
                if (!sessionCommands.logout()) return@launch
                st.overlay = null
                signedOut()
            }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: SignedOut) { signedOut() }
            catch (e: Exception) { board.tell(ctx, e.message ?: "Не удалось выйти", error = true) }
        }
    }
    LaunchedEffect(st.overlay) {
        val key = st.overlay ?: return@LaunchedEffect
        val path = key.substringBefore('?')
        if (path in Tab.entries.map { it.path }) trail = arrayListOf()
        when {
            path == "/autopilot" || path in setOf("/ap/team", "/ap/journal", "/ap/bets") -> {
                val alias = if (path.startsWith("/ap/")) path.substringAfterLast('/') else android.net.Uri.parse(key).getQueryParameter("tab")
                val section = when (alias) {
                    "roster", "bench", "candidates" -> "team"
                    "log", "decisions" -> "journal"
                    "trades", "activity" -> "bets"
                    else -> alias?.takeIf { name -> pilotTabs.any { it.first == name } } ?: "overview"
                }
                val source = android.net.Uri.parse(key)
                val uri = android.net.Uri.parse("/autopilot").buildUpon().appendQueryParameter("tab", section)
                for (param in source.queryParameterNames - "tab") uri.appendQueryParameter(param, source.getQueryParameter(param))
                if (alias in setOf("bench", "candidates", "activity", "decisions") && "view" !in source.queryParameterNames) uri.appendQueryParameter("view", alias)
                pilotRoute = uri.toString()
                tab = Tab.AUTOPILOT
                st.overlay = null
            }
            path == "/portfolio" -> {
                portfolioState.removeState(portfolioVisit)
                portfolioVisit++
                portfolioRoute = key
                tab = Tab.PORTFOLIO
                st.overlay = null
            }
            path == "/" -> { tab = Tab.HOME; homeTraders = android.net.Uri.parse(key).getQueryParameter("show") == "traders"; st.overlay = null }
            path == "/settings" -> st.overlay = "/app-settings"
            path == "/markets" -> { marketsRoute = key; tab = Tab.MARKETS; st.overlay = null }
            path == "/traders" -> { tradersRoute = key; tab = Tab.TRADERS; st.overlay = null }
            path == "/copy" -> st.overlay = "/copy-trading" + key.removePrefix("/copy")
            path == "/copy-trading/new" -> Unit
            path == "/notifications" -> st.overlay = "/notify"
        }
    }

    // И10: predictive back — the page shrinks after the finger and goes back only when the gesture is released
    val backPeek = rememberPredictiveBack(enabled = st.overlay != null || tab != Tab.HOME) {
        if (st.overlay != null) back() else tab = Tab.HOME
    }

    // 3.1: a tap on a market or a trader inside a section opens a sheet over it (Lab 12, Peek.kt).
    PeekHost(api, open, signedOut) { go ->
    val peekHeader: (String) -> Unit = { path -> if (peekTarget(path) != null) go(path) else headerOpen(path) }
    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            if (pageOverlay == null) {
                Box(Modifier.fillMaxWidth().background(Nb.bg).statusBarsPadding()) {
                    PilotSiteTop(st.user, pilotCapsule != null || portfolioCapsule != null || shellCapsule.request != null || pulse != null, { open("/") }, { palette = true }, { bell = true }, { accountMenu = true }, unread = st.unread)
                }
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
    ) { pad ->
        // И8: the running-now capsule above the dock; Н11: hold «Портфель» to feel today's result
        val daySumFeel = rememberDaySumFeel(api, signedOut)
        SiteDockHost(dockSection, {
            // 3.12 (Г6): «Главная» pressed while already on it scrolls back to the top
            if (it == Tab.HOME && tab == Tab.HOME && st.overlay == null) homeTop++
            // 3.14 (Р17): the same for «Рынки»
            if (it == Tab.MARKETS && tab == Tab.MARKETS && st.overlay == null) marketsTop++
            tab = it; st.overlay = null; trail = arrayListOf()
        }, { menu = true },
            modifier = Modifier.padding(pad).consumeWindowInsets(pad),
            accessory = { DockCapsule(api, open, signedOut) },
            hold = { if (it == Tab.PORTFOLIO) daySumFeel() }) {
            Box(Modifier.fillMaxSize().backPeek(backPeek)) {
            MarketPageTransition(pageOverlay ?: "tab:" + tab.name) { key ->
                CompositionLocalProvider(LocalSitePageCapsule provides shellCapsule, LocalSitePinCache provides marketPins,
                    LocalSiteLiveFeed provides siteFeed, LocalSearchPalette provides { text: String -> paletteText = text; palette = true }) {
                if (!key.startsWith("tab:")) {
                    Column(Modifier.fillMaxSize()) {
                        val path = key.substringBefore('?')
                        val replace: (String) -> Unit = { next -> st.replacePage(key, next) }
                        val uri = android.net.Uri.parse(key)
                        val heading = when {
                            path.startsWith("/traders/") -> "Трейдер"
                            path.startsWith("/copy") -> "Копирование"
                            path.startsWith("/tags") -> "Теги"
                            path.startsWith("/ap/") -> "Автопилот"
                            path == "/app-settings" -> "Настройки"
                            path == "/search" -> "Поиск"
                            path == "/watchlist" -> "Избранное"
                            path == "/analytics" -> "Аналитика"
                            path == "/calendar" -> "Календарь"
                            path == "/arbitrage" -> "Вилки"
                            path == "/wallets" -> "Мои кошельки"
                            path == "/notify" -> "Уведомления"
                            path == "/admin" -> "Пользователи"
                            path == "/api" -> "API"
                            path.startsWith("/event/") -> "Событие"
                            else -> "Nebula"
                        }
                        if (path !in setOf("/api", "/admin", "/join") && !path.startsWith("/event/") && !path.startsWith("/traders/")) TopBar(heading, ::back)
                        if (path == "/api") ApiGuide(api, st.user, headerOpen, { accountMenu = true })
                        else if (path == "/admin") {
                            if (st.admin) AdminScreen(api, signedOut, st.user, headerOpen, { accountMenu = true })
                            else PeopleAccess(st.user, headerOpen, { accountMenu = true })
                        }
                        else if (path == "/join") PeopleAccess(st.user, headerOpen, { accountMenu = true }, join = true)
                        else if (path == "/copy-trading/new") CopyWizardScreen(api, uri, signedOut, open)
                        else if (path == "/copy-trading") CopyProfileScreen(api,
                            uri.getQueryParameter("profile")?.toIntOrNull() ?: 0, signedOut, go, route = key,
                            mainCash = st.account?.optDouble("cash", 0.0) ?: 0.0, onAccountChanged = ::refreshAccount)
                        else if (path == "/tags") Box(Modifier.weight(1f)) {
                            BrowseTagsScreen(api, key, replace, open, signedOut)
                        }
                        else if (path.startsWith("/tags/")) Box(Modifier.weight(1f)) {
                            BrowseMarketsScreen(api, key, replace, go, signedOut)
                        }
                        else if (path == "/app-settings") Box(Modifier.weight(1f)) {
                            settings(open)
                        }
                        else if (key.substringBefore('?') == "/search") Box(Modifier.weight(1f)) { SearchScreen(api, signedOut, go, key, replace = replace, session = searchSession) }
                        else if (path == "/watchlist") Box(Modifier.weight(1f)) { WatchlistScreen(api, signedOut, go, key, replace) }
                        // 3.20: разделы аналитики сайта 1.51
                        else if (path == "/analytics") Box(Modifier.weight(1f)) { AnalyticsScreen(api, signedOut, go) }
                        else if (path == "/calendar") Box(Modifier.weight(1f)) { CalendarScreen(api, key, replace, signedOut, go) }
                        else if (path == "/arbitrage") Box(Modifier.weight(1f)) { ArbitrageScreen(api, key, replace, signedOut, go) }
                        else if (path == "/wallets") Box(Modifier.weight(1f)) { WalletsScreen(api, signedOut, go) }
                        else if (key == "/notify") Box(Modifier.weight(1f)) { NotificationsScreen(api, signedOut, open, fullScreen = true) { st.unread = 0 } }
                        else if (key.startsWith("/traders/")) Box(Modifier.weight(1f)) { TraderScreen(api, key, st.user, false, signedOut, peekHeader, { accountMenu = true }) }
                        else if (path.startsWith("/event/")) Box(Modifier.weight(1f)) { EventScreen(api, key, signedOut, peekHeader, username = st.user, menu = { accountMenu = true }) }
                        else if (path !in Tab.entries.map { it.path } && path !in setOf("/settings", "/notifications", "/copy-trading"))
                            Empty("Раздел по этой ссылке не найден.")
                    }
                } else when (Tab.valueOf(key.removePrefix("tab:"))) {
                    Tab.PORTFOLIO -> portfolioState.SaveableStateProvider(portfolioVisit) {
                        PortfolioScreen(api, signedOut, go, portfolioRoute,
                            onHeaderAmount = { portfolioHeader = it }, scrollToTopSignal = portfolioTop)
                    }
                    Tab.AUTOPILOT -> CompositionLocalProvider(LocalPilotChrome provides pilotChrome, LocalPilotModalOpen provides pilotModalOpen) {
                        PilotSections(api, pilotRoute, { pilotRoute = it }, go, signedOut, st.account, pilotRevision) { pilotSnapshot = it }
                    }
                    Tab.MARKETS -> BrowseMarketsScreen(api, marketsRoute, { marketsRoute = it }, go, signedOut,
                        scrollToTopSignal = marketsTop)
                    Tab.TRADERS -> TradersScreen(api, signedOut, go, route = tradersRoute, onRouteChange = { tradersRoute = it })
                    Tab.HOME -> HomeScreen(api, signedOut, go, homeTraders, { homeTraders = it }, onSessionChanged = ::refreshAccount,
                        scrollToTopSignal = homeTop)
                }
                }
            }
            }
        }
    }
    }
    if (palette) SearchPalette(api, paletteText, false, searchSession, { palette = false; paletteText = "" }, open, signedOut, signedOut)
    if (pilotCapsule != null) {
        Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 5.dp, end = 52.dp)) {
            AutopilotCapsule(pilotCapsule.summary, pilotCapsule.period, pilotCapsule.account, pilotCapsule.expanded,
                pilotCapsule.copy, { pilotChrome.toggleCapsule() }, { pilotChrome.scrollToTop() })
        }
    }
    if (portfolioCapsule != null && pulse == null) {
        Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 5.dp, end = 52.dp)) {
            PortfolioCapsule(portfolioCapsule) { portfolioTop++ }
        }
    }
    if (shellCapsule.request != null || pulse != null) {
        val request = shellCapsule.request ?: portfolioCapsule?.let { value ->
            SiteCapsuleRequest("Портфель", SiteCapsuleFigure("", value), emptyList()) { portfolioTop++ }
        }
        SitePageCapsule(request, pulse, Modifier.fillMaxWidth().statusBarsPadding().padding(start = 10.dp, end = 64.dp, top = 4.dp))
    }
    pilotSheet?.let { sheet ->
        val uri = android.net.Uri.parse(sheet)
        if (uri.path == "/ap/rules") {
            RulesScreen(api, signedOut, ::back, initialGroup = uri.getQueryParameter("group")?.toIntOrNull() ?: 0,
                onChanged = { pilotRevision++ }, stateAtOpen = pilotSnapshot)
        } else {
            PilotPlayer(api, uri.lastPathSegment.orEmpty(), signedOut,
                open = open, onClose = ::back, state = pilotSnapshot, onDone = { pilotRevision++ })
        }
    }
    if (menu) SiteMenu(st.admin, { menu = false }, open, logout = ::logout, unread = st.unread, username = st.user)
    if (accountMenu) SiteAccountMenu(api, st.user, st.admin, { accountMenu = false }, open, ::logout, signedOut)
    if (bell) SiteHeaderMenu("Уведомления", wide = true, close = { bell = false }) {
        NotificationsScreen(api, signedOut, { bell = false; open(it) }, feed = siteFeed) { st.unread = 0 }
    }
}
