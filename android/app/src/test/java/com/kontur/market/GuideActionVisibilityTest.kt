package com.kontur.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GuideActionVisibilityTest {
    private val ui = SurfaceInteractionDriver()
    @get:Rule val paparazzi = ui.paparazzi

    @Test fun actionIsVisibleBesideTheRoute() = checkExample(0)
    @Test fun actionStaysVisibleBesideTheDescription() = checkExample(1600)

    private fun checkExample(offset: Int) {
        val row = GuideRoute("GET", "/api/markets", "order", "Каталог рынков", "/api/markets?order=oi")
        val opened = mutableListOf<String>()
        ui.interact({
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.width(320.dp)) {
                    GuideTable(GuideGroup("Рынки", listOf(row)), 0, offset, opened::add)
                }
            }
        }, { nodes ->
            val action = nodes.bounds("Попробовать") ?: return@interact false
            assertTrue("Границы кнопки: $action", action.left >= 0f && action.right <= 320f && action.height >= 48f)
            nodes.click("Попробовать")
        })
        assertEquals(listOf(row.sample), opened)
    }
}
