package com.kontur.market

import android.content.Context
import android.media.AudioAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Like navigator.vibrate(), the first number is an ON duration and the second is a pause. */
internal fun Context.siteHaptic(vararg pattern: Long): Boolean = dispatchSiteHaptic(
    pattern,
    appEnabled = DisplayPrefs.vibration,
    systemEnabled = { Settings.System.getInt(contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0 },
    output = output@{
        val motor = getSystemService(Vibrator::class.java) ?: return@output null
        if (!motor.hasVibrator()) return@output null
        { timings ->
            val effect = if (timings.size == 1) VibrationEffect.createOneShot(timings.single(), VibrationEffect.DEFAULT_AMPLITUDE)
                else VibrationEffect.createWaveform(timings, -1)
            val touch = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            motor.vibrate(effect, touch)
        }
    },
)

internal fun dispatchSiteHaptic(
    pattern: LongArray, appEnabled: Boolean, systemEnabled: () -> Boolean, output: () -> ((LongArray) -> Unit)?,
): Boolean {
    if (!appEnabled || !systemEnabled()) return false
    val vibrate = output() ?: return false
    // Android waveforms begin with an OFF interval; Web Vibrate begins with an ON interval.
    val timings = when (pattern.size) {
        0 -> longArrayOf(15)
        1 -> pattern
        else -> longArrayOf(0) + pattern
    }
    vibrate(timings)
    return true
}

/** И1: a vocabulary of meanings for the system's haptic primitives; the system skips them when touch feedback is off. */
internal enum class Feel { Confirm, Reject, Tick, FrequentTick, Press }

/** CONFIRM / REJECT arrived in Android 11, SEGMENT_TICK / SEGMENT_FREQUENT_TICK in Android 14; older phones get the nearest constant. */
internal fun feelConstant(feel: Feel, sdk: Int): Int = when (feel) {
    Feel.Confirm -> if (sdk >= 30) 16 else 1          // CONFIRM, else VIRTUAL_KEY
    Feel.Reject -> if (sdk >= 30) 17 else 0           // REJECT, else LONG_PRESS
    Feel.Tick -> if (sdk >= 34) 26 else 4             // SEGMENT_TICK, else CLOCK_TICK
    Feel.FrequentTick -> if (sdk >= 34) 27 else 4     // SEGMENT_FREQUENT_TICK, else CLOCK_TICK
    Feel.Press -> 0                                   // LONG_PRESS
}

internal fun android.view.View.feel(feel: Feel): Boolean =
    DisplayPrefs.vibration && performHapticFeedback(feelConstant(feel, android.os.Build.VERSION.SDK_INT))

@Composable
internal fun rememberFeel(): (Feel) -> Unit {
    val view = androidx.compose.ui.platform.LocalView.current
    return androidx.compose.runtime.remember(view) { { f: Feel -> view.feel(f) } }
}

/** 3.19: строка настройки — значок в цветном квадрате, название и переключатель (раньше — «вкл/выкл» текстом). */
@Composable
internal fun DevicePreference(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, toggle: (Boolean) -> Unit) {
    val state = if (enabled) "вкл" else "выкл"
    Row(Modifier.fillMaxWidth().semantics { stateDescription = state }
        .clickable(role = Role.Switch) { toggle(!enabled) }.heightIn(min = 54.dp).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsIcon(icon)
        Text(label, Modifier.weight(1f), color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        androidx.compose.material3.Switch(enabled, null, colors = androidx.compose.material3.SwitchDefaults.colors(
            checkedThumbColor = androidx.compose.ui.graphics.Color.White, checkedTrackColor = androidx.compose.ui.graphics.Color(0xFF3FD68C),
            checkedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
            uncheckedThumbColor = androidx.compose.ui.graphics.Color.White, uncheckedTrackColor = Nb.bg2, uncheckedBorderColor = Nb.wellLine))
    }
}

/** Значок настройки в мягком фирменном квадрате (как в меню). */
@Composable
internal fun SettingsIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    androidx.compose.foundation.layout.Box(Modifier.size(34.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).background(Nb.brandSoft),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(18.dp), tint = Nb.brandText)
    }
}
