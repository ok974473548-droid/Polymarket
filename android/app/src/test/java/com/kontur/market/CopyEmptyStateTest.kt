package com.kontur.market

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CopyEmptyStateTest {
    private var tree: ViewRootForTest? = null
    private val texts = mutableSetOf<String>()

    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 412, screenHeight = 2000, density = Density.MEDIUM),
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = discardFrames { tree?.semanticsOwner?.rootSemanticsNode?.let(::collectText) },
    )

    private fun collectText(node: SemanticsNode) {
        texts += node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        node.children.forEach(::collectText)
    }

    @Test fun profileWithoutCopiesShowsItsOwnEmptyState() {
        val api = object : Api(paparazzi.context) {
            override suspend fun get(path: String): Any = JSONArray()
            override suspend fun post(path: String, body: JSONObject): Any = error("Unexpected write $path")
        }
        val profiles = JSONArray(javaClass.getResource("/fixtures/copy_profiles.json")!!.readText())
        val view = ComposeView(paparazzi.context).apply {
            setContent {
                val root = LocalView.current as ViewRootForTest
                SideEffect { tree = root }
                CompositionLocalProvider(LocalStill provides true) {
                    NebulaTheme { StableCopyProfileFixture(api, profiles, JSONArray()) }
                }
            }
        }
        paparazzi.snapshot(view)
        assertTrue(texts.toString(), "Нет копий" in texts)
        assertTrue("Добавьте трейдера, чтобы начать копировать его сделки." in texts)
    }

    @Test fun orbitAdvancesOneQuarterEveryThreeAndAHalfSeconds() {
        val tween = emptyOrbitTiming.vectorize(Float.VectorConverter)
        val start = AnimationVector1D(0f)
        val end = AnimationVector1D(360f)
        for (quarter in 0..4) {
            val angle = tween.getValueFromNanos(quarter * 3_500_000_000L, start, end, start).value
            assertEquals(quarter * 90f, angle, .01f)
        }
    }
}
