package com.kontur.market

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

internal data class MarketHeroPreview(val slug: String, val title: String, val image: String)

internal class MarketHeroJourney {
    private data class Prepared(val preview: MarketHeroPreview, val at: Long)
    private var prepared: Prepared? = null
    // Retain a few recent market sources while their next page takes over the screen.
    private val sources = object : LinkedHashMap<List<Any?>, Any>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<Any?>, Any>?) = size > 16
    }

    fun prepare(preview: MarketHeroPreview) {
        prepared = preview.takeIf { it.slug.isNotBlank() }?.let { Prepared(it, SystemClock.uptimeMillis()) }
    }

    fun preview(slug: String) = prepared?.takeIf { it.preview.slug == slug && SystemClock.uptimeMillis() - it.at < 4_000L }?.preview

    fun consume(preview: MarketHeroPreview) {
        if (prepared?.preview === preview) prepared = null
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> source(key: List<Any?>, create: () -> T): T = sources.getOrPut(key, create) as T
}

@OptIn(ExperimentalSharedTransitionApi::class)
internal class MarketHeroScope(
    val shared: SharedTransitionScope,
    val visible: AnimatedVisibilityScope,
    val page: String,
    val journey: MarketHeroJourney,
)

internal val LocalMarketHero = staticCompositionLocalOf<MarketHeroScope?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun MarketPageTransition(route: String, content: @Composable (String) -> Unit) {
    val journey = remember { MarketHeroJourney() }
    val sourceState = rememberSaveableStateHolder()
    SharedTransitionLayout {
        val shared = this
        AnimatedContent(
            targetState = route,
            contentKey = ::marketPageKey,
            transitionSpec = {
                val fromEvent = initialState.startsWith("/event/")
                val toEvent = targetState.startsWith("/event/")
                val tabs = initialState.startsWith("tab:") && targetState.startsWith("tab:")
                when {
                    tabs -> fadeIn(tween(340, easing = siteEnter)) togetherWith fadeOut(tween(210, easing = siteExit))
                    toEvent || !targetState.startsWith("tab:") && !fromEvent ->
                        (slideInVertically(tween(340)) { it / 12 } + fadeIn(tween(340, easing = siteEnter))) togetherWith fadeOut(tween(210, easing = siteExit))
                    else -> fadeIn(tween(340, easing = siteEnter)) togetherWith
                        (slideOutVertically(tween(220)) { it / 12 } + fadeOut(tween(210, easing = siteExit)))
                }
            },
            label = "screen",
        ) { page ->
            CompositionLocalProvider(LocalMarketHero provides MarketHeroScope(shared, this, page, journey)) {
                val key = marketPageKey(page)
                val body: @Composable () -> Unit = { SiteRouteRefresh(page) { content(page) } }
                if (key in marketSourcePages || key.startsWith("/tags/")) {
                    sourceState.SaveableStateProvider(key, body)
                } else body()
            }
        }
    }
}

private val marketSourcePages = setOf("tab:HOME", "tab:MARKETS", "/", "/markets", "/watchlist")

private fun marketPageKey(page: String): String {
    val path = page.substringBefore('?')
    return if (path in setOf("/tags", "/search", "/watchlist") || path in marketSourcePages || path.startsWith("/tags/")) path else page
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun <T : Any> rememberMarketSource(slot: String, identity: Any?, create: () -> T): T {
    val hero = LocalMarketHero.current
    return remember(hero?.journey, hero?.page, slot, identity) {
        hero?.journey?.source(listOf(hero.page, slot, identity), create) ?: create()
    }
}

@Composable
internal fun <T> rememberMarketLoad(slot: String, vararg keys: Any?, everySec: Int = 30, onSignedOut: () -> Unit, load: suspend () -> T): Loaded<T> {
    val state = rememberMarketSource(slot, keys.toList()) { Loaded<T>() }
    return rememberLoad(*keys, everySec = everySec, onSignedOut = onSignedOut, retained = state, load = load)
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun rememberMarketHeroPreview(slug: String): MarketHeroPreview? {
    val journey = LocalMarketHero.current?.journey
    val preview = remember(journey, slug) { journey?.preview(slug) }
    if (preview != null) SideEffect { journey?.consume(preview) }
    return preview
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.marketHero(slug: String): Modifier {
    val owner = LocalMarketHero.current
    if (owner == null || slug.isBlank() || LocalStill.current) return this
    return with(owner.shared) {
        sharedElement(rememberSharedContentState("market-thumbnail:$slug"), owner.visible)
    }
}
