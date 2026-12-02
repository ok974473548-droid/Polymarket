package com.kontur.market

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.net.URLEncoder

/** The rating's ready orderings (`VIEWS` in pages/traders.js). */
internal val VIEWS = listOf("pnl" to "Рейтинг", "roi" to "Доходность", "score" to "Для копирования", "networth" to "Киты")
internal val PERIODS_T = listOf("day" to "День", "week" to "Неделя", "month" to "Месяц", "all" to "Всё время")
internal val CATEGORIES = listOf(
    "overall" to "Все рынки", "politics" to "Политика", "sports" to "Спорт", "crypto" to "Крипто", "esports" to "Киберспорт",
    "finance" to "Финансы", "economy" to "Экономика", "tech" to "Технологии", "culture" to "Культура", "weather" to "Погода", "mentions" to "Упоминания",
)

/**
 * 2.2: native «Трейдеры» — the site's rating (/api/traders): view (profit, return, for copying, whales), period,
 * category and a search by name or address. A row opens the trader's native profile.
 */
@Composable
fun TradersScreen(api: Api, onSignedOut: () -> Unit, openTrader: (String) -> Unit) {
    var view by rememberSaveable { mutableStateOf("pnl") }
    var period by rememberSaveable { mutableStateOf("all") }
    var cat by rememberSaveable { mutableStateOf("overall") }
    var search by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(search) { delay(400); query = search.trim() }
    var page by rememberSaveable(view, cat, query, period) { mutableStateOf(1) }
    var dir by rememberSaveable { mutableStateOf("desc") }
    var filters by rememberSaveable { mutableStateOf("{}") }
    val st = rememberLoad(view, period, cat, query, page, filters, dir, everySec = 120, onSignedOut = onSignedOut) {
        val uri = android.net.Uri.parse("/api/traders").buildUpon().appendQueryParameter("sort", view).appendQueryParameter("dir", dir)
            .appendQueryParameter("period", period).appendQueryParameter("category", cat).appendQueryParameter("size", "25")
            .appendQueryParameter("search", query).appendQueryParameter("page", page.toString())
        val params = JSONObject(filters)
        params.keys().forEach { uri.appendQueryParameter(it, params.getString(it)) }
        api.obj(uri.toString())
    }
    TradersBody(st.data?.optJSONArray("rows")?.list(), st.error, st.busy, st::refresh, view, { view = it; dir = "desc"; page = 1 }, period, { period = it }, cat, { cat = it }, search, { search = it }, openTrader,
        controls = {
            val sorts = listOf("pnl" to "Прибыль", "roi" to "ROI", "pwin" to "Победы", "volume" to "Объём", "last" to "Последняя")
            Chips(sorts.map { it.first to (it.second + if (it.first == view) if (dir == "desc") " ↓" else " ↑" else "") }, view) { next ->
                dir = if (view == next && dir == "desc") "asc" else "desc"; view = next; page = 1
            }
            TraderRanges(filters, st.data?.optJSONObject("hist")?.optJSONArray("win")) { filters = it; page = 1 }
        }, pager = {
            if ((st.data?.optInt("total") ?: 0) > 25) Row {
                androidx.compose.material3.TextButton({ page-- }, enabled = page > 1) { Text("Назад") }
                Text("Страница $page")
                androidx.compose.material3.TextButton({ page++ }, enabled = page * 25 < (st.data?.optInt("total") ?: 0)) { Text("Далее") }
            }
        }, first = (page - 1) * 25)

}

/** The rating drawn from data — also used by the screenshot tests. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TradersBody(
    rows: List<JSONObject>?, error: String?, busy: Boolean, refresh: () -> Unit,
    view: String, setView: (String) -> Unit, period: String, setPeriod: (String) -> Unit, cat: String, setCat: (String) -> Unit,
    search: String, setSearch: (String) -> Unit, openTrader: (String) -> Unit, controls: @Composable () -> Unit = {}, pager: @Composable () -> Unit = {}, first: Int = 0, initialPeriodDrag: Float? = null,
) {
    PullToRefreshBox(isRefreshing = busy && rows != null, onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
            item { Eyebrow("Трейдеры"); Gap(6) }
            item {
                OutlinedTextField(
                    search, setSearch, Modifier.fillMaxWidth(), placeholder = { Text("Имя или адрес") }, singleLine = true,
                    shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
            }
            item { Chips(VIEWS, view, setView) }
            item {
                NbScrubSegment(PERIODS_T, period, setPeriod, initialPeriodDrag, fillWidth = true)
            }
            item { Chips(CATEGORIES, cat, setCat) }
            item { controls() }
            if (rows == null) {
                item { if (error != null) ErrorCard(error, refresh) else Placeholder(80) }
                if (error == null) items(5) { Placeholder(80) }
                return@LazyColumn
            }
            if (rows.isEmpty()) item { Empty(if (search.isNotBlank()) "Никого не нашли по «$search»." else "Рейтинг ещё собирается — загляните через минуту.") }
            itemsIndexed(rows, key = { _, r -> "t" + r.optString("wallet") }) { i, r -> TraderRow(r, first + i + 1, view) { openTrader(r.optString("wallet")) } }
            item { pager(); Gap(24) }
        }
    }
}

@Composable
private fun Chips(options: List<Pair<String, String>>, value: String, set: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options) { (k, l) ->
            FilterChip(
                selected = value == k, onClick = { set(k) }, label = { Text(l) }, shape = RoundedCornerShape(999.dp),
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Nb.brandSoft, selectedLabelColor = Nb.text, labelColor = Nb.text2),
            )
        }
    }
}

@Composable
internal fun TraderRow(r: JSONObject, place: Int, view: String, onClick: () -> Unit) {
    val pnl = r.optDouble("pnl", 0.0)
    NbCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${r.optInt("rank", place).takeIf { it > 0 } ?: place}", color = Nb.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(30.dp))
            RemoteImage(r.optString("image"), 38.dp, 19.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(Fmt.nameOf(r.optString("name"), r.optString("wallet")), color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(
                        r.optString("kind_label").takeIf { it.isNotBlank() },
                        if (!r.isNull("pwin") && r.has("pwin")) "побед ${Math.round(r.optDouble("pwin"))} %" else null,
                        if (view == "score" && r.optDouble("score", 0.0) > 0) "оценка ${Math.round(r.optDouble("score"))}" else null,
                    ).joinToString(" · "),
                    color = Nb.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                when (view) {
                    "networth" -> { Text(Fmt.compact(r.optDouble("networth", 0.0)), color = Nb.text, fontWeight = FontWeight.SemiBold); Text("в игре", color = Nb.muted, fontSize = 11.sp) }
                    "roi" -> {
                        val roi = r.optDouble("roi", 0.0)
                        Text(Fmt.signedPct(roi), color = Nb.sign(roi), fontWeight = FontWeight.SemiBold); Text(Fmt.compact(pnl), color = Nb.muted, fontSize = 11.sp)
                    }
                    else -> { Text((if (pnl >= 0) "+" else "") + Fmt.compact(pnl), color = Nb.sign(pnl), fontWeight = FontWeight.SemiBold); Text("прибыль", color = Nb.muted, fontSize = 11.sp) }
                }
            }
        }
    }
}

