package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.Instant

internal data class AdminAction(val id: Int, val path: String, val label: String, val title: String, val message: String, val blocked: Boolean? = null) {
    fun body() = JSONObject().put("id", id).apply { blocked?.let { put("blocked", it) } }
    val toast get() = when (path) {
        "invite/revoke" -> "Приглашение отозвано"
        "user/delete" -> "Пользователь удалён"
        else -> if (blocked == true) "Пользователь заблокирован" else "Блокировка снята"
    }
    companion object {
        fun revoke(id: Int) = AdminAction(id, "invite/revoke", "Отозвать", "Отозвать приглашение?", "Ссылка перестанет работать.")
        fun block(user: JSONObject): AdminAction {
            val enabled = !user.optBoolean("blocked")
            val label = if (enabled) "Заблокировать" else "Разблокировать"
            return AdminAction(user.getInt("id"), "user/block", label, "$label ${user.optString("username")}?",
                "Человек не сможет войти, его копирование и автопилот остановятся. Данные сохранятся — блокировку можно снять.", enabled)
        }
        fun delete(user: JSONObject) = AdminAction(user.getInt("id"), "user/delete", "Удалить навсегда", "Удалить ${user.optString("username")}?",
            "Будут удалены его счета, позиции, заявки, копирование, автопилот, избранное и уведомления. Отменить нельзя.")
    }
}

internal fun adminDate(raw: Any?): String {
    val t = when (raw) {
        is Number -> raw.toLong()
        is String -> runCatching { Instant.parse(raw).epochSecond }.getOrNull()
        else -> null
    }
    return t?.let { pilotDate(it, "d MMM yyyy 'г.'") } ?: "—"
}

@Composable
internal fun AdminScreen(api: Api, signedOut: () -> Unit, user: String = "", open: (String) -> Unit = {}, menu: () -> Unit = {}) {
    val users = rememberLoad(api.base, "users", everySec = 120, onSignedOut = signedOut) { api.arr("/api/admin/users").list() }
    val invites = rememberLoad(api.base, "invites", everySec = 120, onSignedOut = signedOut) { api.arr("/api/admin/invites").list() }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val board = LocalUndo.current
    var action by remember { mutableStateOf<AdminAction?>(null) }
    var inviting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun run(a: AdminAction) {
        if (busy) return
        busy = true
        action = null
        scope.launch {
            try {
                api.post("/api/admin/" + a.path, a.body())
                if (a.path == "invite/revoke") invites.refresh() else users.refresh()
                board.tell(ctx, a.toast)
            } catch (e: CancellationException) { throw e }
            catch (_: SignedOut) { signedOut() }
            catch (e: Exception) { board.tell(ctx, e.message, error = true) }
            finally { busy = false }
        }
    }
    Box(Modifier.fillMaxSize()) {
        AdminBody(invites.data, users.data, invites.error, users.error, user, open, menu, { inviting = true }, {
            if (!busy) { if (it.blocked == false) run(it) else action = it }
        })
        action?.let { a -> AdminConfirmation(a, { action = null }) { run(a) } }
        if (inviting) AdminInvite(api, { inviting = false }, invites::refresh, signedOut, scope)
    }
}

@Composable
internal fun AdminConfirmation(action: AdminAction, close: () -> Unit, submit: () -> Unit) =
    NbConfirmSheet(action.title, action.message, close, confirmText = action.label, danger = true, onConfirm = submit)

@Composable
internal fun AdminBody(
    invites: List<JSONObject>?, users: List<JSONObject>?, inviteError: String?, userError: String?, user: String,
    open: (String) -> Unit, menu: () -> Unit, invite: () -> Unit, act: (AdminAction) -> Unit,
    list: LazyListState = rememberLazyListState(), now: Double = System.currentTimeMillis() / 1000.0,
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    val compact by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 100 } }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Nb.cardTop, Nb.bg, Nb.bg)))) {
        SitePageBar(user, if (compact) "Пользователи" else null, open, menu) { scope.launch { list.animateScrollToItem(0) } }
        LazyColumn(state = list, contentPadding = PaddingValues(14.dp).withPanelInset(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Text("Пользователи", color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 21.sp)
                Gap(6)
                AdminNote("Состояние сервиса и скорость — в «Настройках». Новые люди попадают в приложение только по приглашению: одноразовая ссылка с ограниченным сроком. У каждого свой виртуальный счёт, копирование и автопилот.", 14)
            }
            item {
                NbCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Приглашения", Modifier.weight(1f), color = Nb.text, fontWeight = FontWeight.Bold)
                        PilotButton("Пригласить", icon = Ic.Plus, primary = true, onClick = invite)
                    }
                    Gap(12)
                    when {
                        inviteError != null && invites == null -> PilotLoadError(inviteError)
                        invites == null -> SiteLoadingBlock(120)
                        invites.isEmpty() -> AdminNote("Приглашений пока нет. Нажмите «Пригласить» и отправьте ссылку человеку.")
                        else -> invites.forEachIndexed { index, row ->
                            if (index > 0) HorizontalDivider(color = Nb.line)
                            AdminInviteRow(row, now, act)
                        }
                    }
                }
            }
            item {
                NbCard {
                    Text("Все пользователи" + (users?.let { " · ${it.size}" } ?: ""), color = Nb.text, fontWeight = FontWeight.Bold)
                    Gap(10)
                    // 3.12 (Б1): a long list filters by name
                    if (users != null && users.size > ADMIN_SEARCH_FROM) {
                        PilotLoginField("Найти по имени", query, { query = it.take(40) }, false, true, {}, hint = "начало или часть имени")
                        Gap(8)
                    }
                    val shown = users?.let { adminUserFilter(it, query) }
                    when {
                        userError != null && users == null -> PilotLoadError(userError)
                        users == null || shown == null -> SiteLoadingBlock(320)
                        users.isEmpty() -> Empty("Пользователей нет", "")
                        shown.isEmpty() -> AdminNote("Никого с «${query.trim()}» в имени.")
                        else -> shown.forEachIndexed { index, u ->
                            if (index > 0) HorizontalDivider(color = Nb.line)
                            AdminUserRow(u, now, act)
                        }
                    }
                }
            }
            item { SiteFooter(open, java.time.LocalDate.now().year) }
        }
    }
}

@Composable
internal fun AdminNote(text: String, size: Int = 13) = Text(text, color = Nb.muted, fontSize = size.sp, lineHeight = (size * 1.45).sp)

@Composable
private fun AdminInviteRow(row: JSONObject, now: Double, act: (AdminAction) -> Unit) {
    val status = row.optString("status")
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(row.optString("note").ifBlank { "Приглашение №" + row.optInt("id") }, color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        val detail = when (status) {
            "used" -> "зарегистрировался " + row.optString("used_by_name").ifBlank { "—" } + " " + historyAgo(row.optDouble("used_at"), now)
            "open" -> "действует до " + adminDate(row.opt("expires"))
            else -> ""
        }
        AdminNote("создано " + adminDate(row.opt("created")) + " · " + detail)
        Gap(4)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val (label,color) = when (status) {
                "open" -> "Ждёт" to Nb.green
                "used" -> "Использовано" to Nb.text2
                "revoked" -> "Отозвано" to Nb.red
                "expired" -> "Истекло" to Nb.text2
                else -> status to Nb.muted
            }
            Pill(label, color, color.copy(alpha = .12f))
            if (status == "open") PilotButton("Отозвать") { act(AdminAction.revoke(row.getInt("id"))) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdminUserRow(u: JSONObject, now: Double, act: (AdminAction) -> Unit) {
    val blocked = u.optBoolean("blocked")
    val protected = u.optBoolean("is_admin") || u.optBoolean("me")
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(u.optString("username"), color = if (blocked) Nb.muted else Nb.text, fontSize = 14.sp,
                textDecoration = if (blocked) TextDecoration.LineThrough else null, fontWeight = FontWeight.Bold)
            if (u.optBoolean("is_admin")) Pill("Админ", PilotGold, PilotGold.copy(alpha = .12f))
            if (u.optBoolean("me")) Pill("Это вы")
            if (blocked) Pill("Заблокирован", Nb.red, Nb.red.copy(alpha = .12f))
        }
        val whenLogin = if (u.optLong("last_login") > 0) "вход " + historyAgo(u.optDouble("last_login"), now) else "ещё не входил"
        AdminNote("с ${adminDate(u.opt("created"))} · $whenLogin · копий ${u.optInt("copies")} · автопилот " +
            if (u.optBoolean("autopilot")) "включён" else "выключен")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f)) {
                Text(u.amount("equity"), Modifier.peekAmount(), color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                AdminNote("всего на счетах", 12)
            }
            if (!protected) {
                val change = AdminAction.block(u)
                PilotButton(change.label, glyph = if (blocked) "✓" else "⊘") { act(change) }
                PilotButton("Удалить со всеми данными", icon = Ic.Trash, iconOnly = true) { act(AdminAction.delete(u)) }
            }
        }
    }
}
