package com.kontur.market

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity

/** ui-shell.js displays the page capsule only after both the title and 120dp of content have passed. */
internal class PageHeadingBounds {
    private var titleBottom by mutableFloatStateOf(Float.POSITIVE_INFINITY)
    private var viewportTop by mutableFloatStateOf(0f)
    val title = Modifier.onGloballyPositioned { titleBottom = it.positionInRoot().y + it.size.height }
    val viewport = Modifier.onGloballyPositioned { viewportTop = it.positionInRoot().y }
    val outside: Boolean get() = titleBottom < viewportTop
}

@Composable
internal fun pageCapsuleShown(list: LazyListState, heading: PageHeadingBounds, headingIndex: Int): Boolean {
    val density = LocalDensity.current.density
    val preceding = remember(list, headingIndex, density) { mutableStateMapOf<Int, Int>() }
    LaunchedEffect(list, headingIndex, density) {
        snapshotFlow { list.layoutInfo }.collect { info ->
            for (item in info.visibleItemsInfo) {
                if (item.index <= headingIndex) preceding[item.index] = item.size + info.mainAxisItemSpacing
            }
        }
    }
    return remember(list, heading, headingIndex, density) {
        derivedStateOf {
            val first = list.firstVisibleItemIndex
            val offset = list.firstVisibleItemScrollOffset
            val traversed = if (first > headingIndex + 1) Int.MAX_VALUE else
                (0 until first).sumOf { preceding[it] ?: 0 } + offset
            (first > headingIndex || heading.outside) && traversed > 120f * density
        }
    }.value
}
