package com.kontur.market

import android.view.View.MeasureSpec
import android.widget.FrameLayout
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.json.*
import org.junit.*
import org.junit.Assert.*

class TraderPageParityTest {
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

    private fun fixture(key: String) =
        checkNotNull(javaClass.getResourceAsStream("/fixtures/$key.json")).bufferedReader().use {
            it.readText()
        }

    private val inputs by lazy { JSONObject(fixture("trader_parity")) }
    private val me by lazy { JSONObject(fixture("trader")) }
    private val player by lazy {
        JSONObject(fixture("ap_parity_player"))
            .put("wallet", me.getString("wallet"))
            .put("name", me.getJSONObject("stats").getString("name"))
    }
    private val pos by lazy { JSONArray(fixture("trader_positions")).list().take(5) }
    private val curve by lazy { inputs.getJSONArray("month").list() }
    private val prices by lazy { pos.associateBy { it.optString("token_id") } }

    private fun shot(name: String, tab: String = "chart", index: Int = 4, skip: Int = 0) {
        val guest = name == "guest"
        val retired = name == "restore"
        val bench = name == "bench"
        val pp =
            if (guest) null
            else
                JSONObject(player.toString()).apply {
                    if (retired) getJSONObject("card").put("state", "retired")
                    if (bench) remove("card")
                }
        val q =
            ProfileRequest(
                tab = tab,
                window = if (name == "realized" || name.startsWith("cursor-")) "1m" else "max",
                series = if (name == "realized") "realized" else "total",
                title = if (name == "empty-positions") "nomatch" else "",
                status = if (name == "closed") "CLOSED" else "OPEN",
                sort = if (name == "closed") "TIMESTAMP" else "CURRENT_VALUE",
                side = if (name == "sells") "SELL" else "",
            )
        val rows =
            when {
                name.startsWith("empty") -> emptyList()
                name == "closed" -> inputs.getJSONArray("closed").list()
                tab == "trades" ->
                    inputs.getJSONArray("trades").list().filter {
                        q.side == "" || it.optString("side") == q.side
                    }
                name == "more" -> pos + inputs.getJSONArray("extraPositions").list()
                else -> pos
            }
        val data =
            TraderPanelData(
                if (name in listOf("loading", "error")) null else me,
                pp,
                if (name == "empty-chart") emptyList() else curve,
                if (name == "empty-chart") emptyList() else curve,
                rows,
                tab == "positions" && name in listOf("positions", "bets", "load-more"),
                if (name == "empty-categories") JSONObject().put("rows", JSONArray())
                else inputs.getJSONObject("categories"),
                prices,
                if (name == "error") "Нет связи с сервером" else null,
            )
        val content: @Composable () -> Unit = {
            CompositionLocalProvider(LocalStill provides true) {
                NebulaTheme {
                    Box(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f)) {
                                TraderProfileBody(
                                    data,
                                    q,
                                    TraderActions(watch = Watch(name == "watched", {})),
                                    if (guest) "" else "Orion",
                                    guest,
                                    list = rememberLazyListState(index, skip),
                                    initialCrumbs = name == "crumbs",
                                    initialHint = if (name == "hint") "ROI · всё время" else null,
                                    initialChartPoint = when (name) { "cursor-left" -> 11; "cursor-right" -> 23; else -> null },
                                    initialStake = if (name == "slider") 45 else 20,
                                )
                            }
                            SiteDock(Tab.TRADERS, false, {}, {}, {}, {})
                        }
                        if (name.startsWith("compare")) {
                            val list =
                                JSONArray(fixture("traders"))
                                    .list()
                                    .filter { it.optString("wallet") != me.optString("wallet") }
                                    .take(8)
                            val row = list.first()
                            val other =
                                JSONObject(me.toString())
                                    .put("wallet", row.getString("wallet"))
                                    .apply {
                                        val s = getJSONObject("stats")
                                        row.keys().forEach { k -> s.put(k, row.get(k)) }
                                        getJSONObject("profile").put("pnl", row.optDouble("pnl"))
                                        getJSONObject("scout").put("score", row.optDouble("score"))
                                    }
                            TraderCompareBody(
                                me,
                                if (name == "compare-empty") emptyList() else list,
                                if (name == "compare-empty") "nomatch" else "",
                                {},
                                if (name in listOf("compare-result", "compare-diff")) other else null,
                                name == "compare-loading",
                                if (name == "compare-error") "Ошибка" else null,
                                {},
                                {},
                                name == "compare-diff",
                            )
                        }
                        if (name == "why")
                            PilotPlayerSheet(pp, null, null, me.optString("wallet"), null, {}, {})
                    }
                }
            }
        }
        if (name == "hint") snapshotAfterPlacement(content) else paparazzi.snapshot(composable = content)
    }

    /** The popup is composed after its target reports bounds. Advance layout and composition before capturing it. */
    private fun snapshotAfterPlacement(content: @Composable () -> Unit) {
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        val child = ComposeView(paparazzi.context).apply {
            setParentCompositionContext(recomposer)
            setContent(content)
        }
        val container = object : FrameLayout(paparazzi.context) {
            private var frame = 0L
            override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
                super.onLayout(changed, left, top, right, bottom)
                repeat(3) {
                    Snapshot.sendApplyNotifications()
                    clock.sendFrame(++frame * 16_666_667L)
                    child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
                    child.layout(0, 0, width, height)
                }
            }
        }
        container.addView(child)
        try {
            paparazzi.snapshot(container)
        } finally {
            child.disposeComposition()
            recomposer.cancel()
            scope.cancel()
        }
    }

    @Test fun watched() = shot("watched", index = 0)

    @Test fun main() = shot("main", index = 0)

    @Test fun stats() = shot("stats", index = 2)

    @Test fun verdict() = shot("verdict", index = 3)

    @Test fun chart() = shot("chart")

    @Test fun cursorLeft() = shot("cursor-left", index = 5, skip = 52)
    @Test fun cursorRight() = shot("cursor-right", index = 5, skip = 52)

    @Test fun returns() = shot("returns", index = 5, skip = 600)

    @Test fun realized() = shot("realized")

    @Test fun positions() = shot("positions", "positions")

    @Test fun bets() = shot("bets", "positions", 7)

    @Test fun more() = shot("more", "positions", 6)

    @Test fun closed() = shot("closed", "positions")

    @Test fun categories() = shot("categories", "categories")

    @Test fun trades() = shot("trades", "trades")

    @Test fun sells() = shot("sells", "trades")

    @Test fun emptyChart() = shot("empty-chart")

    @Test fun emptyPositions() = shot("empty-positions", "positions")

    @Test fun emptyTrades() = shot("empty-trades", "trades")

    @Test fun emptyCategories() = shot("empty-categories", "categories")

    @Test fun bench() = shot("bench", index = 3)

    @Test fun restore() = shot("restore", index = 3)

    @Test fun guest() = shot("guest", index = 3)

    @Test fun loading() = shot("loading", index = 0)

    @Test fun error() = shot("error", index = 0)

    @Test fun compare() = shot("compare", index = 0)

    @Test fun compareEmpty() = shot("compare-empty", index = 0)
    @Test fun compareLoading() = shot("compare-loading", index = 0)
    @Test fun compareError() = shot("compare-error", index = 0)
    @Test fun loadMore() = shot("load-more", "positions", 12)
    @Test fun compareResult() = shot("compare-result", index = 0)

    @Test fun compareDiff() = shot("compare-diff", index = 0)

    @Test fun slider() = shot("slider", index = 3)

    @Test fun hint() = shot("hint", index = 2)

    @Test fun crumbs() = shot("crumbs", index = 0)

    @Test fun why() = shot("why", index = 3)

    @Test
    fun changesUseTimeAndTotals() {
        assertEquals(
            listOf("−$7 800", "−$22 717", "−$24 112", "+$2 536"),
            listOf(2, 7, 14, 30).map { traderDeltaText(curve, it) },
        )
        val short =
            listOf(
                JSONObject().put("t", 1).put("pnl", 10),
                JSONObject().put("t", 345601).put("pnl", 11.25),
            )
        assertEquals("+$1,25", traderDeltaText(short, 30))
        assertEquals("без изменений", traderDeltaText(emptyList(), 30))
        assertEquals("без изменений", traderDeltaText(listOf(short.first()), 30))
        assertEquals("realized", profileRequest("/traders/x?w=1m&series=realized").series)
        assertEquals("TIMESTAMP", profileRequest("/traders/x?tab=positions&status=closed").sort)
        assertEquals(
            0.0,
            traderBet(JSONObject().put("current_price", .005).put("current_size", 10), true).payout,
            0.0,
        )
        val done = traderBet(inputs.getJSONArray("closed").getJSONObject(0), false)
        assertEquals(18.0, done.value, .0001)
    }
}
