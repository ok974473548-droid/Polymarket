package com.kontur.market

import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.net.URLDecoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class EventLinkPreview(
    val title: String, val label: String, val price: Double?, val change: Double?, val volume: Double?, val end: String?,
) {
    val delta: String? get() = change?.takeIf { abs(it) >= .005 }?.let {
        (if (it > 0) "+" else "−") + abs(marketJsRound(it * 100)) + " п. за сутки"
    }
}

internal fun eventLinkSlug(route: String?): String? {
    val path = route?.substringBefore('?')?.substringBefore('#') ?: return null
    val encoded = path.removePrefix("/event/")
    if (encoded == path || encoded.isEmpty() || '/' in encoded) return null
    return try {
        URLDecoder.decode(encoded.replace("+", "%2B"), Charsets.UTF_8.name()).takeIf(String::isNotBlank)
    } catch (_: IllegalArgumentException) {
        null
    }
}

internal fun eventPreviewData(response: JSONObject): EventLinkPreview? {
    val event = response.optJSONObject("data") ?: response
    val contracts = event.optJSONArray("contracts").list()
    val contract = contracts.firstOrNull { !it.optBoolean("closed") } ?: contracts.firstOrNull() ?: return null
    val chance = marketPrice(contract.optJSONArray("outcomes")?.optJSONObject(0))
    return EventLinkPreview(
        title = event.optString("title"),
        label = contract.optString("label").takeUnless { contract.isNull("label") }.orEmpty().ifBlank { "шанс «Да»" },
        price = chance,
        change = contract.optDouble("change24h").takeIf(Double::isFinite),
        volume = event.optDouble("volume").takeIf(Double::isFinite),
        end = event.optString("end").takeUnless { event.isNull("end") || it.isBlank() },
    )
}

internal fun eventPreviewDate(end: String, zone: ZoneId = ZoneId.systemDefault()): String? {
    val date = runCatching { Instant.parse(end).atZone(zone).toLocalDate() }.getOrNull()
        ?: runCatching { LocalDate.parse(end) }.getOrNull()
        ?: return null
    return date.format(DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru-RU")))
}

/** Requests live in the host scope so leaving an anchor does not discard an in-flight response. */
internal class EventPreviewCache(
    private val scope: CoroutineScope,
    private val fetch: suspend (String) -> JSONObject,
) {
    private val lock = Mutex()
    private val requests = mutableMapOf<String, Deferred<EventLinkPreview?>>()

    suspend fun load(slug: String): EventLinkPreview? {
        val request = lock.withLock {
            requests.getOrPut(slug) {
                scope.async(start = CoroutineStart.LAZY) {
                    try {
                        eventPreviewData(fetch("/api/event?slug=" + marketEncode(slug)))
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        lock.withLock { requests.remove(slug) }
                        null
                    }
                }
            }
        }
        return request.await()
    }
}

private data class PositionedEventPreview(val data: EventLinkPreview, val anchor: Rect)

private class EventLinkPreviewState(private val scope: CoroutineScope, private val cache: EventPreviewCache) {
    private var owner: Any? = null
    private var pending: Job? = null
    var shown by mutableStateOf<PositionedEventPreview?>(null)
        private set

    fun enter(target: Any, slug: String, anchor: Rect) {
        clear()
        owner = target
        pending = scope.launch {
            delay(450)
            val preview = cache.load(slug)
            if (owner === target && preview != null) shown = PositionedEventPreview(preview, anchor)
        }
    }

    fun exit(target: Any) {
        if (owner === target) clear()
    }

    private fun clear() {
        pending?.cancel()
        pending = null
        shown = null
        owner = null
    }
}

private val LocalEventLinkPreview = compositionLocalOf<EventLinkPreviewState?> { null }

@Composable
internal fun EventLinkPreviewHost(api: Api, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val server = api.base
    val state = remember(api, server, scope) {
        EventLinkPreviewState(scope, EventPreviewCache(scope, api::obj))
    }
    val active = LocalConfiguration.current.screenWidthDp > 760 && !LocalStill.current
    CompositionLocalProvider(LocalEventLinkPreview provides state.takeIf { active }) { TraderLinkPreviewHost(api, content) }
    if (active) state.shown?.let { EventPreviewPopup(it.data, it.anchor) }
}

@Composable
internal fun Modifier.eventLinkPreview(route: String?): Modifier {
    if (route?.startsWith("/traders/") == true) return traderLinkPreview(route.substringAfter("/traders/").substringBefore('?'))
    val state = LocalEventLinkPreview.current ?: return this
    val slug = remember(route) { eventLinkSlug(route) } ?: return this
    val target = remember(state, slug) { Any() }
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val mode = LocalInputModeManager.current
    var focused by remember { mutableStateOf(false) }
    var anchor by remember(target) { mutableStateOf<Rect?>(null) }
    val active = (hovered || focused && mode.inputMode == InputMode.Keyboard) && anchor != null
    LaunchedEffect(active, target) {
        if (active) anchor?.let { state.enter(target, slug, it) }
        else state.exit(target)
    }
    DisposableEffect(state, target) { onDispose { state.exit(target) } }
    return hoverable(source).onFocusChanged { focused = it.isFocused }.onGloballyPositioned { coordinates ->
        val bounds = coordinates.boundsInWindow().takeIf { it.width > 0 && it.height > 0 }
        if (anchor != null && anchor != bounds) state.exit(target)
        anchor = bounds
    }.onKeyEvent { event ->
        if (event.key == Key.Escape && event.type == KeyEventType.KeyDown && active) {
            state.exit(target)
            true
        } else false
    }
}

@Composable
private fun EventPreviewPopup(data: EventLinkPreview, anchor: Rect) {
    val shape = RoundedCornerShape(14.dp)
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    val position = remember(anchor, gap) { EventPreviewPosition(anchor, gap) }
    Popup(position, properties = PopupProperties(
        flags = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        dismissOnClickOutside = false,
    )) {
        Column(Modifier.width(280.dp).shadow(14.dp, shape).background(Color(0xF51E182C), shape)
            .border(1.dp, Nb.line, shape).semantics { paneTitle = "Предпросмотр рынка" }.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(data.title, color = Nb.text, fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(eventPercent(data.price), color = Nb.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-.5).sp)
                data.delta?.let { Text(it, color = Nb.sign(data.change ?: 0.0), fontSize = 12.5.sp) }
            }
            val date = data.end?.let { eventPreviewDate(it) }?.let { " · до $it" }.orEmpty()
            val volume = data.volume?.let(::eventCompact) ?: "—"
            Text("${data.label} · объём $volume$date", color = Nb.muted, fontSize = 12.5.sp, lineHeight = 16.sp)
        }
    }
}

private class EventPreviewPosition(private val anchor: Rect, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val below = anchor.bottom.roundToInt() + gap
        val maxY = (windowSize.height - popupContentSize.height - gap).coerceAtLeast(gap)
        val above = anchor.top.roundToInt() - popupContentSize.height - gap
        val maxX = (windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap)
        return IntOffset(anchor.left.roundToInt().coerceIn(gap, maxX), (if (below > maxY) above else below).coerceIn(gap, maxY))
    }
}
