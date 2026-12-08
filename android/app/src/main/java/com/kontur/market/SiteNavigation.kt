package com.kontur.market

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.unit.dp

internal val siteEnter = CubicBezierEasing(.05f, .7f, .1f, 1f)
internal val siteExit = CubicBezierEasing(.3f, 0f, .8f, .15f)

internal enum class Tab(val label: String, val path: String, val icon: ImageVector) {
    HOME("Главная", "/", Ic.Home),
    MARKETS("Рынки", "/markets", Ic.Chart),
    TRADERS("Трейдеры", "/traders", Ic.People),
    AUTOPILOT("Автопилот", "/autopilot", Ic.Pilot),
    PORTFOLIO("Портфель", "/portfolio", Ic.Wallet)
}

internal fun siteDockSection(route: String): Tab? {
    val path = route.substringBefore('?').substringBefore('#')
    return when {
        path.startsWith("/event/") || path.startsWith("/tags/") -> Tab.MARKETS
        path.startsWith("/traders/") -> Tab.TRADERS
        else -> Tab.entries.firstOrNull { it.path == path }
    }
}

@Composable
private fun dockIsLandscape(): Boolean = with(LocalConfiguration.current) {
    screenWidthDp <= 760 && screenHeightDp <= 500 && screenWidthDp > screenHeightDp
}

@Composable
internal fun SiteDockHost(
    tab: Tab?, select: (Tab) -> Unit, menu: () -> Unit, modifier: Modifier = Modifier,
    accessory: @Composable () -> Unit = {}, hold: ((Tab) -> Unit)? = null, content: @Composable () -> Unit,
) {
    val undo = LocalUndo.current
    FloatingPanelLayout(modifier, panel = {
        // И2 / И8: «Вернуть» and the running-now capsule sit above the dock; the dock itself does not change.
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            OfflineStrip()
            undo?.let { UndoStrip(it) }
            accessory()
            SiteDock(tab, select, menu, hold = hold)
        }
    }, content = content)
}

internal val LocalPanelInset = compositionLocalOf { 0.dp }

@Composable
internal fun PaddingValues.withPanelInset(): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction), end = calculateEndPadding(direction),
        top = calculateTopPadding(), bottom = calculateBottomPadding() + LocalPanelInset.current,
    )
}

/** Reserve the measured capsule at the end of the list while the viewport extends behind it. */
@Composable
internal fun FloatingPanelLayout(
    modifier: Modifier = Modifier, panel: @Composable () -> Unit, content: @Composable () -> Unit,
) {
    val outerInset = LocalPanelInset.current
    val density = LocalDensity.current
    val panelHeight = remember { mutableIntStateOf(0) }
    Box(modifier.fillMaxSize()) {
        val inset = outerInset + with(density) { panelHeight.intValue.toDp() }
        CompositionLocalProvider(LocalPanelInset provides inset, content = content)
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = outerInset)
            .onSizeChanged { panelHeight.intValue = it.height }) { panel() }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun SiteDock(tab: Tab?, select: (Tab) -> Unit, menu: () -> Unit, modifier: Modifier = Modifier, hold: ((Tab) -> Unit)? = null) {
    val landscape = dockIsLandscape()
    BoxWithConstraints(modifier.fillMaxWidth().navigationBarsPadding()) {
        // Leave a little rounding room when fitting six 48 dp touch targets across a narrow window.
        val sideBudget = ((maxWidth - 290.dp) / 2).coerceAtLeast(0.dp)
        val margin = minOf(if (landscape) 12.dp else 10.dp, sideBudget * .6f)
        val innerMargin = minOf(if (landscape) 4.dp else 6.dp, sideBudget - margin)
        Row(
            Modifier.fillMaxWidth()
                .padding(start = margin, end = margin, bottom = if (landscape) 6.dp else 10.dp)
                .height(if (landscape) 50.dp else 62.dp)
                .clip(CircleShape).background(Color(0xF2FFFFFF)).border(1.dp, Nb.line, CircleShape)
                .padding(horizontal = innerMargin).selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (item in Tab.entries) {
                val selected = item == tab
                Box(
                    Modifier.weight(1f).height(48.dp).clip(CircleShape)
                        .background(if (selected) Nb.brandSoft else Color.Transparent)
                        .then(if (hold != null && item == Tab.PORTFOLIO) Modifier
                            .semantics { this.selected = selected; role = Role.Tab }
                            .combinedClickable(onLongClickLabel = "Итог дня вибрацией", onLongClick = { hold(item) }) { select(item) }
                        else Modifier.selectable(selected, role = Role.Tab) { select(item) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(item.icon, item.label, Modifier.size(20.dp), tint = if (selected) Nb.text else Nb.muted)
                }
            }
            IconButton(menu, Modifier.weight(1f).height(48.dp)) {
                Icon(Ic.Menu, "Меню", Modifier.size(20.dp), tint = Nb.muted)
            }
        }
    }
}

private val siteMenuIcons = mapOf(
    "/notify" to Ic.Bell, "/copy-trading" to Ic.Swap, "/search" to Ic.Search, "/watchlist" to Ic.Star,
    "/tags" to Ic.Grid, "/api" to Ic.More, "/admin" to Ic.People, "/settings" to Ic.Sliders,
)

/** 3.12: the menu holds what the dock does not (М2); leaving takes a hold, so a stray touch does not sign out (М1). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SiteMenu(admin: Boolean, close: () -> Unit, open: (String) -> Unit, guest: Boolean = false, unread: Int = 0,
                      logout: () -> Unit) {
    NbSheet("Меню", close, bodySpacing = 6.dp) {
        for ((label, path) in siteMenuLinks(admin, guest)) {
            val count = if (path == "/notify" && unread > 0) " · ${if (unread > 99) "99+" else unread}" else ""
            PilotButton(label + count, icon = siteMenuIcons[path] ?: Ic.More) { close(); open(path) }
        }
        if (guest) NbSheetButton("Войти", Modifier.fillMaxWidth()) { close(); logout() }
        else HoldButton("Удерживайте, чтобы выйти", Modifier.fillMaxWidth(), danger = true) { close(); logout() }
        Text("Nebula ${MainActivity.VERSION} для Android", Modifier.fillMaxWidth().padding(top = 4.dp),
            color = Nb.muted, fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
