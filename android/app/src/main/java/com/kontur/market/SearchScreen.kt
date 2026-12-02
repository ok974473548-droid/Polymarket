package com.kontur.market

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

private val kinds = listOf("all" to "Всё", "events" to "Рынки", "traders" to "Трейдеры", "trades" to "Сделки", "tags" to "Теги", "mine" to "Моё")
private val prefixes = listOf("@" to "Трейдеры", "#" to "Теги", "мои" to "Моё", "киты" to "Киты")

@Composable
internal fun SearchScreen(api: Api, signedOut: () -> Unit, open: (String) -> Unit, route: String) {
    val uri = remember(route) { Uri.parse(route) }
    var text by rememberSaveable(route) { mutableStateOf(uri.getQueryParameter("q").orEmpty()) }
    var phrase by rememberSaveable(route) { mutableStateOf(text) }
    var kind by rememberSaveable(route) { mutableStateOf(uri.getQueryParameter("kind").orEmpty()) }
    var facets by rememberSaveable(route) { mutableStateOf(JSONObject().also { obj ->
        for (k in uri.queryParameterNames - setOf("q", "kind", "saved", "offset")) obj.put(k, uri.getQueryParameter(k))
    }.toString()) }
    var offset by rememberSaveable(route) { mutableIntStateOf(0) }
    var save by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var alerts by remember { mutableStateOf(false) }
    var pinned by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var recorded by rememberSaveable { mutableStateOf("") }
    val home = phrase.isBlank() && kind.isBlank() && facets == "{}"
    val scope = rememberCoroutineScope()
    val results = rememberLoad(route, phrase, kind, facets, offset, everySec = 600, onSignedOut = signedOut) {
        if (home) api.obj("/api/search/home") else {
            val query = Uri.parse("/api/search/full").buildUpon().appendQueryParameter("q", phrase).appendQueryParameter("offset", offset.toString())
            if (kind.isNotEmpty()) query.appendQueryParameter("kind", kind)
            val params = JSONObject(facets)
            params.keys().forEach { query.appendQueryParameter(it, params.getString(it)) }
            if (phrase.isNotBlank() && recorded != phrase) query.appendQueryParameter("record", "1")
            api.obj(query.toString()).also { recorded = phrase }
        }
    }
    fun applySaved(s: JSONObject) {
        text = s.optString("query"); phrase = text; recorded = phrase; kind = s.optString("kind", "all")
        facets = s.optJSONObject("params")?.toString() ?: "{}"; offset = 0
    }
    LaunchedEffect(route) { uri.getQueryParameter("saved")?.let { id ->
        try { api.obj("/api/search/saved").optJSONArray("rows").list().find { it.optString("id") == id }?.let(::applySaved) ?: run { error = "Сохранённый поиск не найден." } }
        catch (_: SignedOut) { signedOut() } catch (e: Exception) { error = e.message }
    } }
    val redirect = results.data?.optString("go").orEmpty()
    LaunchedEffect(redirect) { if (redirect.startsWith('/')) open(redirect) }
    fun change(path: String, body: JSONObject, done: () -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch { try { api.post(path, body); error = null; done(); results.refresh() }
            catch (_: SignedOut) { signedOut() } catch (e: Exception) { error = e.message } finally { busy = false } }
    }
    fun submit(value: String) { text = value; phrase = value.trim(); offset = 0 }
    fun visit(row: JSONObject) {
        val link = row.optString("url").ifEmpty { row.optString("event_slug").takeIf(String::isNotBlank)?.let { "/event/$it" }.orEmpty() }
        if (!link.startsWith('/')) return
        scope.launch { try { if (row.has("key")) api.post("/api/search/visit", JSONObject().apply {
            for (k in listOf("kind", "key", "title", "subtitle", "image", "url")) put(k, row.optString(k))
        }) } catch (_: SignedOut) { signedOut(); return@launch } catch (_: ApiError) {} ; open(link) }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text("Трейдер, рынок или условие") }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { submit(text) }),
                trailingIcon = { TextButton({ submit(text) }) { Text("Найти") } })
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(prefixes) { (p, label) -> AssistChip({ submit("$p ") }, { Text(label) }) } }
        }
        if (!home) item { LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) { items(kinds) { (key, label) ->
            FilterChip((results.data?.optString("kind") ?: kind) == key, { kind = key; offset = 0; facets = "{}" }, { Text(label) })
        } } }
        error?.let { item { Text(it, color = Nb.red) } }
        val data = results.data
        if (data == null) { item { if (results.error == null) Placeholder(130) else ErrorCard(results.error!!, results::refresh) }; return@LazyColumn }
        if (home) {
            val saved = data.optJSONArray("saved").list()
            if (saved.isNotEmpty()) item { SectionTitle("Сохранённые поиски") }
            items(saved, key = { "s" + it.optInt("id") }) { s -> NbCard(onClick = { applySaved(s) }) {
                Text(s.optString("name")); Text(s.optString("query"), color = Nb.muted)
                Row { TextButton({ change("/api/search/saved/update", JSONObject().put("id", s.getInt("id")).put("notify", !s.optBoolean("notify"))) }) { Text(if (s.optBoolean("notify")) "Отключить оповещения" else "Оповещать") }
                    TextButton({ change("/api/search/saved/delete", JSONObject().put("id", s.getInt("id"))) }) { Text("Удалить") } }
            } }
            val recent = data.optJSONArray("recent")
            if (recent != null && recent.length() > 0) item { SectionTitle("Недавние запросы"); TextButton({ change("/api/search/recent/clear", JSONObject()) }) { Text("Очистить историю") } }
            if (recent != null) items(recent.length(), key = { "q" + recent.getString(it) }) { i ->
                val q = recent.getString(i)
                SwipeRemove({ change("/api/search/recent/forget", JSONObject().put("kind", "query").put("value", q)) }) { NbCard(onClick = { submit(q) }) { Text(q) } }
            }
            item { SectionTitle("Попробуйте") }
            items(listOf("биткоин горячие", "трейдеры политика винрейт > 70% активные", "рынки дешевле $0,20 до конца недели")) { example -> TextButton({ submit(example) }) { Text(example) } }
            val trends = data.optJSONArray("trending").list()
            if (trends.isNotEmpty()) item { SectionTitle("Сейчас популярно") }
            items(trends) { r -> ResultRow(r) { visit(r) } }
        } else {
            item {
                val actual = data.optString("kind", kind)
                SearchFilters(actual, JSONObject(facets)) { facets = it.toString(); offset = 0 }
                TextButton({ name = phrase; alerts = false; pinned = false; save = true }) { Text("Сохранить поиск") }
            }
            val groups = data.optJSONObject("groups")
            var count = 0
            for ((group, label) in kinds) {
                val g = groups?.optJSONObject(group)
                val rows = if (groups == null && group == data.optString("kind")) data.optJSONArray("rows").list() else g?.optJSONArray("rows").list()
                if (rows.isEmpty()) continue
                count += rows.size
                item { SectionTitle(label, (g?.optInt("total", rows.size) ?: data.optInt("total", rows.size)).toString()) }
                items(rows) { row -> ResultRow(row) { visit(row) } }
            }
            if (count == 0) item { Empty("Ничего не найдено.") }
            if (groups == null) item { Row {
                if (offset > 0) TextButton({ offset = (offset - 50).coerceAtLeast(0) }) { Text("Назад") }
                if (offset + count < data.optInt("total") || data.optBoolean("more")) TextButton({ offset += 50 }) { Text("Далее") }
            } }
        }
    }
    if (save) AlertDialog(onDismissRequest = { save = false }, title = { Text("Сохранить поиск") }, text = { Column {
        OutlinedTextField(name, { name = it }, label = { Text("Название") })
        Row { Checkbox(alerts, { alerts = it }); Text("Оповещать о новых результатах") }
        Row { Checkbox(pinned, { pinned = it }); Text("Закрепить") }
        error?.let { Text(it, color = Nb.red) }
    } }, confirmButton = { TextButton({ change("/api/search/saved", JSONObject().put("name", name).put("query", phrase)
        .put("kind", results.data?.optString("kind") ?: "all").put("params", JSONObject(facets)).put("notify", alerts).put("pinned", pinned)) { save = false } },
        enabled = !busy && name.isNotBlank()) { Text("Сохранить") } }, dismissButton = { TextButton({ save = false }) { Text("Отмена") } })
}

@Composable
private fun SearchFilters(kind: String, params: JSONObject, set: (JSONObject) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val all = remember { JSONObject(ctx.assets.open("search-facets.json").bufferedReader().use { it.readText() }) }
    val fields = all.optJSONArray(kind) ?: return
    var expanded by rememberSaveable(kind) { mutableStateOf(false) }
    TextButton({ expanded = !expanded }) { Text(if (expanded) "Свернуть условия" else "Условия поиска") }
    if (expanded) for (f in fields.list()) {
        Text(f.getString("label"), color = Nb.muted)
        val options = f.getJSONArray("options").list()
        LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) { items(options) { o ->
            val key = o.getString("key"); val value = o.getString("value")
            val selected = params.optString(key) == value
            FilterChip(selected, { val next = JSONObject(params.toString()); options.forEach { next.remove(it.getString("key")) }; if (!selected) next.put(key, value); set(next) }, { Text(o.getString("label")) })
        } }
    }
}

@Composable
internal fun SwipeRemove(remove: () -> Unit, body: @Composable () -> Unit) {
    val latest by rememberUpdatedState(remove)
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { if (it == SwipeToDismissBoxValue.EndToStart) latest(); false })
    SwipeToDismissBox(state, backgroundContent = { Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = androidx.compose.ui.Alignment.CenterEnd) { Text("Убрать", color = Nb.red) } },
        enableDismissFromStartToEnd = false) { body() }
}
