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
internal fun SiteDock(tab: Tab, compact: Boolean, expand: () -> Unit, select: (Tab) -> Unit, menu: () -> Unit, search: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.animateContentSize(tween(500, easing = siteEnter))
                    .then(if (compact) Modifier.wrapContentWidth() else Modifier.fillMaxWidth())
                    .height(58.dp).clip(CircleShape).background(Color(0xF0181226))
                    .border(1.dp, Nb.line, CircleShape).padding(4.dp).selectableGroup(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (item in Tab.entries) {
                    if (compact && item != tab) continue
                    val active = item == tab
                    Row(
                        (if (compact) Modifier else Modifier.weight(1f)).fillMaxHeight().clip(CircleShape)
                            .background(if (active) Nb.brandSoft else Color.Transparent)
                            .selectable(active, role = Role.Tab, onClick = { if (compact) expand() else select(item) })
                            .then(if (compact) Modifier.padding(horizontal = 14.dp) else Modifier),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(item.icon, if (compact) null else item.label, Modifier.size(20.dp), tint = if (active) Nb.text else Nb.muted)
                        if (compact) { Spacer(Modifier.width(6.dp)); Text(item.label, color = Nb.text, fontSize = 13.sp) }
                    }
                }
                if (!compact) IconButton(menu, Modifier.weight(1f)) { Icon(Ic.Menu, "Меню", Modifier.size(20.dp), tint = Nb.muted) }
            }
        }
        IconButton(search, Modifier.size(56.dp).background(Nb.cardTop, CircleShape).border(1.dp, Nb.line, CircleShape)) {
            Icon(Ic.Search, "Поиск рынков и трейдеров", tint = Nb.text)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SiteMenu(admin: Boolean, close: () -> Unit, open: (String) -> Unit, logout: () -> Unit) {
    val links = listOf("Рынки" to "/markets", "Трейдеры" to "/traders", "Копирование" to "/copy",
        "Автопилот" to "/autopilot", "Портфель" to "/portfolio", "Поиск" to "/search", "Избранное" to "/watchlist",
        "Теги" to "/tags", "API" to "/api") + (if (admin) listOf("Пользователи" to "/admin") else emptyList()) +
        listOf("Настройки" to "/app-settings")
    ModalBottomSheet(onDismissRequest = close, containerColor = Nb.bg2) {
        androidx.compose.foundation.lazy.LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp)) {
            item { SectionTitle("Меню") }
            links.chunked(2).forEach { pair ->
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((label, path) in pair) TextButton({ close(); open(path) }, Modifier.weight(1f)) { Text(label, color = Nb.text) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            item { TextButton(logout) { Text("Выйти", color = Nb.red) } }
        }
    }
}
