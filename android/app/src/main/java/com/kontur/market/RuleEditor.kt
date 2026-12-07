package com.kontur.market

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private const val rulesTitle = "Настройки автопилота"
private val rulesSurface = Color(0xFF1A1226)
private val rulesHead = Color(0xFF150F1E)
private val ruleSaveGradient = Brush.linearGradient(listOf(Nb.brand, Nb.brand2, Color(0xFF8CBBDE)))
private val ruleConfirmGradient = Brush.horizontalGradient(listOf(Nb.brand, Color(0xFFE959AA)))

internal data class RuleEditorStart(
    val expanded: Boolean = false,
    val group: Int = 0,
    val all: Boolean = false,
    val filter: String = "",
    val edits: Map<String, String> = emptyMap(),
    val discard: Boolean = false,
    val invalidField: String? = null,
    val scrollDp: Int = 0,
    val firstRule: String? = null,
    val impactScrollDp: Int = 0,
    val focusedSlider: String? = null,
    val openDropdown: String? = null,
    val resetDefaults: Boolean = false,
)

@Composable
internal fun RulesScreen(api: Api, signedOut: () -> Unit, close: () -> Unit,
    initialGroup: Int = 0, onChanged: () -> Unit = {},
    stateAtOpen: JSONObject? = null,
) {
    val context = LocalContext.current
    val snapshot = remember { stateAtOpen }
    val state = if (snapshot == null) rememberLoad("ap-rules", everySec = 3600, onSignedOut = signedOut) {
        api.obj("/api/autopilot")
    } else null
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    RulesBody(snapshot ?: state?.data, state?.error, { state?.refresh() }, saving, failure, close, submit = { patch ->
        if (!saving) {
            saving = true
            failure = null
            scope.launch {
                try {
                    api.post("/api/autopilot/settings", patch)
                    Toast.makeText(context, "Сохранено параметров: ${patch.length()}. Новые правила применятся при ближайшей проверке.", Toast.LENGTH_SHORT).show()
                    onChanged()
                    close()
                } catch (_: SignedOut) {
                    signedOut()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failure = e.message ?: "Не удалось сохранить настройки"
                } finally {
                    saving = false
                }
            }
        }
    }, clearFailure = { failure = null }, initial = RuleEditorStart(group = initialGroup))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RulesBody(
    state: JSONObject?, error: String?, retry: () -> Unit, saving: Boolean, failure: String?, close: () -> Unit,
    submit: (JSONObject) -> Unit, clearFailure: () -> Unit = {}, initial: RuleEditorStart = RuleEditorStart(),
) {
    val context = LocalContext.current
    val groups = remember(context.assets) {
        JSONArray(context.assets.open("autopilot-rules.json").bufferedReader().use { it.readText() }).list().map(::RuleGroup)
    }
    val fields = remember(groups) { groups.flatMap { it.fields } }
    val defaults = state?.optJSONObject("defaults")
    val saved = state?.optJSONObject("settings")
    fun original(key: String): String = ruleString(
        if (saved != null && saved.has(key)) saved.opt(key) else defaults?.opt(key),
    )
    fun withDefaults(draft: JSONObject): JSONObject {
        fields.forEach { field ->
            val value = defaults?.opt(field.key)
            if (value != null && value != JSONObject.NULL) {
                val raw = ruleString(value)
                if (raw == original(field.key)) draft.remove(field.key) else draft.put(field.key, raw)
            }
        }
        return draft
    }
    var changesJson by rememberSaveable {
        val seed = JSONObject(initial.edits)
        mutableStateOf((if (initial.resetDefaults) withDefaults(seed) else seed).toString())
    }
    val changes = remember(changesJson) { JSONObject(changesJson) }
    fun read(key: String) = if (changes.has(key)) changes.getString(key) else original(key)
    val diff = fields.filter { field ->
        if (!changes.has(field.key)) false
        else {
            val value = field.value(read(field.key))
            value == null || value != field.value(original(field.key))
        }
    }
    fun change(field: RuleField, raw: String) {
        val next = JSONObject(changesJson)
        if (raw == original(field.key)) next.remove(field.key) else next.put(field.key, raw)
        changesJson = next.toString()
    }
    var filter by rememberSaveable { mutableStateOf(initial.filter) }
    var all by rememberSaveable { mutableStateOf(initial.all) }
    var group by rememberSaveable { mutableIntStateOf(initial.group.coerceIn(groups.indices)) }
    var discard by remember { mutableStateOf(initial.discard) }
    var formatError by remember { mutableStateOf<String?>(null) }
    var revealField by remember { mutableStateOf(initial.invalidField) }
    var revealAttempt by remember { mutableIntStateOf(0) }
    val canDismiss: () -> Boolean = {
        if (!saving && diff.isNotEmpty()) discard = true
        !saving && diff.isEmpty()
    }
    val focus = remember(fields) { fields.associate { it.key to FocusRequester() } }
    val query = normalizeRuleText(filter)
    val visible = groups.map { section ->
        section.fields.filter { field ->
            (field.applies(::read) || field.legacyDiagnostic) && (all || field.primary || query.isNotEmpty()) &&
                (query.isEmpty() || query in field.search)
        }
    }
    val selectedGroup = if (visible[group].isNotEmpty()) group else visible.indexOfFirst { it.isNotEmpty() }.takeIf { it >= 0 } ?: group
    LaunchedEffect(selectedGroup) { group = selectedGroup }
    val problems = fields.mapNotNull { field -> field.problem(read(field.key))?.let { field.key to it } }.toMap().toMutableMap()
    if ("price_min" !in problems && "min_payout" !in problems) {
        val price = read("price_min").toDoubleNormalized()
        val payout = read("min_payout").toDoubleNormalized()
        if (price != null && payout != null) {
            val maxPrice = maxPriceForRulePayout(payout)
            if (price >= maxPrice) {
                problems["price_min"] = "Минимальная цена должна быть ниже ${String.format(Locale.ROOT, "%.3f", maxPrice)} $ при выбранной выплате."
            }
        }
    }

    ProvideTextStyle(LocalTextStyle.current.copy(letterSpacing = 0.sp, lineHeight = TextUnit.Unspecified)) {
        NbSheet(rulesTitle, close, tall = true, scrollBody = false, startExpanded = initial.expanded,
            canDismiss = canDismiss, fillHeight = true, containerColor = rulesSurface, headerColor = rulesHead, titleSize = 15.sp) {
            val dismiss = LocalNbSheetDismiss.current
            if (state == null) {
                Box(Modifier.fillMaxWidth().padding(15.dp)) {
                    if (error != null) ErrorCard(error, retry) else Placeholder(300)
                }
            } else {
                val total = state.optJSONObject("account")?.optDouble("total")?.takeIf { it.isFinite() }
                val share = state.optDouble("share").takeIf { it.isFinite() }
                val density = LocalDensity.current
                val imeHeight = with(density) { WindowInsets.ime.getBottom(this).toDp() }
                val config = LocalConfiguration.current
                val phone = config.screenWidthDp <= 760
                val compact = config.screenHeightDp.dp - imeHeight <= 700.dp
                val activeFields = visible[selectedGroup]
                val firstIndex = activeFields.indexOfFirst { it.key == initial.firstRule }.takeIf { it >= 0 }?.plus(3) ?: 0
                val startScroll = with(density) { initial.scrollDp.dp.roundToPx() }
                val list = rememberLazyListState(firstIndex, if (firstIndex != 0) startScroll else 0)
                val impactScroll = rememberScrollState(with(density) { initial.impactScrollDp.dp.roundToPx() })
                var lastGroup by remember { mutableIntStateOf(selectedGroup) }
                LaunchedEffect(list) {
                    if (firstIndex == 0 && startScroll > 0) list.scrollBy(startScroll.toFloat())
                }
                LaunchedEffect(selectedGroup) {
                    if (lastGroup != selectedGroup && revealField == null && list.firstVisibleItemIndex > 1) list.scrollToItem(1)
                    lastGroup = selectedGroup
                }
                LaunchedEffect(revealField, revealAttempt) {
                    val key = revealField ?: return@LaunchedEffect
                    val index = activeFields.indexOfFirst { it.key == key }
                    if (index >= 0) {
                        val field = activeFields[index]
                        val offset = list.layoutInfo.viewportSize.height / 2
                        list.scrollToItem(index + 3, -offset)
                        if (field.range != null && field.applies(::read)) {
                            withFrameNanos { }
                            runCatching { focus.getValue(key).requestFocus() }
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val shortBody = maxHeight < 340.dp || density.fontScale >= 1.3f
                    val compactActions = compact || maxWidth < (340 * density.fontScale).dp
                    val footerError = failure ?: formatError.takeUnless { phone }
                    LaunchedEffect(shortBody, failure) {
                        if (shortBody && failure != null) list.scrollToItem(0)
                    }
                    Column(Modifier.fillMaxSize()) {
                        val listHeight = if (activeFields.isEmpty()) Modifier.weight(1f, fill = false) else Modifier.weight(1f)
                        LazyColumn(listHeight.fillMaxWidth().background(Color(0xFF1B1326)), state = list,
                            contentPadding = PaddingValues(bottom = 20.dp)) {
                            item(key = "heading") {
                                RuleHeading(phone, compact, total, share, ::read, original("active_count"), diff.size, filter, all, !saving, impactScroll,
                                    search = { filter = it }, mode = { all = it })
                                if (shortBody) {
                                    footerError?.let { RuleFormError(it) }
                                    if (diff.isNotEmpty()) Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                                        RuleChanges(diff, ::original, ::read)
                                    }
                                }
                            }
                            stickyHeader(key = "categories") {
                                RuleTabs(groups, selectedGroup, visible, diff, query, !saving, ::read) {
                                    revealField = null
                                    group = it
                                }
                            }
                            item {
                                val section = groups[selectedGroup]
                                Column(Modifier.padding(start = 15.dp, top = 17.dp, end = 15.dp, bottom = 13.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                                        Box(Modifier.size(37.dp).clip(RoundedCornerShape(11.dp)).background(Color(0x1267E8F9))
                                            .border(1.dp, Nb.brandSoft, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                                            Text((selectedGroup + 1).toString().padStart(2, '0'), color = Color(0xFFD9C9FC), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                        Column {
                                            Text(section.title, color = Nb.text, fontSize = 19.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
                                            Text(section.note, color = Color(0xFF907CAD), fontSize = 11.sp, lineHeight = 14.sp)
                                        }
                                    }
                                    Text(section.description, Modifier.padding(top = 12.dp), color = Color(0xFFAE9DC7), fontSize = 12.sp, lineHeight = 18.sp)
                                }
                            }
                            if (activeFields.isEmpty()) item {
                                Text("Нет подходящих параметров. Попробуйте изменить поиск или включить все параметры.",
                                    Modifier.fillMaxWidth().padding(horizontal = 15.dp).ruleDashBorder(rulesEdge, 10.dp)
                                        .padding(horizontal = 15.dp, vertical = 26.dp),
                                    color = Color(0xFFA894C4), fontSize = 12.sp)
                            }
                            items(activeFields, key = { it.key }) { field ->
                                val openDropdown = initial.openDropdown == field.key
                                Box(Modifier.zIndex(if (openDropdown) 1f else 0f).padding(start = 15.dp, end = 15.dp, bottom = 12.dp)) {
                                    RuleFieldCard(field, read(field.key), field in diff, field.applies(::read), !saving,
                                        problems[field.key], total, share, focus.getValue(field.key),
                                        initial.focusedSlider == field.key, openDropdown) { raw ->
                                        change(field, raw)
                                        formatError = null
                                        clearFailure()
                                    }
                                }
                            }
                            val validationMessage = formatError
                            if (phone && validationMessage != null) item(key = "error") { RuleFormError(validationMessage) }
                        }
                        if (!shortBody) footerError?.let { RuleFormError(it) }
                        RuleFooter(phone, compactActions, diff, ::original, ::read, saving, showChanges = !shortBody,
                            defaults = {
                                changesJson = withDefaults(JSONObject(changesJson)).toString()
                                formatError = null
                                clearFailure()
                                Toast.makeText(context, "Значения по умолчанию подготовлены. Чтобы применить их, нажмите «Сохранить».", Toast.LENGTH_SHORT).show()
                            },
                            cancel = { dismiss(null) },
                            save = {
                                val invalid = problems.keys.firstOrNull()
                                if (invalid == null) {
                                    val patch = JSONObject()
                                    diff.forEach { field -> patch.put(field.key, field.value(read(field.key))) }
                                    submit(patch)
                                } else {
                                    all = true
                                    filter = ""
                                    group = groups.indexOfFirst { section -> section.fields.any { it.key == invalid } }.coerceAtLeast(0)
                                    revealField = invalid
                                    revealAttempt++
                                    formatError = problems[invalid]
                                    clearFailure()
                                }
                            },
                        )
                    }
                }
            }
        }
        if (discard) NbSheet("Закрыть без сохранения?", { discard = false }, titleSize = 16.sp) {
            Text("Есть ${diff.size} несохранённых изменений. Отменить их?", color = Nb.muted, fontSize = 14.sp)
            Row(Modifier.fillMaxWidth().padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RuleAction("Отмена", { discard = false }, Modifier.weight(1f))
                RuleAction("Закрыть без сохранения", close, Modifier.weight(1.95f), gradient = ruleConfirmGradient)
            }
        }
    }
}

@Composable
private fun RuleFormError(message: String) {
    Text(message, Modifier.fillMaxWidth().background(Color(0x1AF54C50)).padding(10.dp, 9.dp),
        color = Color(0xFFFFC0BC), fontSize = 12.sp)
}

private fun String.toDoubleNormalized() = trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

@Composable
private fun RuleHeading(
    phone: Boolean, compact: Boolean, total: Double?, share: Double?, read: (String) -> String, activeCount: String,
    changed: Int, filter: String, all: Boolean, enabled: Boolean, impactScroll: ScrollState,
    search: (String) -> Unit, mode: (Boolean) -> Unit,
) {
    val changeColor = if (changed > 0) Color(0xFFE8CA85) else Color(0xFFAE9AC9)
    val countChange = read("active_count").toDoubleNormalized() != activeCount.toDoubleNormalized()
    fun preview(key: String, amount: Double?) = ruleMoney(read(key).toDoubleNormalized()?.let { amount?.times(it)?.div(100) })
    Column(Modifier.fillMaxWidth().background(Color(0xFF1C1428)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!compact && !phone) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("NEBULA / ВИРТУАЛЬНАЯ СТРАТЕГИЯ", color = Color(0xFF74D7E4), fontSize = 9.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 1.26.sp, lineHeight = 11.sp)
                Text("Управление правилами", color = Nb.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp)
                Text("Параметры влияют на новые копии и пересмотр состава. Существующие позиции не продаются автоматически из-за изменения настроек.",
                    color = Color(0xFFAE9DC5), fontSize = 11.sp, lineHeight = 16.sp)
            }
        }
        if (!compact) {
            Text(if (changed > 0) "$changed не сохранено" else "Все изменения сохранены",
                Modifier.background(if (changed > 0) Color(0x14EBB554) else Color.Transparent, RoundedCornerShape(100))
                    .border(1.dp, if (changed > 0) Color(0x52EBB554) else Color(0x38967ABE), RoundedCornerShape(100))
                    .padding(horizontal = 7.dp, vertical = 5.dp), color = changeColor, fontSize = 10.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
        }
        if (!compact || phone) {
            val shape = RoundedCornerShape(12.dp)
            Row(Modifier.fillMaxWidth().clip(shape).background(Brush.horizontalGradient(listOf(Color(0xA3312246), Color(0x8A1A1225))))
                .border(1.dp, Color(0x38946ED7), shape).then(if (phone) Modifier.edgeFade(impactScroll).horizontalScroll(impactScroll) else Modifier)
                .height(IntrinsicSize.Min)) {
                val cell = if (phone) Modifier.widthIn(min = 128.dp) else Modifier.weight(1f)
                RuleImpact("Капитал автопилота", ruleMoney(total), "Виртуальные средства", phone, cell)
                ImpactDivider()
                RuleImpact("Размер новой копии", if (countChange) "После пересмотра" else preview("copy_pct", share),
                    if (countChange) "Изменится распределение доли игроков" else "При неизменной доле игрока", phone, cell)
                ImpactDivider()
                RuleImpact("Предел на событие", preview("event_cap_pct", total?.takeIf { it >= 0 }), "От капитала автопилота", phone, cell)
                ImpactDivider()
                RuleImpact("Бюджет испытания", preview("trial_budget_pct", total?.takeIf { it >= 0 }), "Общий для всех новых игроков", phone, cell)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < (300 * LocalDensity.current.fontScale).dp
            val input: @Composable (Modifier) -> Unit = { bounds ->
                RuleInput(filter, search, enabled, bounds, "Поиск по настройкам", "Найти параметр: копия, испытание, замены…")
            }
            if (stacked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                input(Modifier.fillMaxWidth().heightIn(min = 48.dp))
                RuleMode(all, enabled, compact, mode, stacked = true)
            } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                input(Modifier.weight(1f))
                RuleMode(all, enabled, compact, mode)
            }
        }
    }
}

@Composable
private fun ImpactDivider() {
    Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0x26AA94CA)))
}

@Composable
private fun RuleImpact(label: String, value: String, note: String, phone: Boolean, modifier: Modifier) {
    Column(modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = Color(0xFFA995C6), fontSize = 9.sp, lineHeight = 11.sp)
        Text(value, color = Color(0xFFF5F2F9), fontSize = if (phone) 15.sp else 23.sp,
            lineHeight = if (phone) 18.sp else 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        if (!phone) Text(note, color = Color(0xFF937DB2), fontSize = 9.sp, lineHeight = 13.sp)
    }
}

@Composable
private fun RuleMode(all: Boolean, enabled: Boolean, compact: Boolean, select: (Boolean) -> Unit, stacked: Boolean = false) {
    val shape = RoundedCornerShape(9.dp)
    Row((if (stacked) Modifier.fillMaxWidth() else Modifier).clip(shape).background(Color(0x990E0A14)).border(1.dp, Color(0x36AB94CB), shape)
        .padding(3.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        listOf("Основные", "Все параметры").forEachIndexed { index, label ->
            val selected = (index == 1) == all
            val button = RoundedCornerShape(7.dp)
            val bounds = if (stacked) Modifier.weight(1f).heightIn(min = 48.dp) else Modifier.height(if (compact) 40.dp else 44.dp)
            Box(bounds.clip(button)
                .background(if (selected) Color(0xFF37264E) else Color.Transparent)
                .then(if (selected) Modifier.border(1.dp, Nb.brandSoft, button) else Modifier)
                .selectable(selected, enabled = enabled, role = Role.Tab) { select(index == 1) }
                .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text(label, color = if (selected) Nb.text else Color(0xFFA493BC), fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = if (stacked) 2 else 1)
            }
        }
    }
}

@Composable
private fun RuleTabs(
    groups: List<RuleGroup>, selected: Int, visible: List<List<RuleField>>, diff: List<RuleField>, query: String, enabled: Boolean,
    read: (String) -> String, select: (Int) -> Unit,
) {
    val tabs = groups.indices.filter { query.isEmpty() || visible[it].isNotEmpty() }
    val position = tabs.indexOf(selected).coerceAtLeast(0)
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = position)
    LaunchedEffect(position) {
        val shown = scroll.layoutInfo.visibleItemsInfo
        if (position !in shown.map { it.index } && position in tabs.indices) scroll.scrollToItem(position)
    }
    Column(Modifier.fillMaxWidth().background(rulesSurface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
        LazyRow(Modifier.fillMaxWidth().edgeFade(scroll).selectableGroup(), state = scroll,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(tabs, key = { it }) { index ->
                val group = groups[index]
                val active = index == selected
                val dirty = group.fields.count { it in diff }
                val shape = RoundedCornerShape(10.dp)
                val color = if (active) Color(0xFFF7F4FA) else Color(0xFFAE9DC5)
                Row(Modifier.clip(shape)
                    .then(if (active) Modifier.background(Brush.horizontalGradient(listOf(Color(0x339F7AEA), Color(0x12EC4899))))
                        .border(1.dp, Color(0x809F7AEA), shape) else Modifier)
                    .selectable(active, enabled = enabled, role = Role.Tab) { select(index) }
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp).background(if (active) Nb.brandSoft else Color(0x149E84C3), RoundedCornerShape(9.dp)),
                        contentAlignment = Alignment.Center) {
                        Icon(ruleIcons.getValue(group.icon), null, Modifier.size(17.dp), tint = if (active) Color(0xFFD9C9FC) else Color(0xFFA390BE))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(group.label, color = color, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
                        Text(group.fields.take(2).mapNotNull { it.summary(read(it.key)) }.joinToString(" · "),
                            Modifier.widthIn(max = 220.dp), color = Nb.brand3.copy(alpha = .85f), fontSize = 11.5.sp,
                            maxLines = 1, lineHeight = 14.sp, overflow = TextOverflow.Ellipsis)
                    }
                    Text(if (dirty > 0) "+$dirty" else visible[index].size.toString(),
                        Modifier.align(Alignment.Top).background(if (dirty > 0) Color(0x1FECB251) else Color(0x17997EBF), RoundedCornerShape(6.dp))
                            .padding(5.dp, 3.dp),
                        color = if (dirty > 0) Color(0xFFF0C77B) else Color(0xFF9985B5), fontSize = 11.sp, fontWeight = FontWeight.Bold, lineHeight = 13.sp)
                }
            }
        }
        if (tabs.isNotEmpty()) Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleFooter(
    phone: Boolean, compact: Boolean, diff: List<RuleField>, original: (String) -> String, read: (String) -> String,
    saving: Boolean, showChanges: Boolean, defaults: () -> Unit, cancel: () -> Unit, save: () -> Unit,
) {
    val countLabel = if (diff.isEmpty()) "Изменений нет" else "Изменено параметров: ${diff.size}"
    Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
    Column(Modifier.fillMaxWidth().background(rulesWell).semantics { stateDescription = countLabel }
        .padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showChanges && diff.isNotEmpty()) RuleChanges(diff, original, read)
        if (!phone && !compact) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RuleAction("По умолчанию", defaults, enabled = !saving, icon = ruleBack, dashed = true)
            Spacer(Modifier.weight(1f))
            Text(countLabel, color = Color(0xFFAA9BBF), fontSize = 11.sp)
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (compact) RuleAction("", defaults, Modifier.width(48.dp), enabled = !saving, icon = ruleBack, description = "По умолчанию", dashed = true)
            else if (phone) RuleAction("По умолчанию", defaults, enabled = !saving, icon = ruleBack, dashed = true)
            // At large font sizes let a whole button move to the next line before its label breaks.
            val horizontalPadding = if (compact) 7.dp else 11.dp
            RuleAction("Отмена", cancel, if (compact) Modifier else Modifier.weight(1f), enabled = !saving, horizontalPadding = horizontalPadding)
            RuleAction(if (saving) "Сохранение…" else "Сохранить" + (if (diff.isEmpty()) "" else " · ${diff.size}"),
                save, if (compact) Modifier else Modifier.weight(if (phone) 1.43f else 1.6f),
                enabled = diff.isNotEmpty() && !saving, gradient = ruleSaveGradient,
                icon = if (compact) null else if (saving) ruleIcons.getValue("clock") else ruleCheck,
                horizontalPadding = horizontalPadding)
        }
    }
}

@Composable
private fun RuleChanges(diff: List<RuleField>, original: (String) -> String, read: (String) -> String) {
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.fillMaxWidth().background(Nb.bg2, shape).border(1.dp, Nb.line, shape).padding(10.dp, 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        diff.take(6).forEach { field ->
            RuleDiffRow(field.label, field.display(original(field.key)), field.display(read(field.key)))
        }
        if (diff.size > 6) Text("и ещё ${diff.size - 6}", color = Nb.muted, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun RuleDiffRow(label: String, old: String, new: String) {
    Layout(
        content = {
            Text(label, color = Nb.text2, fontSize = 12.sp, lineHeight = 16.sp)
            Text(buildAnnotatedString {
                withStyle(SpanStyle(color = Nb.red.copy(alpha = .8f), textDecoration = TextDecoration.LineThrough)) { append(old) }
                append(" → ")
                withStyle(SpanStyle(color = Nb.green, fontWeight = FontWeight.Bold)) { append(new) }
            }, color = Nb.text, fontSize = 12.sp, lineHeight = 16.sp)
        },
        modifier = Modifier.fillMaxWidth(),
    ) { (description, change), constraints ->
        val gap = 10.dp.roundToPx()
        val available = (constraints.maxWidth - gap).coerceAtLeast(0)
        val minimumLabel = description.minIntrinsicWidth(Constraints.Infinity).coerceAtMost(available)
        val valueWidth = change.maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(available - minimumLabel)
        val labelPlaceable = description.measure(Constraints(maxWidth = available - valueWidth))
        val valuePlaceable = change.measure(Constraints(maxWidth = available - labelPlaceable.width))
        layout(constraints.maxWidth, maxOf(labelPlaceable.height, valuePlaceable.height)) {
            labelPlaceable.placeRelative(0, 0)
            valuePlaceable.placeRelative(constraints.maxWidth - valuePlaceable.width, 0)
        }
    }
}

@Composable
private fun RuleAction(
    label: String, action: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, gradient: Brush? = null,
    icon: ImageVector? = null, description: String? = null, dashed: Boolean = false,
    horizontalPadding: Dp = if (dashed) 14.dp else 11.dp,
) {
    val shape = RoundedCornerShape(22.dp)
    val text = if (gradient != null) Color.White else Nb.text
    Row(modifier.heightIn(min = 48.dp).alpha(if (enabled) 1f else .43f).clip(shape)
        .then(if (gradient != null) Modifier.background(gradient) else Modifier.background(Color(0x0FFFFFFF)))
        .then(if (dashed) Modifier.ruleDashBorder(Color(0x2EEBE0FF), 22.dp) else Modifier.border(1.dp, if (gradient != null) Color.Transparent else Color(0x2EEBE0FF), shape))
        .clickable(enabled = enabled, role = Role.Button, onClick = action).padding(horizontal = horizontalPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (icon != null) Icon(icon, description, Modifier.size(15.dp), tint = text)
        if (label.isNotEmpty()) Text(label, Modifier.padding(start = if (icon == null) 0.dp else 5.dp), color = text,
            fontSize = if (label == "По умолчанию") 11.sp else 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun Modifier.ruleDashBorder(color: Color, radius: Dp) = drawBehind {
    val line = 1.dp.toPx()
    drawRoundRect(color, topLeft = Offset(line / 2, line / 2), size = Size(size.width - line, size.height - line),
        cornerRadius = CornerRadius(radius.toPx()), style = Stroke(line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))))
}

private fun editorIcon(name: String, path: String): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(addPathNodes(path), fill = null, stroke = SolidColor(Color.White), strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()

private val ruleBack = editorIcon("back", "M19 12H5m6 6-6-6 6-6")
private val ruleCheck = editorIcon("check", "m5 12 5 5 9-10")
private val ruleIcons = mapOf(
    "shield" to editorIcon("shield", "M12 3 4 6v6c0 5 3.5 8 8 9 4.5-1 8-4 8-9V6z"),
    "chart" to editorIcon("chart", "M3 3v18h18M7 15l4-4 3 3 5-6"),
    "trophy" to editorIcon("trophy", "M8 21h8M12 17v4M7 4h10v5a5 5 0 0 1-10 0zM17 6h3a3 3 0 0 1-3 4M7 6H4a3 3 0 0 0 3 4"),
    "trend" to editorIcon("trend", "M3 17l6-6 4 4 8-8M15 7h6v6"),
    "clock" to editorIcon("clock", "M12 3a9 9 0 1 0 0 18 9 9 0 1 0 0-18zM12 7v5l3 2"),
    "swap" to editorIcon("swap", "M7 4 3 8l4 4M3 8h14M17 20l4-4-4-4M21 16H7"),
)
