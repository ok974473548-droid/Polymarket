package com.kontur.market

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

internal object SettingsDensity {
    var enabled by mutableStateOf(false)
        private set

    fun load(context: Context) {
        enabled = context.getSharedPreferences("kontur", Context.MODE_PRIVATE).getBoolean("denseLists", false)
    }

    fun update(context: Context, dense: Boolean) {
        enabled = dense
        context.getSharedPreferences("kontur", Context.MODE_PRIVATE).edit().putBoolean("denseLists", dense).apply()
    }
}

/** Settings panels load on entry. An explicit reload is used after the service's money check. */
@Composable
internal fun <T> rememberSettingsRead(api: Api, path: String, signedOut: () -> Unit, read: suspend () -> T): Loaded<T> {
    val state = remember(api, path) { Loaded<T>() }
    val page = LocalSitePageReads.current
    LaunchedEffect(state, state.nonce, page?.revision) {
        state.busy = true
        try {
            state.data = page.trackRead(read)
            state.error = null
        } catch (error: CancellationException) {
            throw error
        } catch (_: SignedOut) {
            signedOut()
        } catch (error: Exception) {
            state.data = null
            state.error = error.message ?: "Ошибка"
        } finally {
            state.busy = false
        }
    }
    return state
}

@Composable
internal fun SettingsLoadFeedback(error: String?, height: Int) {
    if (error == null) {
        Placeholder(height)
    } else {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Ic.Alert, null, Modifier.size(18.dp), tint = Nb.red)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Не удалось загрузить данные", fontWeight = FontWeight.SemiBold, color = Nb.text)
                Text(error, color = Nb.muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
internal fun NativeSettingsScreen(
    activity: FragmentActivity,
    api: Api,
    signedOut: () -> Unit,
    admin: Boolean,
    open: (String) -> Unit,
) {
    val context = LocalContext.current
    var password by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalPanelInset.current).padding(16.dp), verticalArrangement = rowGap) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(Ic.Sliders, null, Modifier.size(20.dp), tint = Nb.brand)
            Text("Настройки", color = Nb.text, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        }
        Text("Вход, приложение на этом устройстве${if (admin) " и состояние сервиса" else ""}.", color = Nb.muted)
        NbCard {
            SettingsSection(Ic.Shield, "Вход")
            SettingsPasskeys(activity, api, signedOut)
            SettingsAction(Ic.Shield, "Сменить пароль", action = { password = true })
        }
        NbCard {
            SettingsSection(Ic.Sliders, "Приложение на этом устройстве")
            SettingsNotifications(activity)
            DevicePreference("Скрыть суммы", Ic.EyeOff, DisplayPrefs.hideMoney) {
                DisplayPrefs.hideMoney = it
                DisplayPrefs.save(context)
                Toast.makeText(context,
                    if (it) "Суммы скрыты: удерживайте сумму, чтобы увидеть" else "Суммы снова видны",
                    Toast.LENGTH_SHORT).show()
            }
            DevicePreference("Вибрация", Ic.Wave, DisplayPrefs.vibration) {
                DisplayPrefs.vibration = it
                DisplayPrefs.save(context)
                context.siteHaptic(20)
            }
            DevicePreference("Плотные списки", Ic.Menu, SettingsDensity.enabled) { SettingsDensity.update(context, it) }
        }
        if (admin) {
            SettingsService(api, signedOut)
            SettingsRum(api, signedOut)
            NbCard { SettingsAction(Ic.People, "Пользователи и приглашения", action = { open("/admin") }) }
        }
        Gap(8)
    }
    if (password) SettingsPassword(api, { password = false }, signedOut)
}

@Composable
internal fun SettingsSection(icon: ImageVector, title: String) {
    Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(17.dp), tint = Nb.brand)
        Text(title, color = Nb.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SettingsAction(icon: ImageVector, title: String, state: String? = null, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).semantics {
        if (state != null) stateDescription = state
    }.clickable(role = Role.Button, onClick = action).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = Nb.muted)
        Text(title, Modifier.weight(1f), color = Nb.text, fontSize = 14.sp)
        if (state == null) Icon(Ic.Next, null, Modifier.size(13.dp), tint = Nb.muted)
        else Text(state, color = Nb.muted, fontSize = 13.sp)
    }
}

internal enum class SettingsNotificationAction { RequestPermission, OpenSettings }

internal fun settingsNotificationAction(
    runtimePermission: Boolean,
    granted: Boolean,
    previouslyRequested: Boolean,
    showRationale: Boolean,
): SettingsNotificationAction =
    if (runtimePermission && !granted && (!previouslyRequested || showRationale)) SettingsNotificationAction.RequestPermission
    else SettingsNotificationAction.OpenSettings

@Composable
private fun SettingsNotifications(activity: FragmentActivity) {
    val notifications = remember(activity) { NotificationManagerCompat.from(activity) }
    val preferences = remember(activity) { activity.getSharedPreferences("kontur", Context.MODE_PRIVATE) }
    fun permissionGranted() = Build.VERSION.SDK_INT < 33 ||
        activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    fun status(): String {
        val channel = activity.getSystemService(NotificationManager::class.java).getNotificationChannel(NotifyWorker.CHANNEL)
        return when {
            notifications.areNotificationsEnabled() && channel?.importance != NotificationManager.IMPORTANCE_NONE -> "вкл"
            preferences.getBoolean("notificationsRequested", false) && !permissionGranted() -> "запрещены"
            else -> "выкл"
        }
    }
    var state by remember { mutableStateOf(status()) }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { state = status() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { state = status() }
    SettingsAction(Ic.Bell, "Пуши на телефон", state) {
        val action = settingsNotificationAction(
            Build.VERSION.SDK_INT >= 33, permissionGranted(),
            preferences.getBoolean("notificationsRequested", false),
            activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS),
        )
        when (action) {
            SettingsNotificationAction.RequestPermission -> {
                preferences.edit().putBoolean("notificationsRequested", true).apply()
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            SettingsNotificationAction.OpenSettings ->
                settings.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
        }
    }
}

@Composable
private fun SettingsPasskeys(activity: FragmentActivity, api: Api, signedOut: () -> Unit) {
    val device = remember(activity, api) {
        SettingsPasskeyDevice(
            locked = Prefs.lockOn(activity),
            setLock = { Prefs.setLock(activity, it) },
            lockAvailable = { Lock.unavailable(activity) == null },
            requestLock = { ok, fail -> Lock.request(activity, "Включить замок", ok, fail) },
            register = { registerAndroidPasskey(activity, api) },
        )
    }
    SettingsPasskeys(api, device, signedOut)
}

internal class SettingsPasskeyDevice(
    val locked: Boolean,
    val setLock: (Boolean) -> Unit,
    val lockAvailable: () -> Boolean,
    val requestLock: (success: () -> Unit, failure: (String) -> Unit) -> Unit,
    val register: suspend () -> JSONObject,
)

@Composable
internal fun SettingsPasskeys(api: Api, device: SettingsPasskeyDevice, signedOut: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data = rememberSettingsRead(api, "/api/passkeys", signedOut) { api.arr("/api/passkeys").list() }
    var pending by remember { mutableStateOf(false) }
    var lock by remember(device) { mutableStateOf(device.locked) }
    var error by remember { mutableStateOf<String?>(null) }
    val localToast: (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }

    fun setLock(value: Boolean) {
        device.setLock(value)
        lock = value
    }

    fun perform(task: suspend () -> Unit) {
        if (pending) return
        pending = true
        error = null
        scope.launch {
            try {
                task()
            } catch (e: CancellationException) {
                throw e
            } catch (_: CreateCredentialCancellationException) {
                localToast("Отменено")
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                error = e.localizedMessage ?: "Не получилось"
            } finally {
                pending = false
            }
        }
    }

    val keys = data.data
    if (keys == null) {
        SettingsLoadFeedback(data.error, 48)
        return
    }
    Text("Вход отпечатком пальца, лицом или PIN-кодом устройства — без пароля. Пароль продолжает работать.",
        color = Nb.muted, fontSize = 13.sp)
    keys.forEach { key ->
        val name = key.optString("name").ifBlank { "Ключ доступа" }
        Row(Modifier.fillMaxWidth().padding(vertical = if (SettingsDensity.enabled) 2.dp else 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, color = Nb.text, fontWeight = FontWeight.Medium)
                val used = key.portfolioValue("used")?.takeIf { it > 0 }
                Text("добавлен ${settingsAgo(key.portfolioValue("created"))}" + (used?.let { " · вход ${settingsAgo(it)}" }.orEmpty()),
                    color = Nb.muted, fontSize = 12.sp)
            }
            TextButton({
                perform {
                    val remaining = deleteAndroidPasskey(key.getString("id"), api::post)
                    if (remaining.isEmpty()) setLock(false)
                    data.data = remaining
                    localToast("Ключ удалён")
                }
            }, enabled = !pending, modifier = Modifier.semantics { contentDescription = "Удалить ключ $name" }) {
                Icon(Ic.Trash, null, Modifier.size(15.dp), tint = Nb.red)
            }
        }
    }
    if (keys.isNotEmpty()) {
        DevicePreference("Отпечаток при открытии приложения", Ic.Shield, lock) { select ->
            if (!select) {
                setLock(false)
                localToast("Приложение открывается без отпечатка")
            } else {
                device.requestLock({
                    setLock(true)
                    localToast("Теперь приложение открывается по отпечатку")
                }, { error = it })
            }
        }
        Text(if (lock) "Приложение открывается только после отпечатка и снова просит его, если было свёрнуто дольше 5 минут."
            else "Приложение открывается сразу; отпечаток — только для входа вместо пароля.", color = Nb.muted, fontSize = 12.sp)
    }
    error?.let { Text(it, color = Nb.red, fontSize = 13.sp) }
    val caption = if (keys.isEmpty()) "Включить вход по отпечатку" else "Добавить ещё одно устройство"
    NbSheetButton(caption, Modifier.fillMaxWidth(), primary = keys.isEmpty(), enabled = !pending) {
        perform {
            data.data = device.register().getJSONArray("keys").list()
            val lockAvailable = device.lockAvailable()
            if (lockAvailable) setLock(true)
            localToast(if (lockAvailable) "Готово: теперь приложение открывается по отпечатку" else "Ключ доступа добавлен")
        }
    }
}

internal fun settingsPasswordBody(current: String, password: String, repeated: String): JSONObject {
    require(current.isNotEmpty()) { "Введите текущий пароль" }
    require(password.length >= 8) { "Новый пароль должен содержать не менее 8 символов" }
    require(password == repeated) { "Пароли не совпадают" }
    return JSONObject().put("current", current).put("password", password)
}

@Composable
private fun SettingsPassword(api: Api, close: () -> Unit, signedOut: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun savePassword() {
        if (busy) return
        val body = runCatching { settingsPasswordBody(current, next, repeated) }.getOrElse { error = it.message; return }
        busy = true
        error = null
        scope.launch {
            try {
                api.post("/api/auth/password", body)
                Toast.makeText(context, "Пароль изменён. Другие сеансы завершены.", Toast.LENGTH_SHORT).show()
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    NbSheet("Смена пароля", close, canDismiss = { !busy }, footer = {
        SheetActionFooter {
            BrandButton("Сохранить пароль", Modifier.fillMaxWidth(),
                enabled = !busy && current.isNotEmpty() && next.isNotEmpty() && repeated.isNotEmpty(),
                onClick = ::savePassword)
        }
    }) {
        SettingsPasswordField("Текущий пароль", current, { current = it }, !busy)
        SettingsPasswordField("Новый пароль", next, { next = it }, !busy)
        SettingsPasswordField("Повторите новый пароль", repeated, { repeated = it }, !busy)
        error?.let { Text(it, color = Nb.red, fontSize = 13.sp) }
    }
}

@Composable
private fun SettingsPasswordField(label: String, value: String, update: (String) -> Unit, enabled: Boolean) {
    OutlinedTextField(value, update, Modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) }, singleLine = true, colors = nbFieldColors(),
        shape = RoundedCornerShape(14.dp), visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
}
