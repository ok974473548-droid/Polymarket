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

internal suspend fun passkeyAuthenticate(
    post: suspend (String, JSONObject) -> Any,
    obtain: suspend (JSONObject) -> JSONObject,
) {
    val options = post("/api/passkey/login/options", JSONObject()) as JSONObject
    val answer = obtain(options)
    val response = answer.getJSONObject("response")
    post("/api/passkey/login", JSONObject().put("id", answer.getString("id"))
        .put("clientDataJSON", response.getString("clientDataJSON"))
        .put("authenticatorData", response.getString("authenticatorData"))
        .put("signature", response.getString("signature")))
}

internal suspend fun passkeyRegister(
    post: suspend (String, JSONObject) -> Any,
    make: suspend (JSONObject) -> JSONObject,
): JSONObject {
    val options = post("/api/passkey/register/options", JSONObject()) as JSONObject
    val answer = make(options).getJSONObject("response")
    return post("/api/passkey/register", JSONObject().put("name", "Android")
        .put("clientDataJSON", answer.getString("clientDataJSON"))
        .put("attestationObject", answer.getString("attestationObject"))) as JSONObject
}

internal suspend fun deleteAndroidPasskey(
    id: String,
    post: suspend (String, JSONObject) -> Any,
): List<JSONObject> = (post("/api/passkey/delete", JSONObject().put("id", id)) as JSONObject).getJSONArray("keys").list()

private suspend fun usePasskey(activity: Activity, api: Api) {
    passkeyAuthenticate(api::post) { options ->
        val request = GetCredentialRequest(listOf(GetPublicKeyCredentialOption(options.toString())))
        val credential = CredentialManager.create(activity).getCredential(activity, request).credential as? PublicKeyCredential
            ?: throw ApiError("Не удалось получить ключ доступа")
        JSONObject(credential.authenticationResponseJson)
    }
}

internal suspend fun registerAndroidPasskey(activity: Activity, api: Api): JSONObject =
    passkeyRegister(api::post) { options ->
        val result = CredentialManager.create(activity).createCredential(activity, CreatePublicKeyCredentialRequest(options.toString()))
            as? CreatePublicKeyCredentialResponse ?: throw ApiError("Не удалось создать ключ доступа")
        JSONObject(result.registrationResponseJson)
    }

@Composable
internal fun PasskeyLogin(activity: Activity, api: Api, onBack: () -> Unit, onDone: () -> Unit) {
    PasskeyLogin(onBack, onDone) { usePasskey(activity, api) }
}

@Composable
internal fun PasskeyLogin(onBack: () -> Unit, onDone: () -> Unit, authenticate: suspend () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onBack)
    LaunchedEffect(attempt) {
        error = null
        try { authenticate(); onDone() }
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
                NbSoftKey("Удалить", small = true, ink = Nb.red, enabled = !pending) { deleting = key }
            }
        }
        NbSoftKey("Добавить ключ доступа", Modifier.padding(top = 8.dp), small = true, busy = pending) { action { registerAndroidPasskey(activity, api) } }
        error?.let { Text(it, color = Nb.red) }
    }
    deleting?.let { key -> AlertDialog({ deleting = null }, title = { Text("Удалить ключ доступа?") },
        text = { Text(key.optString("name")) }, confirmButton = { TextButton({ deleting = null; action {
            deleteAndroidPasskey(key.getString("id"), api::post)
        } }) { Text("Удалить") } }, dismissButton = { TextButton({ deleting = null }) { Text("Отмена") } }) }
}
