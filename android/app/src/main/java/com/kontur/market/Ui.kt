package com.kontur.market

import androidx.compose.ui.draw.drawBehind

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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

/** The site's palette (`:root` in static/css/app.css): violet → pink → cyan on a violet-tinted night. */
object Nb {
    val bg = Color(0xFF0B0712)
    val bg2 = Color(0xFF13101C)
    val card = Color(0xFF1A1525)
    val cardTop = Color(0xFF221B31)
    val line = Color(0x19EBE0FF)
    val text = Color(0xFFFAF7FF)
    val text2 = Color(0xFFD6CFE1)
    val muted = Color(0xFF9B91AA)
    val brand = Color(0xFF9F7AEA)
    val brand2 = Color(0xFFEC4899)
    val brand3 = Color(0xFF67E8F9)
    val green = Color(0xFF5EE7A0)
    val red = Color(0xFFFF7186)
    val brandSoft = Color(0x299F7AEA)
    val grad = Brush.linearGradient(listOf(brand, brand2, brand3))

    fun sign(v: Double): Color = when {
        v > 0.004 -> green
        v < -0.004 -> red
        else -> text2
    }
}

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
    MaterialTheme(
        typography = siteTypography,
        colorScheme = darkColorScheme(
            primary = Nb.brand, onPrimary = Color.White, secondary = Nb.brand2, tertiary = Nb.brand3,
            background = Nb.bg, onBackground = Nb.text, surface = Nb.card, onSurface = Nb.text,
            surfaceVariant = Nb.bg2, onSurfaceVariant = Nb.text2, outline = Nb.line, error = Nb.red,
            surfaceContainer = Nb.bg2, surfaceContainerHigh = Nb.card, surfaceContainerHighest = Nb.cardTop,
        ),
        content = content,
    )
}

/** A soft card like the site's: a gradient surface with a thin violet edge. */
@Composable
fun NbCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    // 1.48 motion carried over: a pressed card gives a little (97 %), springs back without overshoot
    val k by animateFloatAsState(if (pressed && onClick != null) 0.97f else 1f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 900f), label = "press")
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = k; scaleY = k }
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xD1261E36), Color(0xBF13101D))))
            .border(1.dp, Nb.line, shape)
            .then(if (onClick != null) Modifier.clickable(interactionSource = press, indication = null, onClick = onClick) else Modifier)
            .padding(contentPadding),
        content = content,
    )
}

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
        Text(text, color = color, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun BrandButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick, modifier.height(50.dp), enabled = enabled, shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, disabledContainerColor = Color.Transparent),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(50.dp).background(if (enabled) Nb.grad else Brush.linearGradient(listOf(Nb.card, Nb.card))),
            contentAlignment = Alignment.Center,
        ) { Text(text, color = Color(0xFF1A1024), fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
    }
}

/** A failed load: what happened and a retry. */
@Composable
fun ErrorCard(message: String, onRetry: () -> Unit) {
    NbCard {
        Text("Не удалось загрузить данные", color = Nb.text, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(message, color = Nb.text2, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))
        Button(onRetry, shape = RoundedCornerShape(999.dp)) { Text("Повторить") }
    }
}

/** A grey block in place of content while it loads (the site's sk-block). */
@Composable
fun Placeholder(height: Int) {
    Box(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(16.dp)).background(Nb.bg2))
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
        androidx.compose.foundation.Canvas(Modifier.size(width, height)) {
            val center = this.center
            drawCircle(Brush.radialGradient(listOf(Color(0xFFF5D0FE), Nb.brand.copy(alpha = .65f), Color.Transparent), center, size.height * .32f),
                size.height * .32f, center)
            rotate(-16f, center) {
                drawOval(Nb.brand.copy(alpha = .68f), androidx.compose.ui.geometry.Offset(size.width * .11f, size.height * .33f),
                    androidx.compose.ui.geometry.Size(size.width * .78f, size.height * .34f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            }
            for ((x, y) in listOf(.89f to .41f, .12f to .57f, .2f to .16f, .82f to .83f)) drawCircle(Nb.brand3, 1.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width*x, size.height*y))
        }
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

val Big = TextStyle(fontFamily = onest, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)

@Composable
fun Gap(h: Int = 12) = Spacer(Modifier.height(h.dp))

val rowGap = Arrangement.spacedBy(10.dp)
