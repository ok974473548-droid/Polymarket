package com.kontur.market

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun GuestRoutes(api: Api, st: AppState, signedIn: () -> Unit) {
    val route = st.overlay ?: "/"
    val path = route.substringBefore('?')
    var trail by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var login by rememberSaveable { mutableStateOf(false) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var palette by rememberSaveable { mutableStateOf(false) }
    val searchSession = rememberSearchSession()
    val showLogin = { login = true }
    val open: (String) -> Unit = { next ->
        if (next != route) {
            trail = ArrayList(trail + route)
            st.overlay = next
        }
    }
    val headerOpen: (String) -> Unit = { if (it == "/search") palette = true else open(it) }
    SiteKeyHost(enabled = !login && !menu && !palette, openSearch = { palette = true }, open = open)
    val dockSection = siteDockSection(path)
    BackHandler(enabled = route != "/" || trail.isNotEmpty()) {
        st.overlay = trail.lastOrNull()
        trail = ArrayList(trail.dropLast(1))
    }
    if (path == "/autopilot" || path == "/portfolio") {
        AutopilotGuest(api, signedIn, { open("/") }, section = if (path == "/autopilot") Tab.AUTOPILOT else Tab.PORTFOLIO, navigate = open,
            openMenu = { menu = true }, openPalette = { palette = true })
    } else {
        SiteDockHost(dockSection, { open(it.path) }, { menu = true }) {
            Column(Modifier.fillMaxSize()) {
                if (path !in setOf("/admin", "/join", "/api") && !path.startsWith("/event/") && !path.startsWith("/traders/"))
                    SitePageBar("", null, headerOpen, showLogin) {}
                Box(Modifier.weight(1f)) {
                    MarketPageTransition(route) { page ->
                        val replace: (String) -> Unit = { next -> st.replacePage(page, next) }
                        val path = page.substringBefore('?')
                        val uri = remember(page) { Uri.parse(page) }
                        when {
                            path == "/" -> HomeScreen(api, {}, open, uri.getQueryParameter("show") == "traders",
                                { replace(if (it) "/?show=traders" else "/") }, guest = true, onLogin = showLogin)
                            path == "/join" -> key(page) {
                                JoinScreen(api, uri.getQueryParameter("invite").orEmpty(), open, showLogin) {
                                    st.overlay = null
                                    signedIn()
                                }
                            }
                            path == "/admin" -> PeopleAccess("", headerOpen, showLogin)
                            path == "/api" -> ApiGuide(api, "", headerOpen, showLogin)
                            path.startsWith("/event/") -> EventScreen(api, page, {}, headerOpen, guest = true, login = showLogin)
                            path.startsWith("/traders/") -> TraderScreen(api, page, "", true, showLogin, headerOpen, showLogin)
                            path == "/traders" -> TradersScreen(api, {}, open, page, replace, guest = true, onLogin = showLogin)
                            path == "/markets" || path.startsWith("/tags/") -> BrowseMarketsScreen(api, page, replace, open, {}, guest = true, login = showLogin)
                            path == "/tags" -> BrowseTagsScreen(api, page, replace, open, {}, guest = true, login = showLogin)
                            path == "/watchlist" -> WatchlistScreen(api, {}, open, page, replace, guest = true, login = showLogin)
                            path == "/analytics" -> AnalyticsScreen(api, {}, open)
                            path == "/calendar" -> CalendarScreen(api, page, replace, {}, open)
                            path == "/arbitrage" -> ArbitrageScreen(api, page, replace, {}, open)
                            path == "/search" -> SearchScreen(api, {}, open, page, replace, guest = true, login = showLogin, session = searchSession)
                            else -> {
                                val (title, note) = when (path) {
                                    "/copy-trading/new" -> "Копирование сделок" to "Войдите, чтобы настроить копирование."
                                    "/copy-trading", "/copy" -> "Копирование сделок" to "Войдите, чтобы копировать сделки трейдеров на виртуальный счёт."
                                    "/settings", "/app-settings" -> "Настройки" to "Войдите, чтобы настроить вход и приложение."
                                    "/wallets" -> "Мои кошельки" to "Войдите, чтобы подключить кошельки Polymarket и Limitless."
                                    else -> "Вход в Nebula" to "Войдите, чтобы открыть этот раздел."
                                }
                                Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 48.dp)) {
                                    PeopleGate(title, note, "Войти", Ic.Shield, action = showLogin)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (menu) SiteMenu(false, { menu = false }, open, guest = true) { menu = false; login = true }
    if (palette) SearchPalette(api, "", true, searchSession, { palette = false }, open, { palette = false; login = true }, {})
    if (login) PilotLoginSheet(api, { login = false }, { login = false; signedIn() })
}
