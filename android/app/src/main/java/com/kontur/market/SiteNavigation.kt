package com.kontur.market

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val siteEnter = CubicBezierEasing(.05f, .7f, .1f, 1f)
internal val siteExit = CubicBezierEasing(.3f, 0f, .8f, .15f)

internal enum class Tab(val label: String, val path: String, val icon: ImageVector) {
    HOME("Главная", "/", Ic.Home),
    MARKETS("Рынки", "/markets", Ic.Chart),
    TRADERS("Трейдеры", "/traders", Ic.People),
    AUTOPILOT("Автопилот", "/autopilot", Ic.Pilot),
    PORTFOLIO("Портфель", "/portfolio", Ic.Wallet)
}

@Composable
internal fun SiteDock(
    tab: Tab?, compact: Boolean, expand: () -> Unit, select: (Tab) -> Unit, menu: () -> Unit, search: () -> Unit,
    hideSearch: Boolean = false,
) {
    val screen = LocalConfiguration.current
    val shortLandscape = screen.screenWidthDp <= 760 && screen.screenHeightDp <= 500 && screen.screenWidthDp > screen.screenHeightDp
    val shrunk = compact && tab != null && screen.screenWidthDp <= 760
    val height = if (shortLandscape) 50.dp else 62.dp
    val margin = if (shortLandscape) 12.dp else 10.dp
    val inset = if (shortLandscape) 6.dp else 10.dp
    val transition = if (LocalStill.current) 0 else 500
    val fill = Color(0xC7181226)
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(start = margin, end = margin, top = 0.dp, bottom = inset),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.animateContentSize(tween(transition, easing = siteEnter))
                    .then(if (shrunk) Modifier.wrapContentWidth() else Modifier.fillMaxWidth())
                    .height(height).clip(CircleShape).background(fill)
                    .border(1.dp, Nb.line, CircleShape).padding(if (shortLandscape) 4.dp else 6.dp).selectableGroup(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (item in Tab.entries) {
                    if (shrunk && item != tab) continue
                    val active = item == tab
                    Row(
                        (if (shrunk) Modifier else Modifier.weight(1f)).fillMaxHeight().clip(CircleShape)
                            .background(if (active) Nb.brandSoft else Color.Transparent)
                            .selectable(active, role = Role.Tab, onClick = { if (shrunk) expand() else select(item) })
                            .then(if (shrunk) Modifier.padding(horizontal = 18.dp) else Modifier),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(item.icon, if (shrunk) null else item.label, Modifier.size(20.dp), tint = if (active) Nb.text else Nb.muted)
                        if (shrunk) { Spacer(Modifier.width(6.dp)); Text(item.label, color = Nb.text, fontSize = 13.sp) }
                    }
                }
                if (!shrunk) IconButton(menu, Modifier.weight(1f)) { Icon(Ic.Menu, "Меню", Modifier.size(20.dp), tint = Nb.muted) }
            }
        }
        if (hideSearch) Spacer(Modifier.size(height)) else {
            IconButton(search, Modifier.size(height).background(fill, CircleShape).border(1.dp, Nb.line, CircleShape)) {
                Icon(Ic.Search, "Поиск рынков и трейдеров", Modifier.size(21.dp), tint = Nb.text)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SiteMenu(admin: Boolean, close: () -> Unit, open: (String) -> Unit, guest: Boolean = false, logout: () -> Unit) {
    val links = listOf(
        Triple("Рынки", "/markets", Ic.Chart), Triple("Трейдеры", "/traders", Ic.People),
        Triple("Копирование", "/copy-trading", Ic.Swap), Triple("Автопилот", "/autopilot", Ic.Pilot),
        Triple("Портфель", "/portfolio", Ic.Wallet), Triple("Поиск", "/search", Ic.Search),
        Triple("Избранное", "/watchlist", Ic.Star), Triple("Теги", "/tags", Ic.Grid),
        Triple("API", "/api", Ic.More),
    ) + (if (admin) listOf(Triple("Пользователи", "/admin", Ic.People)) else emptyList()) +
        (if (guest) emptyList() else listOf(Triple("Настройки", "/settings", Ic.Sliders)))
    NbSheet("Меню", close, bodySpacing = 6.dp) {
        for ((label, path, icon) in links) {
            PilotButton(label, icon = icon) { close(); open(path) }
        }
        NbSheetButton(if (guest) "Войти" else "Выйти", Modifier.fillMaxWidth(), danger = !guest) { close(); logout() }
    }
}
