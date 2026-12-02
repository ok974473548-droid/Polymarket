package com.kontur.market

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale

internal enum class SiteMood { Calm, Up, Down }

internal fun siteMood(change: Double?): SiteMood = when {
    change == null || !change.isFinite() -> SiteMood.Calm
    change > .005 -> SiteMood.Up
    change < -.005 -> SiteMood.Down
    else -> SiteMood.Calm
}

private val skyEase = CubicBezierEasing(.42f, 0f, .58f, 1f)

/** Three subtle radial glows move on the same paths as the mobile website. */
@Composable
internal fun SiteSky(dayChange: Double?, modifier: Modifier = Modifier) {
    val still = LocalStill.current
    val transition = if (still) null else rememberInfiniteTransition(label = "nebula sky")
    val violet = transition?.animateFloat(0f, 1f, infiniteRepeatable(tween(48000, easing = skyEase), RepeatMode.Reverse), label = "violet sky")
    val pink = transition?.animateFloat(0f, 1f, infiniteRepeatable(tween(62000, easing = skyEase), RepeatMode.Reverse,
        StartOffset(20000, StartOffsetType.FastForward)), label = "pink sky")
    val teal = transition?.animateFloat(0f, 1f, infiniteRepeatable(tween(74000, easing = skyEase), RepeatMode.Reverse,
        StartOffset(40000, StartOffsetType.FastForward)), label = "account sky")
    val mood by animateColorAsState(when (siteMood(dayChange)) {
        SiteMood.Up -> Nb.green.copy(alpha = .08f)
        SiteMood.Down -> Nb.red.copy(alpha = .07f)
        SiteMood.Calm -> Nb.brand3.copy(alpha = .05f)
    }, tween(if (still) 0 else 2000, easing = siteEnter), label = "account result tint")
    Canvas(modifier.clipToBounds()) {
        val scale = maxOf(size.width, size.height)
        if (scale <= 0f) return@Canvas
        fun glow(center: Offset, baseRadius: Float, color: Color, t: Float) {
            val second = t >= .5f
            val fraction = if (second) (t - .5f) * 2 else t * 2
            val x = if (second) .04f - .07f * fraction else .04f * fraction
            val y = if (second) .03f + .02f * fraction else .03f * fraction
            val factor = if (second) 1.08f - .12f * fraction else 1f + .08f * fraction
            val point = center + Offset(x * scale, y * scale)
            val radius = baseRadius * scale * factor
            drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), point, radius), radius, point)
        }
        glow(Offset(.13f * scale, .07f * scale), .31f, Nb.brand.copy(alpha = .14f), violet?.value ?: 0f)
        glow(Offset(size.width - .11f * scale, .15f * scale), .27f, Nb.brand2.copy(alpha = .08f), pink?.value ?: 0f)
        glow(Offset(.49f * scale, size.height + .05f * scale), .29f, mood, teal?.value ?: 0f)
    }
}

internal data class SiteCapsuleFigure(val label: String, val value: String, val color: Color = Nb.text)
internal data class SiteCapsuleRequest(val title: String, val figure: SiteCapsuleFigure?, val details: List<SiteCapsuleFigure>, val onTop: () -> Unit)

internal class SitePageCapsuleState {
    var request by mutableStateOf<SiteCapsuleRequest?>(null)
        private set
    private var owner: Any? = null

    fun show(token: Any, value: SiteCapsuleRequest?) {
        if (value != null) { owner = token; request = value }
        else if (owner === token) { owner = null; request = null }
    }
}

internal val LocalSitePageCapsule = staticCompositionLocalOf<SitePageCapsuleState?> { null }

@Composable
internal fun TrackSiteCapsule(
    list: LazyListState, title: String, firstItemHeight: Int = 94,
    figure: SiteCapsuleFigure? = null, details: List<SiteCapsuleFigure> = emptyList(),
) {
    val host = LocalSitePageCapsule.current ?: return
    val token = remember(list) { Any() }
    val density = LocalDensity.current.density
    val still = LocalStill.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(list, host, title, figure, details, density, still) {
        snapshotFlow {
            val index = list.firstVisibleItemIndex
            val scrolled = list.firstVisibleItemScrollOffset / density
            index > 1 || (index == 1 && scrolled + firstItemHeight > 120) || (index == 0 && scrolled > 120)
        }.collect { shown -> host.show(token, if (shown) SiteCapsuleRequest(title, figure, details) {
            scope.launch { if (still) list.scrollToItem(0) else list.animateScrollToItem(0) }
        } else null) }
    }
    DisposableEffect(host, token) { onDispose { host.show(token, null) } }
}

internal fun siteCopyMessage(data: JSONObject): String? {
    fun string(key: String): String = if (data.isNull(key)) "" else data.optString(key)
    if (string("status") in setOf("", "skipped", "failed")) return null
    val side = if (string("side") == "sell") "Продажа" else "Копия"
    val who = string("who")
    val rawOutcome = string("outcome")
    val outcome = when (rawOutcome.lowercase(Locale.ROOT)) { "yes" -> "Да"; "no" -> "Нет"; else -> rawOutcome }
    val amount = data.optDouble("amount").takeIf { it.isFinite() && it > 0 }
    return listOfNotNull(side + if (who.isNotBlank()) ": $who" else "", outcome.takeIf { it.isNotBlank() },
        amount?.let { "$" + Fmt.shares(it) }, string("title").takeIf { it.isNotBlank() }).joinToString(" · ")
}

@Composable
internal fun rememberSiteCopyPulse(api: Api, enabled: Boolean, onAccountChanged: () -> Unit = {}): String? {
    val accountChanged by rememberUpdatedState(onAccountChanged)
    val context = LocalContext.current
    val still = LocalStill.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var pulse by remember(api.base, enabled) { mutableStateOf<String?>(null) }
    LaunchedEffect(api.base, enabled, still, lifecycle) {
        if (!enabled || still) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var expire: Job? = null
            try {
                liveFeed(api, "/api/stream").collect { event ->
                    if (event.kind in setOf("resync", "notify", "account", "fill")) accountChanged()
                    if (event.kind != "copy") return@collect
                    val message = siteCopyMessage(event.data) ?: return@collect
                    pulse = message
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) context.siteHaptic(12, 50, 12)
                    expire?.cancel()
                    expire = launch { delay(3200); pulse = null }
                }
            } finally {
                pulse = null
            }
        }
    }
    return pulse
}

@Composable
internal fun SitePageCapsule(request: SiteCapsuleRequest?, pulse: String?, modifier: Modifier = Modifier) {
    if (request == null && pulse == null) return
    var expanded by remember(request?.title) { mutableStateOf(false) }
    val still = LocalStill.current
    val details = request?.details.orEmpty().take(3)
    val pill = RoundedCornerShape(24.dp)
    BackHandler(expanded) { expanded = false }
    Column(modifier.fillMaxWidth().clip(pill).background(Color(0xEF040208)).border(1.dp,
        if (pulse != null) Nb.green.copy(alpha = .45f) else Color(0x1FE5E0FF), pill)
        .animateContentSize(tween(if (still) 0 else 340, easing = siteEnter))) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics {
            if (details.isNotEmpty()) stateDescription = if (expanded) "Раскрыто" else "Свёрнуто"
        }.clickable(role = Role.Button) {
            if (details.isNotEmpty()) expanded = !expanded else request?.onTop?.invoke()
        }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(Nb.green.copy(alpha = .2f)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Nb.green))
            }
            Text(request?.title ?: "Nebula", Modifier.weight(1f), color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 13.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, letterSpacing = 0.sp)
            request?.figure?.let { Text(it.value, Modifier.peekAmount(), color = it.color, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold) }
        }
        if (expanded) Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            details.forEach { detail ->
                Column(Modifier.weight(1f)) {
                    Text(detail.label, color = Nb.muted, fontSize = 11.sp, maxLines = 1)
                    Text(detail.value, Modifier.peekAmount(), color = detail.color, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text("↑ Наверх", Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x19FFFFFF))
                .clickable(role = Role.Button) { expanded = false; request?.onTop?.invoke() }.padding(horizontal = 9.dp, vertical = 7.dp),
                color = Nb.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        if (pulse != null) Text(pulse, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = Nb.text2, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}
