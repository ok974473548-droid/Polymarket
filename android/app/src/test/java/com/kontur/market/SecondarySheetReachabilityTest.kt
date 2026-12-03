package com.kontur.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SecondarySheetReachabilityTest {
    private val ui = SurfaceInteractionDriver()
    @get:Rule val paparazzi = ui.paparazzi

    @Composable
    private fun ShortWindow(measure: (Rect) -> Unit, content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                Box(Modifier.size(360.dp, 300.dp).onGloballyPositioned { measure(it.boundsInRoot()) }) { content() }
            }
        }
    }

    @Test fun passwordFallbackCanBeReachedAfterALongBiometricError() {
        val commands = SiteSessionCommands(Api(paparazzi.context))
        val error = "Не удалось проверить отпечаток. ".repeat(7)
        var window = Rect.Zero
        ui.interact({
            ShortWindow({ window = it }) {
                LockedSessionScreen(commands, { _, fail -> fail(error) }, onUnlocked = {}, onPassword = {})
            }
        }, { it.visible(error) && it.scrollBy(2000f) }, { nodes ->
            val fallback = nodes.bounds("Войти паролем") ?: return@interact false
            window.contains(fallback.center) && fallback.bottom <= window.bottom + 1f && fallback.height >= 44f
        })
    }

    @Test fun saleActionStaysVisibleAsLongContentsScrollInAShortWindow() {
        var submitted = 0
        val action = "Продать по рынку"
        val row = JSONObject().put("title", "Длинное название рынка ".repeat(8)).put("outcome", "Да").put("shares", 3.0)
        var actionTop = 0f
        var window = Rect.Zero
        ui.interact({
            ShortWindow({ window = it }) {
                PortfolioSaleSheet(row, "1", {}, null, {}, JSONObject().put("receive", 0.45),
                    null, null, sending = false, close = {}, sell = { submitted++ })
            }
        }, { nodes ->
            val button = nodes.bounds(action) ?: return@interact false
            val (_, body) = nodes.verticalScroll() ?: return@interact false
            assertTrue("Кнопка=$button, форма=$body, окно=$window", body.bottom <= button.top + 1f &&
                button.height >= 44f && button.left >= window.left && button.right <= window.right + 1f &&
                button.top >= window.top && button.bottom <= window.bottom + 1f)
            actionTop = button.top
            nodes.scrollBy(150f)
        }, { nodes ->
            if ((nodes.verticalScroll()?.first ?: 0f) <= 0f) false else {
                assertEquals(actionTop, nodes.bounds(action)!!.top, 1f)
                nodes.click(action)
            }
        })
        assertEquals(1, submitted)
    }

    @Test fun allInvitationDurationsAreFullyVisibleAboveTheField() {
        var days by mutableStateOf("7")
        ui.interact({
            AdminInviteSheet("", {}, days, { days = it }, null, null, null,
                false, {}, {}, {}, selectOpen = true)
        }, { nodes ->
            val first = nodes.bounds("1 день") ?: return@interact false
            val last = nodes.bounds("30 дней") ?: return@interact false
            val field = nodes.bounds("Ссылка действует, 7 дней") ?: return@interact false
            assertTrue("Первый=$first, последний=$last, поле=$field",
                first.height >= 48f && last.height >= 48f && last.bottom <= field.top + 1f &&
                    last.bottom - first.top >= 4 * 48f)
            nodes.click("1 день")
        }, { it.visible("Ссылка действует, 1 день") && !it.visible("30 дней") })
        assertEquals("1", days)
    }
}
