package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test

/** 3.20: снимки новых блоков на живых данных сервера 1.51 (fixtures/insights_320.json). */
class Block320SnapshotTest {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 824, screenHeight = 2600, density = Density.XHIGH),
        theme = "android:Theme.Material.NoActionBar", maxPercentDifference = .1)
    private val fx get() = JSONObject(checkNotNull(javaClass.getResource("/fixtures/insights_320.json")).readText())

    private fun shot(content: @androidx.compose.runtime.Composable ColumnScope.() -> Unit) = paparazzi.snapshot {
        CompositionLocalProvider(LocalStill provides true, LocalContentColor provides Nb.text) {
            NebulaTheme {
                Column(Modifier.fillMaxSize().background(Nb.bg).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            }
        }
    }

    @Test fun trader() {
        val d = fx
        shot {
            TraderBehaviourPanel(d.getJSONObject("behaviour").getJSONObject("data"), null, {}, offsetHours = 3)
            TraderLinksPanel(null, false, null, {}, {})
            TraderLinksPanel(d.getJSONObject("links").getJSONObject("data"), false, null, {}, {})
        }
    }

    @Test fun event() {
        val d = fx
        val rows = d.getJSONObject("gaps").optJSONArray("rows").list().take(3)
        shot {
            EventAnalyticsPanel(d.getJSONObject("event"), d.getJSONObject("flow").getJSONObject("data"), null, false)
            EventVenuesPanel(rows)
        }
    }

    @Test fun analyticsAndCalendar() {
        val d = fx
        shot {
            FearGreedCard(d.getJSONObject("fng").getJSONObject("data"))
            NbCard { d.getJSONObject("calendar").getJSONObject("data").optJSONArray("rows").list().take(5).forEach { CalendarRow(it) {} } }
        }
    }

    @Test fun wallets() {
        val d = fx
        shot { extWallets(d.getJSONObject("external")).forEach { ExtWalletCard(it, {}) {} } }
    }
}
