package com.kontur.market

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/** Show the full label only if its measured text is actually cut at the current width. */
@Composable
internal fun SiteEllipsisText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null,
    maxLines: Int,
    style: TextStyle = LocalTextStyle.current,
) {
    var clipped by remember(text) { mutableStateOf(false) }
    val owner = remember { Any() }
    val tip = if (clipped && text.isNotBlank() && text.length <= 400)
        modifier.siteDataTip("clipped-$owner", text.trim(), tap = false)
    else modifier
    Text(text, tip, color = color, fontSize = fontSize, fontWeight = fontWeight,
        letterSpacing = letterSpacing, lineHeight = lineHeight, textAlign = textAlign, maxLines = maxLines,
        overflow = TextOverflow.Ellipsis, style = style, onTextLayout = { clipped = it.hasVisualOverflow })
}
