package com.kontur.market

import android.widget.Toast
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.launch

enum class Tab(val label: String, val web: String?) {
    PORTFOLIO("Портфель", null), AUTOPILOT("Автопилот", null), MARKETS("Рынки", null), TRADERS("Трейдеры", null), MORE("Ещё", null)
}

enum class Stage { CHECKING, OFFLINE, LOGIN, PASSKEY, MAIN }

/** Everything the app frame keeps: who is signed in, the lock, the open tab and a site page opened over the tabs. */
class AppState {
    var stage by mutableStateOf(Stage.CHECKING)
    var user by mutableStateOf("")
    var offline by mutableStateOf("")
    var locked by mutableStateOf(false)
    var overlay by mutableStateOf<String?>(null)
}

/**
 * 2.0 — the native app. Portfolio and Autopilot are native screens; markets, traders, events and the rest are the
 * site's pages inside the app (stage 1: they move to native screens one by one). Bottom navigation is the app's own.
 */
@Composable
fun NebulaApp(activity: FragmentActivity, st: AppState, link: String?) {
    val api = remember { Api(activity) }
    val web = remember { WebHost(activity) }
    val scope = rememberCoroutineScope()

    suspend fun check() {
        st.stage = Stage.CHECKING
        try {
            val s = api.obj("/api/session")
            val u = s.optJSONObject("user")
            if (u == null) st.stage = Stage.LOGIN else { st.user = u.optString("username"); st.stage = Stage.MAIN }
        } catch (e: Exception) {
            st.offline = e.message ?: "Нет связи"
            st.stage = Stage.OFFLINE
        }
    }
    LaunchedEffect(Unit) { check() }
    LaunchedEffect(link) { if (link != null) st.overlay = link }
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
                st.stage == Stage.LOGIN -> LoginScreen(api, onSignedIn = { scope.launch { check() } }, onPasskey = { st.stage = Stage.PASSKEY })
                st.stage == Stage.PASSKEY -> PasskeyLogin(api, web, onBack = { st.stage = Stage.LOGIN }, onDone = { scope.launch { check() } })
                else -> Main(activity, api, web, st, signedOut)
            }
        }
    }
}

/** Sign-in with a fingerprint key happens on the site's own sign-in page (WebAuthn needs it); then the app checks. */
@Composable
private fun PasskeyLogin(api: Api, web: WebHost, onBack: () -> Unit, onDone: () -> Unit) {
    BackHandler { onBack() }
    // the page signs in through the shared cookie store; the app notices the new session by itself
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(2000)
            val signedIn = runCatching { api.obj("/api/session").optJSONObject("user") != null }.getOrDefault(false)
            if (signedIn) { onDone(); break }
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Вход по отпечатку", onBack)
        WebPane(web, "/?login=1", Modifier.weight(1f))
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
private fun Main(activity: FragmentActivity, api: Api, web: WebHost, st: AppState, signedOut: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.PORTFOLIO) }
    var ticket by remember { mutableStateOf<TicketFor?>(null) }
    // 2.1: an event opens the native page; «web:» forces the site's page (a crypto round, the book, limit orders)
    val open: (String) -> Unit = { st.overlay = it }
    val openWeb: (String) -> Unit = { st.overlay = "web:$it" }
    val buy: (org.json.JSONObject, org.json.JSONObject, Int) -> Unit = { e, c, i -> ticket = TicketFor(e, c, i) }
    // 2.2: a trader's profile is native too
    val native = setOf("/copy", "/search", "/watchlist", "/notify", "/tags", "/app-settings")
    val isWeb = { key: String -> key.startsWith("web:") || !(key.startsWith("/event/") || key.substringBefore('?') in native || key.startsWith("/tags/") || key.startsWith("/ap/") || Regex("^/traders/0x[0-9a-fA-F]{40}").containsMatchIn(key)) }
    // 2.4: a site link (a notification, the search) that has a native screen opens it: a tab or a native page
    LaunchedEffect(st.overlay) {
        val key = st.overlay ?: return@LaunchedEffect
        val path = key.substringBefore('?')
        val q = key.substringAfter('?', "")
        when {
            path == "/autopilot" && "tab=settings" in q -> st.overlay = "/ap/rules"
            path == "/autopilot" && ("tab=journal" in q || "tab=log" in q) -> st.overlay = "/ap/journal"
            path == "/autopilot" && "tab=team" in q -> st.overlay = "/ap/team"
            path == "/autopilot" && "tab=bets" !in q -> { tab = Tab.AUTOPILOT; st.overlay = null }
            path == "/portfolio" -> { tab = Tab.PORTFOLIO; st.overlay = null }
            path == "/markets" || path == "/" -> { tab = Tab.MARKETS; st.overlay = null }
            path == "/traders" -> { tab = Tab.TRADERS; st.overlay = null }
            path == "/copy-trading" && q.isEmpty() -> st.overlay = "/copy"
            path == "/notifications" -> st.overlay = "/notify"
        }
    }

    // the phone's «back»: a page opened over the tabs goes back inside the site first, then closes;
    // a site tab goes back inside the site; any other tab returns to Portfolio, and only then the app closes
    BackHandler(enabled = st.overlay != null || tab != Tab.PORTFOLIO) {
        when {
            st.overlay != null && isWeb(st.overlay!!) && web.view.canGoBack() && web.view.url?.contains(st.overlay!!.removePrefix("web:").substringBefore('?')) == false -> web.view.goBack()
            st.overlay != null -> st.overlay = null
            tab.web != null && web.view.canGoBack() -> web.view.goBack()
            else -> tab = Tab.PORTFOLIO
        }
    }

    Scaffold(
        containerColor = Nb.bg,
        bottomBar = {
            if (st.overlay == null) NavigationBar(containerColor = Nb.bg2, tonalElevation = 0.dp) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t, onClick = { tab = t },
                        icon = { Icon(t.icon(), null) }, label = { Text(t.label, fontSize = 11.sp, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Nb.text, selectedTextColor = Nb.text, indicatorColor = Nb.brandSoft,
                            unselectedIconColor = Nb.muted, unselectedTextColor = Nb.muted,
                        ),
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            // a page over the tabs rises from below; the tabs cross-fade (fade + 8 dp, as the site's page change)
            AnimatedContent(
                targetState = st.overlay ?: "tab:" + tab.name,
                transitionSpec = {
                    if (targetState.startsWith("tab:") && initialState.startsWith("tab:")) fadeIn(tween(260)) togetherWith fadeOut(tween(160))
                    else if (!targetState.startsWith("tab:")) (slideInVertically(tween(340)) { it / 12 } + fadeIn(tween(260))) togetherWith fadeOut(tween(160))
                    else fadeIn(tween(260)) togetherWith (slideOutVertically(tween(220)) { it / 12 } + fadeOut(tween(160)))
                },
                label = "screen",
            ) { key ->
                if (!key.startsWith("tab:")) {
                    Column(Modifier.fillMaxSize()) {
                        TopBar(if (isWeb(key)) "Nebula" else if (key.startsWith("/traders/")) "Трейдер" else if (key == "/copy") "Копирование" else if (key.startsWith("/tags")) "Теги" else if (key == "/app-settings") "Настройки" else if (key == "/search") "Поиск" else if (key == "/watchlist") "Избранное" else if (key == "/notify") "Уведомления" else if (key.startsWith("/ap/")) "Автопилот" else "Событие") { st.overlay = null }
                        if (isWeb(key)) WebPane(web, key.removePrefix("web:"), Modifier.weight(1f))
                        else if (key == "/ap/rules") Box(Modifier.weight(1f)) { RulesScreen(api, signedOut, openWeb) }
                        else if (key == "/ap/team") Box(Modifier.weight(1f)) { TeamScreen(api, signedOut) { w -> open("/traders/$w") } }
                        else if (key == "/ap/journal") Box(Modifier.weight(1f)) { JournalScreen(api, signedOut) { w -> open("/traders/$w") } }
                        else if (key.substringBefore('?') == "/tags") Box(Modifier.weight(1f)) { TagsScreen(api, signedOut, open) }
                        else if (key.startsWith("/tags/")) Box(Modifier.weight(1f)) {
                            val slug = key.removePrefix("/tags/").substringBefore('?')
                            val label = java.net.URLDecoder.decode(key.substringAfter("?l=", slug), "UTF-8")
                            MarketsScreen(api, signedOut, { s -> open("/event/$s") }, buy, tag = slug, title = label)
                        }
                        else if (key == "/app-settings") Box(Modifier.weight(1f)) { SettingsScreen(api, signedOut, openWeb) }
                        else if (key == "/search") Box(Modifier.weight(1f)) { SearchScreen(api, signedOut, open) }
                        else if (key == "/watchlist") Box(Modifier.weight(1f)) { WatchlistScreen(api, signedOut, open) }
                        else if (key == "/notify") Box(Modifier.weight(1f)) { NotificationsScreen(api, signedOut, open) }
                        else if (key == "/copy") Box(Modifier.weight(1f)) { CopyScreen(api, signedOut, { w -> open("/traders/$w") }, openWeb) }
                        else if (key.startsWith("/traders/")) Box(Modifier.weight(1f)) { TraderScreen(api, key.removePrefix("/traders/").take(42), signedOut) { slug -> open("/event/$slug") } }
                        else Box(Modifier.weight(1f)) { EventScreen(api, key.removePrefix("/event/").substringBefore('?'), signedOut, buy, openWeb, open) }
                    }
                } else when (Tab.valueOf(key.removePrefix("tab:"))) {
                    Tab.PORTFOLIO -> PortfolioScreen(api, signedOut, open)
                    Tab.AUTOPILOT -> AutopilotScreen(api, signedOut, open)
                    Tab.MARKETS -> MarketsScreen(api, signedOut, { slug -> open("/event/$slug") }, buy, openSearch = { open("/search") })
                    Tab.TRADERS -> TradersScreen(api, signedOut) { w -> open("/traders/$w") }
                    Tab.MORE -> MoreScreen(activity, api, st, open)
                }
            }
        }
    }
    ticket?.let { t -> TicketSheet(api, t, onClose = { ticket = null }, onSignedOut = signedOut, openWeb = { ticket = null; openWeb(it) }) }
}

private fun Tab.icon(): ImageVector = when (this) {
    Tab.PORTFOLIO -> Ic.Wallet
    Tab.AUTOPILOT -> Ic.Pilot
    Tab.MARKETS -> Ic.Grid
    Tab.TRADERS -> Ic.People
    Tab.MORE -> Ic.More
}

/** «Ещё»: the other sections of the site, the fingerprint lock, the server and signing out. */
@Composable
private fun MoreScreen(activity: FragmentActivity, api: Api, st: AppState, open: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var lock by remember { mutableStateOf(Prefs.lockOn(ctx)) }
    val links = listOf(
        "Уведомления" to "/notify", "Поиск" to "/search", "Избранное" to "/watchlist", "Копирование" to "/copy",
        "Теги" to "/tags", "Настройки" to "/app-settings",
    )
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item { Eyebrow("Ещё"); Gap(6); Text(st.user, color = Nb.text, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        item { SectionTitle("Разделы") }
        items(links) { (label, path) ->
            NbCard(onClick = { open(path) }) { Text(label, color = Nb.text, fontSize = 16.sp) }
        }
        item { SectionTitle("Защита") }
        item {
            NbCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Открывать по отпечатку", color = Nb.text, fontSize = 16.sp)
                        Text("При запуске и после 5 минут в фоне", color = Nb.muted, fontSize = 12.5.sp)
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
        item { SectionTitle("Сервер") }
        item {
            NbCard {
                Text(api.base.substringAfter("://"), color = Nb.text2, fontSize = 14.sp)
                Gap(4)
                Text("Сменить сервер можно на экране входа: выйдите и нажмите «изменить» под кнопкой «Войти».", color = Nb.muted, fontSize = 12.5.sp)
            }
        }
        item {
            Gap(8)
            BrandButton("Выйти", Modifier.fillMaxWidth()) {
                scope.launch { runCatching { api.post("/api/auth/logout") }; st.stage = Stage.LOGIN }
            }
            Gap(10)
            Text("Nebula ${BuildConfig.VERSION_NAME}", color = Nb.muted, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp))
        }
    }
}

