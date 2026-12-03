package com.kontur.market

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.json.JSONArray
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BrowseDockSnapshotTest {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 780, screenHeight = 1688, density = Density.XHIGH),
        theme = "android:Theme.Material.NoActionBar",
        maxPercentDifference = .1,
    )

    @Test fun marketCardsAboveTheDock() {
        val markets = JSONArray(requireNotNull(javaClass.getResource("/fixtures/markets.json")).readText())
        var loaded = false
        val api = object : Api(paparazzi.context) {
            override suspend fun get(path: String): Any = when (path.substringBefore('?')) {
                "/api/markets" -> markets.also { loaded = true }
                "/api/watchlist" -> JSONArray()
                else -> error("Неизвестный маршрут: $path")
            }
        }
        val owner = object : OnBackPressedDispatcherOwner {
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        }
        paparazzi.snapshot {
            CompositionLocalProvider(LocalStill provides true, LocalOnBackPressedDispatcherOwner provides owner) {
                NebulaTheme {
                    Box(Modifier.fillMaxSize().background(Nb.bg)) {
                        SiteSky(null, Modifier.matchParentSize())
                        Column {
                            PilotSiteTop("Orion", false, {}, {}, {}, {})
                            SiteDockHost(Tab.MARKETS, {}, {}) {
                                BrowseMarketsScreen(api, "/markets", {}, {}, {})
                            }
                        }
                    }
                }
            }
        }
        assertTrue("Каталог должен загрузить данные рынка", loaded)
    }
}
