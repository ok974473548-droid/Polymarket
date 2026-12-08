package com.kontur.market

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@Composable
internal fun AutopilotGuest(
    api: Api, onSignedIn: () -> Unit, onOtherRoute: () -> Unit, startLogin: Boolean = false,
    section: Tab = Tab.AUTOPILOT, navigate: ((String) -> Unit)? = null,
    openMenu: () -> Unit = onOtherRoute, openPalette: () -> Unit = onOtherRoute,
) {
    var show by remember(section) { mutableStateOf(startLogin) }
    val portfolio = section == Tab.PORTFOLIO
    SiteDockHost(section, { if (it != section) navigate?.invoke(it.path) ?: onOtherRoute() }, openMenu) {
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Nb.cardTop, Nb.bg, Nb.bg)))) {
            Row(Modifier.fillMaxWidth().background(Nb.bg).padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Image(painterResource(R.drawable.nebula_mark), "На главную", Modifier.size(35.dp).clickable { navigate?.invoke("/") ?: onOtherRoute() })
                Text("Nebula", color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Row(Modifier.weight(1f).clickable(onClick = openPalette).clip(RoundedCornerShape(10.dp)).background(Nb.bg2)
                    .border(1.dp, Nb.line, RoundedCornerShape(10.dp)).padding(9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Ic.Search, null, Modifier.size(15.dp), Nb.muted)
                    Text("Поиск рынков и трейдеров", color = Nb.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PilotButton("Войти", primary = true) { show = true }
            }
            Box(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(bottom = LocalPanelInset.current), contentAlignment = Alignment.TopCenter) {
                NbCard(Modifier.padding(horizontal = 14.dp, vertical = 52.dp)) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(44.dp).clip(CircleShape).background(Nb.brandSoft), contentAlignment = Alignment.Center) {
                            Icon(if (portfolio) portfolioUser else Ic.People, null, Modifier.size(22.dp), Nb.brand)
                        }
                        Gap()
                        Text(section.label, color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Gap()
                        Text(if (portfolio) "Войдите, чтобы видеть виртуальный счёт, позиции и заявки."
                            else "Войдите, чтобы автопилот подбирал игроков и копировал их ставки на виртуальный счёт.", color = Nb.muted,
                            fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
                        Gap()
                        PilotButton("Войти", primary = true) { show = true }
                    }
                }
            }
        }
    }
    if (show) PilotLoginSheet(api, { show = false }, onSignedIn)
}

@Composable
internal fun PilotLoginSheet(api: Api, onClose: () -> Unit, onSignedIn: () -> Unit) {
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val commands = remember(api) { SiteSessionCommands(api) }
    val sending by commands.sending.collectAsState()
    val scope = rememberCoroutineScope()
    val finger = rememberFingerLogin(api, commands, onSignedIn) { error = it }
    // 3.19: вход по отпечатку сохранён — палец спрашивается сразу, пароль остаётся запасным
    LaunchedEffect(finger) { if (finger.savedUser != null) finger.signIn() }

    fun submit() {
        if (commands.sending.value || login.isBlank() || password.isEmpty()) return
        val username = login
        val pass = password
        error = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                if (commands.login(username, pass)) finger.afterPassword(username, pass)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            }
        }
    }

    NbSheet("Вход в Nebula", onClose, canDismiss = { !commands.sending.value }, bodySpacing = 0.dp, footer = {
        SheetActionFooter {
            NbSheetButton("Войти", Modifier.fillMaxWidth(), enabled = !sending, onClick = ::submit)
        }
    }) {
        PilotLoginField("Логин", login, { login = it }, false, !sending, ::submit)
        Gap()
        PilotLoginField("Пароль", password, { password = it }, true, !sending, ::submit)
        error?.let { Gap(); Text(it, color = Nb.red, fontSize = 13.sp) }
        Gap()
        finger.savedUser?.let { saved ->
            NbSheetButton("Войти по отпечатку · $saved", Modifier.fillMaxWidth(), enabled = !sending && !finger.asking, primary = false, icon = Ic.Shield) {
                finger.signIn()
            }
            Gap()
        }
        Text("Нет аккаунта? Попросите у администратора ссылку-приглашение.", color = Nb.muted, fontSize = 13.sp)
    }
    FingerLoginOffer(finger)
}

@Composable
internal fun PilotLoginField(label: String, value: String, change: (String) -> Unit, password: Boolean, enabled: Boolean, submit: () -> Unit,
    hint: String = "", ime: ImeAction = if (password) ImeAction.Done else ImeAction.Next) {
    Text(label, color = Nb.text2, fontSize = 13.sp)
    Gap(6)
    val shape = RoundedCornerShape(12.dp)
    // 3.12 (О1): a password can be shown to check it for typos
    var shown by remember { mutableStateOf(false) }
    BasicTextField(value, change, Modifier.fillMaxWidth().semantics { contentDescription = label }.clip(shape).background(Nb.well)
        .border(1.dp, Nb.wellLine, shape).padding(start = 12.dp, top = if (password) 0.dp else 12.dp,
            bottom = if (password) 0.dp else 12.dp, end = if (password) 0.dp else 12.dp), enabled = enabled, singleLine = true,
        textStyle = TextStyle(color = Nb.text, fontSize = 16.sp), cursorBrush = SolidColor(Nb.brand),
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
            imeAction = ime),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        visualTransformation = if (password && !shown) PasswordVisualTransformation() else VisualTransformation.None,
        decorationBox = { field ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty() && hint.isNotEmpty()) Text(hint, color = Nb.muted, fontSize = 15.sp)
                    field()
                }
                if (password) PasswordEye(shown) { shown = !shown }
            }
        })
}
