package com.kontur.market

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONObject

@Stable
internal class SiteLiveFeed {
    val events = MutableSharedFlow<FeedMessage>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    var copy by mutableStateOf<JSONObject?>(null)
    /** 3.17: whether the channel is connected, waiting for the network or pausing after failures. */
    var live by mutableStateOf(LiveState.CONNECTING)
}

internal val LocalSiteLiveFeed = staticCompositionLocalOf<SiteLiveFeed?> { null }

// Cancelling the active branch also cancels its expiry and makes the next foreground visit start with a clean capsule.
internal suspend fun collectSiteLiveFeed(
    foreground: Flow<Boolean>,
    connect: () -> Flow<FeedMessage>,
    publishCopy: (JSONObject?) -> Unit,
    onEvent: (FeedMessage) -> Unit,
    haptic: () -> Unit,
    copyTimeoutMs: Long = 3200,
) {
    foreground.distinctUntilChanged().collectLatest { visible ->
        if (!visible) return@collectLatest
        coroutineScope {
            var expiry: Job? = null
            try {
                connect().collect { event ->
                    onEvent(event)
                    if (event.kind != "copy" || siteCopyMessage(event.data) == null) return@collect
                    expiry?.cancel()
                    publishCopy(event.data)
                    haptic()
                    expiry = launch {
                        delay(copyTimeoutMs)
                        publishCopy(null)
                    }
                }
            } finally {
                expiry?.cancel()
                publishCopy(null)
            }
        }
    }
}

@Composable
internal fun rememberSiteLiveFeed(api: Api, onAccountChanged: () -> Unit): SiteLiveFeed {
    val accountChanged by rememberUpdatedState(onAccountChanged)
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val still = LocalStill.current
    val base = api.base
    val state = remember(base) { SiteLiveFeed() }
    val cursor = remember(base) { LiveFeedCursor() }
    LaunchedEffect(base, lifecycle, still) {
        if (still) return@LaunchedEffect
        collectSiteLiveFeed(
            lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.RESUMED) },
            connect = { liveFeed(api, "/api/stream", cursor) { state.live = it } },
            publishCopy = { state.copy = it },
            onEvent = {
                state.events.tryEmit(it)
                // 3.17: the live channel feeds the shared stores directly — every screen showing them reads again
                Repos.onLive(it.kind)
                if (it.kind in setOf("resync", "notify", "account", "copy", "fill")) accountChanged()
            },
            haptic = {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) context.siteHaptic(12, 50, 12)
            },
        )
    }
    return state
}
