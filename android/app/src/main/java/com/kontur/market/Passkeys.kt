package com.kontur.market

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.credentials.*
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

private suspend fun usePasskey(activity: Activity, api: Api) {
    val options = api.post("/api/passkey/login/options") as JSONObject
    val request = GetCredentialRequest(listOf(GetPublicKeyCredentialOption(options.toString())))
    val credential = CredentialManager.create(activity).getCredential(activity, request).credential as? PublicKeyCredential
        ?: throw ApiError("Не удалось получить ключ доступа")
    val answer = JSONObject(credential.authenticationResponseJson)
    val response = answer.getJSONObject("response")
    api.post("/api/passkey/login", JSONObject().put("id", answer.getString("id"))
        .put("clientDataJSON", response.getString("clientDataJSON"))
        .put("authenticatorData", response.getString("authenticatorData")).put("signature", response.getString("signature")))
}

@Composable
internal fun PasskeyLogin(activity: Activity, api: Api, onBack: () -> Unit, onDone: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onBack)
    LaunchedEffect(attempt) {
        error = null
        try { usePasskey(activity, api); onDone() }
        catch (e: CancellationException) { throw e }
        catch (_: GetCredentialCancellationException) { onBack() }
        catch (_: NoCredentialException) { error = "На устройстве нет ключа для этого сервера." }
        catch (e: Exception) { error = e.localizedMessage ?: "Не удалось войти по ключу доступа" }
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
        SectionTitle("Вход по ключу доступа")
        if (error == null) Text("Выберите ключ на устройстве.") else ErrorCard(error!!) { attempt++ }
        TextButton(onBack) { Text("Войти паролем") }
    }
}

@Composable
internal fun PasskeySettings(activity: Activity, api: Api, signedOut: () -> Unit) {
    val st = rememberLoad(api.base, everySec = 300, onSignedOut = signedOut) { api.arr("/api/passkeys").list() }
    var pending by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun action(task: suspend () -> Unit) {
        if (pending) return
        pending = true; error = null
        scope.launch {
            try { task(); st.refresh() } catch (e: CancellationException) { throw e }
            catch (_: CreateCredentialCancellationException) { }
            catch (_: SignedOut) { signedOut() } catch (e: Exception) { error = e.localizedMessage }
            finally { pending = false }
        }
    }
    SectionTitle("Ключи доступа")
    NbCard {
        val keys = st.data
        if (keys == null) { if (st.error == null) Placeholder(70) else ErrorCard(st.error!!, st::refresh) }
        else if (keys.isEmpty()) Empty("Ключей доступа пока нет.")
        else keys.forEach { key ->
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(key.optString("name").ifBlank { "Ключ доступа" }, Modifier.weight(1f))
                TextButton({ deleting = key }, enabled = !pending) { Text("Удалить", color = Nb.red) }
            }
        }
        TextButton({ action {
            val options = api.post("/api/passkey/register/options") as JSONObject
            val result = CredentialManager.create(activity).createCredential(activity, CreatePublicKeyCredentialRequest(options.toString()))
                as? CreatePublicKeyCredentialResponse ?: throw ApiError("Не удалось создать ключ доступа")
            val response = JSONObject(result.registrationResponseJson).getJSONObject("response")
            api.post("/api/passkey/register", JSONObject().put("name", "Android")
                .put("clientDataJSON", response.getString("clientDataJSON")).put("attestationObject", response.getString("attestationObject")))
        } }, enabled = !pending) { Text("Добавить ключ доступа") }
        error?.let { Text(it, color = Nb.red) }
    }
    deleting?.let { key -> AlertDialog({ deleting = null }, title = { Text("Удалить ключ доступа?") },
        text = { Text(key.optString("name")) }, confirmButton = { TextButton({ deleting = null; action {
            api.post("/api/passkey/delete", JSONObject().put("id", key.getString("id")))
        } }) { Text("Удалить") } }, dismissButton = { TextButton({ deleting = null }) { Text("Отмена") } }) }
}
