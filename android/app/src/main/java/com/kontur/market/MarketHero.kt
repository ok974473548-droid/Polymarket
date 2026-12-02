package com.kontur.market

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

@OptIn(ExperimentalSharedTransitionApi::class)
internal class MarketHeroScope(val shared: SharedTransitionScope, val visible: AnimatedVisibilityScope)

internal val LocalMarketHero = staticCompositionLocalOf<MarketHeroScope?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.marketHero(slug: String): Modifier {
    val owner = LocalMarketHero.current
    if (owner == null || slug.isBlank() || LocalStill.current) return this
    return with(owner.shared) { sharedElement(rememberSharedContentState("market-thumbnail:$slug"), owner.visible) }
}
