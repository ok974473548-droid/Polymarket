package com.kontur.market

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.withTimeoutOrNull

private val siteMenuIcons = mapOf(
    "/notify" to Ic.Bell, "/copy-trading" to Ic.Swap, "/search" to Ic.Search, "/watchlist" to Ic.Star,
    "/tags" to Ic.Grid, "/api" to Ic.More, "/analytics" to Ic.Trend, "/calendar" to Ic.Clock, "/arbitrage" to Ic.Bolt, "/wallets" to Ic.Bank, "/admin" to Ic.People, "/settings" to Ic.Sliders,
)
private val siteMenuNotes = mapOf(
    "/notify" to "Копии, сделки, автопилот", "/copy-trading" to "Повторять сделки трейдеров", "/search" to "Рынки, трейдеры, теги",
    "/watchlist" to "Отмеченные рынки и люди", "/tags" to "Все темы рынков", "/api" to "Адреса для своих программ",
    "/admin" to "Приглашения и доступ", "/analytics" to "Страх и жадность, развязки, расхождения",
    "/calendar" to "Что решится в ближайшие дни", "/arbitrage" to "Polymarket против Kalshi", "/wallets" to "Позиции на Polymarket и Limitless", "/settings" to "Вход, отпечаток, уведомления",
)

/** Аватар по имени: оттенок из первых букв, как в шапке (PilotSiteTop). */
internal fun siteAvatarHue(name: String): Int {
    val hues = listOf(210, 150, 280, 20, 330, 190, 45, 100)
    val seed = name.padEnd(4, '0').take(4).map { it.code.toString(16) }.joinToString("").take(4).toIntOrNull(16) ?: 0
    return hues[seed % hues.size]
}

/** 3.19: разделы меню группами — «Разделы», «Аналитика» (3.20) и «Аккаунт» (раньше — столбик кнопок разной ширины). */
internal fun siteMenuGroups(admin: Boolean, guest: Boolean): List<Pair<String, List<Pair<String, String>>>> {
    val links = siteMenuLinks(admin, guest)
    val account = setOf("/admin", "/settings", "/api")
    val insight = setOf("/analytics", "/calendar", "/arbitrage", "/wallets")
    // 3.20: разделы аналитики сайта 1.51 — своей группой, как в меню веб-приложения
    return listOf("Разделы" to links.filterNot { it.second in account || it.second in insight },
        "Аналитика" to links.filter { it.second in insight }, "Аккаунт" to links.filter { it.second in account })
        .filter { it.second.isNotEmpty() }
}

/**
 * 3.19 (новое меню): сверху — кто вошёл; ниже — сгруппированные строки со значком в цветном квадрате, пояснением и
 * стрелкой (уведомления — со счётчиком); выход — тихая строка, которую нужно удержать; внизу — версия.
 */
@Composable
internal fun SiteMenu(admin: Boolean, close: () -> Unit, open: (String) -> Unit, guest: Boolean = false, unread: Int = 0,
                      username: String? = null, logout: () -> Unit) {
    NbSheet("Меню", close, bodySpacing = 12.dp) {
        SiteMenuWho(username, admin, guest) { close(); logout() }
        for ((title, links) in siteMenuGroups(admin, guest)) {
            Text(title.uppercase(), Modifier.padding(start = 6.dp, top = 2.dp), color = Nb.muted, fontSize = 11.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            NbCard(contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                links.forEachIndexed { i, (label, path) ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 56.dp), color = Nb.tileLine)
                    SiteMenuRow(label, siteMenuNotes[path], siteMenuIcons[path] ?: Ic.More,
                        count = if (path == "/notify") unread else 0) { close(); open(path) }
                }
            }
        }
        if (!guest) SiteMenuLeave { close(); logout() }
        Text("Nebula ${MainActivity.VERSION} для Android", Modifier.fillMaxWidth(), color = Nb.muted, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SiteMenuWho(username: String?, admin: Boolean, guest: Boolean, signIn: () -> Unit) {
    NbCard(contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (guest || username == null) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(Nb.brandSoft), contentAlignment = Alignment.Center) {
                    Icon(Ic.People, null, Modifier.size(22.dp), tint = Nb.brandText)
                }
                Column(Modifier.weight(1f)) {
                    Text("Вы не вошли", color = Nb.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("Ставки, копирование и автопилот — после входа", color = Nb.muted, fontSize = 12.5.sp)
                }
                NbKey("Войти", small = true, onClick = signIn)
            } else {
                val hue = siteAvatarHue(username)
                Box(Modifier.size(44.dp).clip(CircleShape).background(Brush.linearGradient(listOf(
                    Color.hsl(hue.toFloat(), .70f, .55f), Color.hsl(((hue + 60) % 360).toFloat(), .75f, .45f)))),
                    contentAlignment = Alignment.Center) {
                    Text(username.take(1).uppercase(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f)) {
                    Text(username, color = Nb.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (admin) "Администратор" else "Виртуальные счета", color = Nb.muted, fontSize = 12.5.sp)
                }
                if (admin) NbBadge("Админ", BadgeTone.WARNING)
            }
        }
    }
}

@Composable
private fun SiteMenuRow(label: String, note: String?, icon: ImageVector, count: Int = 0, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(14.dp))
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(Nb.brandSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(19.dp), tint = Nb.brandText)
        }
        Column(Modifier.weight(1f)) {
            Text(label, color = Nb.text, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, color = Nb.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (count > 0) Text(if (count > 99) "99+" else count.toString(),
            Modifier.clip(CircleShape).background(Nb.brand).padding(horizontal = 8.dp, vertical = 2.dp),
            color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Icon(Ic.Next, null, Modifier.size(14.dp), tint = Nb.muted)
    }
}

/** Выход: строка с красным текстом; держать 1,2 с — она заполняется; короткое нажатие подсказывает. */
@Composable
private fun SiteMenuLeave(onConfirm: () -> Unit) {
    var held by remember { mutableStateOf(false) }
    var told by remember { mutableStateOf(false) }
    val confirm by rememberUpdatedState(onConfirm)
    val view = androidx.compose.ui.platform.LocalView.current
    val progress by animateFloatAsState(if (held) 1f else 0f, tween(if (held) 1200 else 200, easing = LinearEasing), label = "leave")
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).nbTile(shape)
        .drawBehind { drawRect(Nb.red.copy(alpha = .12f), size = size.copy(width = size.width * progress)) }
        .semantics { role = Role.Button; contentDescription = "Выйти из аккаунта"; onClick { confirm(); true } }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown().consume()
                held = true
                try {
                    val done = withTimeoutOrNull(1200L) { waitForUpOrCancellation(); false } ?: true
                    if (done) { if (DisplayPrefs.vibration) view.feel(Feel.Confirm); confirm() } else told = true
                } finally { held = false }
            }
        }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Ic.Back, null, Modifier.size(18.dp), tint = Nb.red)
        Text("Выйти", Modifier.weight(1f), color = Nb.red, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
        Text(if (told) "Удерживайте" else "удерживайте", color = if (told) Nb.red else Nb.muted, fontSize = 12.5.sp)
    }
}
