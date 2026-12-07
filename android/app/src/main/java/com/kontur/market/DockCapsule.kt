package com.kontur.market

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/** И8: one thing happening now, shown above the dock. [key] changes when the situation changes. */
internal class DockNow(val key: String, val text: String, val route: String, val calm: Boolean = false)

/** What deserves the capsule, most urgent first: the autopilot stopped, then orders still waiting to fill. */
internal fun dockNow(summary: JSONObject?): DockNow? {
    val accounts = summary?.optJSONArray("accounts").list()
    val pilot = summary?.optInt("autopilot_account_id", 0) ?: 0
    accounts.firstOrNull { it.optInt("id") == pilot && it.optBoolean("paused") }?.let {
        return DockNow("pause:$pilot", "Автопилот на паузе — новые копии не покупаются", "/autopilot")
    }
    val waiting = accounts.filter { (it.portfolioValue("reserved") ?: 0.0) > .005 }
    if (waiting.isNotEmpty()) {
        val sum = waiting.sumOf { it.portfolioValue("reserved") ?: 0.0 }
        val id = waiting.first().optInt("id")
        return DockNow("orders:" + waiting.joinToString(",") { it.optInt("id").toString() } + ":" + Math.round(sum),
            "Лимитные заявки ждут исполнения · " + Fmt.usd(sum), "/portfolio?id=$id&tab=orders", calm = true)
    }
    return null
}

/** И8: a small capsule over the dock; swipe it down to hide it until something new happens. */
@Composable
internal fun DockCapsule(api: Api, open: (String) -> Unit, signedOut: () -> Unit) {
    var summary by remember(api.base) { mutableStateOf<JSONObject?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(api.base, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try { summary = api.obj("/api/accounts/summary") }
                catch (e: CancellationException) { throw e }
                catch (_: SignedOut) { signedOut(); return@repeatOnLifecycle }
                catch (_: Exception) {}
                delay(45_000)
            }
        }
    }
    val now = dockNow(summary)
    var hidden by rememberSaveable(api.base) { mutableStateOf("") }
    val still = LocalStill.current
    val feel = rememberFeel()
    AnimatedVisibility(now != null && now.key != hidden,
        enter = if (still) fadeIn() else slideInVertically { it } + fadeIn(),
        exit = if (still) fadeOut() else slideOutVertically { it } + fadeOut()) {
        val shown = remember { mutableStateOf(now) }
        if (now != null) shown.value = now
        val current = shown.value ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(50)
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).widthIn(max = 460.dp)
            .clip(shape).background(Nb.cardTop).border(1.dp, Nb.line, shape)
            .pointerInput(current.key) {
                var travel = 0f
                detectVerticalDragGestures(onDragStart = { travel = 0f }, onDragEnd = {
                    if (travel > 24.dp.toPx()) { feel(Feel.Tick); hidden = current.key }
                }) { change, dy -> change.consume(); travel += dy }
            }
            .semantics {
                liveRegion = LiveRegionMode.Polite
                customActions = listOf(CustomAccessibilityAction("Скрыть") { hidden = current.key; true })
            }
            .clickable(role = Role.Button, onClickLabel = "Открыть") { open(current.route) }
            .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (current.calm) Nb.brand3 else Nb.red))
            Text(current.text, color = Nb.text2, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Н11: today's closed copies — wins and losses — read by touch. */
internal class DaySum(val wins: Int, val losses: Int, val pnl: Double)

internal fun daySum(rows: List<JSONObject>, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): DaySum {
    val start = today.atStartOfDay(zone).toEpochSecond()
    val day = rows.filter { (it.portfolioValue("closed") ?: 0.0) >= start }
    val pnl = day.map { it.portfolioValue("pnl") ?: 0.0 }
    return DaySum(pnl.count { it > 0 }, pnl.count { it < 0 }, pnl.sum())
}

/** Short buzzes for each win, a long one for each loss (at most 8 of each), with gaps between. */
internal fun daySumPattern(sum: DaySum): LongArray {
    val out = mutableListOf(0L)
    repeat(sum.wins.coerceAtMost(8)) { out += 35L; out += 110L }
    if (sum.wins > 0 && sum.losses > 0) out[out.lastIndex] = 320L
    repeat(sum.losses.coerceAtMost(8)) { out += 260L; out += 160L }
    if (out.size > 1) out.removeAt(out.lastIndex)
    return out.toLongArray()
}

internal fun daySumText(sum: DaySum): String =
    if (sum.wins + sum.losses == 0) "Сегодня закрытых ставок нет"
    else "Сегодня: выигрышей ${sum.wins}, проигрышей ${sum.losses} · ${Fmt.signedUsd(sum.pnl)}"

@Composable
internal fun rememberDaySumFeel(api: Api, signedOut: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(api.base) {
        {
            scope.launch {
                val sum = try {
                    daySum(api.arr("/api/autopilot/bets?status=closed").list())
                } catch (e: CancellationException) { throw e }
                catch (_: SignedOut) { signedOut(); return@launch }
                catch (_: Exception) { return@launch }
                Toast.makeText(ctx, daySumText(sum), Toast.LENGTH_SHORT).show()
                if (DisplayPrefs.vibration) ctx.vibrateWave(daySumPattern(sum))
            }
            Unit
        }
    }
}

private fun Context.vibrateWave(pattern: LongArray) {
    if (pattern.size < 2) return
    val vibrator = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") (getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
    vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
}
