package com.kontur.market

import android.widget.ImageView
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test

class PortfolioWidgetsTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 824, screenHeight = 1678, density = Density.XHIGH),
        theme = "android:Theme.Material.NoActionBar",
        maxPercentDifference = 0.1,
    )

    @Test fun allocation() = panels()
    @Test fun allocationEmpty() = panels(empty = true)
    @Test fun goal() = panels(goal = 1_000.0)
    @Test fun goalReached() = panels(goal = 600.0)

    private fun panels(goal: Double? = null, empty: Boolean = false) {
        val account = if (empty) JSONObject().put("total", 0).put("cash", 0) else portfolioWidgetAccount()
        val positions = if (empty) emptyList() else JSONArray(portfolioWidgetFixture("positions")).list()
        paparazzi.snapshot {
            CompositionLocalProvider(LocalStill provides true) {
                NebulaTheme {
                    Box(Modifier.fillMaxSize().background(Nb.bg)) {
                        Column(Modifier.padding(horizontal = 14.dp).padding(top = 105.dp)) {
                            PortfolioWhere(positions, account) {}
                            Gap(14)
                            PortfolioGoalBody(account.optDouble("total"), goal) {}
                        }
                    }
                }
            }
        }
    }
}

class PortfolioShareCardTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 1200, screenHeight = 630, density = Density.MEDIUM,
            orientation = ScreenOrientation.LANDSCAPE),
        theme = "android:Theme.Material.NoActionBar",
        maxPercentDifference = 0.1,
        useDeviceResolution = true,
    )

    @Test fun card() {
        val account = portfolioWidgetAccount()
        val bitmap = drawPortfolioShare(paparazzi.context, "Собственные ставки", account.optDouble("profit"), account.optDouble("total"))
        try {
            paparazzi.snapshot(ImageView(paparazzi.context).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                setImageBitmap(bitmap)
            })
        } finally {
            bitmap.recycle()
        }
    }
}

private fun portfolioWidgetFixture(name: String) =
    PortfolioWidgetsTest::class.java.getResource("/fixtures/$name.json")!!.readText()

private fun portfolioWidgetAccount() = JSONObject(portfolioWidgetFixture("accounts")).getJSONArray("accounts")
    .list().first { it.optString("kind") == "main" }
