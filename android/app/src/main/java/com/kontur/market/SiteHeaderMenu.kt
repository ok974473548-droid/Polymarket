package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

@Composable
internal fun SiteHeaderMenu(title: String, wide: Boolean, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val margin = with(density) { 14.dp.roundToPx() }
    val top = WindowInsets.statusBars.getTop(density) + with(density) { 64.dp.roundToPx() }
    val placement = remember(margin, top) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
                                           popupContentSize: IntSize) = IntOffset(
                (windowSize.width - margin - popupContentSize.width).coerceAtLeast(0),
                top.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
            )
        }
    }
    Popup(placement, onDismissRequest = close, properties = PopupProperties(focusable = true)) {
        val shape = RoundedCornerShape(14.dp)
        val width = (config.screenWidthDp.dp - 28.dp).coerceAtMost(if (wide) 470.dp else 270.dp).coerceAtLeast(1.dp)
        Column(Modifier.width(width).heightIn(max = (config.screenHeightDp.dp - 148.dp).coerceAtLeast(100.dp))
            .shadow(12.dp, shape).clip(shape).background(Nb.card).border(1.dp, Nb.line, shape)
            .semantics { paneTitle = title }
            .then(if (wide) Modifier else Modifier.verticalScroll(rememberScrollState()))
            .padding(if (wide) 0.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, Modifier.align(Alignment.Start).padding(horizontal = 10.dp, vertical = 8.dp).semantics { heading() },
                color = Nb.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}
