package com.kontur.market

import android.content.Context
import android.media.AudioAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.compose.foundation.clickable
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
internal fun Context.siteHaptic(vararg pattern: Long): Boolean {
    if (!DisplayPrefs.vibration ||
        Settings.System.getInt(contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0
    ) return false
    val motor = getSystemService(Vibrator::class.java) ?: return false
    if (!motor.hasVibrator()) return false
    val durations = if (pattern.isEmpty()) longArrayOf(15L) else pattern
    val effect = if (durations.size == 1) VibrationEffect.createOneShot(durations[0], VibrationEffect.DEFAULT_AMPLITUDE)
        else VibrationEffect.createWaveform(longArrayOf(0L) + durations, -1)
    val touch = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    motor.vibrate(effect, touch)
    return true
}

@Composable
internal fun DevicePreference(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, toggle: (Boolean) -> Unit) {
    val state = if (enabled) "вкл" else "выкл"
    Row(Modifier.fillMaxWidth().semantics { stateDescription = state }
        .clickable(role = Role.Button) { toggle(!enabled) }.heightIn(min = 46.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, Modifier.size(16.dp), tint = Nb.muted)
        Text(label, Modifier.weight(1f), color = Nb.text, fontSize = 14.sp)
        Text(state, color = Nb.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
