package com.kontur.market

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

private val copyTabs = listOf("copies" to "Копии", "positions" to "Позиции", "activity" to "Журнал", "settings" to "Настройки")
private val copyStatuses = listOf("" to "Все", "filled" to "Исполнено", "skipped" to "Пропущено", "failed" to "Ошибка")

internal fun copyTab(value: String?) = copyTabs.firstOrNull { it.first == value }?.first ?: "copies"
internal fun copyStatusFilter(value: String?) = copyStatuses.firstOrNull { it.first == value }?.first.orEmpty()
internal fun copySelectedProfile(profiles: List<JSONObject>, id: Int) = profiles.firstOrNull { it.optInt("id") == id } ?: profiles.firstOrNull()
internal fun copyTabRequest(id: Int, tab: String, status: String) = when (tab) {
    "positions" -> "/api/account/positions?id=$id&status=open"
    "activity" -> "/api/copy/events?account=$id&status=${copyStatusFilter(status)}"
    "settings" -> null
    else -> "/api/copy/trades?account=$id"
}
internal enum class CopyRecord(val path: String) { Profile("profile"), Trade("trade") }

internal data class CopyWrite(val path: String, val body: JSONObject)

internal fun copyPause(record: CopyRecord, id: Int, paused: Boolean) =
    CopyWrite("/api/copy/${record.path}/pause", JSONObject().put("id", id).put("paused", paused))

internal fun copyDelete(record: CopyRecord, id: Int) =
    CopyWrite("/api/copy/${record.path}/delete", JSONObject().put("id", id))

internal fun copyRename(id: Int, name: String) =
    CopyWrite("/api/copy/profile/rename", JSONObject().put("id", id).put("name", name.trim()))

internal fun copyTransferPart(cash: Double, part: Int): String =
    BigDecimal.valueOf(cash.coerceAtLeast(0.0)).multiply(BigDecimal.valueOf(part.toLong()))
        .movePointLeft(2).setScale(2, RoundingMode.FLOOR).stripTrailingZeros().toPlainString()

internal fun copyTransferAmount(input: String, minimum: Double): Double? {
    val decimal = input.trim().replace(',', '.').toBigDecimalOrNull() ?: return null
    return decimal.takeIf { it >= BigDecimal.valueOf(minimum) && it.stripTrailingZeros().scale() <= 2 }
        ?.toDouble()?.takeIf(Double::isFinite)
}

internal suspend fun Api.transferCopyCash(id: Int, amount: Double) {
    post("/api/account/transfer", JSONObject().put("id", id).put("amount", amount))
}

internal suspend fun createFundedCopyProfile(
    name: String,
    amount: Double,
    previousId: Int?,
    onCreated: (Int) -> Unit,
    post: suspend (String, JSONObject) -> Any,
): Int {
    val id = previousId ?: (post("/api/copy/profile", JSONObject().put("name", name.trim())) as JSONObject)
        .getInt("id").also(onCreated)
    if (amount > 0) post("/api/account/transfer", JSONObject().put("id", id).put("amount", amount))
    return id
}

@Composable
internal fun ProfileName(
    api: Api,
    account: JSONObject?,
    close: () -> Unit,
    done: () -> Unit,
    signedOut: () -> Unit,
    onCreated: (Int) -> Unit = {},
    mainCash: Double = 0.0,
) {
    val ctx = LocalContext.current
    val noticeBoard = LocalUndo.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(account?.optString("name").orEmpty()) }
    var amount by rememberSaveable { mutableStateOf("") }
    var created by rememberSaveable { mutableStateOf<Int?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val fund = if (amount.isBlank()) 0.0 else copyTransferAmount(amount, 0.0)
    fun saveProfile() {
        if (busy || fund == null) return
        busy = true
        error = null
        scope.launch {
            try {
                if (account != null) {
                    val write = copyRename(account.getInt("id"), name)
                    api.post(write.path, write.body)
                } else {
                    val id = createFundedCopyProfile(name, fund, created, { created = it }, api::post)
                    noticeBoard.tell(ctx, "Профиль создан")
                    onCreated(id)
                }
                done()
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                error = if (created != null) "Профиль уже создан, перевод не выполнен: ${e.message}. Измените сумму и повторите перевод или укажите 0, чтобы открыть профиль." else e.message
            } finally {
                busy = false
            }
        }
    }

    NbSheet(if (account == null) "Новый профиль копирования" else "Название профиля", close, canDismiss = { !busy }, footer = {
        SheetActionFooter {
            BrandButton(
                if (busy) "Сохраняем…" else if (account != null) "Сохранить" else
                    if (created == null) "Создать профиль" else "Продолжить с созданным профилем",
                Modifier.fillMaxWidth(),
                enabled = name.isNotBlank() && fund != null,
                busy = busy,
                onClick = ::saveProfile,
            )
        }
    }) {
        CopyField("Название", name, { name = it.take(40) }, "Например, Политика", enabled = !busy && created == null)
        if (account == null) {
            CopyField("Перевести с основного счёта, $", amount, { amount = it }, "0", KeyboardType.Decimal, !busy)
            Text("Свободно на основном счёте: ${portfolioMoney(mainCash)}", color = Nb.muted, fontSize = 13.sp)
        }
        error?.let { Text(it, color = Nb.red, fontSize = 13.sp) }
    }
}

@Composable
internal fun CopyProfileScreen(
    api: Api,
    id: Int,
    signedOut: () -> Unit,
    open: (String) -> Unit,
    route: String = "",
    mainCash: Double = 0.0,
    onAccountChanged: () -> Unit = {},
) {
    val uri = remember(route) { Uri.parse(route) }
    var tab by rememberSaveable(id, route) { mutableStateOf(copyTab(uri.getQueryParameter("tab"))) }
    var status by rememberSaveable(id, route) { mutableStateOf(copyStatusFilter(uri.getQueryParameter("status"))) }
    val profiles = rememberLoad("copy-profiles", onSignedOut = signedOut) { api.arr("/api/copy/profiles").list() }
    val profileId = profiles.data?.let { copySelectedProfile(it, id)?.optInt("id") } ?: 0
    val rows = rememberLoad(profileId, tab, status, onSignedOut = signedOut) {
        val path = copyTabRequest(profileId, tab, status)
        if (profileId <= 0 || path == null) emptyList() else api.arr(path).list()
    }
    CopyProfileBody(
        api, id, profiles, rows, tab, status, signedOut, open,
        selectTab = { tab = it; status = "" },
        selectStatus = { status = it },
        mainCash = mainCash,
        onAccountChanged = onAccountChanged,
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun CopyProfileBody(
    api: Api,
    id: Int,
    profiles: Loaded<List<JSONObject>>,
    rows: Loaded<List<JSONObject>>,
    tab: String,
    status: String,
    signedOut: () -> Unit,
    open: (String) -> Unit,
    selectTab: (String) -> Unit,
    selectStatus: (String) -> Unit,
    mainCash: Double = 0.0,
    onAccountChanged: () -> Unit = {},
) {
    val context = LocalContext.current
    val noticeBoard = LocalUndo.current
    val privacy = remember(context) { context.getSharedPreferences("copy_display", 0) }
    var hidden by remember { mutableStateOf(privacy.getBoolean("hideCopy", false)) }
    var dialog by rememberSaveable(id) { mutableStateOf("") }
    var deleting by rememberSaveable(id) { mutableStateOf<Int?>(null) }
    val sale = rememberSaveable(id, api.base, saver = PortfolioSaleDraft.Saver) { PortfolioSaleDraft() }
    val drafts = rememberSaveable(saver = AccountMoneyDrafts.Saver) { AccountMoneyDrafts() }
    val data = profiles.data
    val profile = data?.let { copySelectedProfile(it, id) }
    val profileId = profile?.optInt("id") ?: 0
    val scope = rememberCoroutineScope()
    val drawers = remember(profileId) { PortfolioPositionDrawers() }
    val activity = remember(profileId) { mutableStateListOf<String>() }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun refresh() { profiles.refresh(); rows.refresh() }
    fun accountChanged() { refresh(); onAccountChanged() }
    fun mutate(write: CopyWrite, message: String, done: () -> Unit = ::refresh) {
        if (sending) return
        sending = true
        error = null
        scope.launch {
            try {
                api.post(write.path, write.body)
                noticeBoard.tell(context, message)
                done()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                error = e.message
                noticeBoard.tell(context, error, error = true)
            } finally {
                sending = false
            }
        }
    }
    val profileVisible = dialog.isEmpty() && deleting == null && sale.target == null
    if (profileVisible && tab == "positions") drawers.BackLayers()
    if (profileVisible && tab == "activity") SiteRevealRows(activity) { activity.remove(it) }
    SitePullBox(isRefreshing = data != null && (profiles.busy || rows.busy), onRefresh = ::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp).withPanelInset(), verticalArrangement = rowGap) {
            if (profile == null) {
                item {
                    when {
                        profiles.error != null -> ErrorCard(profiles.error.orEmpty(), profiles::refresh)
                        data == null -> TableSkeleton()
                        else -> CopyEmptyStart { dialog = "new" }
                    }
                }
                return@LazyColumn
            }
            item("copy-profile-header") {
                Column(verticalArrangement = rowGap) {
                    Eyebrow("Nebula / Виртуальное копирование")
                    Text("Копирование", color = Nb.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    NbSelect(
                        data.orEmpty().map { it.optInt("id").toString() to (it.optString("name") + if (hidden) " · ••••" else " · ${portfolioMoney(it.portfolioValue("total"))}") } + ("new" to "Новый профиль"),
                        profileId.toString(), onSelect = {
                            if (it == "new") dialog = "new" else it.toIntOrNull()?.takeIf { target -> target != profileId }?.let { open(copyProfileRoute(it)) }
                        }, label = profile.optString("name"),
                    )
                    BrandButton("Копировать трейдера", Modifier.fillMaxWidth()) { open("/copy-trading/new?account=$profileId") }
                }
            }
            item("copy-profile-summary") {
                val paused = profile.optBoolean("paused")
                CopyBalance(profile, hidden, sending, {
                    hidden = !hidden
                    privacy.edit().putBoolean("hideCopy", hidden).apply()
                }, { dialog = it }) {
                    mutate(copyPause(CopyRecord.Profile, profileId, it),
                        if (it) "Копирование профиля на паузе" else "Копирование возобновлено")
                }
            }
            item("copy-tabs") { SiteScrollableSegment(copyTabs, tab, selectTab) }
            error?.let { message -> item("copy-write-error") { Text(message, color = Nb.red) } }
            if (tab == "settings") {
                item("copy-settings") {
                    CopyProfileSettings(profile, sending, { name ->
                        mutate(copyRename(profileId, name),
                            "Профиль переименован")
                    }, { dialog = "out" }, { dialog = "delete" })
                }
                return@LazyColumn
            }
            if (tab == "activity") item("copy-status") { SiteScrollableSegment(copyStatuses, status, selectStatus) }
            val shown = rows.data
            when {
                shown == null -> item("copy-loading") {
                    val problem = rows.error
                    if (problem == null) TableSkeleton() else CopyInlineError(problem)
                }
                shown.isEmpty() -> item("copy-empty") {
                    when (tab) {
                        "positions" -> Empty("Открытых позиций нет", "Позиции появятся, когда трейдер совершит сделку, которую профиль скопирует.")
                        "activity" -> Text("Событий пока нет. Здесь появятся скопированные, пропущенные и неудачные сделки.", color = Nb.muted)
                        else -> Column(verticalArrangement = rowGap) {
                            Empty("Нет копий", "Добавьте трейдера, чтобы начать копировать его сделки.")
                            BrandButton("Копировать трейдера", Modifier.fillMaxWidth()) { open("/copy-trading/new?account=$profileId") }
                            CopyHow()
                        }
                    }
                }
                tab == "positions" -> items(shown) { row ->
                    NbCard {
                        PortfolioOpenPosition(
                            row, api, signedOut, profile.optDouble("total", 0.0), System.currentTimeMillis() / 1000,
                            drawers, { sale.open(profileId, row) }, open, initialSwipe = null,
                        )
                    }
                }
                tab == "activity" -> {
                    val delay = copyDelaySummary(shown)
                    if (delay != null) item("copy-delay") { Text(delay, color = Nb.muted, fontSize = 12.sp) }
                    itemsIndexed(shown, key = { index, row -> "copy-event-${row.optString("id").ifEmpty { "at-$index" }}" }) { index, row ->
                        val key = row.optString("id").ifEmpty { "at-$index" }
                        NbCard {
                            TraderCopyActivityRow(row, key in activity, { if (!activity.remove(key)) activity.add(key) }, open)
                        }
                    }
                }
                else -> items(shown, key = { "copy-trade-${it.optInt("id")}" }) { row ->
                    val rowId = row.optInt("id")
                    CopyTradeCard(row, sending, open,
                        { paused ->
                            mutate(copyPause(CopyRecord.Trade, rowId, paused),
                                if (paused) "Копия на паузе" else "Копия возобновлена")
                        }, { deleting = rowId })
                }
            }
        }
    }
    when (dialog) {
        "new" -> ProfileName(api, null, { dialog = "" }, ::accountChanged, signedOut,
            onCreated = { open(copyProfileRoute(it)) }, mainCash = mainCash)
        "transfer" -> if (profile != null) CopyTransfer(api, profile, mainCash, { dialog = "" }, ::accountChanged, signedOut)
        "in", "out" -> if (profile != null) AccountMoneyDialog(api,
            if (dialog == "in") AccountMoneyAction.Deposit else AccountMoneyAction.Withdraw,
            profileId, drafts, { dialog = "" }, ::accountChanged, signedOut)
        "delete" -> if (profile != null) NbConfirmSheet(
            "Удалить профиль?", "Профиль «${profile.optString("name")}» и все его копии будут удалены.",
            { dialog = "" }, confirmText = "Удалить", danger = true,
        ) {
            dialog = ""
            mutate(copyDelete(CopyRecord.Profile, profileId), "Профиль удалён") {
                accountChanged()
                open(copyProfileRoute(null))
            }
        }
    }
    deleting?.let { rowId ->
        NbConfirmSheet(
            "Удалить копию?", "Новые сделки трейдера больше не будут копироваться. Открытые позиции останутся в профиле.",
            { deleting = null }, confirmText = "Удалить", danger = true,
        ) {
            deleting = null
            mutate(copyDelete(CopyRecord.Trade, rowId), "Копия удалена")
        }
    }
    PortfolioSaleDraftSheet(sale, api, profileId, data != null, if (tab == "positions") rows.data else emptyList(),
        ::accountChanged, signedOut)
}

@Composable
internal fun CopyLink(api: Api, uri: Uri, signedOut: () -> Unit, close: () -> Unit) {
    CopyWizardScreen(api, uri, signedOut) { close() }
}

@Composable
private fun CopyEmptyStart(create: () -> Unit) {
    Column(verticalArrangement = rowGap) {
        Text("Копирование сделок", color = Nb.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Автоматически повторяйте сделки выбранных трейдеров Polymarket на виртуальном счёте. Сделки лидеров проверяются каждые 30 секунд.", color = Nb.muted)
        NbCard {
            SectionTitle("Создайте профиль копирования")
            Text("У профиля свой баланс и свои правила. Переведите на него деньги с основного счёта и добавьте трейдеров.", color = Nb.text2)
            Gap(10)
            BrandButton("Новый профиль", Modifier.fillMaxWidth(), onClick = create)
        }
        CopyHow()
    }
}

@Composable
private fun CopyHow() {
    NbCard {
        SectionTitle("Как это работает")
        CopyFigure("Выберите трейдера", "Адрес кошелька или трейдер из рейтинга.")
        CopyFigure("Задайте размер", "Фиксированная сумма на сделку или процент от сделки лидера.")
        CopyFigure("Настройте правила", "Лимиты, диапазон цен, проскальзывание и уведомления.")
        Gap(8)
        Text("Копируются только новые сделки лидера после запуска. Продажи лидера повторяются пропорционально. Комиссии — как на Polymarket.", color = Nb.muted, fontSize = 12.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CopyBalance(profile: JSONObject, hidden: Boolean, busy: Boolean, toggle: () -> Unit, money: (String) -> Unit, pause: (Boolean) -> Unit) {
    val paused = profile.optBoolean("paused")
    NbCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Капитал профиля", color = Nb.muted)
            NbBadge(if (paused) "Пауза" else "Активен", if (paused) BadgeTone.WARNING else BadgeTone.SUCCESS)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (hidden) "••••••" else portfolioMoney(profile.portfolioValue("total")), Modifier.weight(1f),
                color = Nb.text, fontSize = 29.sp, fontWeight = FontWeight.Bold)
            TextButton(toggle) { Text(if (hidden) "Показать баланс" else "Скрыть баланс") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NbSoftKey("Пополнить", small = true) { money("in") }
            NbSoftKey("Перевести с основного", small = true) { money("transfer") }
            NbSoftKey("Вывести", small = true) { money("out") }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Доступно" to "cash", "Вложено" to "invested", "Стоимость позиций" to "positions",
                "Открытый результат" to "unrealized", "Результат профиля" to "profit").forEachIndexed { index, (label, field) ->
                val value = profile.portfolioValue(field)
                Figure(label, if (hidden) "••••" else portfolioMoney(value, index >= 3),
                    color = if (index >= 3 && !hidden) portfolioTone(value) else Nb.text)
            }
        }
        CopyToggle("Пауза для всех копий", paused) { if (!busy) pause(it) }
    }
}

@Composable
private fun CopyTransfer(api: Api, profile: JSONObject, cash: Double, close: () -> Unit, done: () -> Unit, signedOut: () -> Unit) {
    val context = LocalContext.current
    val noticeBoard = LocalUndo.current
    val scope = rememberCoroutineScope()
    var amount by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val value = copyTransferAmount(amount, .01)
    fun transfer() {
        if (busy || value == null) return
        busy = true
        error = null
        scope.launch {
            try {
                api.transferCopyCash(profile.getInt("id"), value)
                noticeBoard.tell(context, "Средства переведены")
                done()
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

    NbSheet("Перевод с основного счёта", close, canDismiss = { !busy }, footer = {
        SheetActionFooter {
            BrandButton("Перевести", Modifier.fillMaxWidth(), !busy && value != null, onClick = ::transfer)
        }
    }) {
        Text("В профиль «${profile.optString("name")}»", color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        CopyFigure("Свободно на основном счёте", portfolioMoney(cash))
        CopyField("Сумма, $", amount, { amount = it }, keyboard = KeyboardType.Decimal, enabled = !busy)
        CopyChips(listOf("25" to "25%", "50" to "50%", "100" to "Всё"), null) { if (!busy) amount = copyTransferPart(cash, it.toInt()) }
        error?.let { Text(it, color = Nb.red) }
    }
}

@Composable
private fun CopyProfileSettings(profile: JSONObject, busy: Boolean, rename: (String) -> Unit, withdraw: () -> Unit, delete: () -> Unit) {
    var name by rememberSaveable(profile.optString("name")) { mutableStateOf(profile.optString("name")) }
    Column(verticalArrangement = rowGap) {
        NbCard {
            SectionTitle("Название профиля")
            CopyField("Название профиля", name, { name = it.take(40) }, enabled = !busy)
            BrandButton("Сохранить", Modifier.fillMaxWidth(), !busy && name.isNotBlank()) { rename(name.trim()) }
        }
        NbCard {
            SectionTitle("Вывести средства")
            Text("Свободные средства профиля (${portfolioMoney(profile.portfolioValue("cash"))}) вернутся на основной счёт.", color = Nb.muted)
            Gap(8); NbSoftKey("Вывести на основной счёт", small = true, onClick = withdraw)
        }
        NbCard {
            SectionTitle("Удалить профиль")
            Text("Все копии профиля будут остановлены, остаток вернётся на основной счёт. Сначала продайте открытые позиции.", color = Nb.muted)
            Gap(8); NbSoftKey("Удалить профиль", small = true, ink = Nb.red, busy = busy, onClick = delete)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CopyTradeCard(row: JSONObject, busy: Boolean, open: (String) -> Unit, pause: (Boolean) -> Unit, delete: () -> Unit) {
    val wallet = row.optString("leader")
    val name = row.optString("nickname").takeIf { it.isNotBlank() && it != "null" }
        ?: Fmt.nameOf(row.optString("leader_name"), wallet)
    val inactive = row.optBoolean("paused")
    NbCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(Modifier.weight(1f).traderLinkPreview(wallet).clickable { open("/traders/${Uri.encode(wallet)}") },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                TeamAvatar(JSONObject().put("wallet", wallet).put("image", row.optString("leader_image")).put("name", name), 36.dp)
                Column {
                    Text(name, fontWeight = FontWeight.SemiBold, color = Nb.text)
                    Text(Fmt.nameOf("", wallet), color = Nb.muted, fontSize = 12.sp)
                }
            }
            NbBadge(if (inactive) "Пауза" else "Активна", if (inactive) BadgeTone.WARNING else BadgeTone.SUCCESS)
        }
        val minimum = row.portfolioValue("price_min")
        val maximum = row.portfolioValue("price_max")
        val slip = row.portfolioValue("slippage")
        val daily = row.portfolioValue("daily_limit")
        Gap(8)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            CopyFigure("Размер", if (row.optString("sizing") == "fixed") "${portfolioMoney(row.portfolioValue("amount"))} на сделку"
                else "${portfolioShares(row.portfolioValue("percent"))}% от сделки")
            CopyFigure("Лимит на сделку", row.portfolioValue("max_per_trade")?.let { portfolioMoney(it) } ?: "Без лимита")
            CopyFigure("Дневной лимит", if (daily == null) "Без лимита" else "${portfolioMoney(row.portfolioValue("spent_today"))} / ${portfolioMoney(daily)}")
            CopyFigure("Цены", if (minimum == null && maximum == null) "Любые" else "${portfolioPrice(minimum ?: 0.0)}–${portfolioPrice(maximum ?: 1.0)}")
            CopyFigure("Проскальзывание", when (slip) { null -> "Любое"; 0.0 -> "Точная цена"; else -> "${portfolioShares(slip * 100)}%" })
            CopyFigure("Исполнено", "${row.optInt("filled")} из ${row.optInt("events")}")
            CopyFigure("Потрачено / получено", "${portfolioMoney(row.portfolioValue("spent"))} / ${portfolioMoney(row.portfolioValue("received"))}")
            CopyFigure("Проверка", row.portfolioValue("last_check")?.takeIf { it > 0 }?.let(::copyDate) ?: "ожидает")
        }
        row.optString("last_error").takeIf { it.isNotBlank() && it != "null" }?.let { Text(it, color = Nb.red, fontSize = 12.sp) }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NbSoftKey("Изменить", small = true, enabled = !busy) { open("/copy-trading/new?edit=${row.optInt("id")}") }
            NbSoftKey(if (inactive) "Возобновить" else "Пауза", small = true, enabled = !busy) { pause(!inactive) }
            NbSoftKey("Удалить", small = true, ink = Nb.red, enabled = !busy, onClick = delete)
        }
    }
}

@Composable
private fun CopyInlineError(message: String) {
    NbCard {
        Text("Не удалось загрузить данные", color = Nb.text, fontWeight = FontWeight.SemiBold)
        Text(message, color = Nb.red, fontSize = 13.sp)
    }
}
