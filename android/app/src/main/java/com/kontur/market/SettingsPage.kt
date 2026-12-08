package com.kontur.market

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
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
    changeServer: () -> Unit = {},
) {
    val context = LocalContext.current
    val board = LocalUndo.current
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
                board.tell(context, if (it) "Суммы скрыты: удерживайте сумму, чтобы увидеть" else "Суммы снова видны")
            }
            DevicePreference("Вибрация", Ic.Wave, DisplayPrefs.vibration) {
                DisplayPrefs.vibration = it
                DisplayPrefs.save(context)
                context.siteHaptic(20)
            }
            DevicePreference("Плотные списки", Ic.Menu, SettingsDensity.enabled) { SettingsDensity.update(context, it) }
            var secure by remember { mutableStateOf(Prefs.secureScreen(context)) }
            DevicePreference("Защита экрана", Ic.Shield, secure) {
                secure = it
                Prefs.setSecureScreen(activity, it)
                board.tell(context, if (it) "Экран не попадёт на снимки, запись экрана и в список недавних приложений"
                    else "Снимки экрана снова разрешены")
            }
        }
        SettingsHealth(context)
        if (admin) {
            SettingsService(api, signedOut)
            SettingsRum(api, signedOut)
            NbCard { SettingsAction(Ic.People, "Пользователи и приглашения", action = { open("/admin") }) }
        }
        SettingsAbout(api, changeServer)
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
            SettingsNotificationAction.OpenSettings -> {
                Lock.skipNextStop = true
                settings.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
            }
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
            register = { Lock.skipNextStop = true; registerAndroidPasskey(activity, api) },
            lockAfter = Prefs.lockAfterMinutes(activity),
            setLockAfter = { Prefs.setLockAfterMinutes(activity, it) },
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
    val lockAfter: Int = 5,
    val setLockAfter: (Int) -> Unit = {},
)

@Composable
internal fun SettingsPasskeys(api: Api, device: SettingsPasskeyDevice, signedOut: () -> Unit) {
    val context = LocalContext.current
    val board = LocalUndo.current
    val scope = rememberCoroutineScope()
    val data = rememberSettingsRead(api, "/api/passkeys", signedOut) { api.arr("/api/passkeys").list() }
    var pending by remember { mutableStateOf(false) }
    var lock by remember(device) { mutableStateOf(device.locked) }
    var lockAfter by remember(device) { mutableStateOf(device.lockAfter) }
    var error by remember { mutableStateOf<String?>(null) }
    // 3.12 (Н1): a deleted key disappears at once and is removed on the server only when «Вернуть» lapses
    var hidden by remember { mutableStateOf(emptySet<String>()) }
    val lockAvailable = remember(device) { device.lockAvailable() }
    val say: (String) -> Unit = { board.tell(context, it) }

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
                say("Отменено")
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                error = e.localizedMessage ?: "Не получилось"
            } finally {
                pending = false
            }
        }
    }

    fun delete(key: JSONObject) {
        val id = key.getString("id")
        hidden = hidden + id
        val commitScope = board?.scope ?: scope
        board.offerOrCommit("Ключ «${key.optString("name").ifBlank { "Ключ доступа" }}» удалён", { hidden = hidden - id }) {
            commitScope.launch {
                try {
                    data.data = deleteAndroidPasskey(id, api::post)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: SignedOut) {
                    signedOut()
                } catch (e: Exception) {
                    board.tell(context, e.localizedMessage ?: "Ключ не удалён", error = true)
                } finally {
                    hidden = hidden - id
                }
            }
        }
    }

    // 3.12 (З1): the lock is the phone's own check, so it does not wait for a passkey on the server
    if (lockAvailable || lock) {
        DevicePreference("Отпечаток при открытии приложения", Ic.Shield, lock) { select ->
            if (!select) {
                setLock(false)
                say("Приложение открывается без отпечатка")
            } else {
                device.requestLock({
                    setLock(true)
                    say("Теперь приложение открывается по отпечатку")
                }, { error = it })
            }
        }
        if (lock) {
            NbSelect(Prefs.LOCK_DELAYS.map { it.toString() to lockDelayLabel(it) }, lockAfter.toString(), {
                val minutes = it.toInt()
                device.setLockAfter(minutes)
                lockAfter = minutes
            }, label = "Снова просить отпечаток")
        }
        Text(if (lock) lockDelayNote(lockAfter) else "Приложение открывается сразу. Замок проверяет отпечаток на самом телефоне — на сервер ничего не уходит.",
            color = Nb.muted, fontSize = 12.sp)
    }
    val keys = data.data?.filterNot { it.optString("id") in hidden }
    if (keys == null) {
        SettingsLoadFeedback(data.error, 48)
        return
    }
    Text("Ключ доступа — вход отпечатком пальца, лицом или PIN-кодом устройства без пароля. Пароль продолжает работать.",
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
            TextButton({ delete(key) }, enabled = !pending, modifier = Modifier.semantics { contentDescription = "Удалить ключ $name" }) {
                Icon(Ic.Trash, null, Modifier.size(15.dp), tint = Nb.red)
            }
        }
    }
    error?.let { Text(it, color = Nb.red, fontSize = 13.sp) }
    val caption = if (keys.isEmpty()) "Включить вход по отпечатку" else "Добавить ещё одно устройство"
    NbSheetButton(caption, Modifier.fillMaxWidth(), primary = keys.isEmpty(), enabled = !pending) {
        perform {
            data.data = device.register().getJSONArray("keys").list()
            val turnOn = !lock && device.lockAvailable()
            if (turnOn) setLock(true)
            say(if (turnOn) "Готово: теперь приложение открывается по отпечатку" else "Ключ доступа добавлен")
        }
    }
}

/** 3.12 (Н2): which app and which server this is, and the way to another server. */
@Composable
private fun SettingsAbout(api: Api, changeServer: () -> Unit) {
    var server by remember(api.base) { mutableStateOf<ServerProbe?>(null) }
    LaunchedEffect(api.base) { server = probeServer(api.base) }
    NbCard {
        SettingsSection(Ic.More, "О приложении")
        SettingsAboutRow("Приложение", "Nebula ${MainActivity.VERSION}")
        SettingsAboutRow("Сервер", api.base.substringAfter("://"))
        SettingsAboutRow("Версия сервера", when (val probe = server) {
            null -> "проверяем…"
            is ServerProbe.Ok -> probe.version.ifBlank { "—" }
            is ServerProbe.Fail -> "не отвечает"
        })
        SettingsAction(Ic.Swap, "Сменить сервер", action = changeServer)
    }
}

@Composable
private fun SettingsAboutRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Nb.text2, fontSize = 14.sp)
        Text(value, color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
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
    val board = LocalUndo.current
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
                board.tell(context, "Пароль изменён. Другие сеансы завершены.")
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
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(value, update, Modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) }, singleLine = true, colors = nbFieldColors(),
        shape = RoundedCornerShape(14.dp),
        visualTransformation = if (shown) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = { PasswordEye(shown) { shown = !shown } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
}

/** 3.18: the app's own log — crashes and freezes on this phone; shared only by the person, numbers only by consent. */
@Composable
private fun SettingsHealth(context: Context) {
    val board = LocalUndo.current
    var entries by remember { mutableStateOf(Health.entries()) }
    var send by remember { mutableStateOf(Prefs.sendSpeed(context)) }
    NbCard {
        SettingsSection(Ic.Wave, "Журнал работы")
        val crashes = entries.count { it.kind == "crash" }
        val slow = entries.count { it.kind == "slow" }
        Text(when {
            entries.isEmpty() -> "Сбоев и подвисаний не было."
            else -> "Сбоев: $crashes · подвисаний дольше ${Health.SLOW_MS / 1000.0} с: $slow".replace(".0 с", " с")
        }, color = Nb.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 6.dp))
        for (e in entries.takeLast(4).asReversed()) {
            Text("${Fmt.ago(e.at / 1000)} · ${e.text}", color = if (e.kind == "crash") Nb.red else Nb.text, fontSize = 12.sp,
                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
        }
        if (entries.isNotEmpty()) {
            SettingsAction(Ic.Share, "Поделиться журналом", action = {
                Lock.skipNextStop = true
                shareText(context, Health.report(MainActivity.VERSION), "Журнал работы Nebula")
            })
            SettingsAction(Ic.Trash, "Очистить журнал", action = {
                Health.clear(); entries = emptyList(); board.tell(context, "Журнал очищен")
            })
        }
        DevicePreference("Отправлять замеры скорости", Ic.Chart, send) {
            send = it
            Prefs.setSendSpeed(context, it)
            board.tell(context, if (it) "На сервер уходят только числа: сколько длились кадры в каждом разделе" else "Замеры не отправляются")
        }
    }
}
