package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import org.json.JSONObject
import kotlin.math.roundToInt

private data class TraderAnchor(val owner: Any, val wallet: String, val bounds: Rect)
private val LocalTraderAnchor = staticCompositionLocalOf<((Any, String, Rect?) -> Unit)?> { null }
private val traderWallet = Regex("0x[0-9a-fA-F]{40}")

@Composable
internal fun TraderLinkPreviewHost(api: Api, content: @Composable () -> Unit) {
    var current by remember(api, api.base) { mutableStateOf<TraderAnchor?>(null) }
    val cache = remember(api, api.base) { mutableMapOf<String, JSONObject>() }
    val change: (Any, String, Rect?) -> Unit = remember(api, api.base) {
        { owner, wallet, bounds ->
            if (bounds != null) current = TraderAnchor(owner, wallet, bounds)
            else if (current?.owner === owner) current = null
        }
    }
    CompositionLocalProvider(LocalTraderAnchor provides change, content = content)
    if (LocalOnBackPressedDispatcherOwner.current != null) BackHandler(current != null) { current = null }
    current?.let { TraderHoverPopup(api, it.wallet, it.bounds, cache) {} }
}

@Composable
internal fun Modifier.traderLinkPreview(wallet: String?, fallback: ((Rect?) -> Unit)? = null): Modifier {
    val change = LocalTraderAnchor.current ?: return ratingHover(fallback)
    if (wallet == null || !traderWallet.matches(wallet)) return this
    val owner = remember(wallet) { Any() }
    return ratingHover { change(owner, wallet, it) }
}

/** Mouse and keyboard use the cached brief while touch uses the row's actions. */
@Composable
internal fun Modifier.ratingHover(change: ((Rect?) -> Unit)?): Modifier {
    if (change == null) return this
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val input = LocalInputModeManager.current
    val action by rememberUpdatedState(change)
    var focused by remember { mutableStateOf(false) }
    val anchor = remember { arrayOfNulls<Rect>(1) }
    val active = hovered || focused && input.inputMode == InputMode.Keyboard
    LaunchedEffect(active) {
        delay(if (active) 400 else 180)
        action(if (active) anchor[0] else null)
    }
    DisposableEffect(Unit) { onDispose { action(null) } }
    return hoverable(source).onFocusChanged { focused = it.isFocused }.onGloballyPositioned {
        val bounds = it.boundsInWindow()
        if (active && anchor[0]?.let { old -> old.top != bounds.top } == true) action(null)
        anchor[0] = bounds
    }.onKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && active) { action(null); true } else false
    }
}

@Composable
internal fun TraderHoverPopup(api: Api, wallet: String, anchor: Rect, cache: MutableMap<String, JSONObject>, onSignedOut: () -> Unit) {
    val data = rememberLoad(api.base, wallet, everySec = Int.MAX_VALUE, onSignedOut = onSignedOut) {
        cache[wallet] ?: api.obj("/api/trader/brief?wallet=${traderEncode(wallet)}").also { cache[wallet] = it }
    }
    val row = data.data ?: return
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    val position = remember(anchor, gap) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val maxX = (windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap)
                val above = anchor.top.roundToInt() - gap - popupContentSize.height
                val below = anchor.bottom.roundToInt() + gap
                val top = if (below + popupContentSize.height > windowSize.height && above >= gap) above else below
                return IntOffset(anchor.left.roundToInt().coerceIn(gap, maxX), top.coerceIn(gap, (windowSize.height - popupContentSize.height).coerceAtLeast(gap)))
            }
        }
    }
    val pnl = traderValue(row, "pnl")
    val settled = row.optInt("settled")
    val style = RoundedCornerShape(14.dp)
    Popup(popupPositionProvider = position, properties = PopupProperties(focusable = false)) {
        Column(Modifier.width(260.dp).shadow(8.dp, style).clip(style).background(Nb.card).border(1.dp, Nb.line, style).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                RatingAvatar(row, 34.dp)
                Column {
                    Text(ratingName(row), color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(ratingText(row, "kind_label").ifBlank { "трейдер Polymarket" }, color = Nb.muted, fontSize = 11.5.sp)
                }
            }
            val values = listOf(
                "Итог" to (pnl?.let { ratingCompact(it) } ?: "—"),
                "ROI" to (traderValue(row, "roi")?.let { "${(it * 100).roundToInt()}%" } ?: "—"),
                "Победы" to if (settled > 0) "${(row.optDouble("wins", 0.0) * 100 / settled).roundToInt()}%" else "—",
                "В неделю" to (traderValue(row, "per_week")?.let { ratingNumber(it, if (it < 10) 1 else 0) } ?: "—"),
            )
            values.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((label, value) in pair) Column(Modifier.weight(1f)) {
                        Text(label, color = Nb.muted, fontSize = 11.5.sp)
                        Text(value, color = if (label == "Итог" && pnl != null) Nb.sign(pnl) else Nb.text2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            traderValue(row, "score")?.takeIf { it > 0 }?.let { Text("Оценка Nebula ${it.roundToInt()}", color = Nb.text2, fontSize = 12.5.sp) }
        }
    }
}
