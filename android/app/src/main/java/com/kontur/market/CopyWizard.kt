package com.kontur.market

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.Serializable
import java.math.BigDecimal
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal val copyRanges = listOf(
    CopyPriceRange("any", "Любые"), CopyPriceRange("safe", "$0,05–0,95", "0.05", "0.95"),
    CopyPriceRange("mid", "$0,20–0,80", "0.2", "0.8"), CopyPriceRange("fav", "$0,50–0,99", "0.5", "0.99"),
    CopyPriceRange("long", "$0,01–0,30", "0.01", "0.3"), CopyPriceRange("custom", "Свой"),
)
internal data class CopyPriceRange(val key: String, val title: String, val min: String = "", val max: String = "")
private val copyWallet = Regex("0x[0-9a-f]{40}")
private val copySlippage = listOf("1" to "1%", "2" to "2%", "5" to "5%", "10" to "10%", "0" to "Точная", "any" to "Любое")

internal data class CopyDraft(
    val leader: String = "", val nickname: String = "", val account: Int? = null,
    val sizing: String = "fixed", val amount: String = "10", val percent: String = "25",
    val max: String = "", val daily: String = "", val low: String = "", val high: String = "",
    val slip: String = "2", val notify: Boolean = true, val custom: Boolean = false,
) : Serializable {
    fun range(): String = if (custom) "custom" else copyRanges.firstOrNull {
        it.key != "custom" && copyNumber(it.min) == copyNumber(low) && copyNumber(it.max) == copyNumber(high)
    }?.key ?: "custom"

    fun pick(range: CopyPriceRange): CopyDraft = if (range.key == "custom") copy(custom = true)
    else copy(low = range.min, high = range.max, custom = false)

    fun sizingError(): String? = if (sizing == "fixed") {
        when {
            (copyNumber(amount) ?: 0.0) < 1.1 -> "Минимальная сумма — $1,1"
            (copyNumber(amount) ?: 0.0) > 1e7 -> "Сумма на сделку: от $1,10 до $10 000 000"
            else -> null
        }
    } else if (copyNumber(percent)?.let { it in 1.0..1000.0 } != true) "Процент — от 1 до 1000" else null

    fun payload(edit: Int?): JSONObject {
        require(account != null && account > 0) { "Выберите профиль копирования" }
        require(copyWallet.matches(leader)) { "Не удалось найти трейдера с таким адресом" }
        require(sizingError() == null) { sizingError().orEmpty() }
        val limits = listOf(max, daily).map { value ->
            if (value.isBlank()) null else requireNotNull(copyNumber(value)?.takeIf { it >= 1 }) { "Лимит должен быть не меньше $1" }
        }
        val prices = listOf(low, high).map { value ->
            if (value.isBlank()) null else requireNotNull(copyNumber(value)?.takeIf { it in 0.0..1.0 }) {
                "Диапазон цен задаётся в долларах от $0 до $1"
            }
        }
        val (minimum, maximum) = prices
        require(minimum == null || maximum == null || minimum < maximum) { "Нижняя граница цены должна быть меньше верхней" }
        val slippage = if (slip == "any") "any" else requireNotNull(copyNumber(slip)?.takeIf { it in 0.0..50.0 }) { "Проскальзывание: от 0% до 50%" }
        return JSONObject().put("account", account).put("leader", leader).put("nickname", nickname.trim()).put("sizing", sizing)
            .put("amount", copyNumber(amount) ?: 0).put("percent", copyNumber(percent) ?: 0)
            .put("max_per_trade", limits[0] ?: JSONObject.NULL).put("daily_limit", limits[1] ?: JSONObject.NULL)
            .put("price_min", minimum ?: JSONObject.NULL).put("price_max", maximum ?: JSONObject.NULL)
            .put("slippage", slippage).put("notify", notify).apply { if (edit != null) put("id", edit) }
    }

    companion object {
        fun edit(data: JSONObject): CopyDraft = CopyDraft(
            data.optString("leader").lowercase(Locale.ROOT), data.optString("nickname").takeUnless { it == "null" }.orEmpty(), data.optInt("account"),
            data.optString("sizing"), data.copyDecimal("amount", "10"), data.copyDecimal("percent", "25"),
            data.copyDecimal("max_per_trade"), data.copyDecimal("daily_limit"), data.copyDecimal("price_min"), data.copyDecimal("price_max"),
            data.optDouble("slippage").takeIf(Double::isFinite)?.let { copyDecimal(BigDecimal.valueOf(it).movePointRight(2).toDouble()) } ?: "any", data.optBoolean("notify", true),
        )
    }
}

internal fun copyNumber(value: String) = value.trim().replace(',', '.').toDoubleOrNull()?.takeIf(Double::isFinite)
private fun copyDecimal(value: Double) = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
private fun JSONObject.copyDecimal(key: String, fallback: String = "") = optDouble(key).takeIf(Double::isFinite)?.let(::copyDecimal) ?: fallback
internal fun copyTradeMutation(edit: Int?) = if (edit == null) "/api/copy/trade" else "/api/copy/trade/update"
internal fun copyProfileRoute(id: Int?) = "/copy-trading" + (id?.takeIf { it > 0 }?.let { "?profile=$it" } ?: "")

internal data class CopyWizardSource(val profiles: List<JSONObject>, val edit: JSONObject?, val leader: JSONObject?)

internal suspend fun loadCopyWizardSource(
    edit: Int?,
    leader: String,
    get: suspend (String) -> Any,
): CopyWizardSource {
    val profiles = (get("/api/copy/profiles") as? JSONArray).list()
    val editing = edit?.let { get("/api/copy/trade?id=$it") as JSONObject }
    val wallet = editing?.optString("leader")?.lowercase(Locale.ROOT) ?: leader
    return CopyWizardSource(profiles, editing, lookupCopyLeader(wallet, get))
}

internal fun copyInitialStep(edit: Int?, leaderFound: Boolean, account: Int?) =
    if (edit != null || leaderFound && account != null) 2 else 1

internal fun copyPreviousStep(step: Int, editing: Boolean): Int? = when {
    step == 3 -> 2
    step == 2 && !editing -> 1
    else -> null
}

internal class CopyWizardSubmission {
    private val pending = MutableStateFlow(false)
    val sending = pending.asStateFlow()

    suspend fun run(submit: suspend () -> Unit): Boolean {
        if (!pending.compareAndSet(false, true)) return false
        try {
            submit()
            return true
        } finally {
            pending.value = false
        }
    }
}

@Composable
internal fun CopyWizardScreen(api: Api, uri: Uri, signedOut: () -> Unit, open: (String) -> Unit) {
    val editId = uri.getQueryParameter("edit")?.toIntOrNull()
    val initialLeader = uri.getQueryParameter("leader").orEmpty().lowercase(Locale.ROOT)
    val source = rememberLoad(uri.toString(), onSignedOut = signedOut) { loadCopyWizardSource(editId, initialLeader, api::get) }
    val loaded = source.data
    if (loaded == null) {
        Column(Modifier.padding(14.dp)) { if (source.error == null) TableSkeleton() else PilotLoadError(source.error.orEmpty()) }
        return
    }
    val routeAccount = uri.getQueryParameter("account")?.toIntOrNull()
    val account = copySelectedProfile(loaded.profiles, routeAccount ?: 0)
    val initial = loaded.edit?.let(CopyDraft::edit) ?: CopyDraft(initialLeader, account = account?.optInt("id"))
    key(uri.toString()) { CopyWizard(api, loaded, initial, editId, signedOut, open) }
}

private suspend fun lookupCopyLeader(wallet: String, get: suspend (String) -> Any): JSONObject? {
    if (!copyWallet.matches(wallet)) return null
    return try {
        (get("/api/trader?wallet=$wallet") as? JSONObject)?.takeIf { it.length() > 0 }
    } catch (e: CancellationException) {
        throw e
    } catch (e: SignedOut) {
        throw e
    } catch (_: Exception) {
        null
    }
}

internal suspend fun loadCopyRanking(get: suspend (String) -> Any): List<JSONObject> =
    (get("/api/traders?size=8") as? JSONObject)?.optJSONArray("rows").list()

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CopyWizard(api: Api, source: CopyWizardSource, initial: CopyDraft, editId: Int?, signedOut: () -> Unit, open: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable { mutableStateOf(initial) }
    var step by rememberSaveable { mutableIntStateOf(copyInitialStep(editId, source.leader != null, initial.account)) }
    var profiles by remember { mutableStateOf(source.profiles) }
    var leader by remember { mutableStateOf(source.leader) }
    var selectedAccount by rememberSaveable { mutableStateOf(initial.account?.toString() ?: "new") }
    var createdId by rememberSaveable { mutableStateOf<Int?>(null) }
    val submission = remember { CopyWizardSubmission() }
    val busy by submission.sending.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    LaunchedEffect(step) { scroll.scrollTo(0) }

    fun advance() {
        if (submission.sending.value) return
        error = null
        if (step == 2) {
            error = draft.sizingError()
            if (error == null) step = 3
            return
        }
        val wallet = draft.leader.trim().lowercase(Locale.ROOT)
        if (!copyWallet.matches(wallet)) {
            error = "Не удалось найти трейдера с таким адресом"
            return
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                submission.run {
                    val details = lookupCopyLeader(wallet, api::get) ?: error("Не удалось найти трейдера с таким адресом")
                    val account = if (selectedAccount == "new") {
                        val saved = createdId ?: (api.post("/api/copy/profile",
                            JSONObject().put("name", draft.nickname.trim().takeIf(String::isNotBlank)?.let { "Копии: $it" } ?: "Профиль копирования")) as JSONObject)
                            .getInt("id").also { createdId = it }
                        profiles = api.arr("/api/copy/profiles").list()
                        selectedAccount = saved.toString()
                        saved
                    } else selectedAccount.toInt()
                    draft = draft.copy(leader = wallet, nickname = draft.nickname.trim(), account = account)
                    leader = details
                    step = 2
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                error = e.message
            }
        }
    }

    fun save() {
        if (submission.sending.value) return
        val payload = runCatching { draft.payload(editId) }.getOrElse { error = it.message; return }
        error = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                submission.run {
                    api.post(copyTradeMutation(editId), payload)
                    Toast.makeText(context, if (editId == null) "Копирование запущено. Новые сделки трейдера будут повторяться." else "Настройки копии сохранены", Toast.LENGTH_SHORT).show()
                    open(copyProfileRoute(payload.getInt("account")))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                error = e.message
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(scroll).imePadding().padding(bottom = LocalSiteDockClearance.current).padding(14.dp), verticalArrangement = rowGap) {
        Text("‹ Копирование", Modifier.clickable(enabled = !busy) { open(copyProfileRoute(draft.account)) }, color = Nb.muted, fontSize = 13.sp)
        Text(if (editId == null) "Копировать трейдера" else "Изменить копию", color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 27.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Трейдер", "Размер", "Правила").forEachIndexed { i, title ->
                val index = i + 1
                Text("${if (index < step) "✓" else index}  $title", Modifier.clip(CircleShape)
                    .background(if (index == step) Nb.brandSoft else Nb.bg2).padding(9.dp), color = Nb.text2, fontSize = 13.sp)
            }
        }
        NbCard {
            SectionTitle(listOf("1. Выберите трейдера", "2. Размер сделки", "3. Правила")[step - 1])
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (step) {
                    1 -> CopyTraderStep(api, draft, { draft = it }, profiles, selectedAccount, { selectedAccount = it }, busy, signedOut)
                    2 -> CopySizeStep(draft) { draft = it }
                    else -> CopyRuleStep(draft) { draft = it }
                }
                if (error != null) Text(error.orEmpty(), color = Nb.red, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val previous = copyPreviousStep(step, editing = editId != null)
                    if (previous == null) Spacer(Modifier.width(1.dp))
                    else NbSheetButton("Назад", enabled = !busy, primary = false) {
                        if (!submission.sending.value) {
                            error = null
                            step = previous
                        }
                    }
                    if (step < 3) NbSheetButton("Далее", enabled = !busy, onClick = ::advance)
                    else NbSheetButton(if (editId == null) "Начать копирование" else "Сохранить", enabled = !busy, onClick = ::save)
                }
            }
        }
        CopyWizardSummary(draft, leader, profiles.firstOrNull { it.optInt("id") == draft.account })
    }
}

@Composable
private fun CopyTraderStep(api: Api, draft: CopyDraft, update: (CopyDraft) -> Unit, profiles: List<JSONObject>, account: String, select: (String) -> Unit, busy: Boolean, signedOut: () -> Unit) {
    val ranking = rememberLoad("copy-top-8", onSignedOut = signedOut) { loadCopyRanking(api::get) }
    CopyField("Адрес кошелька", draft.leader, { update(draft.copy(leader = it)) }, "0x…", KeyboardType.Ascii, enabled = !busy)
    Text("или выберите из рейтинга", color = Nb.muted, fontSize = 12.sp)
    if (ranking.data == null && ranking.error == null) repeat(3) { Placeholder(14) }
    val rows = ranking.data.orEmpty()
    if (ranking.data != null && rows.isEmpty()) Text("Рейтинг ещё загружается.", color = Nb.muted, fontSize = 12.sp)
    rows.forEach { row ->
        val wallet = row.optString("wallet")
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (draft.leader == wallet) Nb.brandSoft else Nb.bg2)
            .clickable(enabled = !busy, role = Role.Button) { update(draft.copy(leader = wallet)) }.padding(9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TeamAvatar(row, 26.dp)
            Text(Fmt.nameOf(row.optString("name"), wallet), Modifier.weight(1f), color = Nb.text2, fontSize = 13.sp)
            val pnl = row.portfolioValue("pnl")
            if (pnl != null) Text(Fmt.wholeMoney(pnl, signed = true), color = portfolioTone(pnl), fontSize = 13.sp)
        }
    }
    CopyField("Имя для копии (необязательно)", draft.nickname, { update(draft.copy(nickname = it.take(60))) }, "Как подписать трейдера", enabled = !busy)
    Text("Профиль копирования", color = Nb.text2, fontSize = 13.sp)
    NbSelect(profiles.map { it.optInt("id").toString() to "${it.optString("name")} — ${portfolioMoney(it.portfolioValue("cash"))} свободно" } + ("new" to "+ Новый профиль…"),
        account, select, enabled = !busy, label = "Профиль копирования", preferBelow = true)
}

@Composable
private fun CopySizeStep(draft: CopyDraft, update: (CopyDraft) -> Unit) {
    SiteOptions(listOf("fixed" to "Фиксированная сумма", "percent" to "Процент"), draft.sizing) { update(draft.copy(sizing = it)) }
    val fixed = draft.sizing == "fixed"
    Text(if (fixed) "Одна и та же сумма на каждую покупку лидера." else "Доля от суммы сделки лидера.", color = Nb.muted, fontSize = 12.sp)
    CopyField(if (fixed) "Сумма на сделку" else "Процент от сделки лидера", if (fixed) draft.amount else draft.percent,
        { update(if (fixed) draft.copy(amount = it) else draft.copy(percent = it)) }, keyboard = if (fixed) KeyboardType.Decimal else KeyboardType.Number)
    CopyChips(listOf(10, 25, 50, 100).map { it.toString() to if (fixed) "$$it" else "$it%" },
        copyNumber(if (fixed) draft.amount else draft.percent)?.let(::copyDecimal)) {
        update(if (fixed) draft.copy(amount = it) else draft.copy(percent = it))
    }
    Text(if (fixed) "Минимум $1,1 — у Polymarket минимальная покупка $1 плюс комиссия."
        else "Лидер купил на $1 000, при 10% вы купите на $100. Покупки меньше $1 пропускаются.", color = Nb.muted, fontSize = 12.sp)
}

@Composable
private fun CopyRuleStep(draft: CopyDraft, update: (CopyDraft) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            CopyField("Лимит на сделку, $", draft.max, { update(draft.copy(max = it)) }, "Без лимита", KeyboardType.Decimal)
            Text("Максимум покупок в одном рынке за день", color = Nb.muted, fontSize = 11.5.sp)
        }
        Column(Modifier.weight(1f)) {
            CopyField("Дневной лимит, $", draft.daily, { update(draft.copy(daily = it)) }, "Без лимита", KeyboardType.Decimal)
            Text("Максимум всех покупок копии за сутки (UTC)", color = Nb.muted, fontSize = 11.5.sp)
        }
    }
    Text("Диапазон цен", color = Nb.text2, fontSize = 13.sp)
    CopyChips(copyRanges.map { it.key to it.title }, draft.range()) { key -> update(draft.pick(copyRanges.first { it.key == key })) }
    if (draft.range() == "custom") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) { CopyField("От, $", draft.low, { update(draft.copy(low = it, custom = true)) }, keyboard = KeyboardType.Decimal) }
        Column(Modifier.weight(1f)) { CopyField("До, $", draft.high, { update(draft.copy(high = it, custom = true)) }, keyboard = KeyboardType.Decimal) }
    }
    Text("Покупки лидера по цене вне диапазона пропускаются.", color = Nb.muted, fontSize = 12.sp)
    Text("Проскальзывание", color = Nb.text2, fontSize = 13.sp)
    CopyChips(copySlippage, draft.slip) { update(draft.copy(slip = it)) }
    Text("Насколько ваша цена может быть хуже цены лидера.", color = Nb.muted, fontSize = 12.sp)
    CopyToggle("Уведомлять о скопированных и неудачных сделках", draft.notify) { update(draft.copy(notify = it)) }
}

@Composable
private fun CopyWizardSummary(draft: CopyDraft, leader: JSONObject?, profile: JSONObject?) {
    val stats = leader?.optJSONObject("stats")
    val pnl = leader?.optJSONObject("overall")?.portfolioValue("pnl")
    val statsRows = listOf(
        "Трейдер" to Fmt.nameOf(draft.nickname.ifBlank { stats?.optString("name").orEmpty() }, draft.leader).ifBlank { "—" },
        "Профиль" to (profile?.let { "${it.optString("name")} · ${portfolioMoney(it.portfolioValue("cash"))} свободно" } ?: "—"),
        "Размер" to if (draft.sizing == "fixed") "${portfolioMoney(copyNumber(draft.amount))} на сделку" else "${draft.percent}% от сделки лидера",
        "Лимит на сделку" to (copyNumber(draft.max)?.let { portfolioMoney(it) } ?: "Без лимита"),
        "Дневной лимит" to (copyNumber(draft.daily)?.let { portfolioMoney(it) } ?: "Без лимита"),
        "Диапазон цен" to if (draft.low.isBlank() && draft.high.isBlank()) "Любой" else "${portfolioPrice(copyNumber(draft.low) ?: 0.0)} – ${portfolioPrice(copyNumber(draft.high) ?: 1.0)}",
        "Проскальзывание" to when (draft.slip) { "any" -> "Любое"; "0" -> "Точная цена"; else -> "${draft.slip}%" },
        "Уведомления" to if (draft.notify) "Включены" else "Выключены",
    )
    NbCard {
        SectionTitle("Сводка")
        statsRows.forEach { (caption, value) -> CopyFigure(caption, value) }
        if (leader != null) {
            CopyFigure("PnL трейдера", pnl?.let { Fmt.wholeMoney(it, signed = true) } ?: "—")
            CopyFigure("Win rate", stats?.portfolioValue("win_rate")?.let { String.format(Locale.ROOT, "%.1f%%", it) } ?: "—")
        }
    }
}

@Composable
internal fun CopyField(label: String, value: String, change: (String) -> Unit, hint: String = "", keyboard: KeyboardType = KeyboardType.Text, enabled: Boolean = true) {
    val shape = RoundedCornerShape(10.dp)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Nb.text2, fontSize = 13.sp)
        BasicTextField(value, change, Modifier.fillMaxWidth().heightIn(min = 38.dp).clip(shape).background(Nb.bg2)
            .border(1.dp, Nb.line, shape).semantics { contentDescription = label }, enabled = enabled, singleLine = true,
            cursorBrush = SolidColor(Nb.brand), textStyle = TextStyle(color = Nb.text, fontSize = 15.sp),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard), decorationBox = { input ->
                Box(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                    if (value.isEmpty() && hint.isNotEmpty()) Text(hint, color = Nb.muted, fontSize = 14.sp)
                    input()
                }
            })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CopyChips(values: List<Pair<String, String>>, selected: String?, select: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        values.forEach { (key, title) ->
            Text(title, Modifier.clip(CircleShape).background(if (key == selected) Nb.brandSoft else Nb.bg2)
                .border(1.dp, if (key == selected) Nb.brand else Nb.line, CircleShape)
                .clickable(role = Role.RadioButton) { select(key) }.padding(10.dp), color = Nb.text2, fontSize = 12.5.sp)
        }
    }
}

@Composable
internal fun CopyToggle(title: String, selected: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Switch) { change(!selected) },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(37.dp, 20.dp).clip(CircleShape).then(if (selected) Modifier.background(Nb.grad) else Modifier.background(Nb.cardTop))) {
            Box(Modifier.align(if (selected) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 3.dp)
                .size(14.dp).background(if (selected) Nb.text else Nb.muted, CircleShape))
        }
        Text(title, color = Nb.text2, fontSize = 13.sp)
    }
}

@Composable
internal fun CopyFigure(caption: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(caption, Modifier.weight(1f), color = Nb.muted, fontSize = 12.sp)
        Text(value, color = Nb.text2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
