package com.kontur.market

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal data class SiteMarketPin(val slug: String, val title: String, val price: Double?, val previous: Double?, val at: Long) {
    val cents get() = price?.let { "${marketJsRound(it * 100)}¢" } ?: "—"
    val direction get() = if (price != null && previous != null) price.compareTo(previous) else 0
}

internal class SitePinCache {
    private val quotes = mutableMapOf<String, SiteMarketPin>()
    private val lock = Mutex()
    var revision by mutableIntStateOf(0)
        private set

    fun watchChanged() { revision++ }

    suspend fun read(watches: List<JSONObject>, now: Long, event: suspend (String) -> JSONObject): List<SiteMarketPin> = lock.withLock {
        val selected = watches.filter { it.optString("kind") == "event" && it.optString("key").isNotBlank() }.take(3)
        val slugs = selected.map { it.getString("key") }
        quotes.keys.retainAll(slugs.toSet())
        selected.mapNotNull { watch ->
            val slug = watch.getString("key")
            val label = watch.optString("label").ifBlank { slug }
            val cached = quotes[slug]
            if (cached != null && now - cached.at <= 60_000L) return@mapNotNull cached.copy(title = label)
            try {
                val response = event("/api/event?slug=" + marketEncode(slug))
                val data = response.optJSONObject("data") ?: response
                val contract = data.optJSONArray("contracts").list().firstOrNull { !it.optBoolean("closed") }
                val price = marketPrice(contract?.optJSONArray("outcomes")?.optJSONObject(0))
                SiteMarketPin(slug, label, price, cached?.price, now).also { quotes[slug] = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (signedOut: SignedOut) {
                throw signedOut
            } catch (_: ApiError) {
                null
            }
        }
    }
}

internal val LocalSitePinCache = staticCompositionLocalOf<SitePinCache?> { null }

@Composable
internal fun rememberSiteMarketPins(api: Api?): List<SiteMarketPin> {
    val cache = LocalSitePinCache.current ?: return emptyList()
    if (api == null || LocalConfiguration.current.screenWidthDp <= 760) return emptyList()
    val pins = rememberLoad(api, cache, cache.revision, everySec = 61, onSignedOut = {}) {
        cache.read(api.arr("/api/watchlist").list(), android.os.SystemClock.elapsedRealtime(), api::obj)
    }
    return pins.data.orEmpty()
}

@Composable
internal fun SitePinChip(pin: SiteMarketPin, open: (String) -> Unit) {
    val flash = remember(pin.slug) { Animatable(0f) }
    val color = if (pin.direction > 0) Nb.green else Nb.red
    LaunchedEffect(pin.at) {
        if (pin.direction == 0) flash.snapTo(0f) else {
            flash.animateTo(.22f, tween(280))
            flash.animateTo(0f, tween(1120))
        }
    }
    val shape = RoundedCornerShape(9.dp)
    val route = marketRoute(pin.slug)
    Row(Modifier.clip(shape).background(Nb.bg2).drawBehind { drawRect(color.copy(alpha = flash.value)) }
        .border(1.dp, Nb.line, shape).siteDataTip("hot-pin:" + pin.slug, pin.title, tap = false)
        .eventLinkPreview(route).clickable { open(route) }.padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.Star, null, Modifier.size(12.dp), tint = PilotGold)
        Text(pin.title.take(22), color = Nb.text2, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(pin.cents, color = Nb.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
