package com.kontur.market

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ApiGuideParityTest {
    @get:Rule
    val paparazzi =
        Paparazzi(
            deviceConfig =
                DeviceConfig.PIXEL_6.copy(
                    screenWidth = 824,
                    screenHeight = 1678,
                    density = Density.XHIGH,
                ),
            theme = "android:Theme.Material.NoActionBar",
            maxPercentDifference = .1,
        )
    private val groups by lazy {
        paparazzi.context.assets.open("api-guide.json").bufferedReader().use {
            guideGroups(it.readText())
        }
    }
    private val reply =
        JSONObject()
            .put(
                "data",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("title", "Presidential Election Winner 2028")
                            .put("closed", false)
                    ),
            )
            .put("fetched", 1796212800)

    private fun frame(
        index: Int = 0,
        run: Boolean = false,
        response: String? = null,
        right: Boolean = false,
        guest: Boolean = false,
    ) =
        paparazzi.snapshot {
            CompositionLocalProvider(LocalStill provides true) {
                NebulaTheme {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) {
                            ApiGuideBody(
                                groups,
                                if (run) "/api/markets?order=oi" else "",
                                response,
                                rememberLazyListState(index),
                                if (guest) "" else "Orion",
                                {},
                                {},
                                {},
                                {},
                                tableOffset = if (right) 1600 else 0,
                                year = 2026,
                            )
                        }
                        SiteDock(Tab.HOME, false, {}, {}, {}, {})
                    }
                }
            }
        }

    @Test fun main() = frame()

    @Test fun guest() = frame(guest = true)

    @Test fun markets() = frame(1)

    @Test fun actions() = frame(1, right = true)

    @Test fun traders() = frame(2)

    @Test fun accounts() = frame(3)

    @Test fun copy() = frame(4)

    @Test fun loading() = frame(5, true)

    @Test fun result() = frame(5, true, guideResult(reply))

    @Test fun empty() = frame(5, true, guideResult(JSONArray()))

    @Test
    fun http() =
        frame(5, true, guideResult(JSONObject().put("error", "Сервис временно недоступен")))

    @Test fun network() = frame(5, true, "TypeError: Failed to fetch")

    @Test fun blank() = frame(5, true, "SyntaxError: Failed to execute 'json' on 'Response': Unexpected end of JSON input")

    @Test fun long() = frame(5, true, guideResult(JSONObject().put("text", "а".repeat(21000))))

    @Test
    fun samplesAndTruncation() {
        assertEquals(listOf(9, 7, 7, 5), groups.map { it.routes.size })
        val examples = groups.flatMap { it.routes }.filter { it.sample.isNotEmpty() }
        assertEquals(8, examples.size)
        assertTrue(examples.all { it.method == "GET" && it.sample.startsWith(it.path) })
        assertEquals(20002, guideResult("а".repeat(20000)).length)
        assertTrue(guideResult("а".repeat(20000)).endsWith("\n…"))
        assertEquals("\"строка\"", guideResult("строка"))
        assertEquals("null", guideResult(JSONObject.NULL))
    }
}
