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
import kotlinx.coroutines.launch

enum class Stage { CHECKING, OFFLINE, LOGIN, PASSKEY, MAIN }

/** Everything the app frame keeps: who is signed in, the lock, the open tab and a site page opened over the tabs. */
class AppState {
    var stage by mutableStateOf(Stage.CHECKING)
    var admin by mutableStateOf(false)
    var account by mutableStateOf<JSONObject?>(null)
    var user by mutableStateOf("")
    var offline by mutableStateOf("")
    var locked by mutableStateOf(false)
    var overlay by mutableStateOf<String?>(null)
}

/** Native navigation, session and device lock. */
@Composable
fun NebulaApp(activity: FragmentActivity, st: AppState) {
    val api = remember(activity) { DisplayPrefs.load(activity); Api(activity) }
    val scope = rememberCoroutineScope()

    suspend fun check() {
        st.stage = Stage.CHECKING
        try {
            val s = api.obj("/api/session")
            val u = s.optJSONObject("user")
            st.account = s.optJSONObject("account")
            if (u == null) st.stage = Stage.LOGIN else { st.user = u.optString("username"); st.admin = u.optBoolean("is_admin"); st.stage = Stage.MAIN }
        } catch (e: Exception) {
            st.offline = e.message ?: "Нет связи"
            st.stage = Stage.OFFLINE
        }
    }
    LaunchedEffect(Unit) { check() }
    val signedOut: () -> Unit = { st.stage = Stage.LOGIN }

    NebulaTheme {
        Box(Modifier.fillMaxSize().background(Nb.bg)) {
            when {
                st.stage == Stage.MAIN && st.locked -> LockScreen(activity, onUnlocked = { st.locked = false }, onPassword = {
                    scope.launch { runCatching { api.post("/api/auth/logout") }; st.locked = false; st.stage = Stage.LOGIN }
                })
                st.stage == Stage.CHECKING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Nebula", color = Nb.muted, fontSize = 22.sp) }
                st.stage == Stage.OFFLINE -> Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                    ErrorCard(st.offline) { scope.launch { check() } }
                    Gap()
                    androidx.compose.material3.TextButton({ st.stage = Stage.LOGIN }) { Text("Сменить сервер", color = Nb.text2) }
                }
                st.stage == Stage.LOGIN && st.overlay?.substringBefore('?') in setOf("/join", "/admin") -> {
                    val path = st.overlay.orEmpty()
                    var form by rememberSaveable(path) { mutableStateOf(false) }
                    val login = { form = true }
                    val openGuest: (String) -> Unit = { st.overlay = it.takeUnless { route -> route == "/" } }
                    val finish = { st.overlay = null; scope.launch { check() }; Unit }
                    BackHandler { st.overlay = null }
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) {
                            if (path.substringBefore('?') == "/join")
                                JoinScreen(api, android.net.Uri.parse(path).getQueryParameter("invite").orEmpty(), openGuest, login, finish)
                            else PeopleAccess("", openGuest, login)
                        }
                        SiteDock(Tab.HOME, false, {}, { openGuest(it.path) }, menu = login, search = { openGuest("/search") })
                    }
                    if (form) PilotLoginSheet(api, { form = false }, {
                        form = false
                        scope.launch { check() }
                    }, { st.stage = Stage.PASSKEY })
                }
                st.stage == Stage.LOGIN && st.overlay?.substringBefore('?') == "/api" -> {
                    var form by rememberSaveable { mutableStateOf(false) }
                    BackHandler { st.overlay=null }
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) { ApiGuide(api, "", {st.overlay=it}, {form=true}) }
                        SiteDock(Tab.HOME, false, {}, { st.overlay = it.path }, menu = { form = true }, search = { st.overlay = "/search" })
                    }
                    if (form) PilotLoginSheet(api,{form=false},{scope.launch {check()}},{st.stage=Stage.PASSKEY})
                }
                st.stage == Stage.LOGIN && st.overlay?.startsWith("/traders/") == true -> {
                    var form by rememberSaveable { mutableStateOf(false) }
                    val showLogin = { form = true }
                    BackHandler { st.overlay = null }
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) { TraderScreen(api, st.overlay!!, "", true, showLogin, { st.overlay = it }, showLogin) }
                        SiteDock(Tab.TRADERS, false, {}, { st.overlay = it.path }, showLogin, { st.overlay = "/search" })
                    }
                    if (form) PilotLoginSheet(api, { form = false }, { scope.launch { check() } }, { st.stage = Stage.PASSKEY })
                }
                st.stage == Stage.LOGIN && st.overlay?.startsWith("/event/")==true -> {
                    val route=st.overlay!!
                    var form by rememberSaveable { mutableStateOf(false) }
                    val showLogin={ form=true }
                    BackHandler { st.overlay=null }
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) {
                            EventScreen(api, route, {}, {st.overlay=it}, guest=true, login=showLogin)
                        }
                        SiteDock(Tab.MARKETS, false, {}, {st.overlay=null}, menu=showLogin, search=showLogin)
                    }
                    if(form) PilotLoginSheet(api,{form=false},{scope.launch {check()}},{st.stage=Stage.PASSKEY})
                }
                st.stage == Stage.LOGIN && st.overlay?.substringBefore('?') in setOf("/autopilot", "/portfolio") ->
                    AutopilotGuest(api, onSignedIn = { scope.launch { check() } }, onPasskey = { st.stage = Stage.PASSKEY },
                        onOtherRoute = { st.overlay = null },
                        section = if (st.overlay?.substringBefore('?') == "/portfolio") Tab.PORTFOLIO else Tab.AUTOPILOT)
                st.stage == Stage.LOGIN -> LoginScreen(api, onSignedIn = { scope.launch { check() } }, onPasskey = { st.stage = Stage.PASSKEY })
                st.stage == Stage.PASSKEY -> PasskeyLogin(activity, api, onBack = { st.stage = Stage.LOGIN }, onDone = { scope.launch { check() } })
                else -> Main(activity, api, st, signedOut)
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

@Composable
private fun Main(activity: FragmentActivity, api: Api, st: AppState, signedOut: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var compact by remember(tab, st.overlay) { mutableStateOf(false) }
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
    var ticket by remember { mutableStateOf<TicketFor?>(null) }
    val pilotModalOpen = pilotSheet != null || menu || ticket != null
    val pilotCapsule = pilotChrome.capsule.takeIf { tab == Tab.AUTOPILOT && pageOverlay == null }
    val portfolioCapsule = portfolioHeader.takeIf { tab == Tab.PORTFOLIO && pageOverlay == null }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var trail by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    fun back() {
        st.overlay = trail.lastOrNull()
        trail = ArrayList(trail.dropLast(1))
    }
    val open: (String) -> Unit = { route ->
        if (st.overlay != null && route != st.overlay) trail = ArrayList(trail + st.overlay!!)
        st.overlay = route
    }
    val buy: (org.json.JSONObject, org.json.JSONObject, Int) -> Unit = { e, c, i -> ticket = TicketFor(e, c, i) }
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
            path == "/markets" -> { tab = Tab.MARKETS; st.overlay = null }
            path == "/traders" -> { tab = Tab.TRADERS; st.overlay = null }
            path == "/copy-trading" && android.net.Uri.parse(key).getQueryParameter("profile") == null -> st.overlay = "/copy"
            path == "/copy-trading/new" -> Unit
            path == "/notifications" -> st.overlay = "/notify"
        }
    }

    BackHandler(enabled = st.overlay != null || tab != Tab.HOME) {
        if (st.overlay != null) back() else tab = Tab.HOME
    }

    Scaffold(
        containerColor = Nb.bg,
        topBar = {
            if (pageOverlay == null && tab in setOf(Tab.AUTOPILOT, Tab.PORTFOLIO)) {
                Box(Modifier.fillMaxWidth().background(Nb.bg).statusBarsPadding()) {
                    PilotSiteTop(st.user, pilotCapsule != null || portfolioCapsule != null, { open("/") }, { open("/search") }, { open("/notify") }, { menu = true })
                }
            } else if (pageOverlay == null) Row(Modifier.fillMaxWidth().background(Nb.bg2).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.nebula_mark), null, Modifier.height(32.dp))
                Text("Nebula", color = Nb.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp))
                androidx.compose.material3.OutlinedButton({ open("/search") }, Modifier.weight(1f)) { Icon(Ic.Search, null, Modifier.height(15.dp)); Text("Поиск") }
                IconButton({ open("/notify") }) { Icon(Ic.Bell, "Уведомления", tint = Nb.text2) }
                IconButton({ menu = true }) { Text(st.user.take(1).uppercase(), color = Nb.brand3) }
            }
        },
        bottomBar = {
            SiteDock(when { pageOverlay?.startsWith("/event/") == true -> Tab.MARKETS; pageOverlay?.startsWith("/traders/") == true -> Tab.TRADERS; else -> tab }, if (tab == Tab.AUTOPILOT && pageOverlay == null) pilotChrome.dockCompact else compact,
                { compact = false; pilotChrome.dockCompact = false },
                { tab = it; st.overlay = null; trail = arrayListOf(); compact = false; pilotChrome.dockCompact = false },
                menu = { menu = true }, search = { open("/search") })
        },
    ) { pad ->
        val density = androidx.compose.ui.platform.LocalDensity.current.density
        val scroll = remember(tab, st.overlay, density) {
            object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                var offset = 0f
                var previous = 0f
                override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset,
                    source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                    offset = (offset - consumed.y / density).coerceAtLeast(0f)
                    if (kotlin.math.abs(offset - previous) >= 8f) { compact = offset > previous && offset > 160f; previous = offset }
                    return androidx.compose.ui.geometry.Offset.Zero
                }
            }
        }
        Box(Modifier.fillMaxSize().padding(pad).nestedScroll(scroll)) {
            // a page over the tabs rises from below; the tabs cross-fade (fade + 8 dp, as the site's page change)
            AnimatedContent(
                targetState = pageOverlay ?: "tab:" + tab.name,
                transitionSpec = {
                    if (targetState.startsWith("tab:") && initialState.startsWith("tab:")) fadeIn(tween(340, easing = siteEnter)) togetherWith fadeOut(tween(210, easing = siteExit))
                    else if (!targetState.startsWith("tab:")) (slideInVertically(tween(340)) { it / 12 } + fadeIn(tween(340, easing = siteEnter))) togetherWith fadeOut(tween(210, easing = siteExit))
                    else fadeIn(tween(340, easing = siteEnter)) togetherWith (slideOutVertically(tween(220)) { it / 12 } + fadeOut(tween(210, easing = siteExit)))
                },
                label = "screen",
            ) { key ->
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
                        if (path == "/api") ApiGuide(api, st.user, open, {menu=true})
                        else if (path == "/admin") {
                            if (st.admin) AdminScreen(api, signedOut, st.user, open, { menu = true })
                            else PeopleAccess(st.user, open, { menu = true })
                        }
                        else if (path == "/join") PeopleAccess(st.user, open, { menu = true }, join = true)
                        else if (path == "/copy-trading/new") CopyLink(api, uri, signedOut, ::back)
                        else if (path == "/copy-trading" && uri.getQueryParameter("profile")?.toIntOrNull() != null)
                            CopyProfileScreen(api, uri.getQueryParameter("profile")!!.toInt(), signedOut, open)
                        else if (key.substringBefore('?') == "/tags") Box(Modifier.weight(1f)) { TagsScreen(api, signedOut, open) }
                        else if (key.startsWith("/tags/")) Box(Modifier.weight(1f)) {
                            val slug = key.removePrefix("/tags/").substringBefore('?')
                            val label = java.net.URLDecoder.decode(key.substringAfter("?l=", slug), "UTF-8")
                            MarketsScreen(api, signedOut, { s -> open("/event/$s") }, buy, tag = slug, title = label)
                        }
                        else if (key == "/app-settings") Box(Modifier.weight(1f)) { SettingsScreen(activity, api, signedOut, device = {
                            DeviceLock(activity)
                            if (st.admin) {
                                ServiceStatus(api, signedOut)
                                PilotButton("Пользователи и приглашения", icon = Ic.People) { open("/admin") }
                            }
                        }) }
                        else if (key.substringBefore('?') == "/search") Box(Modifier.weight(1f)) { SearchScreen(api, signedOut, open, key) }
                        else if (key == "/watchlist") Box(Modifier.weight(1f)) { WatchlistScreen(api, signedOut, open) }
                        else if (key == "/notify") Box(Modifier.weight(1f)) { NotificationsScreen(api, signedOut, open) }
                        else if (key == "/copy") Box(Modifier.weight(1f)) { CopyScreen(api, signedOut, { w -> open("/traders/$w") }, open) }
                        else if (key.startsWith("/traders/")) Box(Modifier.weight(1f)) { TraderScreen(api, key, st.user, false, signedOut, open, { menu = true }) }
                        else if (path.startsWith("/event/")) Box(Modifier.weight(1f)) { EventScreen(api, key, signedOut, open, username=st.user, menu={menu=true}) }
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
                    Tab.MARKETS -> MarketsScreen(api, signedOut, { slug -> open("/event/$slug") }, buy, openSearch = { open("/search") })
                    Tab.TRADERS -> TradersScreen(api, signedOut) { w -> open("/traders/$w") }
                    Tab.HOME -> HomeScreen(api, signedOut, open, buy, homeTraders, { homeTraders = it })
                }
            }
        }
    }
    if (pilotCapsule != null) {
        Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 5.dp, end = 52.dp)) {
            AutopilotCapsule(pilotCapsule.summary, pilotCapsule.period, pilotCapsule.account, pilotCapsule.expanded,
                pilotCapsule.copy, { pilotChrome.toggleCapsule() }, { pilotChrome.scrollToTop() })
        }
    }
    if (portfolioCapsule != null) {
        Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 5.dp, end = 52.dp)) {
            PortfolioCapsule(portfolioCapsule) { portfolioTop++; compact = false }
        }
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
    if (menu) SiteMenu(st.admin, { menu = false }, open) {
        menu = false
        scope.launch {
            try { api.post("/api/auth/logout"); st.overlay = null; signedOut() }
            catch (_: SignedOut) { signedOut() }
            catch (e: Exception) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
        }
    }
    ticket?.let { t -> TicketSheet(api, t, onClose = { ticket = null }, onSignedOut = signedOut) }
}

@Composable
private fun DeviceLock(activity: FragmentActivity) {
    val ctx = LocalContext.current
    var lock by remember { mutableStateOf(Prefs.lockOn(ctx)) }
    SectionTitle("Защита")
    NbCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Открывать по отпечатку", color = Nb.text)
                Text("При запуске и после 5 минут в фоне", color = Nb.muted, fontSize = 12.sp)
            }
                    Switch(lock, onCheckedChange = { on ->
                        if (!on) { Prefs.setLock(ctx, false); lock = false; return@Switch }
                        val why = Lock.unavailable(activity)
                        if (why != null) { Toast.makeText(ctx, why, Toast.LENGTH_LONG).show(); return@Switch }
                        Lock.ask(activity, "Включить замок", ok = { Prefs.setLock(ctx, true); lock = true }, fail = {})
                    }, colors = SwitchDefaults.colors(checkedTrackColor = Nb.brand))
        }
    }
}
