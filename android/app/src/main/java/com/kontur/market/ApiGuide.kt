package com.kontur.market

import android.graphics.Typeface
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal data class GuideRoute(
    val method: String,
    val path: String,
    val params: String,
    val description: String,
    val sample: String,
)

internal data class GuideGroup(val title: String, val routes: List<GuideRoute>)

internal fun guideGroups(source: String): List<GuideGroup> {
    val json = JSONArray(source)
    return (0 until json.length()).map { index ->
        val group = json.getJSONArray(index)
        val rows = group.getJSONArray(1)
        GuideGroup(
            group.getString(0),
            (0 until rows.length()).map { n ->
                val row = rows.getJSONArray(n)
                GuideRoute(
                    row.getString(0),
                    row.getString(1),
                    row.getString(2),
                    row.getString(3),
                    row.getString(4),
                )
            },
        )
    }
}

internal fun guideResult(value: Any): String {
    val json =
        when (value) {
            is JSONObject -> value.toString(2)
            is JSONArray -> value.toString(2)
            is String -> JSONObject.quote(value)
            else -> value.toString()
        }
    return if (json.length > 20000) json.take(20000) + "\n…" else json
}

@Composable
internal fun ApiGuide(api: Api, user: String, open: (String) -> Unit, menu: () -> Unit) {
    val context = LocalContext.current
    val groups = remember {
        context.assets.open("api-guide.json").bufferedReader().use { guideGroups(it.readText()) }
    }
    val list = rememberLazyListState()
    var selected by rememberSaveable { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember(selected, attempt) { mutableStateOf<String?>(null) }
    LaunchedEffect(selected, attempt) {
        if (selected.isNotBlank()) list.animateScrollToItem(groups.size + 1)
    }
    val pageReads = LocalSitePageReads.current
    LaunchedEffect(selected, attempt, pageReads?.revision) {
        if (selected.isBlank()) return@LaunchedEffect
        try {
            result = guideResult(pageReads.trackRead { api.guideExample(selected) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            result = e.message ?: "Не удалось загрузить ответ"
        }
    }
    ApiGuideBody(
        groups,
        selected,
        result,
        list,
        user,
        open,
        menu,
        onTry = {
            selected = it
            attempt++
        },
        close = { selected = "" },
    )
}

@Composable
internal fun ApiGuideBody(
    groups: List<GuideGroup>,
    sample: String,
    result: String?,
    list: LazyListState,
    user: String,
    open: (String) -> Unit,
    menu: () -> Unit,
    onTry: (String) -> Unit,
    close: () -> Unit,
    tableOffset: Int = 0,
    year: Int = java.time.LocalDate.now().year,
) {
    val scope = rememberCoroutineScope()
    val compact by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Nb.cardTop, Nb.bg, Nb.bg)))
    ) {
        SitePageBar(user, if (compact) "API" else null, open, menu) {
            scope.launch { list.animateScrollToItem(0) }
        }
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 24.dp).withPanelInset(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item("header") {
                Text("‹/›  API", color = Nb.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Gap(6)
                Text(
                    "Все данные приложения доступны локальным JSON API на этом же адресе. Ключ не нужен: публичные маршруты открыты, личные работают с cookie сеанса после входа. POST-запросы принимают JSON и проверяют заголовок Origin.",
                    color = Nb.muted,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                )
            }
            groups.forEachIndexed { i, group ->
                item(group.title) { GuideTable(group, i, tableOffset, onTry) }
            }
            if (sample.isNotBlank()) item("response") { GuideResponse(sample, result, close) }
            item("footer") { SiteFooter(open, year) }
        }
    }
}

@Composable
internal fun SitePageBar(
    user: String, compactTitle: String?, open: (String) -> Unit, menu: () -> Unit, toTop: () -> Unit,
) {
        if (user.isBlank() && compactTitle == null) {
            Row(
                Modifier.fillMaxWidth().background(Nb.bg).padding(7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Image(
                    painterResource(R.drawable.nebula_mark),
                    null,
                    Modifier.size(35.dp).clickable { open("/") },
                )
                Text("Nebula", color = Nb.text, fontWeight = FontWeight.Bold)
                PilotButton("Поиск рынков и трейдеров", Modifier.weight(1f), glyph = "⌕") {
                    open("/search")
                }
                PilotButton("Войти", primary = true, onClick = menu)
            }
        } else
            EventTop(
                user,
                compactTitle,
                null,
                { open("/") },
                { open("/search") },
                { open("/notify") },
                menu,
            ) {
                toTop()
            }
}

@Composable
internal fun GuideTable(group: GuideGroup, index: Int, offset: Int, onTry: (String) -> Unit) {
    val widths =
        when (index) {
            0 -> listOf(60, 105, 221, 91, 122)
            1 -> listOf(60, 180, 283, 109, 122)
            2 -> listOf(60, 180, 128, 105, 16)
            else -> listOf(60, 180, 168, 105, 16)
        }
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(Nb.cardTop, Nb.card)))
            .border(1.dp, Nb.line, shape)
    ) {
        Text(
            group.title,
            Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            color = Nb.text,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        BoxWithConstraints {
            val hasExamples = group.routes.any { it.method == "GET" && it.sample.startsWith("/api/") }
            val actionWidth = if (hasExamples) {
                val labelWidth = (widths.last() * LocalDensity.current.fontScale).dp
                minOf(maxWidth * .44f, maxOf(122.dp, labelWidth))
            } else 0.dp
            GuideRows(group, widths, actionWidth, offset, onTry)
        }
    }
}

@Composable
private fun GuideRows(group: GuideGroup, widths: List<Int>, actionWidth: Dp, offset: Int, onTry: (String) -> Unit) {
    // The header and all data rows share one horizontal position. Actions stay inside the viewport.
    val scroll = rememberScrollState(offset)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().background(Nb.bg2)) {
            Row(Modifier.weight(1f).horizontalScroll(scroll)) {
                listOf("МЕТОД", "МАРШРУТ", "ПАРАМЕТРЫ", "ОПИСАНИЕ").forEachIndexed { i, title ->
                    Text(
                        title,
                        Modifier.width(widths[i].dp).padding(horizontal = 8.dp, vertical = 9.dp),
                        color = Nb.muted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(actionWidth))
        }
        group.routes.forEach { row ->
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
            Row(Modifier.fillMaxWidth()) {
                Row(Modifier.weight(1f).horizontalScroll(scroll)) {
                    val tone = if (row.method == "GET") Nb.green else Color(0xFF5F5676)
                    Box(Modifier.width(widths[0].dp).padding(8.dp)) {
                        Text(
                            row.method,
                            Modifier.background(tone.copy(alpha = .13f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                            color = tone, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    listOf(row.path, row.params, row.description).forEachIndexed { n, text ->
                        Text(
                            text, Modifier.width(widths[n + 1].dp).padding(8.dp),
                            color = if (n == 1) Nb.muted else Nb.text,
                            fontSize = 12.5.sp, letterSpacing = 0.sp, lineHeight = 19.sp,
                            fontFamily = if (n == 0) FontFamily.Monospace else null,
                        )
                    }
                }
                if (actionWidth > 0.dp) Box(Modifier.width(actionWidth).padding(horizontal = 4.dp)) {
                    if (row.method == "GET" && row.sample.startsWith("/api/")) {
                        PilotButton("Попробовать", Modifier.heightIn(min = 48.dp), labelLines = 2, onClick = { onTry(row.sample) })
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideResponse(path: String, result: String?, close: () -> Unit) {
    NbCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Ответ  " + path,
                Modifier.weight(1f),
                color = Nb.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            PilotButton("Закрыть", glyph = "×", iconOnly = true, onClick = close)
        }
        Gap(10)
        val output = result ?: "Загрузка…"
        val density = LocalDensity.current
        val padding = with(density) { 14.dp.roundToPx() }
        val lineHeight = with(density) { 18.sp.toPx() }
        val height =
            with(density) { (lineHeight * (output.count { it == '\n' } + 1) + 2 * padding).toDp() }
        Box(
            Modifier.fillMaxWidth()
                .heightIn(max = 560.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Nb.bg2)
        ) {
            // A platform text layout keeps even a 20,000-character line selectable and unwrapped.
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(height.coerceAtMost(560.dp)),
                factory = { context ->
                    ScrollView(context).apply {
                        addView(
                            HorizontalScrollView(context).apply {
                                isFillViewport = true
                                isHorizontalScrollBarEnabled = true
                                addView(
                                    TextView(context).apply {
                                        typeface = Typeface.MONOSPACE
                                        textSize = 12.5f
                                        setTextColor(Nb.text2.toArgb())
                                        includeFontPadding = false
                                        setTextIsSelectable(true)
                                        setHorizontallyScrolling(true)
                                        setPadding(padding, padding, padding, padding)
                                        val metrics = paint.fontMetricsInt
                                        setLineSpacing(
                                            (lineHeight.roundToInt() -
                                                    (metrics.descent - metrics.ascent))
                                                .toFloat(),
                                            1f,
                                        )
                                    }
                                )
                            }
                        )
                    }
                },
                update = { vertical ->
                    val scroll = vertical.getChildAt(0) as HorizontalScrollView
                    val label = scroll.getChildAt(0) as TextView
                    if (label.text.toString() != output) {
                        label.text = output
                        scroll.scrollTo(0, 0)
                        vertical.scrollTo(0, 0)
                    }
                },
            )
        }
    }
}

@Composable
internal fun SiteFooter(open: (String) -> Unit, year: Int) {
    Column(
        Modifier.fillMaxWidth().padding(top = 92.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
        Row(
            Modifier.clickable(role = Role.Button) { open("/") },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Image(painterResource(R.drawable.nebula_mark), null, Modifier.size(36.dp))
            Column {
                Text(
                    "PREDICTION STUDIO",
                    color = Nb.muted,
                    fontSize = 9.sp,
                    letterSpacing = 0.6.sp,
                    lineHeight = 11.sp,
                )
                Text(
                    "Nebula",
                    color = Nb.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 19.sp,
                )
            }
        }
        Text("Практическая аналитика рынков прогнозов.", color = Nb.muted, fontSize = 13.sp)
        @Composable
        fun links(title: String, items: List<Pair<String, String>>, modifier: Modifier = Modifier) {
            Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(title, color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                items.forEach { (label, path) ->
                    Text(
                        label,
                        Modifier.clickable(role = Role.Button) { open(path) },
                        color = Nb.muted,
                        fontSize = 13.sp,
                    )
                }
            }
        }
        Row {
            links(
                "Данные Polymarket",
                listOf("Трейдеры" to "/traders", "Рынки" to "/markets", "Теги" to "/tags"),
                Modifier.weight(1f),
            )
            links("Ресурсы", listOf("API" to "/api", "Поиск" to "/search"), Modifier.weight(1f))
        }
        links(
            "Аккаунт",
            listOf(
                "Портфель" to "/portfolio",
                "Копирование" to "/copy-trading",
                "Автопилот" to "/autopilot",
                "Избранное" to "/watchlist",
            ),
        )
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
        Text(
            "© $year Nebula · Данные Polymarket и DefiLlama. Торговля виртуальная, ключи кошелька не нужны.",
            color = Nb.muted,
            fontSize = 12.sp,
        )
    }
}
