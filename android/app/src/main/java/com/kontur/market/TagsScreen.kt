package com.kontur.market

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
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
    val stars = rememberLoad("tag-stars", everySec = 600, onSignedOut = onSignedOut) {
        api.arr("/api/watchlist").list().filter { it.optString("kind") == "tag" }.map { it.optString("key") }.toSet()
    }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val noticeBoard = LocalUndo.current
    val pending = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item { Eyebrow("Теги"); Gap(6) }
        item {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text("Найти тег") }, singleLine = true, colors = nbFieldColors(), shape = RoundedCornerShape(14.dp))
        }
        val rows = st.data
        if (rows == null) { item { if (st.error != null) ErrorCard(st.error!!) { st.refresh() } else Placeholder(200) }; return@LazyColumn }
        if (rows.isEmpty()) item { Empty("Тегов не нашли.") }
        items(rows.take(300), key = { it.optString("slug") }) { t ->
            NbCard(onClick = { open("/tags/" + t.optString("slug") + "?l=" + URLEncoder.encode(t.optString("label"), "UTF-8")) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t.optString("label"), color = Nb.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text("${t.optInt("count")}", color = Nb.muted, fontSize = 13.sp)
                    val slug = t.getString("slug")
                    val on = stars.data?.contains(slug) == true
                    TextButton({
                        pending[slug] = true
                        scope.launch { try {
                            api.post("/api/watchlist", JSONObject().put("kind", "tag").put("key", slug).put("label", t.getString("label")).put("on", !on))
                            stars.data = if (on) stars.data.orEmpty() - slug else stars.data.orEmpty() + slug
                        } catch (_: SignedOut) { onSignedOut() } catch (e: Exception) { noticeBoard.tell(ctx, e.message, error = true) } finally { pending.remove(slug) } }
                    }, enabled = stars.data != null && pending[slug] != true) { Text(if (on) "★" else "☆", modifier = Modifier.semantics { contentDescription = if (on) "Убрать из избранного" else "В избранное" }) }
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
fun SettingsScreen(activity: android.app.Activity, api: Api, onSignedOut: () -> Unit, device: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    val noticeBoard = LocalUndo.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = rowGap) {
        Eyebrow("Настройки")
        SectionTitle("Пароль")
        NbCard {
            OutlinedTextField(current, { current = it }, Modifier.fillMaxWidth(), label = { Text("Текущий пароль") }, singleLine = true, colors = nbFieldColors(),
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = RoundedCornerShape(14.dp))
            Gap(8)
            OutlinedTextField(next, { next = it }, Modifier.fillMaxWidth(), label = { Text("Новый пароль") }, singleLine = true, colors = nbFieldColors(),
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = RoundedCornerShape(14.dp),
                supportingText = { Text("Другие устройства выйдут из аккаунта") })
            error?.let { Text(it, color = Nb.red, fontSize = 13.5.sp) }
            Gap(8)
            BrandButton(if (busy) "Меняем…" else "Сменить пароль", Modifier.fillMaxWidth(), enabled = current.isNotEmpty() && next.isNotEmpty(), busy = busy) {
                busy = true
                error = null
                scope.launch {
                    try {
                        api.post("/api/auth/password", JSONObject().put("current", current).put("password", next))
                        current = ""; next = ""
                        noticeBoard.tell(ctx, "Пароль изменён")
                    } catch (e: SignedOut) { onSignedOut() } catch (e: Exception) { error = e.message } finally { busy = false }
                }
            }
        }
        DisplayPreferencesCard(DisplayPrefs.hideMoney, DisplayPrefs.vibration,
            onPrivacy = { DisplayPrefs.hideMoney = it; DisplayPrefs.save(ctx) },
            onVibration = {
                DisplayPrefs.vibration = it
                DisplayPrefs.save(ctx)
                ctx.siteHaptic(20)
            })
        PasskeySettings(activity, api, onSignedOut)
        device()
        SectionTitle("Приложение")
        NbCard {
            Text("Nebula ${BuildConfig.VERSION_NAME}", color = Nb.text, fontSize = 15.sp)
            Text("Сервер: ${api.base.substringAfter("://")}", color = Nb.muted, fontSize = 13.sp)
        }
        Gap(24)
    }
}


@Composable
internal fun DisplayPreferencesCard(
    hidden: Boolean, vibration: Boolean, onPrivacy: (Boolean) -> Unit, onVibration: (Boolean) -> Unit,
) {
    NbCard {
        Text("Приложение на этом устройстве", color = Nb.text, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        DevicePreference("Скрыть суммы", Ic.EyeOff, hidden, onPrivacy)
        DevicePreference("Вибрация", Ic.Wave, vibration, onVibration)
    }
}
