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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput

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

/**
 * 3.15 (О5): how long the strip stays — longer for a long text or with «Вернуть», twice as long with TalkBack on;
 * never less than the old five seconds.
 */
internal fun undoMillis(text: String, undo: Boolean, screenReader: Boolean): Long {
    val base = (UNDO_MILLIS + (text.length - 40).coerceAtLeast(0) * 40L + if (undo) 1000L else 0L).coerceAtMost(9000L)
    return if (screenReader) base * 2 else base
}

@Composable
internal fun UndoStrip(board: UndoBoard, modifier: Modifier = Modifier) {
    val notice = board.notice
    val still = calmMotion
    val context = androidx.compose.ui.platform.LocalContext.current
    val screenReader = remember(notice?.id) {
        context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
    }
    val left = remember { androidx.compose.animation.core.Animatable(1f) }
    notice?.let { current ->
        LaunchedEffect(current.id) {
            val millis = undoMillis(current.text, current.undo != null, screenReader)
            left.snapTo(1f)
            if (still) delay(millis) else left.animateTo(0f, androidx.compose.animation.core.tween(millis.toInt(),
                easing = androidx.compose.animation.core.LinearEasing))
            board.lapse(current.id)
        }
    }
    AnimatedVisibility(notice != null, modifier,
        enter = if (still) fadeIn(androidx.compose.animation.core.snap()) else slideInVertically { it / 2 } + fadeIn(),
        exit = if (still) fadeOut(androidx.compose.animation.core.snap()) else slideOutVertically { it / 2 } + fadeOut()) {
        val shown = remember { mutableStateOf(notice) }
        if (notice != null) shown.value = notice
        val current = shown.value ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(16.dp)
        // swiped sideways, the strip goes away at once (an offered «Вернуть» is then given up)
        var drag by remember(current.id) { mutableFloatStateOf(0f) }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).widthIn(max = 460.dp).fillMaxWidth()
            .graphicsLayer { translationX = drag; alpha = 1f - (kotlin.math.abs(drag) / 600f).coerceIn(0f, .7f) }
            .pointerInput(current.id) {
                detectHorizontalDragGestures(onDragEnd = {
                    if (kotlin.math.abs(drag) > 120.dp.toPx()) board.lapse(current.id) else drag = 0f
                }, onDragCancel = { drag = 0f }) { _, amount -> drag += amount }
            }
            .clip(shape).background(Nb.cardTop).border(1.dp, if (current.error) Nb.red.copy(alpha = .45f) else Nb.line, shape)
            .semantics { liveRegion = if (current.error) LiveRegionMode.Assertive else LiveRegionMode.Polite }) {
            Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (current.error) Box(Modifier.size(20.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Nb.red),
                    contentAlignment = Alignment.Center) {
                    Text("!", color = androidx.compose.ui.graphics.Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Text(current.text, Modifier.weight(1f).padding(vertical = if (current.undo == null) 12.dp else 0.dp),
                    color = if (current.error) Nb.red else Nb.text2, fontSize = 13.5.sp, maxLines = 3)
                if (current.undo != null) Text("Вернуть", Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { board.undo(current.id) }
                    .padding(horizontal = 12.dp, vertical = 12.dp), color = Nb.brand3, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
            }
            // what is left of its time
            if (!still) Box(Modifier.fillMaxWidth(left.value).height(2.dp)
                .background(if (current.error) Nb.red.copy(alpha = .5f) else Nb.brand.copy(alpha = .35f)))
        }
    }
}
