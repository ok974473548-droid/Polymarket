package com.kontur.market

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal data class RowAction(val label: String, val icon: ImageVector, val run: () -> Unit)

/** Ж5: what a held row can do — the same actions its swipe offers, plus copy and share. */
@Composable
internal fun RowActionsSheet(title: String, subtitle: String?, actions: List<RowAction>, close: () -> Unit) {
    NbSheet(title, close, bodySpacing = 6.dp) {
        if (!subtitle.isNullOrBlank()) Text(subtitle, Modifier.peekAmount(), color = Nb.muted, fontSize = 13.sp)
        for (action in actions) PilotButton(action.label, Modifier.fillMaxWidth(), icon = action.icon) { close(); action.run() }
    }
}

/** Copy a figure to the clipboard with a confirming tick. */
@Composable
internal fun rememberCopyText(): (String) -> Unit {
    val clipboard = LocalClipboardManager.current
    val feel = rememberFeel()
    return remember(clipboard, feel) { { text -> clipboard.setText(AnnotatedString(text)); feel(Feel.Confirm) } }
}

/** Hand plain text to another app (messenger, notes). */
@Composable
internal fun rememberShareText(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) { { text ->
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    } }
}
