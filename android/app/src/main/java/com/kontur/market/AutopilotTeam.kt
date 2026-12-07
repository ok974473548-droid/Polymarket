@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.kontur.market

import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

private val teamIcons = mapOf(
    "sparkle" to "M12 3v4M12 17v4M3 12h4M17 12h4M6 6l2.5 2.5M15.5 15.5 18 18M6 18l2.5-2.5M15.5 8.5 18 6",
    "arrow" to "M5 12h14m-6-6 6 6-6 6",
    "pin" to "M9 4h6l-1 6 3 3H7l3-3zM12 13v8",
    "swap" to "M7 4 3 8l4 4M3 8h14M17 20l4-4-4-4M21 16H7",
    "ban" to "M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0M6 6l12 12",
    "info" to "M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0M12 11v6M12 7.5v.5",
    "pause" to "M7 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM15 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z",
    "x" to "M18 6 6 18M6 6l12 12",
    "plus" to "M12 5v14M5 12h14",
    "alert" to "M12 3 2 21h20zM12 10v5M12 18v.5",
).mapValues { (name, path) ->
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(path), fill = null, stroke = SolidColor(Color.White), strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ).build()
}

private val gold = Color(0xFFA17517)
private val teamWell = Color(0x091C1726)
private val teamLine = Color(0x2E7048E0)
private val teamLink = Color(0xFF1C1726)
private val pathSteps = listOf("candidates", "bench", "roster")
private val walletPattern = Regex("0x[0-9a-fA-F]{40}")
internal fun isTeamAddress(value: String) = walletPattern.matches(value)
private val ru = Locale("ru", "RU")

private fun JSONObject.number(key: String) = optDouble(key).takeIf { it.isFinite() }
private fun JSONObject.objects(key: String) = optJSONArray(key).list()
private fun JSONObject.strings(key: String): List<String> = optJSONArray(key)?.let { a ->
    List(a.length()) { a.optString(it) }
}.orEmpty()
private fun JSONObject.wallet() = optString("wallet")
private fun JSONObject.displayName() = Fmt.nameOf(optString("name"), wallet())
private fun num(v: Double?, digits: Int = 0, minimum: Int = 0): String {
    if (v == null) return "—"
    return NumberFormat.getNumberInstance(ru).apply {
        maximumFractionDigits = digits
        minimumFractionDigits = minimum
    }.format(v)
}
private fun pct(v: Double?, signed: Boolean = false): String {
    if (v == null) return "—"
    return (if (signed && v > 0) "+" else "") + num(v * 100, if (signed) 1 else 0, if (signed) 1 else 0) + "%"
}
private fun money(v: Double?, signed: Boolean = false): String {
    if (v == null) return "—"
    if (DisplayPrefs.masked) return "••••"
    return (if (v < 0) "-" else if (signed) "+" else "") + "$" + num(kotlin.math.abs(v), 2, 2)
}
private fun moneyTone(v: Double?) = if (v == null) Nb.text else if (v < 0) Nb.red else Nb.green
private fun teamNow() = System.currentTimeMillis() / 1000.0
private fun daysSince(ts: Double, now: Double) = if (ts > 0) ((now - ts) / 86400).toInt().coerceAtLeast(0) else 0
private fun date(ts: Double, pattern: String) = if (ts <= 0) "—" else SimpleDateFormat(pattern, ru).format(Date((ts * 1000).toLong()))
internal fun copyValue(c: JSONObject?) = c?.takeUnless { it.optInt("unvalued_positions") > 0 }?.number("pnl")
internal fun copyAmount(c: JSONObject?): String {
    val value = copyValue(c) ?: return "—"
    return (if (c?.optBoolean("valuation_complete", true) == false) "≈ " else "") + money(value, signed = true)
}

private fun copyValuation(c: JSONObject) = when {
    c.optInt("unvalued_positions") > 0 -> "Открытых позиций без котировки: ${num(c.number("unvalued_positions"))}"
    c.optInt("stale_positions") > 0 -> "Позиций с устаревшей котировкой: ${num(c.number("stale_positions"))}. Оценка ожидает обновления"
    !c.optBoolean("valuation_complete", true) -> "Оценка открытых копий неполна"
    else -> "Закрытые копии и текущая оценка открытых · все включения"
}

internal data class TeamAction(val title: String, val message: String, val button: String, val danger: Boolean = false, val hold: Boolean = false)
internal val teamActions = mapOf(
    "pin" to TeamAction("Закрепить игрока?", "Автопилот не будет автоматически менять этого игрока. Ограничения риска продолжат действовать и смогут уменьшить или остановить новые покупки.", "Закрепить"),
    "replace" to TeamAction("Заменить игрока?", "Новые ставки игрока перестанут копироваться, открытые копии закроются вместе с его продажами. Место займёт лучший со скамейки.", "Заменить", danger = true, hold = true),
    "ban" to TeamAction("Исключить навсегда?", "Автопилот больше не будет выбирать этого игрока. Если он в составе, его новые ставки перестанут копироваться.", "Исключить", danger = true, hold = true),
    "promote" to TeamAction("Перевести в состав сейчас?", "Игрок войдёт в состав без завершённого испытания. Его новые покупки будут ограничены общим бюджетом испытания и правилами риска.", "Перевести"),
    "remove" to TeamAction("Убрать со скамейки?", "Игрок вернётся в общий список кандидатов.", "Убрать"),
    "restore" to TeamAction("Вернуть игрока в состав?", "Если в составе есть свободное место, копирование начнётся сразу, без испытания. Если мест нет — игрок встанет на скамейку. Лимиты денег и защита прибыли действуют как обычно.", "Вернуть"),
    "risk" to TeamAction("Начать отсчёт риска заново?", "Новый отсчёт результата начнётся от текущей точки; базовая доля будет пересчитана. Прежний убыток и история копий сохранятся. Другие лимиты и общая пауза автопилота продолжают действовать.", "Принять новую базу", danger = true),
)
private val actionSuccess = mapOf(
    "pin" to "Игрок закреплён", "unpin" to "Игрок откреплён", "replace" to "Игрок выведен из состава, замена — в течение минуты",
    "ban" to "Игрок исключён", "unban" to "Игрок снова может быть выбран", "promote" to "Игрок переведён в состав",
    "remove" to "Игрок убран со скамейки", "bench" to "Игрок на скамейке",
    "risk" to "Новая база риска сохранена. Следующие покупки проверяются по действующим ограничениям.",
    "review" to "Пересмотр запущен. Решения появятся во вкладке «Решения»",
)

internal class TeamSubmission {
    var sending by mutableStateOf(false)
        private set

    suspend fun send(api: Api, wallet: String, action: String, done: (JSONObject?) -> Unit): Boolean {
        if (sending) return false
        sending = true
        try {
            val result = when (action) {
                "review" -> postPilotReview(api::post)
                "risk" -> postPilotRiskReset(wallet.takeIf(String::isNotBlank), api::post)
                else -> postPilotPlayerAction(wallet, action, api::post)
            }
            done(result)
            return true
        } finally {
            sending = false
        }
    }
}

private typealias TeamRequest = (wallet: String, action: String, addressForm: Boolean) -> Unit
private typealias TeamDrop = (wallet: String, point: Offset, commit: Boolean) -> Unit

@Composable
internal fun AutopilotTeam(api: Api, uri: Uri, signedOut: () -> Unit, open: (String) -> Unit, state: JSONObject, refresh: () -> Unit) {
    val context = LocalContext.current
    val board = LocalUndo.current
    val scope = rememberCoroutineScope()
    var page by rememberSaveable(uri.toString()) {
        mutableStateOf(uri.getQueryParameter("view")?.takeIf { it in pathSteps } ?: "roster")
    }
    val submission = remember { TeamSubmission() }
    val pending = submission.sending
    var revision by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf<Pair<String, String>?>(null) }
    val pathCount = rememberLoad("candidate-count", onSignedOut = signedOut) {
        api.obj("/api/autopilot/candidates?passed=1")
    }
    val decisions = remember { mutableStateMapOf<String, Loaded<List<JSONObject>>>() }

    fun request(wallet: String, action: String, addressForm: Boolean = false) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                submission.send(api, wallet, action) { result ->
                    val message = when {
                        addressForm -> "Игрок добавлен на скамейку. Его история проверяется в фоне"
                        action == "restore" -> if (result?.optJSONObject("card")?.optString("state") == "active") "Игрок вернулся в состав"
                            else "Состав заполнен: игрок на скамейке, войдёт после испытания"
                        else -> actionSuccess[action].orEmpty()
                    }
                    board.tell(context, message)
                    refresh()
                    pathCount.refresh()
                    revision++
                    if (addressForm) page = "bench"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                board.tell(context, e.message, error = true)
            }
        }
    }
    fun loadPath(wallet: String) {
        if (decisions.containsKey(wallet)) return
        val load = Loaded<List<JSONObject>>()
        decisions[wallet] = load
        scope.launch {
            try {
                load.data = api.arr("/api/autopilot/log").list().filter { it.wallet() == wallet }.take(6)
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                load.error = e.message ?: "Ошибка"
            }
        }
    }

    val act: TeamRequest = { wallet, action, form ->
        if (!pending && confirm == null) {
            if (action in teamActions) confirm = wallet to action
            else request(wallet, action, form)
        }
    }
    val targets = remember { mutableMapOf<String, Rect>() }
    var hovered by remember { mutableStateOf<String?>(null) }
    val drag: TeamDrop = { wallet, point, drop ->
        val hit = targets.entries.firstOrNull { it.value.contains(point) }?.key
        hovered = hit.takeIf { !drop }
        if (drop && wallet.isNotEmpty()) {
            when (hit) {
                "roster" -> request(wallet, "promote")
                "candidates" -> request(wallet, "remove")
                "bench" -> request(wallet, "bench")
            }
        }
    }

    confirm?.let { (wallet, action) ->
        val text = teamActions.getValue(action)
        NbConfirmSheet(text.title, text.message, { confirm = null }, text.button, text.danger, text.hold) {
            confirm = null
            request(wallet, action)
        }
    }

    val count = pathCount.data?.number("total") ?: state.optJSONObject("scout")?.number("passed")
    val header: @Composable () -> Unit = {
        TeamPath(state, count, page, hovered, { key, rect -> targets[key] = rect }, { page = it }, !pending) {
            request("", "review")
        }
    }
    val pageStates = rememberSaveableStateHolder()
    pageStates.SaveableStateProvider(page) {
        if (page == "candidates") {
            TeamCandidates(api, uri, signedOut, open, state, pending, revision, header, act, drag)
        } else {
            TeamRosterBench(state, page, header, decisions, ::loadPath, open, act, drag)
        }
    }
}

@Composable
internal fun TeamPath(
    state: JSONObject,
    count: Double?,
    page: String,
    hovered: String?,
    measure: (String, Rect) -> Unit,
    select: (String) -> Unit,
    enabled: Boolean,
    review: () -> Unit,
) {
    val players = state.optJSONObject("players") ?: JSONObject()
    val active = players.objects("active")
    val trial = active.count { it.optJSONObject("risk")?.optBoolean("trial") == true }
    val steps = listOf(
        "Кандидаты" to ((count?.let { num(it) } ?: "…") to "прошли отбор"),
        "Скамейка" to (players.objects("bench").size.toString() to "испытание без денег"),
        "Состав" to ("${active.size}/${state.optJSONObject("settings")?.optInt("active_count") ?: 0}" to if (trial > 0) "$trial на испытании с лимитом" else "копируются"),
    )
    // Lab 11 «10а»: three step tiles, each a little further in; the roster — the last step — is the dark one
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        steps.forEachIndexed { index, (label, meta) ->
            val key = pathSteps[index]
            val current = page == key
            val hero = index == steps.lastIndex
            val shape = RoundedCornerShape(16.dp)
            val ink = if (hero) Nb.heroText else Nb.text
            val quiet = if (hero) Nb.heroMuted else Nb.muted
            Row(Modifier.fillMaxWidth().padding(start = (index * 22).dp, bottom = 3.dp).onGloballyPositioned { measure(key, it.boundsInRoot()) }
                .nbTile(shape, hero = hero)
                .then(when {
                    hovered == key -> Modifier.border(2.dp, Nb.green, shape)
                    current -> Modifier.border(2.dp, if (hero) Nb.brand3 else Nb.brand, shape)
                    else -> Modifier
                })
                .clickable(role = Role.Tab) { select(key) }.semantics { selected = current }.heightIn(min = 59.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(label, color = ink, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp)
                    Text(meta.second, fontSize = 11.5.sp, lineHeight = 17.sp, color = quiet)
                }
                Text(meta.first, color = ink, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp)
            }
        }
        Gap(6)
        TeamButton("Пересмотреть состав", "sparkle", enabled = enabled, onClick = review)
    }
}

@Composable
internal fun TeamRosterBench(
    state: JSONObject,
    page: String,
    header: @Composable () -> Unit,
    paths: Map<String, Loaded<List<JSONObject>>>,
    loadPath: (String) -> Unit,
    open: (String) -> Unit,
    act: TeamRequest,
    drag: TeamDrop,
    now: Double = teamNow(),
) {
    val players = state.optJSONObject("players") ?: JSONObject()
    val settings = state.optJSONObject("settings") ?: JSONObject()
    val profiled = state.optJSONObject("scout")?.optInt("profiled") ?: 0
    val active = players.objects("active")
    val bench = players.objects("bench")
    val retired = players.objects("retired").take(12)
    val banned = players.objects("banned")
    LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp).withPanelInset(), verticalArrangement = rowGap) {
        item("team-header") { header(); Gap(4) }
        if (page == "roster") {
            if (!state.optBoolean("enabled", true)) item("paused") {
                TeamNote("pause", "Автопилот выключен: состав не меняется, новые ставки не копируются.")
            }
            items(active, key = { "active-" + it.wallet() }) { player ->
                TeamActiveCard(player, settings, state, paths[player.wallet()], loadPath, open, act, now = now)
            }
            val empty = (settings.optInt("active_count") - active.size).coerceIn(0, 4)
            items(empty, key = { "empty-$it" }) {
                EmptyPlace(when {
                    bench.any { b -> b.optJSONObject("probation")?.let { it.optBoolean("ready") || it.optBoolean("early_ok") } == true } ->
                        "Займёт лучший со скамейки при следующем пересмотре"
                    profiled < 20 -> "Идёт проверка кандидатов…"
                    else -> "Ждём, пока кто-то пройдёт испытание"
                })
            }
            if (retired.isNotEmpty()) item("retired") {
                SectionTitle("Недавно выбыли")
                TeamRetired(retired, open, act, now)
            }
        } else {
            item("trial-note") {
                TeamNote("info", "На скамейке игроки ${settings.optInt("probation_days")} дней проверяются без денег: их новые ставки оцениваются как копии. Прошедшие испытание занимают места выбывших.")
            }
            if (bench.isEmpty()) item("empty-bench") {
                TeamEmpty("Скамейка пуста", if (profiled < 20) "Фоновый поиск ещё проверяет кандидатов."
                    else "Сейчас нет свободных кандидатов, прошедших отбор. Ослабьте пороги в настройках или добавьте игрока вручную во вкладке «Кандидаты».")
            }
            items(bench, key = { "bench-" + it.wallet() }) { player ->
                TeamBenchCard(player, settings, open, act, drag, now)
            }
            if (banned.isNotEmpty()) item("banned-title") { SectionTitle("Исключённые вручную") }
            items(banned, key = { "banned-" + it.wallet() }) { player -> TeamBannedCard(player, act) }
        }
        item("bottom") { Gap(20) }
    }
}

@Composable
internal fun TeamBannedCard(player: JSONObject, act: TeamRequest) {
    TeamCard {
        // 2.6.3: the name gets the whole first row (it was squeezed to «Исключён…» beside the buttons), the two
        // actions share the second one, so the «Снять запрет» hint opens over the name row, not over a button
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                TeamAvatar(player, 32.dp)
                Column(Modifier.weight(1f)) {
                    SiteEllipsisText(player.displayName(), fontWeight = FontWeight.Bold, color = Nb.text, maxLines = 1)
                    Text(Fmt.nameOf(null, player.wallet()), color = Nb.muted, fontSize = 12.sp, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TeamButton("В состав", "arrow", Modifier.weight(1f), primary = true) { act(player.wallet(), "restore", false) }
                TeamButton("Снять запрет", modifier = Modifier.weight(1f),
                    hint = "Автопилот снова сможет выбрать игрока сам") { act(player.wallet(), "unban", false) }
            }
        }
    }
}

internal data class CopyStatus(val label: String, val color: Color, val reason: String, val multiplier: Double, val base: Double, val blocked: Boolean)

internal fun copyStatus(player: JSONObject, state: JSONObject): CopyStatus {
    val risk = player.optJSONObject("risk") ?: JSONObject()
    val policy = state.optJSONObject("risk") ?: JSONObject()
    val base = risk.number("multiplier") ?: if (player.optBoolean("frozen")) 0.0 else 1.0
    fun blocked(label: String, color: Color, reason: String) = CopyStatus(label, color, reason, 0.0, base, true)
    val role = player.optString("state")
    if (role.isNotEmpty() && role != "active") return blocked(
        if (role == "bench") "На скамейке" else "Вне состава", Nb.muted, "Игрок сейчас не в активном составе. Новые покупки не копируются.",
    )
    if (!state.optBoolean("enabled", true)) return blocked(
        "Автопилот выключен", Nb.muted, "Новые покупки выключены. Уже открытые позиции продолжают сопровождаться.",
    )
    val dataPaused = policy.optBoolean("data_paused")
    if (policy.optBoolean("buy_paused")) return blocked(
        if (dataPaused && !policy.optBoolean("drawdown_latched")) "Ждём котировки" else "Общая пауза покупок",
        if (dataPaused) gold else Nb.red,
        policy.optString("reason").ifBlank { if (dataPaused) "Нужна свежая оценка позиций всего автопилота." else "Сработало ограничение риска всего автопилота." },
    )
    val reason = risk.optString("reason")
    if (risk.optBoolean("data_paused") && !risk.optBoolean("pause_latched")) return blocked(
        "Ждём котировки", gold, reason.ifBlank { "Нужна свежая оценка открытых копий игрока." },
    )
    if (player.optBoolean("frozen") || risk.optString("state") == "paused" || base <= 0) return blocked(
        "Покупки на паузе", Nb.red, reason.ifBlank { "Новые покупки игрока остановлены действующими правилами." },
    )
    val trial = policy.optJSONObject("trial")
    val remaining = trial?.number("remaining")
    if (risk.optBoolean("trial") && trial != null && remaining != null) {
        val available = floor((remaining / (1 + trial.optDouble("pct", 0.0) / 100)).coerceAtLeast(0.0) * 100 + 1e-7) / 100
        if (available < trial.optDouble("minimum_copy", 1.0)) return blocked(
            "Ожидает бюджета испытания", gold, "Свободного бюджета испытания недостаточно для новой копии. Новые покупки этого игрока ждут освобождения лимита; открытые копии сопровождаются.",
        )
    }
    val (label, color) = when (risk.optString("state")) {
        "watch" -> "Наблюдение" to gold
        "reduced" -> "Вложения уменьшены" to gold
        else -> "Копируется" to Nb.green
    }
    return CopyStatus(label, color, reason, base, base, false)
}

@Composable
internal fun TeamActiveCard(
    player: JSONObject,
    settings: JSONObject,
    state: JSONObject,
    decisions: Loaded<List<JSONObject>>?,
    loadPath: (String) -> Unit,
    open: (String) -> Unit,
    act: TeamRequest,
    initiallyExpanded: Boolean = false,
    initiallyFlipped: Boolean = false,
    initialReveal: SwipeReveal? = null,
    now: Double = teamNow(),
) {
    val wallet = player.wallet()
    val risk = player.optJSONObject("risk")?.takeIf { it.number("multiplier") != null }
    val profile = player.optJSONObject("profile")
    val lifetime = player.optJSONObject("copies_lifetime") ?: player.optJSONObject("copies") ?: JSONObject()
    val episode = player.optJSONObject("copies_episode")
    val status = copyStatus(player, state)
    val pinned = player.optBoolean("pinned")
    val warnings = player.strings("warnings")
    var flipped by rememberSaveable(wallet) { mutableStateOf(initiallyFlipped) }
    var expanded by rememberSaveable(wallet) { mutableStateOf(initiallyExpanded) }
    fun turn(to: Boolean) {
        if (to) loadPath(wallet)
        flipped = to
    }
    val trackDetails = rememberSiteRevealLayer(expanded) { expanded = false }
    fun toggleDetails() {
        expanded = !expanded
        trackDetails(expanded)
    }
    SwipeRow("Подробнее", ::toggleDetails, "Закрепление", { act(wallet, if (pinned) "unpin" else "pin", false) }, enabled = !flipped, initialReveal = initialReveal) {
        FlipCard(flipped, ::turn, front = { toggle ->
            TeamCard(Modifier.semantics { contentDescription = "${player.displayName()}: нажмите, чтобы увидеть путь игрока" }, if (warnings.isEmpty()) Nb.line else gold.copy(alpha = .45f), toggle) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    TeamAvatar(player, 36.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        PlayerLink(player, pinned, open)
                        Text("${player.optString("kind_label")} · в составе ${daysSince(player.optDouble("active_since", 0.0), now)} дн.", color = Nb.muted, fontSize = 12.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            TeamBadge(status.label, status.color)
                            if (risk?.optBoolean("trial") == true) TeamBadge("Испытание", Nb.muted)
                        }
                    }
                    Column(Modifier.peekAmount(), horizontalAlignment = Alignment.End) {
                        TeamTooltip(copyValuation(lifetime)) {
                            Text(copyAmount(lifetime), color = moneyTone(copyValue(lifetime)), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        }
                        Text("за всё время", color = Nb.muted, fontSize = 11.sp, lineHeight = 16.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.peekAmount()) {
                    Text(when {
                        status.multiplier >= .999 -> "Копирует на полную"
                        status.multiplier > 0 -> "Копирует на ${num(status.multiplier * 100)}%"
                        else -> "Не копирует"
                    }, color = Nb.text2, fontSize = 12.5.sp)
                    val share = player.optDouble("share", 0.0)
                    val used = player.optDouble("used", 0.0)
                    ShareBar(if (share > 0) used / share else 0.0, Modifier.weight(1f))
                    Text("${money(player.number("used"))} из ${money(player.number("share"))}", color = Nb.muted, fontSize = 11.sp)
                }
                if (status.reason.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0x0E1C1726)).padding(9.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TeamIcon(if (status.blocked) "pause" else "info", Color(0xFF5F5676))
                        Text(status.reason, color = Color(0xFF5F5676), fontSize = 11.sp, lineHeight = 16.sp)
                    }
                }
                Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Подробнее ${if (expanded) "▴" else "▾"}", Modifier.clickable(role = Role.Button, onClick = ::toggleDetails), color = Nb.muted, fontSize = 12.5.sp)
                    if (expanded) {
                        val closed = lifetime.optInt("closed")
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            TeamStat("Зафиксировано", money(lifetime.number("realized"), true), Modifier.weight(1f).peekAmount(), moneyTone(lifetime.number("realized")))
                            TeamStat("С последнего включения", copyAmount(episode), Modifier.weight(1f).peekAmount(), moneyTone(copyValue(episode)))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            TeamStat(
                                "Новые вложения", "${num(status.multiplier * 100)}%", Modifier.weight(1f),
                                suffix = "от базовой копии", extra = if (status.blocked && status.base > 0) "После снятия ограничения — до ${num(status.base * 100)}%" else null,
                            )
                            TeamStat("Копии", "${num(closed.toDouble())} закрыто" + if (closed > 0) " · ${pct(lifetime.number("wr"))} в плюс" else "", Modifier.weight(1f))
                        }
                        val diagnostics = listOfNotNull(
                            profile?.number("roi")?.let { "На истории: ${pct(it, true)} на ставку" },
                            risk?.takeIf { it.optBoolean("trial") }?.let { "Испытание: ${num(it.number("trial_events"))} из ${num(it.number("trial_need_events"))} событий" },
                            risk?.takeIf { it.optBoolean("profit_protected") }?.let { "Отдал от пика: ${num(it.number("giveback_pct"), 1)}% · предел ${num(settings.number("profit_giveback_pct"))}%" },
                            "Старые копии посчитаны вместе, по включениям неточно".takeIf { episode?.optString("history_quality") == "legacy_aggregate" },
                        )
                        if (diagnostics.isNotEmpty()) Text(diagnostics.joinToString("   "), color = Nb.muted, fontSize = 12.sp)
                        if (warnings.isNotEmpty()) Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(gold.copy(alpha = .12f)).padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            TeamIcon("alert", gold)
                            Text(warnings.joinToString(" · "), color = gold, fontSize = 12.5.sp)
                        }
                        TeamActions {
                            TeamButton(if (pinned) "Открепить" else "Закрепить", "pin") { act(wallet, if (pinned) "unpin" else "pin", false) }
                            TeamButton("Заменить", "swap") { act(wallet, "replace", false) }
                            if (risk?.optBoolean("pause_latched") == true && !risk.optBoolean("data_paused")) {
                                TeamButton("База риска") { act(wallet, "risk", false) }
                            }
                            TeamButton("Исключить", "ban", danger = true) { act(wallet, "ban", false) }
                        }
                    }
                }
                TeamButton("Почему выбран", "info") { open("/ap/player/$wallet") }
            }
        }, back = { toggle ->
            TeamCard(onClick = toggle) {
                Text("Путь: ${player.displayName()}", fontWeight = FontWeight.Bold, color = Nb.text, fontSize = 15.sp)
                val rows = decisions?.data
                when {
                    decisions?.error != null -> Text(decisions.error.orEmpty(), color = Nb.muted, fontSize = 12.sp)
                    rows == null -> { Placeholder(14); Placeholder(14) }
                    rows.isEmpty() -> Text("Решений по игроку пока нет.", color = Nb.muted, fontSize = 12.sp)
                    else -> rows.forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(date(row.optDouble("at", 0.0), "dd.MM.yyyy, HH:mm:ss"), color = Nb.muted, fontSize = 12.sp)
                            Text(row.optString("text"), color = Nb.text2, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        }
                        DividerLine()
                    }
                }
            }
        })
    }
}

@Composable
internal fun TeamBenchCard(player: JSONObject, settings: JSONObject, open: (String) -> Unit, act: TeamRequest, drag: TeamDrop, now: Double = teamNow()) {
    val wallet = player.wallet()
    val probation = player.optJSONObject("probation") ?: JSONObject()
    val shadow = probation.optJSONObject("shadow") ?: JSONObject()
    val profile = player.optJSONObject("profile") ?: JSONObject()
    val profit = settings.optString("retention_mode") != "legacy"
    val observed = shadow.optInt(if (profit) "completed_events" else "new")
    val need = if (profit) probation.optInt("need_events").takeIf { it > 0 }
        ?: maxOf(settings.optInt("probation_min_bets"), settings.optInt("history_min_events"))
    else probation.optInt("need_bets").takeIf { it > 0 } ?: settings.optInt("probation_min_bets")
    val days = probation.optDouble("days", 0.0)
    val needDays = probation.optInt("need_days").takeIf { it > 0 } ?: settings.optInt("probation_days")
    val (status, statusColor) = when {
        probation.optBoolean("ready") -> "Готов войти в состав" to Nb.green
        probation.optBoolean("early_ok") -> "Можно досрочно" to gold
        else -> "Испытание" to Nb.muted
    }
    var flipped by rememberSaveable(wallet) { mutableStateOf(false) }
    SwipeRow("Подробнее", { open("/ap/player/$wallet") }, "В состав", { act(wallet, "promote", false) }) {
    // Н7: the back of a bench card — what copying this player would have earned since the trial began
    FlipCard(flipped, { flipped = it }, back = { toggle ->
        TeamCard(Modifier.teamDraggable(wallet, drag), onClick = toggle) { TeamShadowBack(player, shadow, toggle) }
    }, front = { toggle ->
        TeamCard(Modifier.teamDraggable(wallet, drag)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TeamAvatar(player, 40.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    PlayerLink(player, false, open)
                    Text("${player.optString("kind_label")} · на скамейке ${daysSince(player.optDouble("bench_since", 0.0), now)} дн.", color = Nb.muted, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TeamBadge(status, statusColor)
                        if (player.optBoolean("manual")) TeamBadge("Вручную", Nb.muted)
                        if (player.optBoolean("recounting")) TeamBadge("Пересчёт", Nb.muted, "Оценка пересчитывается по новым правилам отбора")
                    }
                }
                ScoreRing(player.number("score"))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TrialProgress("Срок", "${floor(days).toInt()} из $needDays дн.", if (needDays > 0) days / needDays else 0.0, Modifier.weight(1f))
                TrialProgress(if (profit) "Завершённые события" else "Новые ставки", "$observed из $need",
                    if (need > 0) observed.toDouble() / need else 0.0, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val roi = profile.number("roi")
                TeamStat("Историческая модель", pct(roi, true), Modifier.weight(1f), roiTone(roi), "на позицию")
                TeamStat("Завершено на испытании", num(shadow.optDouble("decided", 0.0)), Modifier.weight(1f), extra = "позиций")
            }
            val shadowRoi = shadow.number("roi_all")
            TeamStat("Теневая оценка", pct(shadowRoi, true), Modifier.howCounted {
                val t = teamShadow(shadow)
                HowCounted("Теневая оценка", pct(shadowRoi, true),
                    "Средняя доходность ${t.copies} теневых копий: ${t.decided} решённых и ${t.open} открытых по текущей цене",
                    listOf("Выиграно из решённых" to "${t.wins} из ${t.decided}", "Если по $100 на копию" to (t.per100?.let { Fmt.signedUsd(it) } ?: "—")),
                    "Копии считаются с проскальзыванием и комиссией 0,05·p·(1−p); денег не движется.")
            }, color = roiTone(shadowRoi), extra = "${shadow.optInt("open")} открытых")
            (player.optJSONObject("analysis") ?: profile.optJSONObject("analysis"))?.let { analysis ->
                val statusText = when {
                    analysis.optBoolean("pending") -> "пересчитывается"
                    analysis.optBoolean("sufficient") -> "${num(analysis.number("events"))} событий"
                    else -> "мало данных: ${num(analysis.number("events"))} событий"
                }
                TeamTooltip(analysis.optString("reason")) {
                    Text("⌁  ${analysis.optInt("selected_days")} дн. · $statusText" + if (analysis.optBoolean("partial")) " · частичная история" else "",
                        color = Nb.muted, fontSize = 12.sp)
                }
            }
            TeamActions {
                TeamButton("Подробнее", "info") { open("/ap/player/$wallet") }
                TeamButton("Теневая прибыль", "arrow") { toggle() }
                TeamButton("В состав сейчас", "arrow") { act(wallet, "promote", false) }
                TeamButton("Убрать", "x") { act(wallet, "remove", false) }
                TeamButton("Исключить навсегда", "ban", iconOnly = true, danger = true) { act(wallet, "ban", false) }
            }
        }
    })
    }
}

/** Н7: shadow copies of a bench player, in dollars per $100 copied — no money moved, prices as they were. */
internal class TeamShadow(val copies: Int, val decided: Int, val wins: Int, val open: Int, val roi: Double?, val per100: Double?)

internal fun teamShadow(shadow: JSONObject): TeamShadow {
    val decided = shadow.optInt("decided")
    val open = shadow.optInt("open")
    val copies = decided + open
    val roi = shadow.number("roi_all")
    return TeamShadow(copies, decided, shadow.optInt("wins"), open, roi, roi?.let { it * 100 * copies })
}

@Composable
private fun TeamShadowBack(player: JSONObject, shadow: JSONObject, toggle: () -> Unit) {
    val s = teamShadow(shadow)
    Text("Теневая прибыль · " + Fmt.nameOf(player.optString("name"), player.wallet()), color = Nb.muted, fontSize = 12.sp)
    Text(s.per100?.let { Fmt.signedUsd(it) } ?: "—", color = roiTone(s.roi), fontSize = 30.sp, fontWeight = FontWeight.Bold)
    Text(if (s.copies == 0) "С начала испытания игрок не сделал подходящих ставок."
        else "Столько принесли бы копии, если бы каждая была по $100 и копирование не прерывалось: " +
            "${s.copies} ${pilotPlural(s.copies, "копия", "копии", "копий")} × $100 × ${pct(s.roi, true)} в среднем, " +
            "с проскальзыванием и комиссией.",
        color = Nb.text2, fontSize = 12.5.sp, lineHeight = 18.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        TeamStat("Решено", "${s.decided}", Modifier.weight(1f), extra = "выиграно ${s.wins}")
        TeamStat("Открыто", "${s.open}", Modifier.weight(1f), extra = "по текущей цене")
    }
    TeamActions { TeamButton("Назад", "x") { toggle() } }
}

@Composable
private fun TeamCandidates(
    api: Api,
    uri: Uri,
    signedOut: () -> Unit,
    open: (String) -> Unit,
    state: JSONObject,
    pending: Boolean,
    revision: Int,
    header: @Composable () -> Unit,
    act: TeamRequest,
    drag: TeamDrop,
) {
    var input by rememberSaveable { mutableStateOf(uri.getQueryParameter("q").orEmpty()) }
    var query by remember { mutableStateOf(input.trim()) }
    var passed by rememberSaveable { mutableStateOf(uri.getQueryParameter("passed") != "0") }
    var sort by rememberSaveable { mutableStateOf(uri.getQueryParameter("sort")?.takeIf { it in candidateSortKeys } ?: "score") }
    var asc by rememberSaveable { mutableStateOf(uri.getQueryParameter("dir") == "asc") }
    var address by rememberSaveable { mutableStateOf("") }
    var addressError by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    LaunchedEffect(input) {
        delay(400)
        query = input.trim()
    }
    val data = rememberLoad(query, passed, onSignedOut = signedOut) {
        api.obj("/api/autopilot/candidates?passed=${if (passed) 1 else 0}&q=${Uri.encode(query)}")
    }
    val near = rememberLoad("candidates-near", onSignedOut = signedOut) {
        api.obj("/api/autopilot/candidates?passed=0").objects("rows")
    }
    LaunchedEffect(revision) {
        if (data.data != null) data.refresh()
        if (near.data != null) near.refresh()
    }

    fun addAddress() {
        if (pending) return
        if (!isTeamAddress(address)) {
            addressError = true
            return
        }
        focus.clearFocus()
        act(address, "bench", true)
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp).withPanelInset(), verticalArrangement = rowGap) {
        item("team-header") { header(); Gap(4) }
        item("team-candidate-filters") {
            TeamCandidateFilters(input, { input = it }, passed, { passed = it }, address, {
                address = it
                addressError = false
            }, !pending, ::addAddress, addressError = addressError)
        }
        item("team-candidate-table") {
            val candidates = data.data
            when {
                candidates == null && data.error != null -> TeamCandidateError(data.error.orEmpty())
                candidates == null -> Placeholder(170)
                else -> TeamCandidateTable(
                    candidates, state.optJSONObject("settings")?.optString("selection") == "skill", sort, asc,
                    {
                        if (sort == it) asc = !asc else { sort = it; asc = false }
                    }, open, act,
                )
            }
        }
        item("team-near") {
            TeamNearMiss(near.data.orEmpty(), act, drag)
        }
        item("bottom") { Gap(20) }
    }
}

@Composable
internal fun TeamCandidateFilters(
    query: String, search: (String) -> Unit, passed: Boolean, filter: (Boolean) -> Unit,
    address: String, editAddress: (String) -> Unit, enabled: Boolean, addAddress: () -> Unit,
    addressError: Boolean = false, showSearchFocus: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CandidateField(query, search, "Имя или адрес", "Поиск игрока", Modifier.width(202.dp),
            search = true, showFocus = showSearchFocus)
        CandidateToggle(passed, filter)
        // 2.6.3: on a narrow screen or with a large font the field takes the whole row and the button goes below
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < (340 * LocalDensity.current.fontScale).dp
            if (stacked) Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
                CandidateField(address, editAddress, "Добавить по адресу 0x…", "Адрес игрока", Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    onSubmit = addAddress, error = addressError)
                TeamButton("На скамейку", "plus", enabled = enabled, onClick = addAddress)
            } else Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                CandidateField(address, editAddress, "Добавить по адресу 0x…", "Адрес игрока", Modifier.weight(1f),
                    onSubmit = addAddress, error = addressError)
                TeamButton("На скамейку", "plus", enabled = enabled, onClick = addAddress)
            }
        }
        if (addressError) Text("Введите адрес: 0x и 40 шестнадцатеричных символов.", color = Nb.red, fontSize = 12.sp)
    }
}

private data class TeamColumn(val key: String, val title: String, val width: Dp, val numeric: Boolean = true)

@Composable
internal fun TeamCandidateTable(
    response: JSONObject,
    skill: Boolean,
    sort: String,
    asc: Boolean,
    sortBy: (String) -> Unit,
    open: (String) -> Unit,
    act: TeamRequest,
) {
    val rows = response.objects("rows").let { all ->
        if (asc) all.sortedBy { candidateSort(it, sort) }
        else all.sortedByDescending { candidateSort(it, sort) }
    }
    val scout = response.optJSONObject("scout")
    val profileCount = scout?.optInt("profiled") ?: 0
    Text("Проверено игроков: ${num(scout?.number("profiled"))} из ${num(scout?.number("total"))} найденных в рейтингах Polymarket. Отбор пересчитывается с вашими порогами.",
        color = Nb.muted, fontSize = 12.sp)
    Gap(8)
    if (rows.isEmpty()) {
        TeamEmpty(if (profileCount > 0) "Никто не проходит отбор" else "Кандидаты ещё проверяются",
            if (profileCount > 0) "Снимите флажок «Только прошедшие отбор», чтобы увидеть всех, или ослабьте пороги в настройках."
            else "Фоновый поиск читает рейтинги Polymarket и историю игроков. Первые результаты появятся через несколько минут.")
        return
    }
    val columns = listOf(TeamColumn("player", "Игрок", 154.dp, false), TeamColumn("kind", "Тип", 130.dp, false),
        TeamColumn("n", "Ставок", 66.dp), TeamColumn("wr", "Выигрыши", 85.dp)) +
        if (skill) listOf(TeamColumn("events", "Событий", 74.dp), TeamColumn("skill", "Модельная оценка", 125.dp))
        else listOf(TeamColumn("lb", "Надёжно", 78.dp), TeamColumn("roi", "Доходность", 88.dp))
    val tail = listOf(TeamColumn("new", "Новых 14 дн", 96.dp), TeamColumn("slip", "Проскальз.", 89.dp),
        TeamColumn("score", "Балл", 63.dp), TeamColumn("result", "Отбор", 145.dp, false), TeamColumn("buttons", "", 94.dp, false))
    TeamTable(columns + tail, rows, sort, asc, sortBy) { r, c ->
        val wallet = r.wallet()
        when (c.key) {
            "player" -> TablePlayer(r, 26.dp, open, r.optJSONObject("analysis")?.let { a ->
                "${a.optInt("selected_days")} дн. · ${if (a.optBoolean("sufficient")) "данных достаточно" else "мало данных"}"
            })
            "kind" -> Cell(r.optString("kind_label"))
            "n" -> Cell(num(r.number("n")))
            "wr" -> Cell(pct(r.number("wr")))
            "events" -> Cell(num(r.optJSONObject("analysis")?.number("events")))
            "skill" -> TeamTooltip("Историческая доходность копии с поправкой на объём истории; не прогноз") {
                Cell(pct(r.number("skill_edge"), true), roiTone(r.number("skill_edge")))
            }
            "lb" -> Cell(pct(r.number("lb")))
            "roi" -> Cell(pct(r.number("roi"), true), roiTone(r.number("roi")))
            "new" -> Cell(num(r.number("new_14d")))
            "slip" -> Cell(teamPrice(r.number("slip")))
            "score" -> Cell(num(r.number("score")), Nb.text, bold = true)
            "result" -> {
                val failed = r.strings("failed")
                when (r.optString("state")) {
                    "active" -> TeamBadge("В составе", Nb.green)
                    "bench" -> TeamBadge("На скамейке", gold)
                    "retired" -> TeamBadge("Выбыл", Nb.muted)
                    "banned" -> TeamBadge("Исключён", Nb.red)
                    else -> if (r.optBoolean("passed")) TeamBadge("Проходит", Nb.green) else
                        TeamTooltip(failed.joinToString(", ")) {
                            Cell(failed.take(2).joinToString(", ") + if (failed.size > 2) "…" else "", Nb.muted)
                        }
                }
            }
            "buttons" -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                TeamButton("Подробнее", "info", iconOnly = true) { open("/ap/player/$wallet") }
                if (r.optString("state").isBlank() || r.isNull("state")) {
                    TeamButton("На скамейку", "plus", iconOnly = true) { act(wallet, "bench", false) }
                }
            }
        }
    }
}

private val candidateSortKeys = setOf("score", "wr", "lb", "roi", "n", "events", "new", "slip", "excess", "skill")

private fun candidateSort(row: JSONObject, key: String) = when (key) {
    "wr", "lb" -> row.optDouble(key, -1.0)
    "roi" -> row.optDouble(key, -9.0)
    "n" -> row.optDouble("n", 0.0)
    "events" -> row.optJSONObject("analysis")?.optDouble("events", 0.0) ?: 0.0
    "new" -> row.optDouble("new_14d", 0.0)
    "slip" -> -row.optDouble("slip", 9.0)
    "excess" -> row.optDouble("skill_excess", -9.0)
    "skill" -> row.optDouble("skill_edge", -9.0)
    else -> row.optDouble("score", 0.0)
}

private fun teamPrice(price: Double?): String {
    if (price == null) return "—"
    val mills = (price * 1000).roundToInt()
    if (price > 0 && mills == 0) return "<$0,001"
    val round = mills / 1000.0
    val digits = if ((round < .04 || round > .96) && mills % 10 != 0) 3 else 2
    return "$" + num(round, digits, digits)
}

@Composable
internal fun TeamNearMiss(rows: List<JSONObject>, act: TeamRequest, drag: TeamDrop) {
    val closest = rows.filter { !it.optBoolean("passed") && (it.isNull("state") || it.optString("state").isEmpty()) && it.strings("failed").isNotEmpty() }
        .sortedWith(compareBy<JSONObject> { it.strings("failed").size }.thenByDescending { it.optDouble("score", 0.0) }).take(6)
    if (closest.isEmpty()) return
    TeamCard {
        Text("Почти прошли", fontWeight = FontWeight.SemiBold, color = Nb.text, fontSize = 16.sp)
        Text("Ближе всех к отбору; чего не хватило — справа.", color = Nb.muted, fontSize = 12.sp)
        closest.forEach { row ->
            val failed = row.strings("failed")
            Row(Modifier.fillMaxWidth().teamDraggable(row.wallet(), drag).clip(RoundedCornerShape(12.dp)).background(Nb.bg2).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TeamAvatar(row, 28.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(row.displayName(), color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("оценка ${num(row.number("score"))} · ${row.optString("kind_label")}", color = Nb.muted, fontSize = 11.5.sp)
                    TeamButton("На скамейку", "plus") { act(row.wallet(), "bench", false) }
                }
                TeamBadge(failed.first() + if (failed.size > 1) " +${failed.size - 1}" else "", gold, failed.joinToString(", "))
            }
        }
    }
}

@Composable
internal fun TeamRetired(rows: List<JSONObject>, open: (String) -> Unit, act: TeamRequest, now: Double) {
    val columns = listOf(
        TeamColumn("player", "Игрок", 145.dp, false), TeamColumn("reason", "Причина", 162.dp, false),
        TeamColumn("copies", "Копии", 72.dp), TeamColumn("pnl", "Результат", 92.dp),
        TeamColumn("until", "Может вернуться", 121.dp, false), TeamColumn("buttons", "", 190.dp, false),
    )
    TeamTable(columns, rows, "", false, {}) { r, c ->
        val copies = r.optJSONObject("copies")
        when (c.key) {
            "player" -> TablePlayer(r, 24.dp, open)
            "reason" -> Cell(r.optString("reason"))
            "copies" -> Cell(if ((copies?.optInt("closed") ?: 0) > 0) "${copies?.optInt("wins")}–${copies?.optInt("losses")}" else "—")
            "pnl" -> Text(money(copies?.number("pnl"), true), Modifier.peekAmount(), color = moneyTone(copies?.number("pnl")), fontSize = 13.sp)
            "until" -> {
                val until = r.optDouble("until", 0.0)
                Cell(if (until > now) date(until, "dd.MM.yyyy") else "сейчас")
            }
            "buttons" -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                TeamButton("Вернуть", "arrow") { act(r.wallet(), "restore", false) }
                TeamButton("Подробнее") { open("/ap/player/" + r.wallet()) }
            }
        }
    }
}

@Composable
private fun TeamTable(columns: List<TeamColumn>, rows: List<JSONObject>, sort: String, asc: Boolean, sortBy: (String) -> Unit, cell: @Composable (JSONObject, TeamColumn) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, Nb.line, RoundedCornerShape(12.dp))
        .background(Nb.bg2).horizontalScroll(rememberScrollState()).width(columns.fold(0.dp) { width, c -> width + c.width })) {
        Row(Modifier.background(Nb.cardTop), verticalAlignment = Alignment.CenterVertically) {
            for (c in columns) {
                val sortModifier = if (sort.isNotEmpty() && c.numeric) Modifier.clickable(role = Role.Button) { sortBy(c.key) } else Modifier
                Box(Modifier.width(c.width).then(sortModifier).padding(horizontal = 9.dp, vertical = 12.dp),
                    contentAlignment = if (c.numeric) Alignment.CenterEnd else Alignment.CenterStart) {
                    Text(c.title + if (sort == c.key && sort.isNotEmpty()) if (asc) " ▲" else " ▼" else "", color = if (sort == c.key) Nb.text else Nb.muted,
                        fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
        rows.forEach { r ->
            DividerLine()
            Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                columns.forEach { c ->
                    Box(Modifier.width(c.width).fillMaxHeight().padding(horizontal = 9.dp, vertical = 8.dp),
                        contentAlignment = if (c.numeric) Alignment.CenterEnd else Alignment.CenterStart) {
                        cell(r, c)
                    }
                }
            }
        }
    }
}

@Composable
private fun TeamCard(modifier: Modifier = Modifier, line: Color = Nb.line, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(Color(0xD1FFFFFF), Color(0xBFFFFFFF))))
            .border(1.dp, line, shape).then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TeamButton(
    text: String,
    icon: String? = null,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    iconOnly: Boolean = false,
    enabled: Boolean = true,
    hint: String? = null,
    onClick: () -> Unit,
) {
    val shape = CircleShape
    val label = if (enabled) if (danger) Nb.red else if (primary) Color.White else Nb.text2 else Nb.muted
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(hovered, hint) {
        if (hint == null) return@LaunchedEffect
        if (hovered) delay(320)
        shown = hovered
    }
    Box {
        // Lab 11 «5а»: white keys (the primary one in the accent)
        Row(modifier.heightIn(min = 44.dp).padding(bottom = 3.dp)
            .nbKeyFace(RoundedCornerShape(12.dp), if (primary && enabled) Nb.brand else null)
            .then(if (iconOnly) Modifier.semantics { contentDescription = text } else Modifier)
            .hoverable(hover, hint != null)
            .combinedClickable(enabled = enabled, role = Role.Button, onClick = onClick,
                onLongClick = hint?.let { { shown = !shown } })
            .padding(horizontal = if (iconOnly) 8.dp else 9.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) TeamIcon(icon, label)
            if (!iconOnly) Text(text, color = label, fontSize = 12.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
        }
        if (shown && hint != null) TeamTipPopup(hint) { shown = false }
    }
}

@Composable
private fun TeamIcon(name: String, color: Color, diameter: Dp = 14.dp) =
    Icon(teamIcons.getValue(name), null, Modifier.size(diameter), tint = color)

@Composable
private fun TeamNote(icon: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TeamIcon(icon, Nb.muted)
        Text(text, color = Nb.muted, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun DividerLine() = Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))

@Composable
private fun TeamActions(content: @Composable FlowRowScope.() -> Unit) {
    DividerLine()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
private fun EmptyPlace(text: String) {
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().heightIn(min = 120.dp).clip(shape).background(Nb.bg2).drawBehind {
        drawRoundRect(Nb.line, cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx()), style = Stroke(
            width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
        ))
    }.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        Icon(Ic.People, null, Modifier.size(22.dp), tint = Nb.muted)
        Text("Свободное место", fontWeight = FontWeight.SemiBold, color = Nb.text2, fontSize = 14.sp)
        Text(text, color = Nb.muted, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun TeamEmpty(title: String, description: String) {
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(Color(0xD1FFFFFF), Color(0xBFFFFFFF))))
        .drawBehind {
            drawRoundRect(teamLine, cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx()), style = Stroke(
                width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
            ))
        }.padding(horizontal = 20.dp, vertical = 24.dp)) {
        Empty(title, description)
    }
}

@Composable
internal fun TeamCandidateError(message: String) {
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(Nb.red.copy(alpha = .11f)).border(1.dp, Nb.red.copy(alpha = .35f), shape)
        .padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TeamIcon("alert", Nb.red, 18.dp)
        Column(Modifier.weight(1f)) {
            Text("Не удалось загрузить данные", color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(message, color = Nb.text2, fontSize = 13.sp)
        }
    }
}

private val avatarHues = listOf(210, 150, 280, 20, 330, 190, 45, 100)
@Composable
internal fun TeamAvatar(player: JSONObject, diameter: Dp) {
    val image = player.optString("image")
    val hue = avatarHues[(player.wallet().drop(2).take(4).toIntOrNull(16) ?: 0) % avatarHues.size]
    if (!player.isNull("image") && image.isNotBlank()) RemoteImage(image, diameter, diameter / 2)
    else Box(Modifier.size(diameter).clip(CircleShape).background(Brush.linearGradient(listOf(
        Color.hsl(hue.toFloat(), .70f, .55f), Color.hsl(((hue + 60) % 360).toFloat(), .75f, .45f),
    ))))
}

@Composable
private fun PlayerLink(player: JSONObject, pinned: Boolean, open: (String) -> Unit) {
    Row(Modifier.traderLinkPreview(player.wallet()).clickable(role = Role.Button) { open("/traders/" + player.wallet()) },
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (pinned) TeamIcon("pin", Nb.text, 12.dp)
        SiteEllipsisText(player.displayName(), color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
    }
}

@Composable
private fun TablePlayer(player: JSONObject, diameter: Dp, open: (String) -> Unit, sub: String? = null) {
    Row(Modifier.traderLinkPreview(player.wallet()).clickable(role = Role.Button) { open("/traders/" + player.wallet()) }, horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        TeamAvatar(player, diameter)
        Column {
            Cell(player.displayName(), Nb.text, bold = true)
            if (sub != null) Text(sub, color = Nb.muted, fontSize = 10.5.sp)
        }
    }
}

@Composable
internal fun TeamTooltip(message: String?, content: @Composable () -> Unit) {
    if (message.isNullOrBlank()) { content(); return }
    var shown by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    LaunchedEffect(hovered) {
        if (hovered) delay(320)
        shown = hovered
    }
    LaunchedEffect(shown, hovered) {
        if (shown && !hovered) { delay(3500); shown = false }
    }
    Box(Modifier.hoverable(interaction).clickable(role = Role.Button) { shown = !shown }) {
        content()
        if (shown) TeamTipPopup(message) { shown = false }
    }
}

@Composable
private fun TeamTipPopup(message: String, close: () -> Unit) {
    val density = LocalDensity.current
    val position = remember(density) {
        val gap = with(density) { 8.dp.roundToPx() }
        val topBar = with(density) { 64.dp.roundToPx() }
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(gap, (windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap))
                val above = anchorBounds.top - popupContentSize.height - gap
                return IntOffset(x, if (above >= topBar) above else anchorBounds.bottom + gap)
            }
        }
    }
    Popup(popupPositionProvider = position, onDismissRequest = close, properties = PopupProperties(focusable = false)) {
        TeamTipLabel(message)
    }
}

@Composable
internal fun TeamTipLabel(message: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(11.dp)
    Text(message, modifier.widthIn(max = 260.dp).clip(shape).background(Color(0xEBFFFFFF))
        .border(1.dp, Color(0x297048E0), shape).padding(horizontal = 11.dp, vertical = 8.dp),
        color = Nb.text, fontSize = 12.5.sp, lineHeight = 17.5.sp)
}

@Composable
private fun TeamBadge(text: String, color: Color, hint: String? = null) {
    TeamTooltip(hint) {
        Row(Modifier.clip(CircleShape).background(color.copy(alpha = .12f)).padding(horizontal = 7.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(5.dp).background(color, CircleShape))
            Text(text, color = color, fontSize = 11.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun ScoreRing(score: Double?, hero: Boolean = false) {
    val value = score?.coerceIn(0.0, 100.0)
    Box(Modifier.size(46.dp).semantics { contentDescription = "Балл игрока" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(3.dp)) {
            val stroke = Stroke(width = 5.5.dp.toPx())
            drawArc(if (hero) Nb.heroLine else Nb.line, -90f, 360f, false, style = stroke)
            if (value != null) drawArc(if (hero) Nb.brand3 else Nb.brand, -90f, (value * 3.6).toFloat(), false, style = stroke)
        }
        Text(value?.roundToInt()?.toString() ?: "—", color = if (hero) Nb.heroText else Nb.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun ShareBar(fraction: Double, modifier: Modifier = Modifier) {
    Box(modifier.height(6.dp).clip(CircleShape).background(teamLine)) {
        Box(Modifier.fillMaxWidth(fraction.toFloat().coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(teamLink))
    }
}

@Composable
private fun TrialProgress(label: String, summary: String, fraction: Double, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Nb.muted, fontSize = 11.5.sp)
        ShareBar(fraction, Modifier.fillMaxWidth())
        Text(summary, color = Nb.text2, fontSize = 11.5.sp)
    }
}

private fun roiTone(roi: Double?) = when {
    roi == null -> Nb.text
    roi >= .0001 -> Nb.green
    roi < 0 -> Nb.red
    else -> Nb.text
}

@Composable
private fun TeamStat(label: String, value: String, modifier: Modifier = Modifier, color: Color = Nb.text, extra: String? = null, suffix: String? = null) {
    Column(modifier) {
        Text(label, color = Nb.muted, fontSize = 11.5.sp, lineHeight = 16.sp)
        val text = buildAnnotatedString {
            append(value)
            if (suffix != null) withStyle(SpanStyle(color = Nb.muted, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)) {
                append(" " + suffix)
            }
        }
        Text(text, color = color, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp)
        if (extra != null) Text(extra, color = Nb.muted, fontSize = 11.5.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun Cell(text: String, color: Color = Nb.text2, bold: Boolean = false) {
    Text(text, color = color, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, fontSize = 12.5.sp)
}

@Composable
internal fun CandidateField(
    value: String, change: (String) -> Unit, hint: String, label: String, modifier: Modifier,
    search: Boolean = false, onSubmit: (() -> Unit)? = null, error: Boolean = false, showFocus: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val visibleFocus = focused || showFocus
    val shape = if (search) RoundedCornerShape(14.dp) else CircleShape
    val line = when {
        error -> Nb.red
        visibleFocus -> teamLink
        search -> Nb.wellLine
        else -> Nb.line
    }
    BasicTextField(value, change, modifier.heightIn(min = if (search) 46.dp else 32.dp)
        .onFocusChanged { focused = it.hasFocus }
        .clip(shape).background(if (search) Nb.well else Color(0xB3FFFFFF)).border(if (visibleFocus || error) 2.dp else 1.dp, line, shape)
        .semantics { contentDescription = label },
        textStyle = TextStyle(color = Nb.text, fontSize = 13.sp), singleLine = true, cursorBrush = SolidColor(Nb.brand),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (search) KeyboardType.Text else KeyboardType.Ascii,
            imeAction = if (search) ImeAction.Search else ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onSubmit?.invoke() }, onSearch = { focus.clearFocus() }),
        decorationBox = { inner ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                if (search) Icon(Ic.Search, null, Modifier.size(15.dp), tint = Nb.muted)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(hint, color = Nb.muted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontSize = 13.sp)
                    inner()
                }
                if (search && visibleFocus && value.isNotEmpty()) {
                    Box(Modifier.size(24.dp).clickable(role = Role.Button) { change("") }
                        .semantics { contentDescription = "Очистить поиск" }, contentAlignment = Alignment.Center) {
                        TeamIcon("x", Nb.text, 13.dp)
                    }
                }
            }
        })
}

@Composable
internal fun CandidateToggle(checked: Boolean, change: (Boolean) -> Unit, label: String = "Только прошедшие отбор") {
    val still = LocalStill.current
    val offset by animateDpAsState(if (checked) 20.dp else 3.dp, tween(if (still) 0 else 210, easing = siteEnter), label = "candidateToggle")
    Row(Modifier.heightIn(min = 44.dp).toggleable(checked, role = Role.Switch, onValueChange = change),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(37.dp, 20.dp).clip(CircleShape)
            .then(if (checked) Modifier.background(Nb.grad) else Modifier.background(Color(0xFFD1C8DE)))) {
            Box(Modifier.offset(offset, 3.dp).size(14.dp).background(if (checked) Color.White else Color(0xFF5F5676), CircleShape))
        }
        Text(label, color = Nb.text2, fontSize = 13.sp)
    }
}

@Composable
private fun Modifier.teamDraggable(wallet: String, drop: TeamDrop): Modifier {
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val currentDrop by rememberUpdatedState(drop)
    return onGloballyPositioned { coordinates = it }.pointerInput(wallet) {
        var location = Offset.Unspecified
        detectDragGesturesAfterLongPress(
            onDragStart = { local -> location = coordinates?.takeIf { it.isAttached }?.localToRoot(local) ?: Offset.Unspecified },
            onDragEnd = { if (location != Offset.Unspecified) currentDrop(wallet, location, true) },
            onDragCancel = { currentDrop("", Offset.Unspecified, true) },
            onDrag = { change, _ ->
                change.consume()
                location = coordinates?.takeIf { it.isAttached }?.localToRoot(change.position) ?: Offset.Unspecified
                if (location != Offset.Unspecified) currentDrop(wallet, location, false)
            },
        )
    }
}
