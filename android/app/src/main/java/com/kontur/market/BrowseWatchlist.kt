package com.kontur.market

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

@Composable
fun WatchlistScreen(
    api: Api, onSignedOut: () -> Unit, open: (String) -> Unit,
    route: String = "/watchlist", setRoute: (String) -> Unit = {},
    guest: Boolean = false, login: () -> Unit = {},
) {
    if (guest) {
        Column(Modifier.fillMaxSize().padding(14.dp)) {
            SiteHotStrip(api, open)
            BrowseHeading("Избранное")
            Gap(12)
            PeopleGate("Избранное", "Войдите, чтобы отмечать трейдеров, рынки и теги звёздочкой и видеть их здесь.",
                "Войти", Ic.Shield, action = login)
        }
        return
    }
    var tab by remember(route) { mutableStateOf(browseWatchTab(route)) }
    val watches = rememberMarketLoad("browse-watchlist", api, everySec = 30, onSignedOut = onSignedOut) {
        when (val reply = api.get("/api/watchlist")) {
            is JSONArray -> reply.list()
            else -> throw ApiError("Сервер вернул неожиданный ответ")
        }
    }
    val selected = watches.data.orEmpty().filter { it.optString("kind") == tab.kind }
    val cache = remember(api) { mutableMapOf<Pair<String, String>, JSONObject>() }
    val keys = selected.map { it.optString("key") }
    val details = rememberMarketLoad("browse-watch-details", api, tab.kind, keys, everySec = 30, onSignedOut = onSignedOut) {
        watchDetails(tab.kind, keys, cache, api::get)
    }
    val reload = {
        watches.refresh()
        details.refresh()
    }
    MarketCardHost(api, false, onSignedOut) {
        val columns = when (tab.kind) {
            "event" -> GridCells.Adaptive(browseMarketCellWidth)
            "tag" -> GridCells.Adaptive(230.dp)
            else -> GridCells.Fixed(1)
        }
        val fullWidth: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        LazyVerticalGrid(columns, Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp).withPanelInset(),
            horizontalArrangement = Arrangement.spacedBy(if (tab.kind == "event") 14.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "hot", span = fullWidth) { SiteHotStrip(api, open) }
            item(key = "heading", span = fullWidth) {
                BrowseHeading("Избранное", "Трейдеры, рынки и теги, отмеченные звёздочкой.")
                Gap(12)
                SiteScrollableSegment(browseWatchTabs.map { item ->
                    item.slug to "${item.title} ${watches.data.orEmpty().count { it.optString("kind") == item.kind }}"
                }, tab.slug) { slug ->
                    tab = browseWatchTabs.first { it.slug == slug }
                    setRoute(siteWithQuery(route, "tab" to slug.takeUnless { it == "traders" }))
                }
            }
            when {
                watches.data == null -> item(span = fullWidth) {
                    val error = watches.error
                    if (error != null) ErrorCard(error, reload) else Placeholder(150)
                }
                selected.isEmpty() -> item(span = fullWidth) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Empty("Здесь пока пусто", "Нажмите на звёздочку рядом с трейдером, рынком или тегом.")
                        Gap(8)
                        PilotButton(tab.emptyAction, primary = true) { open(tab.selectionRoute) }
                    }
                }
                tab.kind != "tag" && details.data == null -> items(if (tab.kind == "event") selected.size else 1) {
                    Placeholder(if (tab.kind == "event") 146 else 100)
                }
                else -> items(selected, key = { "${tab.kind}:${it.optString("key")}" }) { saved ->
                    val id = saved.optString("key")
                    val name = saved.optString("label").ifEmpty { id }
                    val watch = marketWatch(tab.kind, id, name, saved.optString("image"), login, onChanged = reload)
                    val destination = watchDestination(tab.kind, id)
                    when (tab.kind) {
                        "tag" -> SwipeRow("Убрать", watch.toggle, "", {}) {
                            BrowseTagRow(name, null, watch, Modifier.fillMaxWidth()) { open(destination) }
                        }
                        "trader" -> {
                            val copyLink = sitePath("/copy-trading/new", mapOf("leader" to id))
                            SwipeRow("Убрать", watch.toggle, "Копировать", { open(copyLink) }) {
                                WatchTraderRow(saved, details.data?.get(id), watch, { open(destination) }, { open(copyLink) })
                            }
                        }
                        else -> {
                            val event = details.data?.get(id)
                            if (event != null) {
                                val card = remember(event) {
                                    JSONObject(event.toString()).apply {
                                        put("contracts", JSONArray(event.optJSONArray("contracts").list().take(2)))
                                    }
                                }
                                MarketCard(card, api, false, open, login, onSignedOut, onSessionChanged = reload)
                            } else NbCard {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    RemoteImage(saved.optString("image"), 36.dp, 8.dp, label = name)
                                    Text(name, Modifier.weight(1f).clickable(role = Role.Button) { open(destination) }, color = Nb.text,
                                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Gap(7)
                                Text("Событие недоступно или завершено.", color = Nb.muted, fontSize = 12.sp)
                                BrowseStar(watch, text = true)
                            }
                        }
                    }
                }
            }
        }
    }
}

internal suspend fun watchDetails(
    kind: String, identifiers: List<String>, cache: MutableMap<Pair<String, String>, JSONObject>, read: suspend (String) -> Any,
): Map<String, JSONObject> = coroutineScope {
    val limit = Semaphore(4)
    identifiers.map { id ->
        async {
            val endpoint = watchDetailEndpoint(kind, id) ?: return@async null
            val cacheKey = kind to id
            val row = limit.withPermit {
                try {
                    val reply = read(endpoint) as? JSONObject ?: throw ApiError("Сервер вернул неожиданный ответ")
                    val value = reply.optJSONObject("data") ?: reply
                    if (value.length() == 0 || value.has("error")) throw ApiError("Данные недоступны")
                    cache[cacheKey] = value
                    value
                } catch (_: SignedOut) {
                    throw SignedOut()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    cache[cacheKey]
                }
            }
            row?.let { id to it }
        }
    }.awaitAll().filterNotNull().toMap()
}

@Composable
private fun WatchTraderRow(saved: JSONObject, detail: JSONObject?, watch: Watch, open: () -> Unit, copy: () -> Unit) {
    val stats = detail?.optJSONObject("stats")
    val overall = detail?.optJSONObject("overall")
    val key = saved.optString("key")
    val name = Fmt.nameOf(stats?.optString("name")?.takeIf(String::isNotBlank) ?: saved.optString("label"), key)
    val avatar = stats?.optString("image")?.takeIf(String::isNotBlank) ?: saved.optString("image")
    val rank = overall?.optInt("rank")?.takeIf { it > 0 }
    val pnl = browseFinite(overall, "pnl") ?: browseFinite(stats, "pnl")
    val worth = browseFinite(detail, "networth")
    val win = browseFinite(stats, "win_rate")
    NbCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = if (SettingsDensity.enabled) 5.dp else 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            BrowseStar(watch)
            Row(Modifier.weight(1f).traderLinkPreview(key).clickable(role = Role.Button, onClick = open), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                RatingAvatar(JSONObject().put("wallet", key).put("image", avatar), 28.dp)
                SiteEllipsisText(name, color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
            }
            PilotButton("Копировать", onClick = copy)
        }
        Gap(if (SettingsDensity.enabled) 5 else 8)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            WatchMetric("Ранг", rank?.let { "#${browseInteger(it)}" } ?: "—", Modifier.weight(1f))
            WatchMetric("PnL", browseCompact(pnl), Modifier.weight(1f), if ((pnl ?: 0.0) < 0) Nb.red else Nb.green)
            WatchMetric("Стоимость", browseCompact(worth), Modifier.weight(1f))
            WatchMetric("Win rate", win?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—", Modifier.weight(1f))
        }
    }
}

@Composable
private fun WatchMetric(label: String, value: String, modifier: Modifier, color: androidx.compose.ui.graphics.Color = Nb.text) {
    Column(modifier) {
        Text(label, color = Nb.muted, fontSize = 11.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(value, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

internal fun browseFinite(data: JSONObject?, key: String): Double? = data?.optDouble(key)?.takeIf(Double::isFinite)

internal fun browseCompact(value: Double?, signed: Boolean = false): String {
    if (value == null || !value.isFinite()) return "—"
    val amount = abs(value)
    val (divisor, suffix) = when {
        amount >= 1e9 -> 1e9 to "B"
        amount >= 1e6 -> 1e6 to "M"
        amount >= 1e3 -> 1e3 to "K"
        else -> 1.0 to ""
    }
    val number = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).apply {
        maximumFractionDigits = if (suffix.isEmpty()) 0 else 1
    }.format(amount / divisor)
    val sign = if (value < 0) "-" else if (signed) "+" else ""
    return "$sign$$number$suffix"
}
