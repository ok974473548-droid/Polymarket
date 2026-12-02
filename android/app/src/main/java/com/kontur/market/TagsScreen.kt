package com.kontur.market

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URLEncoder

/** 2.5: native tags — Polymarket's tags with the number of events and a search; a tag opens its events (the catalog). */
@Composable
fun TagsScreen(api: Api, onSignedOut: () -> Unit, open: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var q by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(text) { delay(300); q = text.trim() }
    val st = rememberLoad("tags", q, everySec = 600, onSignedOut = onSignedOut) {
        api.obj("/api/tags?q=" + URLEncoder.encode(q, "UTF-8")).optJSONArray("rows").list()
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item { Eyebrow("Теги"); Gap(6) }
        item {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text("Найти тег") }, singleLine = true, shape = RoundedCornerShape(14.dp))
        }
        val rows = st.data
        if (rows == null) { item { if (st.error != null) ErrorCard(st.error!!) { st.refresh() } else Placeholder(200) }; return@LazyColumn }
        if (rows.isEmpty()) item { Empty("Тегов не нашли.") }
        items(rows.filter { it.optString("slug") != "hide-from-new" }, key = { it.optString("slug") }) { t ->
            NbCard(onClick = { open("/tags/" + t.optString("slug") + "?l=" + URLEncoder.encode(t.optString("label"), "UTF-8")) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t.optString("label"), color = Nb.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text("${t.optInt("count")}", color = Nb.muted, fontSize = 13.sp)
                }
            }
        }
        item { Gap(24) }
    }
}

/**
 * 2.5: native settings — the password (the server checks the current one and signs out other devices), the fingerprint
 * keys of the site (adding one needs the site's own page: WebAuthn), and the app's version and server.
 */
@Composable
fun SettingsScreen(api: Api, onSignedOut: () -> Unit, openWeb: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = rowGap) {
        Eyebrow("Настройки")
        SectionTitle("Пароль")
        NbCard {
            OutlinedTextField(current, { current = it }, Modifier.fillMaxWidth(), label = { Text("Текущий пароль") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = RoundedCornerShape(14.dp))
            Gap(8)
            OutlinedTextField(next, { next = it }, Modifier.fillMaxWidth(), label = { Text("Новый пароль") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = RoundedCornerShape(14.dp),
                supportingText = { Text("Другие устройства выйдут из аккаунта") })
            error?.let { Text(it, color = Nb.red, fontSize = 13.5.sp) }
            Gap(8)
            BrandButton(if (busy) "Меняем…" else "Сменить пароль", Modifier.fillMaxWidth(), enabled = !busy && current.isNotEmpty() && next.isNotEmpty()) {
                busy = true
                error = null
                scope.launch {
                    try {
                        api.post("/api/auth/password", JSONObject().put("current", current).put("password", next))
                        current = ""; next = ""
                        Toast.makeText(ctx, "Пароль изменён", Toast.LENGTH_SHORT).show()
                    } catch (e: SignedOut) { onSignedOut() } catch (e: Exception) { error = e.message } finally { busy = false }
                }
            }
        }
        SectionTitle("Вход по отпечатку на сайте")
        NbCard {
            Text("Ключи доступа (вход без пароля) добавляются и удаляются на странице настроек сайта: этого требует сам стандарт WebAuthn.",
                color = Nb.text2, fontSize = 13.5.sp)
            TextButton({ openWeb("/settings") }) { Text("Открыть ключи доступа") }
        }
        SectionTitle("Приложение")
        NbCard {
            Text("Nebula ${BuildConfig.VERSION_NAME}", color = Nb.text, fontSize = 15.sp)
            Text("Сервер: ${api.base.substringAfter("://")}", color = Nb.muted, fontSize = 13.sp)
        }
        Gap(24)
    }
}
