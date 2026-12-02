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
    var dockCompact by mutableStateOf(false)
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
    Column(Modifier.fillMaxWidth().background(Color(0xFF0E0916))) {
        Row(Modifier.fillMaxWidth().height(55.dp).padding(start = 6.dp, end = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            if (!compact) {
                Row(Modifier.height(44.dp).clickable(role = Role.Button, onClick = home)
                    .semantics { contentDescription = "Nebula — на главную" },
                    verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.nebula_mark), null, Modifier.size(46.dp))
                    Text("Nebula", color = Nb.text, fontSize = 16.sp, letterSpacing = (-.4).sp, fontWeight = FontWeight.Bold)
                }
                val shape = RoundedCornerShape(10.dp)
                Row(Modifier.weight(1f).height(44.dp).clip(shape).background(Color(0xB815121A)).border(1.dp, Nb.line, shape)
                    .clickable(role = Role.Button, onClick = search).padding(horizontal = 9.dp)
                    .semantics { contentDescription = "Умный поиск: рынки, трейдеры, теги" },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Ic.Search, null, Modifier.size(16.dp), Nb.muted)
                    Text("Поиск рынков и трейдеров", color = Nb.muted, fontSize = 14.sp, letterSpacing = 0.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(44.dp).clickable(role = Role.Button, onClick = notifications), contentAlignment = Alignment.Center) {
                    Icon(Ic.Bell, "Уведомления", Modifier.size(18.dp), Nb.muted)
                    if (unread > 0) Text(if (unread > 9) "9+" else unread.toString(),
                        Modifier.align(Alignment.TopEnd).background(Nb.brand, CircleShape).padding(horizontal = 4.dp),
                        color = Color.White, fontSize = 10.sp)
                }
            } else Spacer(Modifier.weight(1f))
            val hues = listOf(210, 150, 280, 20, 330, 190, 45, 100)
            val seed = username.padEnd(4, '0').take(4).map { it.code.toString(16) }.joinToString("").take(4).toInt(16)
            val hue = hues[seed % hues.size]
            Row(Modifier.size(50.dp, 44.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = account)
                .semantics { contentDescription = "Меню аккаунта" },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(Brush.linearGradient(listOf(
                    Color.hsl(hue.toFloat(), .70f, .55f), Color.hsl(((hue + 60) % 360).toFloat(), .75f, .45f),
                ))))
                Text("⌄", color = Nb.muted, fontSize = 12.sp)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(listOf(
            Color.Transparent, Nb.brand.copy(alpha = .48f), Nb.brand2.copy(alpha = .34f), Nb.brand3.copy(alpha = .24f), Color.Transparent,
        ))))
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
    val shape = RoundedCornerShape(24.dp)
    Row(modifier.clip(shape).background(Color(0xDB181226)).border(1.dp, Color(0x29E5E0FF), shape)
        .animateContentSize(tween(if (LocalStill.current) 0 else 500, easing = siteEnter)).padding(6.dp)
        .semantics { contentDescription = "Действия страницы" },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        PilotToolbarButton(if (enabled) "Пауза" else "Включить", if (enabled) Ic.Pause else Ic.Play,
            primary = !enabled, enabled = !busy, onHold = pause.takeIf { enabled }, onClick = toggle)
        PilotToolbarButton("Настроить", Ic.Sliders, iconOnly = true, onClick = settings)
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
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.height(44.dp).then(if (iconOnly) Modifier.width(44.dp) else Modifier)
        .graphicsLayer { scaleX = progress; scaleY = progress; alpha = if (enabled) 1f else .5f }
        .clip(shape).then(if (primary) Modifier.background(Nb.grad) else Modifier.background(Color(0x12FFFFFF)))
        .holdToAction(enabled, Role.Button, label.takeIf { iconOnly }, { held = it }, onClick, onHold),
        contentAlignment = Alignment.Center) {
        if (held) Box(Modifier.matchParentSize().background(Color(0x09FFFFFF)))
        Row(Modifier.padding(horizontal = if (iconOnly) 0.dp else 15.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, label.takeIf { iconOnly }, Modifier.size(if (iconOnly) 18.dp else 16.dp), Nb.text)
            if (!iconOnly) Text(label, color = Nb.text, fontSize = 14.sp, letterSpacing = 0.sp, fontWeight = FontWeight(750))
        }
    }
}

@Composable
internal fun PilotUndoNotice(resumed: Boolean, seconds: Int, busy: Boolean, undo: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val tint = if (resumed) Color(0xFFC3F5D8) else Color(0xFFFDE7B0)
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
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(shape).background(Color(0xF0191426))
        .border(1.dp, Nb.line, shape).semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Nb.brand))
            Text(text, color = Nb.text, fontSize = 13.sp, letterSpacing = 0.sp)
        }
        Box(Modifier.fillMaxWidth(.89f).height(2.dp).background(Nb.grad))
    }
}
