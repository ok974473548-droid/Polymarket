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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Pictures of events and outcomes through the server's own picture proxy (/img, cached on disk there) — as the site. */
object Pictures {
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val allowed = Regex("^https://(polymarket-upload\\.s3[\\w.-]*\\.amazonaws\\.com|[\\w-]+\\.polymarket\\.com)/")

    fun proxied(base: String, url: String?): String? =
        if (url.isNullOrBlank() || !allowed.containsMatchIn(url)) null else "$base/img?u=" + URLEncoder.encode(url, "UTF-8")

    fun cached(url: String): Bitmap? = cache.get(url)

    suspend fun load(url: String, px: Int): Bitmap? = cache.get(url) ?: withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 12000
            c.setRequestProperty("User-Agent", Api.USER_AGENT)
            val bytes = c.inputStream.use { it.readBytes() }
            c.disconnect()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= px && bounds.outHeight / (sample * 2) >= px) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()?.also { cache.put(url, it) }
    }
}

/** A small rounded picture; a soft square of the card colour while it loads or when there is none. */
@Composable
fun RemoteImage(url: String?, size: Dp = 44.dp, radius: Dp = 12.dp) {
    val ctx = LocalContext.current
    val base = remember { Prefs.server(ctx) ?: Prefs.DEFAULT_SERVER }
    val src = Pictures.proxied(base, url)
    var bmp by remember(src) { mutableStateOf(src?.let { Pictures.cached(it) }) }
    val px = (size.value * 3).toInt()
    if (src != null && bmp == null && !LocalStill.current) LaunchedEffect(src) { bmp = Pictures.load(src, px) }
    val shape = RoundedCornerShape(radius)
    Box(Modifier.size(size).clip(shape).background(Nb.bg2)) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.size(size), contentScale = ContentScale.Crop) }
    }
}
