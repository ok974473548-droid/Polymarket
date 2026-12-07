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
 * (a computer at home or the cloud server). Sign-in with a fingerprint key (passkey) stays on the web «Вход» page,
 * reachable by «Войти по отпечатку».
 */
@Composable
fun LoginScreen(api: Api, onSignedIn: () -> Unit, onPasskey: () -> Unit, editAddress: Boolean = false) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    val commands = remember(api) { SiteSessionCommands(api) }
    val busy by commands.sending.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    var editServer by remember { mutableStateOf(editAddress) }
    var server by remember { mutableStateOf(api.base) }

    fun submit() {
        if (commands.sending.value || user.isBlank() || pass.isEmpty()) return
        val username = user
        val password = pass
        error = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                if (commands.login(username, password)) onSignedIn()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            }
        }
    }

    Box(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().padding(top = 48.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(Nb.grad))
            Text("Nebula", color = Nb.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("Аналитика Polymarket и виртуальная торговля. Войдите тем же именем и паролем, что на сайте.", color = Nb.text2, fontSize = 15.sp)
            OutlinedTextField(
                user, { user = it }, Modifier.fillMaxWidth(), label = { Text("Имя") }, singleLine = true, colors = nbFieldColors(),
                shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text("Пароль") }, singleLine = true, colors = nbFieldColors(),
                shape = RoundedCornerShape(14.dp), visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            error?.let { Text(it, color = Nb.red, fontSize = 14.sp) }
            BrandButton(if (busy) "Входим…" else "Войти", Modifier.fillMaxWidth(), enabled = !busy && user.isNotBlank() && pass.isNotEmpty()) { submit() }
            TextButton({ if (!commands.sending.value) onPasskey() }, Modifier.fillMaxWidth(), enabled = !busy) {
                Text("Войти по отпечатку (ключ доступа)", color = Nb.text2)
            }

            if (!editServer) {
                TextButton({ editServer = true }, Modifier.fillMaxWidth()) {
                    Text("Сервер: ${api.base.substringAfter("://")} · изменить", color = Nb.muted, fontSize = 13.sp)
                }
            } else {
                OutlinedTextField(
                    server, { server = it }, Modifier.fillMaxWidth(), label = { Text("Адрес сервера") }, singleLine = true, colors = nbFieldColors(),
                    shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                TextButton({
                    val url = Prefs.normalize(server)
                    if (url == null) error = "Введите адрес, например https://….up.railway.app или http://192.168.1.10:8787"
                    else { Prefs.setServer(ctx, url); server = url; editServer = false; error = null }
                }) { Text("Сохранить адрес") }
            }
        }
    }
}
