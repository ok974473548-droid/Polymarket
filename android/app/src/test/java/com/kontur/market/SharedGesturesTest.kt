package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.json.JSONArray
import org.junit.Rule
import org.junit.Test

class SharedGesturesTest {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 824, screenHeight = 1678, density = Density.XHIGH),
        theme = "android:Theme.Material.NoActionBar",
        maxPercentDifference = .1,
    )

    private fun frame(tab: Tab, body: @Composable () -> Unit) = paparazzi.snapshot {
        CompositionLocalProvider(LocalStill provides true) {
            NebulaTheme {
                Column(Modifier.fillMaxSize().background(Nb.bg)) {
                    Box(Modifier.weight(1f)) { body() }
                    SiteDock(tab, false, {}, {}, {}, {})
                }
            }
        }
    }

    private fun period(drag: Boolean) = frame(Tab.TRADERS) {
        val rows = JSONArray(checkNotNull(javaClass.getResource("/fixtures/traders.json")).readText()).list()
        TradersBody(rows, null, false, {}, "pnl", {}, if (drag) "all" else "day", {}, "overall",
            {}, "", {}, {}, initialPeriodDrag = if (drag) .12f else null)
    }

    private fun preference(enabled: Boolean) = frame(Tab.HOME) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = rowGap) {
            DisplayPreferencesCard(false, enabled, {}, {})
        }
    }

    @Test fun periodDrag() = period(true)
    @Test fun periodDay() = period(false)
    @Test fun vibrationOn() = preference(true)
    @Test fun vibrationOff() = preference(false)
}
