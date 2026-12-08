package com.kontur.market

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 3.15 (О10): whether the phone has a network. [returns] grows each time it comes back — every screen loaded with
 * [rememberLoad] reads again then, without the person pulling it down.
 */
internal object NetworkWatch {
    var online by mutableStateOf(true)
        private set
    var returns by mutableIntStateOf(0)
        private set
    private var started = false

    /** What the watch does when the network changes; kept apart so a test can drive it without a phone. */
    internal fun changed(now: Boolean) {
        if (now == online) return
        online = now
        if (now) returns++
    }

    fun start(context: Context) {
        if (started) return
        val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return
        started = true
        val main = Handler(Looper.getMainLooper())
        fun check() {
            val caps = runCatching { manager.getNetworkCapabilities(manager.activeNetwork) }.getOrNull()
            val now = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            main.post { changed(now) }
        }
        check()
        runCatching {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = check()
                override fun onLost(network: Network) = check()
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = check()
            })
        }
    }
}

/** 3.15 (О10): one quiet strip above the dock while there is no network; the screens keep their last data. */
@Composable
internal fun OfflineStrip(modifier: Modifier = Modifier) {
    AnimatedVisibility(!NetworkWatch.online, modifier) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).widthIn(max = 560.dp).clip(RoundedCornerShape(50))
            .background(Color(0xF0241C33)).padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Nb.red))
            Text("Нет сети — показаны последние данные", color = Color.White, fontSize = 13.sp)
        }
    }
}
