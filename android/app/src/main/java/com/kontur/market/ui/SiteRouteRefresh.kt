package com.kontur.market

import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** A refresh re-reads the active page while its scroll position and disclosure state stay composed. */
internal class SitePageReads {
    var revision by mutableIntStateOf(0)
        private set
    var running by mutableIntStateOf(0)
        private set

    fun refresh() { revision++ }

    suspend fun <T> read(block: suspend () -> T): T {
        running++
        try { return block() } finally { running-- }
    }
}

internal suspend fun <T> SitePageReads?.trackRead(block: suspend () -> T): T =
    if (this == null) block() else read(block)

internal val LocalSitePageReads = staticCompositionLocalOf<SitePageReads?> { null }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SiteRouteRefresh(route: String, content: @Composable () -> Unit) {
    val path = route.substringBefore('?')
    // Market lists, the ranking and copy accounts have their own paginated read and refresh callbacks.
    val supported = path in setOf("/", "tab:HOME", "tab:PORTFOLIO", "tab:AUTOPILOT", "/watchlist", "/search", "/notify", "/api", "/admin",
        "/app-settings", "/tags", "/copy-trading/new") || path.startsWith("/event/") || path.startsWith("/traders/")
    if (!supported) {
        content()
        return
    }
    val reads = remember(route) { SitePageReads() }
    SitePullBox(isRefreshing = reads.running > 0, onRefresh = reads::refresh) {
        CompositionLocalProvider(LocalSitePageReads provides reads, content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun SitePullBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier.fillMaxSize(),
    content: @Composable BoxScope.() -> Unit,
) {
    // An embedded overview delegates the gesture to the page that owns all of its reads.
    if (LocalSitePageReads.current != null) {
        Box(modifier, content = content)
        return
    }
    val context = LocalContext.current
    val pull = rememberPullToRefreshState()
    val axisSlop = with(LocalDensity.current) { 8.dp.toPx() }
    val gesture = remember { SitePullGesture() }
    val scrollObserver = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // A pull starting inside scrolled content may reach the top but cannot refresh until the next gesture.
                if (consumed.y > 0f) gesture.block()
                return Offset.Zero
            }
        }
    }
    var manual by remember { mutableStateOf(false) }
    val busy by rememberUpdatedState(isRefreshing)
    val ready = pull.distanceFraction >= 1f
    LaunchedEffect(ready) { if (ready && !manual) context.siteHaptic(8) }
    LaunchedEffect(manual) {
        if (manual) {
            delay(450)
            snapshotFlow { busy }.first { !it }
            manual = false
        }
    }
    Box(modifier.motionEventSpy { gesture.observe(it, axisSlop) }
        .pullToRefresh(isRefreshing = manual, state = pull, threshold = 72.dp, onRefresh = {
            if (!manual && gesture.vertical == true && gesture.released) {
                manual = true
                onRefresh()
            }
        }).nestedScroll(scrollObserver)) {
        val box = this
        CompositionLocalProvider(LocalSitePullGesture provides gesture) { box.content() }
        NbPullIndicator(pull.distanceFraction, manual, Modifier.align(Alignment.TopCenter))
    }
}

private val LocalSitePullGesture = staticCompositionLocalOf<SitePullGesture?> { null }

/** A chart, slider or input keeps the gesture that starts inside it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.handlesOwnPull(): Modifier {
    val parent = LocalSitePullGesture.current ?: return this
    return motionEventSpy { if (it.actionMasked == MotionEvent.ACTION_DOWN) parent.block() }
}

/** Capture the initial direction; a cancelled or multi-touch gesture cannot start a reload. */
private class SitePullGesture {
    private var x = 0f
    private var y = 0f
    var vertical: Boolean? = null
        private set
    /**
     * 3.21: the finger was lifted (ACTION_UP). Since Compose 1.11 a cancelled gesture ends with a fling, as a release
     * does, and the cancel no longer passes the spy first — so a reload needs a real lift, not just «not cancelled».
     */
    var released = false
        private set

    fun block() { vertical = false }

    fun observe(event: MotionEvent, slop: Float) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x = event.x
                y = event.y
                vertical = null
                released = false
            }
            MotionEvent.ACTION_UP -> released = true
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> vertical = false
            MotionEvent.ACTION_MOVE -> if (vertical == null) {
                val dx = abs(event.x - x)
                val dy = event.y - y
                if (dx > slop || abs(dy) > slop) vertical = dy > dx * 1.2f
            }
        }
    }
}
