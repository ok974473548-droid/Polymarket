package com.kontur.market

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import android.widget.Toast
import org.json.JSONObject
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

enum class Stage { CHECKING, OFFLINE, LOGIN, SERVER, PASSKEY, MAIN }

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
}

/** Native navigation, session and device lock. */
@Composable
fun NebulaApp(activity: FragmentActivity, st: AppState) {
    val api = remember(activity) { DisplayPrefs.load(activity); SettingsDensity.load(activity); Api(activity) }
    val scope = rememberCoroutineScope()
    val sessionCommands = remember(api) { SiteSessionCommands(api) }

    suspend fun check() {
        st.stage = Stage.CHECKING
        try {
            val s = api.obj("/api/session")
            val u = s.optJSONObject("user")
            st.account = s.optJSONObject("account")
            st.unread = s.optInt("unread")
            st.setup = u == null && s.optBoolean("setup")
            if (u == null) st.stage = Stage.LOGIN else { st.user = u.optString("username"); st.admin = u.optBoolean("is_admin"); st.stage = Stage.MAIN }
        } catch (e: Exception) {
            st.offline = e.message ?: "Нет связи"
            st.stage = Stage.OFFLINE
        }
    }
    LaunchedEffect(Unit) { if (st.stage == Stage.CHECKING) check() }
    val signedOut: () -> Unit = {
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
                        st.stage == Stage.MAIN && st.locked -> LockScreen(activity, onUnlocked = { st.locked = false }, onPassword = {
                            scope.launch {
                                try { if (!sessionCommands.logout()) return@launch }
                                catch (_: SignedOut) { /* The remote session has already ended. */ }
                                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: Exception) {
                                    Toast.makeText(activity, e.message, Toast.LENGTH_LONG).show()
                                    return@launch
                                }
                                Prefs.setLock(activity, false)
                                st.overlay = null
                                st.locked = false
                                signedOut()
                            }
                        })
                        st.stage == Stage.CHECKING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Nebula", color = Nb.muted, fontSize = 22.sp) }
                        st.stage == Stage.OFFLINE -> Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                            ErrorCard(st.offline) { scope.launch { check() } }
                            Gap()
                            androidx.compose.material3.TextButton({ st.stage = Stage.SERVER }) { Text("Сменить сервер", color = Nb.text2) }
                        }
                        st.stage == Stage.LOGIN && st.setup -> InitialAccountScreen(api) {
                            st.overlay = null
                            scope.launch { check() }
                        }
                        st.stage == Stage.LOGIN -> GuestRoutes(api, st, signedIn = { scope.launch { check() } },
                            passkey = { st.stage = Stage.PASSKEY })
                        st.stage == Stage.SERVER -> LoginScreen(api, onSignedIn = { scope.launch { check() } },
                            onPasskey = { st.stage = Stage.PASSKEY }, editAddress = true)
                        st.stage == Stage.PASSKEY -> PasskeyLogin(activity, api, onBack = { st.stage = Stage.LOGIN }, onDone = { scope.launch { check() } })
                        else -> Main(activity, api, st, sessionCommands, signedOut)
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
private fun Main(activity: FragmentActivity, api: Api, st: AppState, sessionCommands: SiteSessionCommands, signedOut: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var palette by rememberSaveable { mutableStateOf(false) }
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
    var marketsRoute by rememberSaveable { mutableStateOf("/markets") }
    var tradersRoute by rememberSaveable { mutableStateOf("/traders") }
    val pilotModalOpen = pilotSheet != null || menu || accountMenu || palette || bell
    val overlayPath = pageOverlay?.substringBefore('?')
    val usesPilotDock = tab == Tab.AUTOPILOT && overlayPath == null
    val dockSection = if (overlayPath != null) siteDockSection(overlayPath) else tab
    val dockMotion = remember(tab, overlayPath) { SiteDockMotion() }
    val dockScroll = rememberSiteDockScroll(dockMotion, dockSection != null && !usesPilotDock, pilotModalOpen)
    val pilotCapsule = pilotChrome.capsule.takeIf { tab == Tab.AUTOPILOT && pageOverlay == null }
    val portfolioCapsule = portfolioHeader.takeIf { tab == Tab.PORTFOLIO && pageOverlay == null }
    val refreshes = remember(api) { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    fun refreshAccount() { refreshes.tryEmit(Unit) }
    val pulse = rememberSiteCopyPulse(api, enabled = tab != Tab.AUTOPILOT || pageOverlay != null,
        onAccountChanged = ::refreshAccount)
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    LaunchedEffect(api, st.user) {
        activity.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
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
    fun expandDock() {
        dockMotion.expand()
        pilotChrome.dockCompact = false
    }
    fun back() {
        expandDock()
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
            catch (e: Exception) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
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

    BackHandler(enabled = st.overlay != null || tab != Tab.HOME) {
        if (st.overlay != null) back() else tab = Tab.HOME
    }

    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            if (pageOverlay == null) {
                Box(Modifier.fillMaxWidth().background(Nb.bg).statusBarsPadding()) {
                    PilotSiteTop(st.user, pilotCapsule != null || portfolioCapsule != null || shellCapsule.request != null || pulse != null, { open("/") }, { palette = true }, { bell = true }, { accountMenu = true }, unread = st.unread)
                }
            }
        },
        bottomBar = {
            SiteDock(dockSection, if (usesPilotDock) pilotChrome.dockCompact else dockMotion.compact,
                ::expandDock,
                { tab = it; st.overlay = null; trail = arrayListOf(); dockMotion.reset(); pilotChrome.dockCompact = false },
                menu = { menu = true }, search = { palette = true }, hideSearch = pilotModalOpen)
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).nestedScroll(dockScroll)) {
            // a page over the tabs rises from below; the tabs cross-fade (fade + 8 dp, as the site's page change)
            androidx.compose.animation.SharedTransitionLayout {
                val hero = this
                AnimatedContent(
                targetState = pageOverlay ?: "tab:" + tab.name,
                contentKey = { if (it.substringBefore('?') in setOf("/tags","/search","/watchlist")) it.substringBefore('?') else it },
                transitionSpec = {
                    if (targetState.startsWith("tab:") && initialState.startsWith("tab:")) fadeIn(tween(340, easing = siteEnter)) togetherWith fadeOut(tween(210, easing = siteExit))
                    else if (!targetState.startsWith("tab:")) (slideInVertically(tween(340)) { it / 12 } + fadeIn(tween(340, easing = siteEnter))) togetherWith fadeOut(tween(210, easing = siteExit))
                    else fadeIn(tween(340, easing = siteEnter)) togetherWith (slideOutVertically(tween(220)) { it / 12 } + fadeOut(tween(210, easing = siteExit)))
                },
                label = "screen",
            ) { key ->
                CompositionLocalProvider(LocalMarketHero provides MarketHeroScope(hero, this), LocalSitePageCapsule provides shellCapsule,
                    LocalSitePinCache provides marketPins) {
                if (!key.startsWith("tab:")) {
                    Column(Modifier.fillMaxSize()) {
                        val path = key.substringBefore('?')
                        val uri = android.net.Uri.parse(key)
                        val heading = when {
                            path.startsWith("/traders/") -> "Трейдер"
                            path.startsWith("/copy") -> "Копирование"
                            path.startsWith("/tags") -> "Теги"
                            path.startsWith("/ap/") -> "Автопилот"
                            path == "/app-settings" -> "Настройки"
                            path == "/search" -> "Поиск"
                            path == "/watchlist" -> "Избранное"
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
                            uri.getQueryParameter("profile")?.toIntOrNull() ?: 0, signedOut, open, route = key,
                            mainCash = st.account?.optDouble("cash", 0.0) ?: 0.0, onAccountChanged = ::refreshAccount)
                        else if (path == "/tags") Box(Modifier.weight(1f)) {
                            BrowseTagsScreen(api, key, { st.overlay = it }, open, signedOut)
                        }
                        else if (path.startsWith("/tags/")) Box(Modifier.weight(1f)) {
                            BrowseMarketsScreen(api, key, { st.overlay = it }, open, signedOut)
                        }
                        else if (path == "/app-settings") Box(Modifier.weight(1f)) {
                            NativeSettingsScreen(activity, api, signedOut, st.admin, open)
                        }
                        else if (key.substringBefore('?') == "/search") Box(Modifier.weight(1f)) { SearchScreen(api, signedOut, open, key, replace = { st.overlay = it }, session = searchSession) }
                        else if (path == "/watchlist") Box(Modifier.weight(1f)) { WatchlistScreen(api, signedOut, open, key, { st.overlay = it }) }
                        else if (key == "/notify") Box(Modifier.weight(1f)) { NotificationsScreen(api, signedOut, open) { st.unread = 0 } }
                        else if (key.startsWith("/traders/")) Box(Modifier.weight(1f)) { TraderScreen(api, key, st.user, false, signedOut, headerOpen, { accountMenu = true }) }
                        else if (path.startsWith("/event/")) Box(Modifier.weight(1f)) { EventScreen(api, key, signedOut, headerOpen, username = st.user, menu = { accountMenu = true }) }
                        else if (path !in Tab.entries.map { it.path } && path !in setOf("/settings", "/notifications", "/copy-trading"))
                            Empty("Раздел по этой ссылке не найден.")
                    }
                } else when (Tab.valueOf(key.removePrefix("tab:"))) {
                    Tab.PORTFOLIO -> portfolioState.SaveableStateProvider(portfolioVisit) {
                        PortfolioScreen(api, signedOut, open, portfolioRoute,
                            onHeaderAmount = { portfolioHeader = it }, scrollToTopSignal = portfolioTop)
                    }
                    Tab.AUTOPILOT -> CompositionLocalProvider(LocalPilotChrome provides pilotChrome, LocalPilotModalOpen provides pilotModalOpen) {
                        PilotSections(api, pilotRoute, { pilotRoute = it }, open, signedOut, st.account, pilotRevision) { pilotSnapshot = it }
                    }
                    Tab.MARKETS -> BrowseMarketsScreen(api, marketsRoute, { marketsRoute = it }, open, signedOut)
                    Tab.TRADERS -> TradersScreen(api, signedOut, open, route = tradersRoute, onRouteChange = { tradersRoute = it })
                    Tab.HOME -> HomeScreen(api, signedOut, open, homeTraders, { homeTraders = it }, onSessionChanged = ::refreshAccount)
                }
                }
                }
            }
        }
    }
    if (palette) SearchPalette(api, "", false, searchSession, { palette = false; expandDock() }, open, signedOut, signedOut)
    if (pilotCapsule != null) {
        Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 5.dp, end = 52.dp)) {
            AutopilotCapsule(pilotCapsule.summary, pilotCapsule.period, pilotCapsule.account, pilotCapsule.expanded,
                pilotCapsule.copy, { pilotChrome.toggleCapsule() }, { pilotChrome.scrollToTop() })
        }
    }
    if (portfolioCapsule != null && pulse == null) {
        Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 5.dp, end = 52.dp)) {
            PortfolioCapsule(portfolioCapsule) { portfolioTop++; dockMotion.expand() }
        }
    }
    if (shellCapsule.request != null || pulse != null) {
        val request = shellCapsule.request ?: portfolioCapsule?.let { value ->
            SiteCapsuleRequest("Портфель", SiteCapsuleFigure("", value), emptyList()) { portfolioTop++; dockMotion.expand() }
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
    if (menu) SiteMenu(st.admin, { menu = false; expandDock() }, open, logout = ::logout)
    if (accountMenu) SiteAccountMenu(api, st.user, st.admin, { accountMenu = false }, open, ::logout, signedOut)
    if (bell) SiteHeaderMenu("Уведомления", wide = true, close = { bell = false }) {
        NotificationsScreen(api, signedOut, { bell = false; open(it) }) { st.unread = 0 }
    }
}
