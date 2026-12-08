package com.kontur.market

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

internal data class PilotCapsulePresentation(
    val summary: JSONObject?,
    val period: String,
    val account: JSONObject,
    val expanded: Boolean,
    val copy: JSONObject?,
)

internal class PilotChrome {
    var capsule by mutableStateOf<PilotCapsulePresentation?>(null)
    var toggleCapsule: () -> Unit = {}
    var scrollToTop: () -> Unit = {}
}

internal val LocalPilotChrome = staticCompositionLocalOf<PilotChrome?> { null }
internal val LocalPilotModalOpen = staticCompositionLocalOf { false }

@Composable
internal fun PilotSiteTop(
    username: String,
    compact: Boolean,
    home: () -> Unit,
    search: () -> Unit,
    notifications: () -> Unit,
    account: () -> Unit,
    unread: Int = 0,
) {
    // Lab 11 «8б»: a white capsule with search (bell and account inside it); on scroll the screen puts its name and
    // figure in the same capsule (PortfolioCapsule over this row)
    val hues = listOf(210, 150, 280, 20, 330, 190, 45, 100)
    val seed = username.padEnd(4, '0').take(4).map { it.code.toString(16) }.joinToString("").take(4).toInt(16)
    val hue = hues[seed % hues.size]
    val avatar = @Composable {
        Row(Modifier.height(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = account)
            .semantics { contentDescription = "Меню аккаунта" }.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Brush.linearGradient(listOf(
                Color.hsl(hue.toFloat(), .70f, .55f), Color.hsl(((hue + 60) % 360).toFloat(), .75f, .45f),
            ))))
            Text("⌄", color = Nb.muted, fontSize = 12.sp)
        }
    }
    Row(Modifier.fillMaxWidth().background(Nb.bg).height(56.dp).padding(start = 6.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!compact) {
            Box(Modifier.size(44.dp).clickable(role = Role.Button, onClick = home)
                .semantics { contentDescription = "Nebula — на главную" }, contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.nebula_mark), null, Modifier.size(42.dp))
            }
            val pill = RoundedCornerShape(50)
            Row(Modifier.weight(1f).height(46.dp).padding(bottom = 2.dp).nbTile(pill, edge = 2.dp).padding(start = 14.dp, end = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button, onClick = search)
                    .semantics { contentDescription = "Умный поиск: рынки, трейдеры, теги" },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Ic.Search, null, Modifier.size(16.dp), Nb.muted)
                    Text("Поиск рынков и трейдеров", color = Nb.muted, fontSize = 14.sp, letterSpacing = 0.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = notifications), contentAlignment = Alignment.Center) {
                    Icon(Ic.Bell, "Уведомления", Modifier.size(18.dp), Nb.muted)
                    if (unread > 0) Text(if (unread > 9) "9+" else unread.toString(),
                        Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 2.dp).background(Nb.brand, CircleShape).padding(horizontal = 4.dp),
                        color = Color.White, fontSize = 11.sp)
                }
                avatar()
            }
        } else {
            Spacer(Modifier.weight(1f))
            avatar()
        }
    }
}

@Composable
internal fun PilotToolbar(
    enabled: Boolean,
    busy: Boolean,
    toggle: () -> Unit,
    pause: () -> Unit,
    settings: () -> Unit,
    money: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Lab 11 «9а»: a row of keys — white «Пауза» and «Правила», the accent «Деньги»
    val shape = RoundedCornerShape(22.dp)
    Row(modifier.clip(shape).background(Nb.bg.copy(alpha = .92f)).border(1.dp, Nb.tileLine, shape)
        .animateContentSize(tween(if (LocalStill.current) 0 else 500, easing = siteEnter)).padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 4.dp)
        .semantics { contentDescription = "Действия страницы" },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        PilotToolbarButton(if (enabled) "Пауза" else "Включить", if (enabled) Ic.Pause else Ic.Play,
            primary = !enabled, enabled = !busy, onHold = pause.takeIf { enabled }, onClick = toggle)
        PilotToolbarButton("Правила", Ic.Sliders, onClick = settings)
        PilotToolbarButton("Деньги", Ic.Wallet, primary = true, onClick = money)
    }
}

@Composable
private fun PilotToolbarButton(
    label: String,
    icon: ImageVector,
    primary: Boolean = false,
    iconOnly: Boolean = false,
    enabled: Boolean = true,
    onHold: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var held by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(if (held) .95f else 1f, tween(if (LocalStill.current) 0 else 500, easing = siteEnter),
        label = "toolbar hold")
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.height(47.dp).then(if (iconOnly) Modifier.width(44.dp) else Modifier)
        .graphicsLayer { scaleX = progress; scaleY = progress; alpha = if (enabled) 1f else .5f }
        .padding(bottom = 3.dp).nbKeyFace(shape, if (primary) Nb.brand else null, if (held) 1f else 0f)
        .holdToAction(enabled, Role.Button, label.takeIf { iconOnly }, { held = it }, onClick, onHold),
        contentAlignment = Alignment.Center) {
        if (held) Box(Modifier.matchParentSize().background(Color(0x091C1726)))
        Row(Modifier.padding(horizontal = if (iconOnly) 0.dp else 15.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val ink = if (primary) Color.White else Nb.text
            Icon(icon, label.takeIf { iconOnly }, Modifier.size(if (iconOnly) 18.dp else 16.dp), ink)
            if (!iconOnly) Text(label, color = ink, fontSize = 14.sp, letterSpacing = 0.sp, fontWeight = FontWeight(750))
        }
    }
}

@Composable
internal fun PilotUndoNotice(resumed: Boolean, seconds: Int, busy: Boolean, undo: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val tint = if (resumed) Color(0xFF1A9D51) else Color(0xFFA17917)
    val accent = if (resumed) Nb.green else PilotGold
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp).clip(shape)
        .background(accent.copy(alpha = if (resumed) .08f else .1f)).border(1.dp, accent.copy(alpha = .32f), shape)
        .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(if (resumed) Ic.Check else Ic.Pause, null, Modifier.size(15.dp), tint)
        Text(if (resumed) "Автопилот работает: новые копии снова делаются." else "Покупки остановлены. Продажи и погашения продолжаются.",
            Modifier.weight(1f), color = tint, fontSize = 13.5.sp, lineHeight = 20.sp, letterSpacing = 0.sp)
        if (!resumed && seconds > 0) NbSheetButton("Вернуть · $seconds", enabled = !busy, primary = false, onClick = undo)
    }
}

@Composable
internal fun PilotPauseNotice(text: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(17.dp)
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(shape).background(Color(0xF0FFFFFF))
        .border(1.dp, Nb.line, shape).semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Nb.brand))
            Text(text, color = Nb.text, fontSize = 13.sp, letterSpacing = 0.sp)
        }
        Box(Modifier.fillMaxWidth(.89f).height(2.dp).background(Nb.grad))
    }
}
