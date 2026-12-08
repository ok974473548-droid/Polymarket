package com.kontur.market

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

internal val invitationDurations = listOf("1" to "1 день", "3" to "3 дня", "7" to "7 дней", "30" to "30 дней")

@Composable
internal fun AdminInvite(api: Api, close: () -> Unit, refresh: () -> Unit, signedOut: () -> Unit, scope: CoroutineScope) {
    var note by remember { mutableStateOf("") }
    var days by remember { mutableStateOf("7") }
    var issued by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { visible = false } }
    fun issue() {
        if (busy) return
        busy = true
        error = null
        val request = JSONObject().put("note",note).put("days",days.toInt())
        scope.launch {
            try {
                val response = api.post("/api/admin/invite", request) as JSONObject
                require(response.optString("token").isNotBlank()) { "В ответе сервера нет ссылки" }
                refresh()
                if (visible) issued = response
            } catch (e: CancellationException) { throw e }
            catch (_: SignedOut) { signedOut() }
            catch (e: Exception) { if (visible) error = e.message }
            finally { if (visible) busy = false }
        }
    }
    val link = issued?.let { api.base.trimEnd('/') + "/join?invite=" + android.net.Uri.encode(it.getString("token")) }
    val clipboard = LocalClipboardManager.current
    val ctx = LocalContext.current
    val board = LocalUndo.current
    AdminInviteSheet(note, { note = it.take(80) }, days, { days = it }, link, issued?.opt("expires"), error, busy, close, ::issue, {
        if (link != null) {
            clipboard.setText(AnnotatedString(link))
            board.tell(ctx, "Ссылка скопирована")
        }
    }, share = {
        // 3.12 (Б1): the phone's own «Поделиться» — Telegram, mail and so on
        if (link != null) runCatching { shareText(ctx, "Приглашение в Nebula: $link", "Отправить приглашение") }
            .onFailure { board.tell(ctx, "Не нашлось приложения, чтобы поделиться", error = true) }
    })
}

@Composable
internal fun AdminInviteSheet(
    note: String, onNote: (String) -> Unit, days: String, onDays: (String) -> Unit, link: String?, expires: Any?,
    error: String?, busy: Boolean, close: () -> Unit, submit: () -> Unit, copy: () -> Unit, selectOpen: Boolean = false, initialCopied: Boolean = false,
    share: (() -> Unit)? = null,
) {
    val url = link.orEmpty()
    var value by remember(link, initialCopied) {
        // Keep the host visible when highlighting the issued link.
        mutableStateOf(TextFieldValue(url, if (initialCopied) TextRange.Zero else TextRange(url.length, 0)))
    }
    NbSheet("Пригласить человека", close, bodySpacing = 0.dp, footer = {
        SheetActionFooter {
            if (link == null) NbSheetButton("Создать ссылку", Modifier.fillMaxWidth(), enabled = !busy, onClick = submit)
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NbSheetButton("Скопировать", Modifier.weight(1f), primary = share == null) {
                    copy()
                    value = value.copy(selection = TextRange.Zero)
                }
                if (share != null) NbSheetButton("Поделиться", Modifier.weight(1f), icon = Ic.Share, onClick = share)
            }
        }
    }) {
        if (link == null) {
            PilotLoginField("Для кого (необязательно)", note, onNote, false, !busy, submit, hint = "например, Андрей")
            Gap(12)
            Text("Ссылка действует", color = Nb.text2, fontSize = 13.sp)
            Gap(6)
            NbSelect(invitationDurations, days, onDays, enabled = !busy, initiallyOpen = selectOpen, label = "Ссылка действует")
            if (error != null) { Gap(8); Text(error, color = Nb.red, fontSize = 13.sp) }
        } else {
            AdminNote("Отправьте эту ссылку человеку. Она сработает один раз и действует до ${adminDate(expires)}. Сохранить её потом будет нельзя: в базе хранится только отпечаток.", 14)
            Gap(12)
            val shape = RoundedCornerShape(12.dp)
            BasicTextField(value, { value = it }, Modifier.fillMaxWidth().clip(shape).background(Nb.well)
                .border(1.dp, Nb.wellLine, shape).padding(10.dp).semantics { contentDescription = "Ссылка-приглашение" },
                readOnly = true, singleLine = true, textStyle = TextStyle(color = Nb.text, fontSize = 14.sp))
        }
    }
}

@Composable
internal fun PeopleGate(title: String, note: String, button: String, icon: ImageVector, primary: Boolean = true, action: () -> Unit) {
    NbCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Nb.brandSoft), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(22.dp), Nb.brand)
            }
            Text(title, textAlign = TextAlign.Center, color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text(note, textAlign = TextAlign.Center, color = Nb.muted, fontSize = 14.sp, lineHeight = 21.sp)
            PilotButton(button, primary = primary, onClick = action)
        }
    }
}

@Composable
internal fun PeopleAccess(user: String, open: (String) -> Unit, menu: () -> Unit, join: Boolean = false) {
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Nb.cardTop, Nb.bg, Nb.bg)))) {
        SitePageBar(user, null, open, menu) {}
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = LocalPanelInset.current).padding(horizontal = 14.dp, vertical = 48.dp)) {
            if (join) PeopleGate("Вы уже вошли как $user", "Чтобы создать другой аккаунт по приглашению, сначала выйдите.", "На главную", Ic.People) { open("/") }
            else if (user.isBlank()) PeopleGate("Пользователи", "Войдите как администратор.", "Войти", Ic.People, action = menu)
            else PeopleGate("Только для администратора", "Этот раздел видит только администратор приложения.", "На главную", Ic.Shield) { open("/") }
        }
    }
}

@Composable
internal fun JoinScreen(api: Api, token: String, open: (String) -> Unit, login: () -> Unit, registered: () -> Unit) {
    var loading by remember(token) { mutableStateOf(true) }
    var invalid by remember(token) { mutableStateOf<String?>(null) }
    var error by remember(token) { mutableStateOf<String?>(null) }
    var busy by remember(token) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val board = LocalUndo.current
    LaunchedEffect(api, token) {
        try { api.get("/api/auth/invite?token=" + android.net.Uri.encode(token)) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { invalid = e.message ?: "Приглашение не работает" }
        finally { loading = false }
    }
    key(token) {
        JoinBody(loading, invalid, error, busy, open, login) { username, password ->
            if (!busy) {
                busy = true
                error = null
                scope.launch {
                    try {
                        api.post("/api/auth/register", JSONObject().put("invite",token).put("username",username).put("password",password))
                        board.tell(ctx, "Аккаунт создан. Добро пожаловать!")
                        registered()
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = e.message ?: "Не удалось создать аккаунт" }
                    finally { busy = false }
                }
            }
        }
    }
}

@Composable
internal fun JoinBody(
    loading: Boolean, invalid: String?, serverError: String?, busy: Boolean, open: (String) -> Unit, login: () -> Unit,
    initialName: String = "", initialPassword: String = "", initialRepeat: String = "", initialError: String? = null, setup: Boolean = false,
    submit: (String, String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var password by remember { mutableStateOf(initialPassword) }
    var repeat by remember { mutableStateOf(initialRepeat) }
    var validation by remember { mutableStateOf(initialError) }
    fun register() {
        if (busy) return
        validation = when {
            name.length < 3 -> "Введите логин длиной от 3 символов"
            password.length < 8 || repeat.length < 8 -> "Пароль должен содержать не меньше 8 символов"
            password != repeat -> "Пароли не совпадают"
            else -> null
        }
        if (validation == null) submit(name, password)
    }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Nb.cardTop, Nb.bg, Nb.bg)))) {
        if (!setup) SitePageBar("", null, open, login) {}
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = LocalPanelInset.current).padding(horizontal = 14.dp, vertical = 18.dp)) {
            when {
                loading -> SiteLoadingBlock(320)
                invalid != null -> Box(Modifier.padding(vertical = 30.dp)) {
                    PeopleGate("Приглашение не работает", "$invalid. Попросите администратора прислать новую ссылку.",
                        "У меня есть аккаунт — войти", Ic.Alert, primary = false, action = login)
                }
                else -> NbCard {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Image(painterResource(R.drawable.nebula_mark), null, Modifier.size(34.dp))
                            Column { Text("PREDICTION STUDIO",color=Nb.muted,fontSize=11.sp); Text("Nebula",color=Nb.text,fontWeight=FontWeight.Bold) }
                        }
                        Gap(12)
                        Text(if (setup) "Создайте учётную запись" else "Регистрация по приглашению", color = Nb.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Gap(12)
                        AdminNote(if (setup) "Первый запуск. Придумайте логин и пароль — с ними вы будете входить в портфель, копирование и избранное. На счёт будет зачислено $1 000 виртуальных долларов." else "Придумайте логин и пароль. На ваш виртуальный счёт будет зачислено $1 000 — все сделки виртуальные, по живым ценам Polymarket.", 14)
                        Gap(14)
                        PilotLoginField("Логин", name, { name = it.take(40) }, false, !busy, ::register, if (setup) "например, trader" else "латиница, цифры, _ . @ -")
                        Gap(12)
                        PilotLoginField("Пароль", password, { password = it }, true, !busy, ::register, "не короче 8 символов", ImeAction.Next)
                        Gap(12)
                        PilotLoginField("Повторите пароль", repeat, { repeat = it }, true, !busy, ::register)
                        val message = validation ?: serverError
                        if (message != null) { Gap(8); Text(message, color=Nb.red, fontSize=13.sp) }
                        Gap(12)
                        NbSheetButton(if (setup) "Создать и войти" else "Создать аккаунт и войти", Modifier.fillMaxWidth(), enabled = !busy, onClick = ::register)
                    }
                }
            }
        }
    }
}


@Composable
internal fun InitialAccountScreen(api: Api, created: () -> Unit) {
    val commands = remember(api) { SiteSessionCommands(api) }
    val busy by commands.sending.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val board = LocalUndo.current
    JoinBody(false, null, error, busy, {}, {}, setup = true) { name, password ->
        if (!commands.sending.value) {
            error = null
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    if (commands.setup(name, password)) {
                        board.tell(ctx, "Учётная запись создана")
                        created()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message
                }
            }
        }
    }
}
