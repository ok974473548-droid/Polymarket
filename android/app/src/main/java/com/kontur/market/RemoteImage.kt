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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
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

    private val cache = object : LruCache<String, Picture>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Picture) = value.bitmap.byteCount
    }
    private val allowed = Regex("^https://(polymarket-upload\\.s3[\\w.-]*\\.amazonaws\\.com|[\\w-]+\\.polymarket\\.com)/")

    fun proxied(base: String, url: String?): String? =
        if (url.isNullOrBlank() || !allowed.containsMatchIn(url)) null else "$base/img?u=" + URLEncoder.encode(url, "UTF-8")

    fun cached(url: String): Bitmap? = cache.get(url)?.bitmap

    suspend fun load(url: String, px: Int): Bitmap? {
        cache.get(url)?.takeIf { it.fits(px) }?.let { return it.bitmap }
        return withContext(Dispatchers.IO) {
            val connection = try {
                URL(url).openConnection() as? HttpURLConnection ?: return@withContext null
            } catch (_: IOException) {
                return@withContext null
            }
            val bytes = try {
                connection.connectTimeout = 8000
                connection.readTimeout = 12000
                connection.setRequestProperty("User-Agent", Api.USER_AGENT)
                connection.inputStream.use { it.readBytes() }
            } catch (_: IOException) {
                return@withContext null
            } finally {
                connection.disconnect()
            }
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
        }
    }
}

/** A small rounded picture; a soft square of the card colour while it loads or when there is none. */
@Composable
fun RemoteImage(url: String?, size: Dp = 44.dp, radius: Dp = 12.dp) {
    val ctx = LocalContext.current
    val base = remember(ctx) { Prefs.server(ctx) ?: Prefs.DEFAULT_SERVER }
    val src = Pictures.proxied(base, url)
    var bmp by remember(src) { mutableStateOf(src?.let { Pictures.cached(it) }) }
    val px = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(1) }
    if (src != null && !LocalStill.current) LaunchedEffect(src, px) {
        Pictures.load(src, px)?.let { bmp = it }
    }
    val shape = RoundedCornerShape(radius)
    Box(Modifier.size(size).clip(shape).background(Nb.bg2)) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.size(size), contentScale = ContentScale.Crop) }
    }
}
