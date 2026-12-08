package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 3.15 (О13): one «×» for closing and clearing — a round field of [size] (48 dp by default, as Android asks for a finger),
 * read aloud as [label]; [soft] puts a light circle under the cross.
 */
@Composable
internal fun NbClose(onClick: () -> Unit, modifier: Modifier = Modifier, label: String = "Закрыть", size: Dp = 48.dp,
    glyph: Dp = 0.dp, color: Color = Nb.muted, soft: Boolean = false) {
    val textSize = if (glyph > 0.dp) glyph.value.sp else (size.value * .46f).coerceIn(14f, 24f).sp
    Box(modifier.size(size).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        if (soft) Box(Modifier.size(size * .6f).clip(CircleShape).background(Nb.brandSoft))
        Text("×", color = color, fontSize = textSize, lineHeight = textSize)
    }
}

/** 3.15 (О12): what a short label says — the tone, not a colour picked on each screen. */
internal enum class BadgeTone { NEUTRAL, BRAND, SUCCESS, WARNING, ERROR }

internal fun badgeColors(tone: BadgeTone): Pair<Color, Color> = when (tone) {
    BadgeTone.NEUTRAL -> Nb.muted to Nb.line
    BadgeTone.BRAND -> Nb.brand to Nb.brandSoft
    BadgeTone.SUCCESS -> Nb.green to Nb.green.copy(alpha = .14f)
    BadgeTone.WARNING -> PilotGold to PilotGold.copy(alpha = .16f)
    BadgeTone.ERROR -> Nb.red to Nb.red.copy(alpha = .14f)
}

/** 3.15 (О12): a small rounded label with a tone; [onClick] makes it a button. */
@Composable
internal fun NbBadge(text: String, tone: BadgeTone = BadgeTone.NEUTRAL, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val (ink, fill) = badgeColors(tone)
    val shape = RoundedCornerShape(50)
    Text(text, modifier.clip(shape).background(fill).border(1.dp, ink.copy(alpha = .22f), shape)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .padding(horizontal = 8.dp, vertical = 2.dp), color = ink, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}
