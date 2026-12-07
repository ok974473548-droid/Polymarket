package com.kontur.market

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Н1: the point of a money history under the finger, or null when nobody is scrubbing. */
@Stable
internal class MoneyScrub {
    var point by mutableStateOf<Pair<Long, Double>?>(null)
}

@Composable
internal fun rememberMoneyScrub(): MoneyScrub = remember { MoneyScrub() }

/** Seconds or milliseconds, as the server sends them. */
internal fun moneyScrubMillis(at: Long): Long = if (at < 100_000_000_000L) at * 1000 else at

/** The point at [fraction] of the width: the left edge is the oldest, the right edge is now. */
internal fun moneyScrubPoint(series: List<Pair<Long, Double>>, fraction: Float): Pair<Long, Double>? {
    if (series.isEmpty()) return null
    val i = (fraction.coerceIn(0f, 1f) * (series.size - 1)).roundToInt()
    return series[i]
}

/** A day of the week for long periods, an hour for a day. */
internal fun moneyScrubDate(at: Long, span: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val millis = moneyScrubMillis(at)
    val pattern = if (span <= 2 * 86_400_000L) "d MMM, HH:mm" else "d MMM yyyy"
    return DateTimeFormatter.ofPattern(pattern, Locale.forLanguageTag("ru-RU")).withZone(zone).format(Instant.ofEpochMilli(millis))
}

/**
 * Н1: one gesture for every sum with a history — hold the figure, then slide: it rolls back through time, the date
 * under the finger; letting go returns it to now. A tick marks each new day crossed.
 */
@Composable
internal fun Modifier.moneyScrub(scrub: MoneyScrub, series: List<Pair<Long, Double>>?): Modifier {
    val feel = rememberFeel()
    val latest by rememberUpdatedState(series.orEmpty())
    if ((series?.size ?: 0) < 2) return this
    return pointerInput(scrub, feel) {
        var lastDay = Long.MIN_VALUE
        fun pick(x: Float) {
            val point = moneyScrubPoint(latest, x / size.width.coerceAtLeast(1)) ?: return
            val day = moneyScrubMillis(point.first) / 86_400_000L
            if (lastDay != Long.MIN_VALUE && day != lastDay) feel(Feel.Tick)
            lastDay = day
            scrub.point = point
        }
        detectDragGesturesAfterLongPress(
            onDragStart = { at -> lastDay = Long.MIN_VALUE; feel(Feel.Press); pick(at.x) },
            onDragEnd = { scrub.point = null },
            onDragCancel = { scrub.point = null },
        ) { change, _ ->
            change.consume()
            pick(change.position.x)
        }
    }
}

/** Ж2: a quick sideways swipe steps through [options]; a hold-and-slide (Н1) is left to [moneyScrub]. */
@Composable
internal fun Modifier.periodSwipe(options: List<Pair<String, String>>, selected: String, choose: (String) -> Unit): Modifier {
    val feel = rememberFeel()
    val current by rememberUpdatedState(selected)
    val pick by rememberUpdatedState(choose)
    val keys = options.map { it.first }
    return semantics {
        val i = keys.indexOf(selected)
        customActions = listOfNotNull(
            keys.getOrNull(i + 1)?.let { next -> CustomAccessibilityAction("Период: " + options[i + 1].second) { pick(next); true } },
            keys.getOrNull(i - 1)?.let { prev -> CustomAccessibilityAction("Период: " + options[i - 1].second) { pick(prev); true } },
        )
    }.pointerInput(keys) {
        val far = 56.dp.toPx()
        var travel = 0f
        detectHorizontalDragGestures(onDragStart = { travel = 0f }, onDragEnd = {
            val i = keys.indexOf(current)
            val next = when {
                travel < -far -> keys.getOrNull(i + 1)
                travel > far -> keys.getOrNull(i - 1)
                else -> null
            }
            if (next != null) { feel(Feel.Tick); pick(next) }
        }) { change, dx -> change.consume(); travel += dx }
    }
}
