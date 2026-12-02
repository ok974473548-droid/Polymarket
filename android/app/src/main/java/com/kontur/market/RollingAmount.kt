package com.kontur.market

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle

@Composable
internal fun RollingAmount(label: String, amount: String, detail: String, color: Color = Nb.text, style: TextStyle = Big) {
    var show by remember { mutableStateOf(false) }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(label, color = Nb.muted)
        TextButton({ show = true }, contentPadding = PaddingValues(0.dp)) { Text("?", modifier = Modifier.clearAndSetSemantics { contentDescription = "Как считается: $label" }) }
    }
    if (LocalStill.current || DisplayPrefs.hideMoney) Text(amount, Modifier.peekAmount(), color = color, style = style)
    else Row(Modifier.clearAndSetSemantics { contentDescription = amount }) {
        for ((i, c) in amount.withIndex()) key(amount.length - i) {
            if (c.isDigit()) AnimatedContent(c, modifier = Modifier.clipToBounds(), label = "digit",
                transitionSpec = {
                    val dir = if (targetState >= initialState) 1 else -1
                    slideInVertically(tween(230)) { it * dir } togetherWith slideOutVertically(tween(230)) { -it * dir }
                }) { ch -> Text(ch.toString(), color = color, style = style) }
            else Text(c.toString(), color = color, style = style)
        }
    }
    if (show) AlertDialog(onDismissRequest = { show = false }, title = { Text(label) }, text = { Text(detail) },
        confirmButton = { TextButton({ show = false }) { Text("Понятно") } })
}
