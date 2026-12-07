package com.kontur.market

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Н8: how a figure is counted — the formula with this figure's own numbers put in. */
internal class HowCounted(
    val title: String,
    val result: String,
    val formula: String,
    val parts: List<Pair<String, String>> = emptyList(),
    val note: String = "",
)

internal val LocalHowCounted = staticCompositionLocalOf<((HowCounted) -> Unit)?> { null }

/** Holds the one open explanation for the whole app. */
@Composable
internal fun HowCountedHost(content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf<HowCounted?>(null) }
    CompositionLocalProvider(LocalHowCounted provides { shown = it }, content = content)
    shown?.let { how -> HowCountedSheet(how) { shown = null } }
}

/** Hold the figure to see how it is counted; a tap still does what [onClick] says. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.howCounted(onClick: (() -> Unit)? = null, make: () -> HowCounted?): Modifier {
    val show = LocalHowCounted.current ?: return this
    val feel = rememberFeel()
    val build by rememberUpdatedState(make)
    return combinedClickable(
        interactionSource = remember { MutableInteractionSource() }, indication = null,
        onLongClickLabel = "Как считается",
        onLongClick = { build()?.let { feel(Feel.Press); show(it) } },
        onClick = { onClick?.invoke() },
    )
}

@Composable
private fun HowCountedSheet(how: HowCounted, close: () -> Unit) {
    NbSheet("Как считается", close) {
        Text(how.title, color = Nb.muted, fontSize = 12.5.sp)
        Text(how.result, color = Nb.text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(how.formula, Modifier.fillMaxWidth().nbWell(RoundedCornerShape(14.dp)).padding(12.dp),
            color = Nb.text2, fontSize = 13.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
        how.parts.forEach { (label, value) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), color = Nb.muted, fontSize = 13.sp)
                Text(value, color = Nb.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (how.note.isNotBlank()) Text(how.note, color = Nb.muted, fontSize = 12.sp, lineHeight = 17.sp)
    }
}
