package com.kontur.market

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The site's palette (`:root` in static/css/app.css): violet → pink → cyan on a violet-tinted night. */
object Nb {
    val bg = Color(0xFF0B0712)
    val bg2 = Color(0xFF13101C)
    val card = Color(0xFF1A1525)
    val cardTop = Color(0xFF221B31)
    val line = Color(0x29C4A5FF)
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

@Composable
fun NebulaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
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
fun NbCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    // 1.48 motion carried over: a pressed card gives a little (97 %), springs back without overshoot
    val k by animateFloatAsState(if (pressed && onClick != null) 0.97f else 1f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 900f), label = "press")
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = k; scaleY = k }
            .clip(shape)
            .background(Brush.linearGradient(listOf(Nb.cardTop, Nb.card)))
            .border(1.dp, Nb.line, shape)
            .then(if (onClick != null) Modifier.clickable(interactionSource = press, indication = null, onClick = onClick) else Modifier)
            .padding(16.dp),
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
    Column(modifier) {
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
        ) { Text(text, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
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
fun Empty(text: String) {
    Text(text, color = Nb.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
}

/** Screens drawn still, without entrance animations (screenshot tests). */
val LocalStill = androidx.compose.runtime.staticCompositionLocalOf { false }

val Big = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)

@Composable
fun Gap(h: Int = 12) = Spacer(Modifier.height(h.dp))

val rowGap = Arrangement.spacedBy(10.dp)
