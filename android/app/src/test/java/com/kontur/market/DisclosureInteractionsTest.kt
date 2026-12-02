package com.kontur.market

import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DisclosureInteractionsTest {
    private val ui = SurfaceInteractionDriver()
    @get:Rule val paparazzi = ui.paparazzi

    @Test fun aTruncatedMarketTitleOpensItsFullTextAndAnUncutTitleDoesNot() {
        val tips = NbTooltipState()
        val title = "Достигнет ли показатель рынка установленного уровня по итогам следующего квартала?"
        val row = JSONObject().put("kind", "event").put("key", "example").put("title", title)
        var label by androidx.compose.runtime.mutableStateOf(title)
        ui.interact({
            NbTooltipHost(tips, Modifier.fillMaxSize()) {
                Box(Modifier.padding(top = 86.dp).width(270.dp)) {
                    SearchResultItem(JSONObject(row.toString()).put("title", label), false, {}, {}, {}, bench = {})
                }
            }
        },
            { val target = it.boundsWithText(title) ?: return@interact false
                it.hover(MotionEvent.ACTION_HOVER_ENTER, target.center)
                it.hover(MotionEvent.ACTION_HOVER_MOVE, target.center)
                true },
            { if (tips.message != title || tips.owner == null) false else {
                it.hover(MotionEvent.ACTION_HOVER_MOVE, Offset(8f, 5f))
                it.hover(MotionEvent.ACTION_HOVER_EXIT, Offset(-2f, -2f))
                true
            } },
            { if (tips.owner != null) false else { label = "Рынок"; true } },
            { val target = it.boundsWithText("Рынок") ?: return@interact false
                it.hover(MotionEvent.ACTION_HOVER_ENTER, target.center)
                it.hover(MotionEvent.ACTION_HOVER_MOVE, target.center)
                true },
            { it.nowMillis >= 1450L && tips.owner == null },
        )
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun focusedSearchTraderReusesTheBriefAcrossMouseAndKeyboard() {
        val wallet = "0x" + "b".repeat(40)
        val path = "/traders/$wallet"
        val row = JSONObject().put("kind", "trader").put("key", wallet).put("title", "Орион").put("url", path)
        val calls = mutableListOf<String>()
        val api = object : Api(paparazzi.context) {
            override suspend fun get(path: String): Any {
                calls += path
                return JSONObject().put("name", "Орион")
            }
        }
        var focus: (() -> Boolean)? = null
        var blur: (() -> Unit)? = null
        ui.interact({
            val mode = LocalInputModeManager.current
            val manager = LocalFocusManager.current
            SideEffect {
                focus = { mode.requestInputMode(InputMode.Keyboard) && manager.moveFocus(FocusDirection.Next) }
                blur = { manager.clearFocus(force = true) }
            }
            TraderLinkPreviewHost(api) {
                Box(Modifier.padding(top = 90.dp)) {
                    SearchResultItem(row, false, {}, {}, {}, bench = {})
                }
            }
        },
            { it.visible("Орион") && focus?.invoke() == true },
            { if (calls.isEmpty()) false else { blur?.invoke(); true } },
            { if (it.nowMillis < 1000) false else {
                val target = it.boundsWithText("Орион") ?: return@interact false
                it.hover(MotionEvent.ACTION_HOVER_ENTER, target.center)
                it.hover(MotionEvent.ACTION_HOVER_MOVE, target.center)
                true
            } },
            { it.nowMillis >= 1800 },
        )
        assertEquals(listOf("/api/trader/brief?wallet=$wallet"), calls)
    }

    @Test fun hoveringATraderInSearchFetchesTheBriefOnceAndClickOpensTheProfile() {
        val wallet = "0x" + "a".repeat(40)
        val path = "/traders/$wallet"
        val row = JSONObject().put("kind", "trader").put("key", wallet).put("title", "Трейдер рынка").put("url", path)
        val calls = mutableListOf<String>()
        val opened = mutableListOf<String>()
        val api = object : Api(paparazzi.context) {
            override suspend fun get(path: String): Any {
                calls += path
                return JSONObject().put("name", "Трейдер рынка")
            }
        }
        ui.interact({
            TraderLinkPreviewHost(api) {
                Box(Modifier.padding(top = 90.dp)) {
                    SearchResultItem(row, false, {}, { opened += it.getString("url") }, {}, bench = {})
                }
            }
        },
            { val target = it.boundsWithText("Трейдер рынка") ?: return@interact false
                it.hover(MotionEvent.ACTION_HOVER_ENTER, target.center)
                it.hover(MotionEvent.ACTION_HOVER_MOVE, target.center)
                true },
            { if (calls.isEmpty()) false else {
                it.hover(MotionEvent.ACTION_HOVER_MOVE, Offset(8f, 46f))
                true
            } },
            { it.nowMillis >= 1100 && it.click("Трейдер рынка") },
        )
        assertEquals(listOf("/api/trader/brief?wallet=$wallet"), calls)
        assertEquals(listOf(path), opened)
    }
}
