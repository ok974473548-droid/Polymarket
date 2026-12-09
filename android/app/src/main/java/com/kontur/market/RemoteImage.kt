package com.kontur.market

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.annotation.ExperimentalCoilApi
import coil3.network.ConnectivityChecker
import coil3.network.DeDupeConcurrentRequestStrategy
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Pictures of events and outcomes through the server's own picture proxy (/img, cached on disk there) — as the site.
 * 3.21: loaded by Coil 3 — a memory cache (a sixth of the app's memory), a disk cache of 60 MB that keeps pictures
 * between launches, decoding at the size drawn, a soft appearance.
 */
object Pictures {
    private val allowed = Regex("^https://(polymarket-upload\\.s3[\\w.-]*\\.amazonaws\\.com|[\\w-]+\\.polymarket\\.com)/")

    fun proxied(base: String, url: String?): String? =
        if (url.isNullOrBlank() || !allowed.containsMatchIn(url)) null else "$base/img?u=" + URLEncoder.encode(url, "UTF-8")

    /**
     * The app's picture loader (MainActivity makes it Coil's single one); [dir] holds the disk cache. The same
     * picture asked by many rows at once (a list of markets repeats event icons) is downloaded once: the others wait
     * and read it from the disk cache. [network] tells whether the phone is online (tests say «always»).
     */
    @OptIn(ExperimentalCoilApi::class)
    fun loader(
        context: Context, dir: File = File(context.cacheDir, "pictures"),
        network: ((coil3.PlatformContext) -> ConnectivityChecker)? = null,
    ): ImageLoader {
        val http = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", Api.USER_AGENT).build())
            }
            .build()
        val fetcher = if (network != null) OkHttpNetworkFetcherFactory(
            callFactory = { http }, connectivityChecker = network,
            concurrentRequestStrategy = { DeDupeConcurrentRequestStrategy() },
        ) else OkHttpNetworkFetcherFactory(
            callFactory = { http }, concurrentRequestStrategy = { DeDupeConcurrentRequestStrategy() },
        )
        return ImageLoader.Builder(context)
            .components { add(fetcher) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, .16).build() }
            .diskCache { DiskCache.Builder().directory(dir.toOkioPath()).maxSizeBytes(60L * 1024 * 1024).build() }
            // decode near the drawn size, never larger than the picture itself (a small picture is not upscaled)
            .precision(coil3.size.Precision.INEXACT)
            .build()
    }
}

/** 3.15 (О11): the letter shown instead of a picture that is missing or did not load — the first letter or digit of the name. */
internal fun pictureLetter(label: String?): String? =
    label?.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString()

/**
 * A small rounded picture; a soft square of the card colour while it loads. When there is no picture or it did not
 * load, the first letter of [label] (if given) on the brand's soft colour.
 */
@Composable
fun RemoteImage(url: String?, size: Dp = 44.dp, radius: Dp = 12.dp, label: String? = null) {
    val ctx = LocalContext.current
    val base = remember(ctx) { Prefs.server(ctx) ?: Prefs.DEFAULT_SERVER }
    val src = remember(base, url) { Pictures.proxied(base, url) }
    var failed by remember(src) { mutableStateOf(false) }
    val px = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(1) }
    val still = LocalStill.current
    val soft = !calmMotion
    val shape = RoundedCornerShape(radius)
    val letter = pictureLetter(label).takeIf { src == null || failed }
    Box(Modifier.size(size).clip(shape).background(if (letter != null) Nb.brandSoft else Nb.bg2), contentAlignment = Alignment.Center) {
        // Screenshots draw no pictures: the soft square stays, as before
        if (src != null && !failed && !still) {
            val request = remember(src, px, soft) {
                ImageRequest.Builder(ctx).data(src).size(px).precision(coil3.size.Precision.INEXACT).crossfade(if (soft) 180 else 0).build()
            }
            AsyncImage(request, null, Modifier.size(size), contentScale = ContentScale.Crop, onError = { failed = true })
        }
        if (letter != null) Text(letter, color = Nb.brandText, fontFamily = Display, fontWeight = FontWeight.Bold,
            fontSize = (size.value * .42f).sp)
    }
}
