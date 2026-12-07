package com.kontur.market

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** И2: one reversible action at a time. [commit] runs when the offer lapses or a newer one replaces it. */
internal class UndoNotice(val id: Long, val text: String, val undo: (() -> Unit)?, val commit: (() -> Unit)?, val error: Boolean = false)

/** [scope] outlives the page that offered the action, so a lapse still reaches the server. */
internal class UndoBoard(val scope: kotlinx.coroutines.CoroutineScope) {
    var notice by mutableStateOf<UndoNotice?>(null)
        private set
    private var seq = 0L

    fun offer(text: String, undo: () -> Unit, commit: (() -> Unit)? = null) {
        notice?.commit?.invoke()
        notice = UndoNotice(++seq, text, undo, commit)
    }

    /** 3.9 (А5): a plain message in the same strip — what an action did, or why it failed; nothing to take back. */
    fun say(text: String, error: Boolean = false) {
        notice?.commit?.invoke()
        notice = UndoNotice(++seq, text, null, null, error)
    }

    fun undo(id: Long) {
        val current = notice?.takeIf { it.id == id } ?: return
        notice = null
        current.undo?.invoke()
    }

    fun lapse(id: Long) {
        val current = notice?.takeIf { it.id == id } ?: return
        notice = null
        current.commit?.invoke()
    }
}

internal val LocalUndo = staticCompositionLocalOf<UndoBoard?> { null }

internal const val UNDO_MILLIS = 5000L

/** Offer «Вернуть» when a board is present; without one the action simply commits. */
/** А5: tell what happened in the strip at the bottom; without a board (a preview) it falls back to a toast. */
internal fun UndoBoard?.tell(context: android.content.Context, text: String?, error: Boolean = false) {
    val message = text?.takeIf { it.isNotBlank() } ?: if (error) "Не получилось. Попробуйте ещё раз" else return
    if (error) context.siteHaptic(30, 60, 30)
    if (this == null) android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
    else say(message, error)
}

internal fun UndoBoard?.offerOrCommit(text: String, undo: () -> Unit, commit: (() -> Unit)? = null) {
    if (this == null) commit?.invoke() else offer(text, undo, commit)
}

@Composable
internal fun UndoStrip(board: UndoBoard, modifier: Modifier = Modifier) {
    val notice = board.notice
    val still = LocalStill.current
    notice?.let { current -> LaunchedEffect(current.id) { delay(UNDO_MILLIS); board.lapse(current.id) } }
    AnimatedVisibility(notice != null, modifier,
        enter = if (still) fadeIn(androidx.compose.animation.core.snap()) else slideInVertically { it / 2 } + fadeIn(),
        exit = if (still) fadeOut(androidx.compose.animation.core.snap()) else slideOutVertically { it / 2 } + fadeOut()) {
        val shown = remember { mutableStateOf(notice) }
        if (notice != null) shown.value = notice
        val current = shown.value ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(16.dp)
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).widthIn(max = 460.dp).fillMaxWidth()
            .clip(shape).background(Nb.cardTop).border(1.dp, Nb.line, shape)
            .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(current.text, Modifier.weight(1f).padding(vertical = if (current.undo == null) 12.dp else 0.dp),
                color = if (current.error) Nb.red else Nb.text2, fontSize = 13.5.sp, maxLines = 3)
            if (current.undo != null) Text("Вернуть", Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { board.undo(current.id) }
                .padding(horizontal = 12.dp, vertical = 12.dp), color = Nb.brand3, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
        }
    }
}
