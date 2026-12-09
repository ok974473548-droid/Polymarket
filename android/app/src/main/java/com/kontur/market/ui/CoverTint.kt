package com.kontur.market

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/**
 * 3.22 (Palette): the colour of an event's cover, mixed into «Полутень». [glow] — the soft light around the cover on
 * the page, [ink] — text in that colour, dark enough to read on a white card, [soft] — a pale ground for a label.
 */
internal class CoverTint(val glow: Color, val ink: Color, val soft: Color)

/** A colour from the picture: [rgb] of its swatch. Grey pictures (little colour) keep the usual palette — null. */
internal fun coverTintOf(rgb: Int): CoverTint? {
    val swatch = Color(rgb or (0xFF shl 24))
    if (saturation(swatch) < .18f) return null
    val glow = lerp(swatch, Nb.brand, .2f)
    var ink = lerp(swatch, Nb.brand, .12f)
    var step = 0
    while (contrast(ink, Nb.card) < 4.6 && step < 20) {
        ink = lerp(ink, Nb.text, .14f)
        step++
    }
    val soft = glow.copy(alpha = .16f).compositeOver(Nb.card)
    // the label sits on [soft]: keep the ink readable there as well
    while (contrast(ink, soft) < 4.5 && step < 40) {
        ink = lerp(ink, Nb.text, .14f)
        step++
    }
    return CoverTint(glow, ink, soft)
}

internal fun contrast(a: Color, b: Color): Double {
    val la = a.luminance() + .05
    val lb = b.luminance() + .05
    return max(la, lb) / min(la, lb)
}

private fun saturation(c: Color): Float {
    val hi = maxOf(c.red, c.green, c.blue)
    val lo = minOf(c.red, c.green, c.blue)
    return if (hi <= 0f) 0f else (hi - lo) / hi
}

/** Colours already found, by picture address — a page opened again is tinted at once. */
internal object CoverTints {
    private val found = object : LinkedHashMap<String, CoverTint?>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CoverTint?>?) = size > 96
    }

    fun known(src: String): Boolean = synchronized(found) { found.containsKey(src) }
    fun cached(src: String): CoverTint? = synchronized(found) { found[src] }

    /** Reads the picture small (the same download as the cover itself, from Coil's caches) and picks its colour. */
    suspend fun load(context: Context, src: String): CoverTint? = withContext(Dispatchers.Default) {
        val request = ImageRequest.Builder(context).data(src).size(96).allowHardware(false).build()
        val image = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image ?: return@withContext null
        val palette = runCatching { Palette.from(image.toBitmap()).maximumColorCount(16).generate() }.getOrNull()
        val swatch = palette?.let { it.vibrantSwatch ?: it.darkVibrantSwatch ?: it.lightVibrantSwatch ?: it.mutedSwatch ?: it.dominantSwatch }
        val tint = swatch?.let { coverTintOf(it.rgb) }
        synchronized(found) { found[src] = tint }
        tint
    }
}

/** The tint of a cover by its address (null — none yet, a grey picture, snapshots and previews). */
@Composable
internal fun rememberCoverTint(url: String?): CoverTint? {
    val context = LocalContext.current
    val still = LocalStill.current
    val inspection = LocalInspectionMode.current
    val base = remember(context) { Prefs.server(context) ?: Prefs.DEFAULT_SERVER }
    val src = remember(base, url) { Pictures.proxied(base, url) }
    var tint by remember(src) { mutableStateOf(src?.let(CoverTints::cached)) }
    val skip = still || inspection || src == null
    if (!skip) LaunchedEffect(src) {
        if (!CoverTints.known(src!!)) tint = runCatching { CoverTints.load(context, src) }.getOrNull()
    }
    return tint
}

/** A soft light of the cover's colour behind a picture: its centre at ([x], [y]) of the element, [radius] wide. */
@Composable
internal fun Modifier.coverGlow(tint: CoverTint?, x: Dp, y: Dp, radius: Dp, strength: Float = .34f): Modifier {
    val calm = calmMotion
    val shown by animateFloatAsState(if (tint == null) 0f else 1f, if (calm) tween(0) else tween(520), label = "cover glow")
    val glow = tint?.glow ?: Color.Transparent
    return drawBehind {
        if (shown <= 0f) return@drawBehind
        val r = radius.toPx()
        val c = Offset(x.toPx(), y.toPx())
        drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = strength * shown), glow.copy(alpha = 0f)), c, r), r, c)
    }
}
