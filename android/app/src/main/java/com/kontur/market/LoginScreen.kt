package com.kontur.market

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Sign in with the name and password of the site. The server address is shown under the form and can be changed
 * (a computer at home or the cloud server). 3.19: «Войти по отпечатку» — сохранённый на телефоне вход (FingerLogin),
 * ключей доступа больше нет.
 */
@Composable
internal fun LoginScreen(api: Api, onSignedIn: () -> Unit, editAddress: Boolean = false, onCancel: (() -> Unit)? = null,
                probe: suspend (String) -> ServerProbe = ::probeServer) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    val commands = remember(api) { SiteSessionCommands(api) }
    val busy by commands.sending.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    var editServer by remember { mutableStateOf(editAddress) }
    var server by remember { mutableStateOf(api.base) }
    var showPassword by remember { mutableStateOf(false) }
    val finger = rememberFingerLogin(api, commands, onSignedIn) { error = it }
    // 3.12 (О2): the new address is asked before it is saved; a server that does not answer can still be saved on purpose
    var probing by remember { mutableStateOf(false) }
    var probed by remember { mutableStateOf<Pair<String, ServerProbe>?>(null) }
    androidx.activity.compose.BackHandler(onCancel != null) { onCancel?.invoke() }

    fun saveServer(url: String) {
        Prefs.setServer(ctx, url); server = url; editServer = false; error = null; probed = null
        onCancel?.invoke()
    }

    fun checkServer() {
        if (probing) return
        val url = Prefs.normalize(server)
        if (url == null) { error = "Введите адрес, например https://….up.railway.app или http://192.168.1.10:8787"; return }
        if (!Prefs.plainHttpAllowed(url)) { error = Prefs.PLAIN_HTTP_REFUSED; return }
        val last = probed
        if (last != null && last.first == url && last.second is ServerProbe.Fail) { saveServer(url); return }
        error = null
        probing = true
        scope.launch {
            try {
                val result = probe(url)
                probed = url to result
                if (result is ServerProbe.Ok) saveServer(url)
            } finally { probing = false }
        }
    }

    fun submit() {
        if (commands.sending.value || user.isBlank() || pass.isEmpty()) return
        val username = user
        val password = pass
        error = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                if (commands.login(username, password)) finger.afterPassword(username, password)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            }
        }
    }

    FingerLoginOffer(finger)
    // Lab 11 «16в»: a dark cover with the nebula mark, the form on a white tile pulled up over its edge
    Column(Modifier.fillMaxSize().background(Nb.bg).imePadding().verticalScroll(rememberScrollState())) {
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Nb.heroTop, Nb.heroBottom)))
                .drawBehind {
                    drawCircle(Brush.radialGradient(listOf(Nb.brand.copy(alpha = .45f), Color.Transparent),
                        center = Offset(size.width * .82f, size.height * .1f), radius = size.width * .7f),
                        radius = size.width * .7f, center = Offset(size.width * .82f, size.height * .1f))
                    drawCircle(Brush.radialGradient(listOf(Nb.brand2.copy(alpha = .28f), Color.Transparent),
                        center = Offset(size.width * .1f, size.height * .75f), radius = size.width * .55f),
                        radius = size.width * .55f, center = Offset(size.width * .1f, size.height * .75f))
                }
                .statusBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = 40.dp, bottom = 64.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Image(painterResource(R.drawable.nebula_mark), null, Modifier.size(64.dp))
            Gap(6)
            Text("Nebula", color = Nb.heroText, fontFamily = Display, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.6).sp)
            Text("Аналитика Polymarket и виртуальная торговля. Войдите тем же именем и паролем, что на сайте.",
                color = Nb.heroMuted, fontSize = 15.sp, lineHeight = 21.sp)
        }
        Column(
            Modifier.fillMaxWidth().offset(y = (-36).dp).padding(horizontal = 16.dp)
                .nbTile(RoundedCornerShape(24.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Вход", color = Nb.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                user, { user = it }, Modifier.fillMaxWidth(), label = { Text("Имя") }, singleLine = true, colors = nbFieldColors(),
                shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text("Пароль") }, singleLine = true, colors = nbFieldColors(),
                shape = RoundedCornerShape(14.dp),
                visualTransformation = if (showPassword) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { PasswordEye(showPassword) { showPassword = !showPassword } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            error?.let { Text(it, color = Nb.red, fontSize = 14.sp) }
            Gap(2)
            BrandButton(if (busy) "Входим…" else "Войти", Modifier.fillMaxWidth(), enabled = user.isNotBlank() && pass.isNotEmpty(), busy = busy) { submit() }
            finger.savedUser?.let { saved ->
                NbSoftKey("Войти по отпечатку · $saved", Modifier.fillMaxWidth(), enabled = !busy, busy = finger.asking) { finger.signIn() }
            }
        }
        Column(Modifier.fillMaxWidth().offset(y = (-28).dp).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!editServer) {
                TextButton({ editServer = true }, Modifier.fillMaxWidth()) {
                    Text("Сервер: ${api.base.substringAfter("://")} · изменить", color = Nb.muted, fontSize = 13.sp)
                }
            } else {
                OutlinedTextField(
                    server, { server = it; probed = null }, Modifier.fillMaxWidth(), label = { Text("Адрес сервера") }, singleLine = true, colors = nbFieldColors(),
                    shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { checkServer() }),
                )
                probed?.second?.let { result ->
                    Text(serverProbeText(result), color = if (result is ServerProbe.Ok) Nb.green else Nb.red, fontSize = 13.sp)
                }
                val failed = probed?.let { it.first == Prefs.normalize(server) && it.second is ServerProbe.Fail } == true
                NbSoftKey(when { probing -> "Проверяем адрес…"; failed -> "Сохранить всё равно"; else -> "Проверить и сохранить" },
                    Modifier.fillMaxWidth(), small = true, busy = probing) { checkServer() }
                if (onCancel != null) TextButton({ onCancel() }, Modifier.fillMaxWidth(), enabled = !probing) {
                    Text("Оставить ${api.base.substringAfter("://")}", color = Nb.muted, fontSize = 13.sp)
                }
            }
        }
    }
}
