package com.kontur.market

import com.valentinilk.shimmer.shimmer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.translate

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.MutableState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.animation.core.tween
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Typography
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object DisplayPrefs {
    var hideMoney by androidx.compose.runtime.mutableStateOf(false)
    var revealMoney by androidx.compose.runtime.mutableStateOf(false)
    val masked get() = hideMoney && !revealMoney
    var vibration by androidx.compose.runtime.mutableStateOf(true)
    fun load(ctx: android.content.Context) {
        val prefs = ctx.getSharedPreferences("kontur", 0)
        hideMoney = prefs.getBoolean("hideMoney", false)
        vibration = prefs.getBoolean("vibration", true)
    }
    fun save(ctx: android.content.Context) {
        ctx.getSharedPreferences("kontur", 0).edit().putBoolean("hideMoney", hideMoney).putBoolean("vibration", vibration).apply()
    }
}

/** Nebula 3.0 palette «Полутень»: light violet-grey paper, white tactile tiles, dark «hero» tiles for the main figure. */
object Nb {
    val bg = Color(0xFFECE8F3)
    val bg2 = Color(0xFFE2DCEE)
    val card = Color(0xFFFFFFFF)
    val cardTop = Color(0xFFFBF9FF)
    val line = Color(0x241C1726)
    val text = Color(0xFF1C1726)
    val text2 = Color(0xFF3B3350)
    val muted = Color(0xFF605776)
    val brand = Color(0xFF7048E0)
    val brand2 = Color(0xFFC2307A)
    val brand3 = Color(0xFF0E7C93)
    val green = Color(0xFF087D4D)
    val red = Color(0xFFCC2C42)
    val brandSoft = Color(0x1F7048E0)
    val grad = Brush.linearGradient(listOf(brand, Color(0xFF9A3FC4), brand2))

    /** Tactile parts: a tile's border and its darker bottom edge, an inset well, the accent as text. */
    val tileLine = Color(0xFFE0D9ED)
    val edge = Color(0xFFD1C7E4)
    val well = Color(0xFFE2DCEE)
    val wellLine = Color(0xFFD8D0E8)
    val brandText = Color(0xFF5A36C8)
    val gold = Color(0xFFA17517)
    val shadow = Color(0x2E3C236E)

    /** Dark «hero» tile (the sum, the market of the day, the autopilot result) and what is drawn on it. */
    val heroTop = Color(0xFF2F2840)
    val heroBottom = Color(0xFF241E31)
    val heroLine = Color(0xFF3A3150)
    val heroText = Color(0xFFF3F0F8)
    val heroMuted = Color(0xFFB9B1CA)
    val heroGreen = Color(0xFF4FDF9C)
    val heroRed = Color(0xFFFF8590)

    fun sign(v: Double): Color = when {
        v > 0.004 -> green
        v < -0.004 -> red
        else -> text2
    }
}

/** Big figures and titles: Unbounded (OFL), the rest of the text stays Onest. */
val Display = FontFamily(Font(R.font.unbounded_medium, FontWeight.Medium), Font(R.font.unbounded_bold, FontWeight.Bold),
    Font(R.font.unbounded_bold, FontWeight.SemiBold), Font(R.font.unbounded_bold, FontWeight.ExtraBold))

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val onest = FontFamily((1..9).map { index ->
    val weight = FontWeight(index * 100)
    Font(R.font.onest, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
})
private val siteTypography = Typography().let { base -> base.copy(
    displayLarge = base.displayLarge.copy(fontFamily = onest),
    displayMedium = base.displayMedium.copy(fontFamily = onest),
    displaySmall = base.displaySmall.copy(fontFamily = onest),
    headlineLarge = base.headlineLarge.copy(fontFamily = onest),
    headlineMedium = base.headlineMedium.copy(fontFamily = onest),
    headlineSmall = base.headlineSmall.copy(fontFamily = onest),
    titleLarge = base.titleLarge.copy(fontFamily = onest),
    titleMedium = base.titleMedium.copy(fontFamily = onest),
    titleSmall = base.titleSmall.copy(fontFamily = onest),
    bodyLarge = base.bodyLarge.copy(fontFamily = onest),
    bodyMedium = base.bodyMedium.copy(fontFamily = onest),
    bodySmall = base.bodySmall.copy(fontFamily = onest),
    labelLarge = base.labelLarge.copy(fontFamily = onest),
    labelMedium = base.labelMedium.copy(fontFamily = onest),
    labelSmall = base.labelSmall.copy(fontFamily = onest),
) }

@Composable
fun NebulaTheme(content: @Composable () -> Unit) {
    if (!LocalStill.current) ResetMoneyPeekOnWindowBlur()
    // read again each time the app comes back: the setting may have been changed meanwhile
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val state by lifecycle.currentStateFlow.collectAsState()
    val reduce = remember(state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) { systemReducesMotion(ctx) }
    androidx.compose.runtime.CompositionLocalProvider(LocalReduceMotion provides (reduce || LocalReduceMotion.current)) {
    MaterialTheme(
        typography = siteTypography,
        colorScheme = androidx.compose.material3.lightColorScheme(
            primary = Nb.brand, onPrimary = Color.White, secondary = Nb.brand2, tertiary = Nb.brand3,
            background = Nb.bg, onBackground = Nb.text, surface = Nb.card, onSurface = Nb.text,
            surfaceVariant = Nb.bg2, onSurfaceVariant = Nb.text2, outline = Nb.line, error = Nb.red,
            surfaceContainer = Nb.bg2, surfaceContainerHigh = Nb.card, surfaceContainerHighest = Nb.cardTop,
        ),
        content = content,
    )
    }
}

/** A tactile tile: white top-lit surface, a thin border, a darker bottom edge and a soft shadow; pressed, it sinks. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun NbCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, contentPadding: PaddingValues = PaddingValues(16.dp),
    hero: Boolean = false, onLongClick: (() -> Unit)? = null, longClickLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val sink by animateFloatAsState(if (pressed && onClick != null) 1f else 0f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 1400f), label = "press")
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .fillMaxWidth()
            .nbTile(shape, sink, hero)
            .then(when {
                onClick != null && onLongClick != null -> {
                    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
                    Modifier.combinedClickable(interactionSource = press, indication = null, onClick = onClick,
                        onLongClickLabel = longClickLabel, onLongClick = {
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            onLongClick()
                        })
                }
                onClick != null -> Modifier.clickable(interactionSource = press, indication = null, onClick = onClick)
                else -> Modifier
            })
            .padding(contentPadding),
        content = content,
    )
}

/** The tactile look for any shape; [sink] 0…1 is how far it is pressed in. */
fun Modifier.nbTile(shape: androidx.compose.ui.graphics.Shape, sink: Float = 0f, hero: Boolean = false, edge: androidx.compose.ui.unit.Dp = 3.dp): Modifier = this
    .graphicsLayer { translationY = edge.toPx() * .7f * sink }
    .drawBehind {
        val e = edge.toPx() * (1f - .7f * sink)
        val outline = shape.createOutline(size, layoutDirection, this)
        translate(0f, e) {
            drawOutline(outline, if (hero) Color(0xFF15111C) else Nb.edge)
        }
    }
    .clip(shape)
    .background(Brush.verticalGradient(if (hero) listOf(Nb.heroTop, Nb.heroBottom) else listOf(Nb.card, Nb.cardTop)))
    .border(1.dp, if (hero) Nb.heroLine else Nb.tileLine, shape)

/**
 * The face of a key for any shape (Lab 11 «5а»): white on a lilac lip when [tone] is null, otherwise the tone with
 * a darker lip of itself; [sink] 0…1 presses it onto the lip.
 */
fun Modifier.nbKeyFace(shape: androidx.compose.ui.graphics.Shape, tone: Color? = null, sink: Float = 0f,
    edge: androidx.compose.ui.unit.Dp = 3.dp): Modifier =
    if (tone == null) nbTile(shape, sink, edge = edge) else this
        .graphicsLayer { translationY = edge.toPx() * .8f * sink }
        .drawBehind {
            val outline = shape.createOutline(size, layoutDirection, this)
            translate(0f, edge.toPx() * (1f - .8f * sink)) { drawOutline(outline, lerpColor(tone, Color.Black, .38f)) }
        }
        .clip(shape)
        .background(Brush.verticalGradient(listOf(lerpColor(tone, Color.White, .16f), tone)))

/** Lab 11 «1а»: Material outlined fields drawn as a well — lilac fill, quiet edge, accent on focus. */
@Composable
fun nbFieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Nb.well, unfocusedContainerColor = Nb.well, disabledContainerColor = Nb.well,
    focusedBorderColor = Nb.brand, unfocusedBorderColor = Nb.wellLine, disabledBorderColor = Nb.wellLine,
    focusedLabelColor = Nb.brandText, unfocusedLabelColor = Nb.muted, cursorColor = Nb.brand,
    focusedTextColor = Nb.text, unfocusedTextColor = Nb.text,
)

/** An inset well: a little darker than the paper, for inputs, segments and quiet groups. */
fun Modifier.nbWell(shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(14.dp)): Modifier =
    clip(shape).background(Nb.well).border(1.dp, Nb.wellLine, shape)

@Composable
fun Eyebrow(text: String) {
    Text(text.uppercase(), color = Nb.brand3, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
}

@Composable
fun SectionTitle(text: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Nb.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, color = Nb.muted, fontSize = 13.sp)
    }
}

/** A label above a figure: «Свободно / $104,52». */
@Composable
fun Figure(label: String, value: String, modifier: Modifier = Modifier, color: Color = Nb.text) {
    Column(modifier.peekAmount()) {
        Text(label, color = Nb.muted, fontSize = 12.sp)
        Text(value, color = color, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Pill(text: String, color: Color = Nb.text2, bg: Color = Nb.brandSoft) {
    Box(Modifier.clip(RoundedCornerShape(999.dp)).background(bg).padding(horizontal = 9.dp, vertical = 3.dp)) {
        Text(text, color = color, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
fun BrandButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) =
    NbKey(text, modifier.fillMaxWidth(), enabled = enabled, busy = busy, onClick = onClick)

/** A keycap: the accent (or [tone]) with a darker bottom edge; pressed, it sinks 4 dp onto the edge. */
@Composable
fun NbKey(text: String, modifier: Modifier = Modifier, tone: Color = Nb.brand, ink: Color = Color.White, enabled: Boolean = true,
    small: Boolean = false, busy: Boolean = false, busyText: String? = null, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val sink by animateFloatAsState(if (pressed && enabled) 1f else 0f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 1600f), label = "key")
    val shape = RoundedCornerShape(if (small) 12.dp else 16.dp)
    val face = if (enabled) tone else Nb.bg2
    val lip = (if (small) 3.dp else 5.dp)
    Box(
        modifier
            .heightIn(min = if (small) 36.dp else 50.dp)
            .graphicsLayer { translationY = lip.toPx() * .8f * sink }
            .drawBehind {
                val outline = shape.createOutline(size, layoutDirection, this)
                translate(0f, lip.toPx() * (1f - .8f * sink)) {
                    drawOutline(outline, if (enabled && face.luminance() < .7f) lerpColor(face, Color.Black, .38f) else Nb.edge)
                }
            }
            .clip(shape)
            .background(Brush.verticalGradient(listOf(lerpColor(face, Color.White, .16f), face)))
            .clickable(interactionSource = press, indication = null, enabled = enabled && !busy, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .keyBusy(busy)
            .padding(horizontal = if (small) 12.dp else 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) { KeyLabel(if (busy) busyText ?: text else text, if (enabled) ink else Nb.muted, small, busy) }
}

/** 3.15 (О14): a key that is sending says so — a spinner beside the words, read aloud as «выполняется». */
private fun Modifier.keyBusy(busy: Boolean): Modifier =
    if (busy) semantics { stateDescription = "выполняется" } else this

@Composable
private fun KeyLabel(text: String, ink: Color, small: Boolean, busy: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (busy) NbSpinner(if (small) 14.dp else 18.dp, ink)
        Text(text, color = ink, fontWeight = FontWeight.SemiBold, fontSize = if (small) 13.sp else 16.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

internal fun lerpColor(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

/** A failed load (Lab 11 «7в»): a thin row in a tile — what happened and «Повторить». */
@Composable
fun ErrorCard(message: String, onRetry: () -> Unit) = NbErrorRow(message, onRetry)

@Composable
fun NbErrorRow(message: String, onRetry: (() -> Unit)?) {
    // 3.15 (О9): a tap says «Повторяем…» until the answer comes (or 4 s pass); without a tap the row tries again by itself —
    // in 15 s, then 30 s, then each minute — and only while the screen is in front and the phone has a network.
    var retrying by remember(message) { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    val wait = errorRetrySeconds(tries)
    var left by remember(message, tries) { mutableIntStateOf(wait) }
    val still = LocalStill.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val state by lifecycle.currentStateFlow.collectAsState()
    val ticking = onRetry != null && !still && !retrying && NetworkWatch.online && state.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    val retryNow by androidx.compose.runtime.rememberUpdatedState(onRetry)
    if (ticking) LaunchedEffect(message, tries) {
        while (left > 0) { kotlinx.coroutines.delay(1000); left-- }
        retrying = true; tries++; retryNow?.invoke()
    }
    if (retrying) LaunchedEffect(message, tries) { kotlinx.coroutines.delay(4000); retrying = false }
    Row(Modifier.fillMaxWidth().nbTile(RoundedCornerShape(16.dp), edge = 2.dp).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(Nb.red))
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text("Не загрузилось", color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(message, color = Nb.muted, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (onRetry != null && !retrying) Text(if (NetworkWatch.online) "Повторим сами через $left с" else "Повторим, когда появится сеть",
                color = Nb.muted, fontSize = 11.sp, lineHeight = 15.sp)
        }
        if (onRetry != null) Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
            .clickable(enabled = !retrying, role = androidx.compose.ui.semantics.Role.Button) { retrying = true; onRetry() }.padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (retrying) NbSpinner(14.dp, Nb.brandText)
                Text(if (retrying) "Повторяем…" else "Повторить", color = Nb.brandText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** A small spinner; with motion reduced (and in screenshots) a still part of a ring says the same. */
@Composable
internal fun NbSpinner(size: androidx.compose.ui.unit.Dp, color: Color) {
    if (calmMotion) androidx.compose.material3.CircularProgressIndicator({ .7f }, Modifier.size(size), color = color, strokeWidth = 2.dp,
        trackColor = color.copy(alpha = .2f))
    // 3.22 (graphics-shapes): a scallop that turns and flows into a pinwheel and back
    else MorphSpinner(size, color)
}

/** 3.15 (О9): the pause before the row tries again by itself — 15 s, 30 s, then a minute. */
internal fun errorRetrySeconds(tries: Int): Int = when (tries) { 0 -> 15; 1 -> 30; else -> 60 }

/** 3.15 (О8): what a screen says when a refresh failed but older data is still shown. */
internal fun staleText(loadedAt: Long, now: Long = System.currentTimeMillis(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String =
    if (loadedAt <= 0) "Не обновилось — показаны прошлые данные"
    else Fmt.ago(loadedAt / 1000, now / 1000, zone).let { "Не обновилось · данные " + (if (it.first().isDigit() && "назад" !in it) "от $it" else it) }

/** 3.15 (О8): a thin line over data that could not be refreshed — when it is from and «Повторить». */
@Composable
internal fun StaleNote(loaded: Loaded<*>, modifier: Modifier = Modifier) {
    val error = loaded.error
    if (loaded.data == null || error == null) return
    StaleNote(loaded.loadedAt, loaded.busy, modifier, loaded::refresh)
}

@Composable
internal fun StaleNote(loadedAt: Long, busy: Boolean, modifier: Modifier = Modifier, retry: () -> Unit) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PilotGold.copy(alpha = .12f))
        .padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(staleText(loadedAt), Modifier.weight(1f).padding(vertical = 8.dp), color = Nb.text2, fontSize = 12.5.sp, lineHeight = 16.sp)
        Box(Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = !busy, role = androidx.compose.ui.semantics.Role.Button, onClick = retry)
            .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(if (busy) "Обновляем…" else "Повторить", color = Nb.brandText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** A skeleton tile while content loads (Lab 11 «7в»): a well with a light passing over it; still in screenshots. */
@Composable
fun Placeholder(height: Int) {
    Box(Modifier.fillMaxWidth().height(height.dp).shimmerWell(RoundedCornerShape(16.dp)))
}

/**
 * 3.21 (compose-shimmer): one soft band sweeps across the whole screen — the skeleton blocks of a page shine as one
 * surface, not each on its own. The band is the old white highlight over the well colour.
 */
private val skeletonShimmer = com.valentinilk.shimmer.ShimmerTheme(
    animationSpec = androidx.compose.animation.core.infiniteRepeatable(
        com.valentinilk.shimmer.shimmerSpec(durationMillis = 1100, delayMillis = 350),
        androidx.compose.animation.core.RepeatMode.Restart,
    ),
    blendMode = androidx.compose.ui.graphics.BlendMode.SrcAtop,
    rotation = 12f,
    shaderColors = listOf(Color.Transparent, Color.White.copy(alpha = .5f), Color.Transparent),
    shaderColorStops = null,
    shimmerWidth = 320.dp,
)

/** The well look with a slow shimmer — for skeleton blocks of any shape (still when motion is off). */
@Composable
fun Modifier.shimmerWell(shape: androidx.compose.ui.graphics.Shape): Modifier {
    if (calmMotion) return clip(shape).background(Nb.well)
    val shine = com.valentinilk.shimmer.rememberShimmer(com.valentinilk.shimmer.ShimmerBounds.Window, skeletonShimmer)
    return clip(shape).shimmer(shine).background(Nb.well)
}

/**
 * A white tactile key (Lab 11 «5а»): the secondary twin of [NbKey] — a white face on a lilac lip. Use for
 * secondary actions next to a coloured key.
 */
@Composable
fun NbSoftKey(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, small: Boolean = false,
    ink: Color = Nb.text, busy: Boolean = false, busyText: String? = null, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val sink by animateFloatAsState(if (pressed && enabled) 1f else 0f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 1600f), label = "soft key")
    val shape = RoundedCornerShape(if (small) 12.dp else 16.dp)
    Box(
        modifier
            .heightIn(min = if (small) 36.dp else 50.dp)
            .alpha(if (enabled) 1f else .55f)
            .nbTile(shape, sink, edge = if (small) 3.dp else 4.dp)
            .clickable(interactionSource = press, indication = null, enabled = enabled && !busy, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .keyBusy(busy)
            .padding(horizontal = if (small) 12.dp else 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) { KeyLabel(if (busy) busyText ?: text else text, ink, small, busy) }
}

@Composable
fun Empty(text: String, note: String? = null) {
    val frame = if (note == null) Modifier.padding(vertical = 12.dp)
    else Modifier.clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Nb.cardTop, Nb.bg2)))
        .then(Modifier.dashedEmptyBorder())
        .padding(start = 20.dp, end = 20.dp, top = 36.dp, bottom = 34.dp)
    Column(Modifier.fillMaxWidth().then(frame), horizontalAlignment = Alignment.CenterHorizontally) {
        val width = if (note == null) 72.dp else 116.dp
        val height = if (note == null) 48.dp else 84.dp
        EmptyNebula(Modifier.size(width, height))
        if (note != null) Gap(12)
        Text(text, color = if (note == null) Nb.muted else Nb.text, fontSize = if (note == null) 14.sp else 16.sp,
            fontWeight = if (note == null) FontWeight.Normal else FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (!note.isNullOrBlank()) {
            Gap(8)
            Text(note, color = Nb.muted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

private fun Modifier.dashedEmptyBorder() = drawBehind {
    drawRoundRect(Nb.line, cornerRadius = androidx.compose.ui.geometry.CornerRadius(22.dp.toPx()),
        style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx(),
            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))))
}

/** Screens drawn still, without entrance animations (screenshot tests). */
val LocalStill = androidx.compose.runtime.staticCompositionLocalOf { false }

/** 3.15 (О6): the phone's «Убрать анимации» is on (the animator duration scale is 0). */
val LocalReduceMotion = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Movement is off: in screenshots and when the phone asks for no animations. Data still loads as usual. */
val calmMotion: Boolean @Composable get() = LocalStill.current || LocalReduceMotion.current

internal fun systemReducesMotion(ctx: android.content.Context): Boolean = runCatching {
    android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

val Big = TextStyle(fontFamily = Display, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)

@Composable
fun Gap(h: Int = 12) = Spacer(Modifier.height(h.dp))

val rowGap = Arrangement.spacedBy(10.dp)

/**
 * Lab 13 «Г3а»: the one way to open a list in place — «Ещё N ⌄» under the list, «Свернуть ⌃» when open.
 * The list itself grows with animateContentSize on its container («Г1а»).
 */
@Composable
fun NbListToggle(expanded: Boolean, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val turn by animateFloatAsState(if (expanded) 180f else 0f, tween(280), label = "list toggle")
    Row(
        modifier.padding(top = 6.dp).fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(12.dp))
            .background(Nb.brand.copy(alpha = .09f))
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .semantics { stateDescription = if (expanded) "раскрыто" else "свёрнуто" },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Nb.brandText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text("⌄", Modifier.padding(start = 6.dp).graphicsLayer { rotationZ = turn }, color = Nb.brandText, fontSize = 13.sp,
            fontWeight = FontWeight.Bold)
    }
}

/** Lab 13 «Г4а»: what was opened stays open until the app is closed, also after leaving the section and coming back. */
internal object ListMemory {
    val open = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
}

@Composable
internal fun rememberListOpen(key: String, initial: Boolean = false): MutableState<Boolean> = remember(key) {
    object : MutableState<Boolean> {
        override var value: Boolean
            get() = ListMemory.open[key] ?: initial
            set(v) { ListMemory.open[key] = v }
        override fun component1() = value
        override fun component2(): (Boolean) -> Unit = { value = it }
    }
}

/**
 * Lab 13: a group row that opens in place — a title with a short line under it, a figure on the right and a turning
 * chevron; the rows under it appear with the container's size animation.
 */
@Composable
internal fun NbFoldGroup(
    title: String, sub: String, open: Boolean, toggle: () -> Unit, modifier: Modifier = Modifier,
    dot: Color? = null, right: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(280), label = "fold")
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(Nb.cardTop).border(1.dp, Nb.line, shape).animateContentSize(tween(300))) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = toggle)
            .semantics { stateDescription = if (open) "раскрыто" else "свёрнуто" }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (dot != null) Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(dot))
            Column(Modifier.weight(1f)) {
                Text(title, color = Nb.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (sub.isNotBlank()) Text(sub, color = Nb.muted, fontSize = 11.5.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            right?.invoke()
            Text("⌄", Modifier.graphicsLayer { rotationZ = turn }, color = Nb.muted, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        if (open) Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp), content = content)
    }
}
