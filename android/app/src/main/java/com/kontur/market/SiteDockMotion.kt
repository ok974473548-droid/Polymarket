package com.kontur.market

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs

internal fun siteDockSection(route: String): Tab? {
    val path = route.substringBefore('?').substringBefore('#')
    return when {
        path.startsWith("/event/") || path.startsWith("/tags/") -> Tab.MARKETS
        path.startsWith("/traders/") -> Tab.TRADERS
        else -> Tab.entries.firstOrNull { it.path == path }
    }
}

internal class SiteDockMotion {
    var compact by mutableStateOf(false)
        private set
    private var offset = 0f
    private var previous = 0f

    fun scroll(deltaDp: Float, enabled: Boolean) {
        offset = (offset + deltaDp).coerceAtLeast(0f)
        val distance = offset - previous
        if (abs(distance) < 8f) return
        previous = offset
        compact = enabled && distance > 0f && offset > 160f
    }

    fun expand() { compact = false }

    fun reset() {
        expand()
        offset = 0f
        previous = 0f
    }
}

@Composable
internal fun rememberSiteDockScroll(motion: SiteDockMotion, hasSection: Boolean, modalOpen: Boolean): NestedScrollConnection {
    val density = LocalDensity.current.density
    val phone = LocalConfiguration.current.screenWidthDp <= 760
    val enabled by rememberUpdatedState(phone && hasSection && !modalOpen)
    return remember(motion, density) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                motion.scroll(-consumed.y / density, enabled)
                return Offset.Zero
            }
        }
    }
}
