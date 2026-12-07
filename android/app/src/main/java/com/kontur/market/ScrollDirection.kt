package com.kontur.market

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*

/** Scrolling down hides the toolbar, scrolling up brings it back; the top of the page always shows it. */
@Composable
internal fun rememberShowOnScrollUp(list: LazyListState): Boolean {
    var shown by remember(list) { mutableStateOf(true) }
    LaunchedEffect(list) {
        var lastIndex = list.firstVisibleItemIndex
        var lastOffset = list.firstVisibleItemScrollOffset
        snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.collect { (index, offset) ->
            val delta = if (index == lastIndex) offset - lastOffset else (index - lastIndex) * 400
            if (index == 0 && offset < 24) shown = true
            else if (delta > 12) shown = false
            else if (delta < -12) shown = true
            lastIndex = index
            lastOffset = offset
        }
    }
    return shown
}
