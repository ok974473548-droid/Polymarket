package com.kontur.market

import android.net.Uri
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Every button on the main screens does something: pressing it opens a route, calls the server or changes what is on
 * the screen. The audit presses each visible clickable node in turn on fixture data and lists the ones that do nothing.
 */
class DeadButtonAuditTest {
    private var inspectFrame: () -> Unit = {}

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 412, screenHeight = 2400, density = Density.MEDIUM),
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = discardFrames { inspectFrame() },
    )

    private fun text(name: String) = requireNotNull(javaClass.getResource("/fixtures/$name")).readText()

    private val effects = mutableListOf<String>()

    private inner class FixtureApi : Api(paparazzi.context) {
        override suspend fun get(path: String): Any {
            val p = path.substringBefore('?')
            return when (p) {
                "/api/accounts/summary" -> JSONObject(text("accounts.json"))
                "/api/autopilot" -> JSONObject(text("ap_parity_state.json"))
                "/api/autopilot/summary" -> JSONObject(text("ap_parity_summary.json"))
                "/api/autopilot/bets" -> JSONArray(text("ap_parity_bets.json"))
                "/api/autopilot/candidates" -> JSONObject(text("ap_parity_candidates.json"))
                "/api/autopilot/player" -> JSONObject(text("ap_parity_player.json"))
                "/api/autopilot/decisions" -> JSONArray(text("ap_parity_decisions.json"))
                "/api/autopilot/backtest" -> JSONObject(text("ap_parity_backtest.json"))
                "/api/autopilot/events" -> JSONArray(text("ap_parity_events.json"))
                "/api/autopilot/log" -> JSONArray(text("ap_parity_journal.json"))
                "/api/copy/profiles" -> JSONArray(text("copy_profiles.json"))
                "/api/copy/trades" -> JSONArray(text("copy_trades.json"))
                "/api/account/positions" -> JSONArray(text("positions.json"))
                "/api/account/orders" -> JSONArray(text("orders.json"))
                "/api/account/history" -> JSONArray()
                "/api/markets" -> JSONArray(text("markets.json"))
                "/api/event" -> JSONObject().put("data", JSONObject(text("event.json")))
                "/api/prices" -> JSONObject().put("data", JSONArray())
                "/api/news" -> JSONObject().put("data", JSONObject().put("items", JSONArray()))
                "/api/book" -> JSONObject(text("book.json"))
                "/api/hot" -> JSONArray(text("traders.json"))
                "/api/traders" -> JSONObject().put("rows", JSONArray(text("traders.json"))).put("total", 25).put("ready", 25)
                "/api/trader" -> JSONObject(text("trader.json"))
                "/api/trader/pnl" -> JSONObject().put("data", JSONArray())
                "/api/trader/positions" -> JSONObject().put("data", JSONObject().put("rows", JSONArray(text("trader_positions.json"))))
                "/api/trader/categories" -> JSONObject(text("trader_parity.json")).getJSONObject("categories")
                "/api/watchlist", "/api/passkeys", "/api/search/recent" -> JSONArray()
                "/api/tags" -> JSONObject().put("rows", JSONArray().put(JSONObject().put("slug", "crypto").put("label", "Crypto").put("count", 12)))
                "/api/notifications" -> JSONObject().put("rows", JSONArray())
                "/api/session" -> JSONObject().put("user", "Orion")
                "/api/home", "/api/first-steps" -> JSONObject()
                else -> JSONObject().put("data", JSONArray())
            }
        }

        override suspend fun post(path: String, body: JSONObject): Any {
            effects += "POST $path"
            return when (path) {
                "/api/quote" -> JSONObject(text("quote.json"))
                else -> JSONObject().put("ok", true)
            }
        }
    }

    private data class Target(val id: Int, val name: String)

    private fun SemanticsNode.tree(): Sequence<SemanticsNode> = sequence { yield(this@tree); children.forEach { yieldAll(it.tree()) } }
    private fun SemanticsNode.name(): String {
        val own = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        val inner = if (own.isEmpty()) children.flatMap { it.tree().toList() }.flatMap {
            it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } +
                it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        } else own
        return inner.joinToString(" | ").take(90).ifBlank { "(без подписи) @" + boundsInRoot + " role=" + config.getOrNull(SemanticsProperties.Role) + " parent=" + (parent?.let { p -> p.config.getOrNull(SemanticsProperties.Text)?.joinToString() ?: p.children.flatMap { c -> c.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }.joinToString() }) }
    }
    private fun state(nodes: List<SemanticsNode>) = nodes.map { n ->
        listOf(n.name(), n.config.getOrNull(SemanticsProperties.Selected), n.config.getOrNull(SemanticsProperties.StateDescription),
            n.config.getOrNull(SemanticsProperties.ToggleableState), n.config.getOrNull(SemanticsProperties.EditableText)?.text,
            n.boundsInRoot.height.toInt()).joinToString("/")
    }

    private class PassOver : RuntimeException()

    /** Presses every visible button of [content] once; returns the names of the ones that changed nothing. */
    private fun audit(screen: String, content: @Composable (open: (String) -> Unit) -> Unit): List<String> {
        val dead = mutableListOf<String>()
        val pressed = mutableSetOf<String>()
        // A press that crashes the test host (a toast, preferences) ends the pass; the next pass starts afresh.
        repeat(12) { pass ->
            val before = pressed.size
            runPass(content, pressed, dead)
            if (pressed.size == before) return@repeat
        }
        println("AUDIT $screen: pressed ${pressed.size}, dead ${dead.size}")
        dead.forEach { println("AUDIT $screen DEAD: $it") }
        return dead.map { "$screen: $it" }
    }

    private fun runPass(content: @Composable (open: (String) -> Unit) -> Unit, pressed: MutableSet<String>, dead: MutableList<String>) {
        val time = EventTestTime()
        val clock = BroadcastFrameClock()
        var crashed = false
        val handler = kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> crashed = true }
        val runtime = CoroutineScope(time + clock + handler)
        val recomposer = Recomposer(runtime.coroutineContext)
        runtime.launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        }
        var root: ViewRootForTest? = null
        val open: (String) -> Unit = { effects += "open $it" }
        val view = ComposeView(paparazzi.context).apply {
            setParentCompositionContext(recomposer)
            setContent {
                val child = LocalView.current
                SideEffect { root = child as ViewRootForTest }
                CompositionLocalProvider(LocalStill provides true, LocalLifecycleOwner provides owner) {
                    NebulaTheme { Box(Modifier.fillMaxSize().background(Nb.bg)) { content(open) } }
                }
            }
        }
        var frame = 0L
        var waited = 0
        var pending: Pair<String, Pair<List<String>, Int>>? = null
        var targets: ArrayDeque<Target>? = null
        inspectFrame = {
            time.advanceTo(++frame * 50)
            Snapshot.sendApplyNotifications()
            clock.sendFrame(frame * 50_000_000L)
            if (crashed || recomposer.currentState.value == Recomposer.State.ShutDown) throw PassOver()
            val nodes = root?.semanticsOwner?.unmergedRootSemanticsNode?.tree()?.toList().orEmpty()
            waited++
            if (targets == null && waited > 40) {
                // 3.21: since Compose 1.11 a text field also has a click (it focuses the field) — it is an input, not a button
                targets = ArrayDeque(nodes.filter { it.config.contains(SemanticsActions.OnClick) &&
                    !it.config.contains(SemanticsProperties.EditableText) &&
                    !it.config.contains(SemanticsProperties.Disabled) && it.boundsInRoot.height >= 20f &&
                    it.config.getOrNull(SemanticsProperties.Selected) != true }.map { Target(it.id, it.name()) })
                waited = 0
            } else if (targets != null && waited >= 8) {
                pending?.let { (name, before) ->
                    if (before.second == effects.size && state(nodes) == before.first) dead += name
                    pending = null
                }
                // Each press starts from what is on screen now; a node that is gone after an earlier press is skipped.
                while (true) {
                    val t = targets!!.removeFirstOrNull() ?: throw PassOver()
                    if (t.name in pressed) continue
                    val node = nodes.firstOrNull { it.id == t.id } ?: continue
                    if (node.config.getOrNull(SemanticsProperties.Selected) == true) continue
                    val action = node.config.getOrNull(SemanticsActions.OnClick)?.action ?: continue
                    pressed += t.name
                    pending = t.name to (state(nodes) to effects.size)
                    try { action() } catch (_: Throwable) { pending = null; throw PassOver() }
                    break
                }
                waited = 0
            }
        }
        try {
            paparazzi.gif(view, start = 0L, end = 60_000L, fps = 20)
        } catch (_: PassOver) {
        } catch (e: Throwable) {
            if (generateSequence(e) { it.cause }.none { it is PassOver }) throw e
        } finally {
            inspectFrame = {}
            view.disposeComposition()
            recomposer.cancel()
            runtime.cancel()
        }
    }

    private val report = mutableListOf<String>()

    /**
     * Presses whose effect the audit cannot see, each checked by hand: a tip or sheet opens in its own window, an
     * external link opens the browser, the rail of cards animates its pager.
     */
    private val outOfView = listOf(
        Regex("^↗") to "ссылка на polymarket.com — открывает браузер",
        Regex("^Свободно · ") to "подсказка в отдельном окне",
        Regex("^Перевести с основного$") to "шторка перевода — отдельное окно",
        Regex("^[+−-]?\\$[0-9 ,]+$|^—$") to "подсказка ячейки таблицы — отдельное окно",
        Regex("^(Назад|Вперёд|Трейдер \\d+)$") to "лента карточек листается анимацией",
    )

    private fun check(screen: String, content: @Composable (open: (String) -> Unit) -> Unit) {
        report += audit(screen, content).filter { line ->
            val name = line.substringAfter(": ")
            outOfView.none { it.first.containsMatchIn(name) }
        }
        assertTrue("Кнопки без действия:\n" + report.joinToString("\n"), report.isEmpty())
    }

    @Test fun home() = check("home") { open -> HomeScreen(FixtureApi(), {}, open, false, {}) }
    @Test fun markets() = check("markets") { open -> BrowseMarketsScreen(FixtureApi(), "/markets", { effects += "route $it" }, open, {}) }
    @Test fun event() = check("event") { open -> EventScreen(FixtureApi(), marketRoute(JSONObject(text("event.json")).getString("slug")), {}, open, username = "Orion", menu = { effects += "menu" }) }
    @Test fun traders() = check("traders") { open -> TradersScreen(FixtureApi(), {}, open, "/traders", { effects += "route $it" }) }
    @Test fun trader() = check("trader") { open ->
        TraderScreen(FixtureApi(), "/traders/" + Uri.encode(JSONObject(text("trader.json")).getString("wallet")), "Orion", false, {}, open, { effects += "menu" })
    }
    @Test fun portfolio() = check("portfolio") { open -> PortfolioScreen(FixtureApi(), {}, open, "/portfolio") }
    @Test fun pilotOverview() = check("pilot-overview") { open -> PilotSections(FixtureApi(), "/autopilot?tab=overview", { effects += "route $it" }, open, {}) }
    @Test fun pilotBets() = check("pilot-bets") { open -> PilotSections(FixtureApi(), "/autopilot?tab=bets", { effects += "route $it" }, open, {}) }
    @Test fun pilotTeam() = check("pilot-team") { open -> PilotSections(FixtureApi(), "/autopilot?tab=team", { effects += "route $it" }, open, {}) }
    @Test fun pilotJournal() = check("pilot-journal") { open -> PilotSections(FixtureApi(), "/autopilot?tab=journal", { effects += "route $it" }, open, {}) }
    @Test fun pilotRules() = check("pilot-rules") { open -> PilotSections(FixtureApi(), "/autopilot?tab=settings", { effects += "route $it" }, open, {}) }
}
