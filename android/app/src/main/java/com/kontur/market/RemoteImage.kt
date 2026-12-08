package com.kontur.market

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Pictures of events and outcomes through the server's own picture proxy (/img, cached on disk there) — as the site. */
object Pictures {
    private class Picture(val bitmap: Bitmap, val originalSize: Boolean) {
        fun fits(px: Int) = originalSize || minOf(bitmap.width, bitmap.height) >= px
    }

    // an eighth of the app's memory, at least 12 MB: a phone with room keeps more pictures between screens
    private val cache = object : LruCache<String, Picture>(maxOf(12 * 1024 * 1024, (Runtime.getRuntime().maxMemory() / 8).toInt())) {
        override fun sizeOf(key: String, value: Picture) = value.bitmap.byteCount
    }
    private val allowed = Regex("^https://(polymarket-upload\\.s3[\\w.-]*\\.amazonaws\\.com|[\\w-]+\\.polymarket\\.com)/")

    fun proxied(base: String, url: String?): String? =
        if (url.isNullOrBlank() || !allowed.containsMatchIn(url)) null else "$base/img?u=" + URLEncoder.encode(url, "UTF-8")

    fun cached(url: String): Bitmap? = cache.get(url)?.bitmap

    /** The same picture asked by many rows at once is downloaded once (a list of markets repeats event icons). */
    private val downloads = HashMap<String, Deferred<ByteArray?>>()
    private val shared = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Decoding is CPU work; a few at a time keeps a fast scroll from starving the frame. */
    private val decoding = Semaphore(3)

    private fun download(url: String): ByteArray? {
        val connection = try {
            URL(url).openConnection() as? HttpURLConnection ?: return null
        } catch (_: IOException) {
            return null
        }
        return try {
            connection.connectTimeout = 8000
            connection.readTimeout = 12000
            connection.setRequestProperty("User-Agent", Api.USER_AGENT)
            // read to the end and close: the socket returns to the pool, and the disk cache (a week, as the server
            // says) answers the next launch without the network
            connection.inputStream.use { it.readBytes() }
        } catch (_: IOException) {
            connection.disconnect()
            null
        }
    }

    suspend fun load(url: String, px: Int): Bitmap? {
        cache.get(url)?.takeIf { it.fits(px) }?.let { return it.bitmap }
        val job = synchronized(downloads) {
            downloads[url] ?: shared.async { download(url) }.also { started ->
                downloads[url] = started
                started.invokeOnCompletion { synchronized(downloads) { if (downloads[url] === started) downloads.remove(url) } }
            }
        }
        val bytes = job.await() ?: return null
        cache.get(url)?.takeIf { it.fits(px) }?.let { return it.bitmap }
        return decoding.withPermit { withContext(Dispatchers.Default) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            val target = px.coerceAtLeast(1)
            while (minOf(bounds.outWidth, bounds.outHeight) / sample / 2 >= target) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return@withContext null
            synchronized(cache) {
                // A slower thumbnail request can finish after a larger image of the same URL.
                cache.get(url)?.takeIf { it.fits(target) }?.bitmap ?: decoded.also {
                    cache.put(url, Picture(it, sample == 1))
                }
            }
        } }
    }

    /** The HTTP disk cache for pictures (the API answers no-store, so it never keeps money or positions). */
    fun installDiskCache(dir: java.io.File) {
        if (android.net.http.HttpResponseCache.getInstalled() != null) return
        try { android.net.http.HttpResponseCache.install(java.io.File(dir, "http"), 40L * 1024 * 1024) } catch (_: IOException) {}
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
    var bmp by remember(src) { mutableStateOf(src?.let { Pictures.cached(it) }) }
    var failed by remember(src) { mutableStateOf(false) }
    val px = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(1) }
    if (src != null && !LocalStill.current) LaunchedEffect(src, px) {
        val loaded = Pictures.load(src, px)
        if (loaded != null) bmp = loaded else if (bmp == null) failed = true
    }
    val shape = RoundedCornerShape(radius)
    val letter = pictureLetter(label).takeIf { bmp == null && (src == null || failed) }
    Box(Modifier.size(size).clip(shape).background(if (letter != null) Nb.brandSoft else Nb.bg2), contentAlignment = Alignment.Center) {
        val image = remember(bmp) { bmp?.asImageBitmap() }
        image?.let { Image(it, null, Modifier.size(size), contentScale = ContentScale.Crop) }
        if (letter != null) Text(letter, color = Nb.brandText, fontFamily = Display, fontWeight = FontWeight.Bold,
            fontSize = (size.value * .42f).sp)
    }
}
