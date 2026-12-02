package com.kontur.market

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class SiteKeyRoute(val key: Char, val path: String, val title: String)

private val siteKeyRoutes = listOf(
    SiteKeyRoute('p', "/portfolio", "Портфель"),
    SiteKeyRoute('a', "/autopilot", "Автопилот"),
    SiteKeyRoute('t', "/traders", "Трейдеры"),
    SiteKeyRoute('m', "/markets", "Рынки"),
    SiteKeyRoute('h', "/", "Главная"),
)

internal sealed interface SiteKeyAction {
    data object Search : SiteKeyAction
    data object Help : SiteKeyAction
    data class Open(val path: String) : SiteKeyAction
}

internal class SiteShortcutKeys {
    private var prefix: Long? = null

    fun reset() { prefix = null }

    fun accept(key: Char, now: Long): SiteKeyAction? {
        if (key == '/') return SiteKeyAction.Search
        if (key == '?') return SiteKeyAction.Help
        if (key == 'g') {
            prefix = now
            return null
        }
        val previous = prefix ?: return null
        if (now - previous !in 0..899) return null
        val route = siteKeyRoutes.firstOrNull { it.key == key } ?: return null
        reset()
        return SiteKeyAction.Open(route.path)
    }
}

internal fun KeyEvent.isPaletteShortcut(): Boolean = action == KeyEvent.ACTION_DOWN && repeatCount == 0 &&
    keyCode == KeyEvent.KEYCODE_K && (isCtrlPressed || isMetaPressed)

/** The search chord takes precedence over text editing. Other shortcuts follow the focused field. */
@Composable
internal fun SiteKeyHost(enabled: Boolean, openSearch: () -> Unit, open: (String) -> Unit) {
    val activity = LocalContext.current as? MainActivity ?: return
    var help by remember { mutableStateOf(false) }
    val active by rememberUpdatedState(enabled && !help)
    val search by rememberUpdatedState(openSearch)
    val navigate by rememberUpdatedState(open)
    val keys = remember { SiteShortcutKeys() }
    LaunchedEffect(enabled, help) { if (!enabled || help) keys.reset() }
    DisposableEffect(activity, keys) {
        val handler: (KeyEvent) -> Boolean = { event ->
            if (!active) false
            else if (event.isPaletteShortcut()) {
                keys.reset()
                search()
                true
            } else if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0 ||
                event.isCtrlPressed || event.isMetaPressed || event.isAltPressed
            ) false else {
                val action = keys.accept(event.unicodeChar.toChar(), event.eventTime)
                when (action) {
                    SiteKeyAction.Help -> help = true
                    SiteKeyAction.Search -> search()
                    is SiteKeyAction.Open -> navigate(action.path)
                    null -> Unit
                }
                action != null
            }
        }
        activity.siteKeys = handler
        onDispose { if (activity.siteKeys === handler) activity.siteKeys = null }
    }
    if (help) NbSheet("Горячие клавиши", { help = false }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ShortcutRow(listOf("/"), "Поиск")
            siteKeyRoutes.forEach { route -> ShortcutRow(listOf("g", route.key.toString()), route.title) }
            ShortcutRow(listOf("?"), "Эта подсказка")
        }
    }
}

@Composable
private fun ShortcutRow(keys: List<String>, title: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.width(76.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            keys.forEach { key ->
                val shape = RoundedCornerShape(6.dp)
                Box(Modifier.size(28.dp).background(Nb.bg2, shape).border(1.dp, Nb.line, shape),
                    contentAlignment = Alignment.Center) {
                    Text(key, color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Text(title, color = Nb.text2, fontSize = 14.sp)
    }
}
