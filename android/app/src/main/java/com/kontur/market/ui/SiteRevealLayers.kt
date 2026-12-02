package com.kontur.market

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

internal class SiteRevealLayers {
    private class Entry(val owner: Any, val close: () -> Unit)
    private val entries = mutableStateListOf<Entry>()

    val top: Any? get() = entries.lastOrNull()?.owner

    fun open(owner: Any, close: () -> Unit) {
        if (entries.none { it.owner === owner }) entries.add(Entry(owner, close))
    }

    fun remove(owner: Any) {
        entries.removeAll { it.owner === owner }
    }

    fun closeTop(): Boolean {
        val entry = entries.removeLastOrNull() ?: return false
        entry.close()
        return true
    }
}

private val LocalSiteRevealLayers = staticCompositionLocalOf<SiteRevealLayers?> { null }

@Composable
internal fun SiteRevealHost(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSiteRevealLayers provides remember { SiteRevealLayers() }, content = content)
}

/** A disclosure or card is reached by Back in the order it was opened. */
@Composable
internal fun rememberSiteRevealLayer(open: Boolean, onBack: () -> Unit): (Boolean) -> Unit {
    val stack = LocalSiteRevealLayers.current
    val owner = remember(stack) { Any() }
    val close = rememberUpdatedState(onBack)
    val track = remember(stack, owner) {
        { visible: Boolean ->
            if (visible) stack?.open(owner) { close.value() } else stack?.remove(owner)
            Unit
        }
    }
    SideEffect { track(open) }
    DisposableEffect(stack, owner) { onDispose { stack?.remove(owner) } }
    BackHandler(enabled = open && (stack == null || stack.top === owner)) {
        if (stack == null) close.value() else stack.closeTop()
    }
    return track
}

/** Keeps open rows on the Back stack even when a lazy list recycles their views. */
@Composable
internal fun SiteRevealRows(expanded: List<String>, close: (String) -> Unit) {
    for (id in expanded) key(id) {
        rememberSiteRevealLayer(true) { close(id) }
    }
}
