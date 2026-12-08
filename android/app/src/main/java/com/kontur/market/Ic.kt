package com.kontur.market

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The app's line icons (24 × 24, 2 px stroke, round ends) — drawn here instead of pulling in an icon library. */
object Ic {
    private fun line(name: String, d: String, w: Float = 2f) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(d), fill = null, stroke = SolidColor(Color.White), strokeLineWidth = w, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        .build()

    val EyeOff = line("eye-off", "M3 3l18 18M10.6 10.6a2 2 0 0 0 2.8 2.8M10.5 5.2a11.8 11.8 0 0 1 1.5-.1c6 0 10 7 10 7a17.8 17.8 0 0 1-3.2 3.8M6.3 6.3C3.6 8.1 2 12 2 12s4 7 10 7c1.9 0 3.5-.6 4.9-1.4", 1.8f)
    val Eye = line("eye", "M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12zM12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6z", 1.8f)
    val Share = line("share", "M18 3a3 3 0 1 0 0 6a3 3 0 1 0 0-6zM6 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6zM18 15a3 3 0 1 0 0 6a3 3 0 1 0 0-6zM8.6 13.5l6.8 4M15.4 6.5l-6.8 4", 1.8f)
    val Wave = line("wave", "M2 12h4l3-8 6 16 3-8h4", 1.8f)
    val Bell = line("bell", "M5 17c2-2 2-4 2-8a5 5 0 0 1 10 0c0 4 0 6 2 8zM10 20a2 2 0 0 0 4 0")
    val Sliders = line("sliders", "M3 6h7M14 6h7M3 12h11M18 12h3M3 18h3M10 18h11M10 4v4M14 10v4M6 16v4")
    val Home = line("home", "M3 10l9-7 9 7v10H15v-7H9v7H3z")
    val Chart = line("chart", "M3 3v18h18M6 15l5-5 4 3 6-8")
    val Alert = line("alert", "M12 3 2 21h20L12 3zM12 10v4M12 17h.01")
    val Menu = line("menu", "M3 6h18M3 12h18M3 18h18")
    val Search = line("search", "M10 3a7 7 0 1 0 0 14a7 7 0 1 0 0-14zM15 15l6 6")
    val Wallet = line("wallet", "M3 7h15a3 3 0 0 1 3 3v7a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V7zM3 7l12-3v3M16 13.5h2")
    val Pilot = line("pilot", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 12l4-4M12 6.5v1M6.5 12h1M16.5 12h1")
    val Grid = line("grid", "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z")
    val People = line("people", "M9 11a4 4 0 1 0 0-8a4 4 0 1 0 0 8zM2 21v-1a6 6 0 0 1 12 0v1M16 3.5a4 4 0 0 1 0 7.5M22 21v-1a6 6 0 0 0-4-5.6")
    val More = line("more", "M5 12h.01M12 12h.01M19 12h.01", 3.2f)
    val Next = line("next", "M9 18l6-6-6-6")
    val Back = line("back", "M15 18l-6-6l6-6")
    val Bank = line("bank", "M3 10 12 4l9 6M5 10v8M9 10v8M15 10v8M19 10v8M3 20h18", 1.8f)
    val Plus = line("plus", "M12 5v14M5 12h14", 1.8f)
    val Bolt = line("bolt", "M13 3 5 14h6l-1 7 8-11h-6z", 1.8f)
    val Clock = line("clock", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 7v5l3 2", 1.8f)
    val Trend = line("trend", "m3 17 6-6 4 4 8-8M15 7h6v6", 1.8f)
    val Arrow = line("arrow", "M5 12h14m-6-6 6 6-6 6", 1.8f)
    val Swap = line("swap", "M7 4 3 8l4 4M3 8h14M17 20l4-4-4-4M21 16H7", 1.8f)
    val Trophy = line("trophy", "M8 21h8M12 17v4M7 4h10v5a5 5 0 0 1-10 0zM17 6h3a3 3 0 0 1-3 4M7 6H4a3 3 0 0 0 3 4", 1.8f)
    val Pause = line("pause", "M7 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zm8 0h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z", 1.8f)
    val Trash = line("trash", "M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15M10 10v7M14 10v7", 1.8f)
    val Star = line("star", "m12 2.5 3 6 6.6 1-4.8 4.7 1.1 6.6-5.9-3.1-5.9 3.1 1.1-6.6L2.4 9.5l6.6-1z")
    val Shield = line("shield", "M12 3 4 6v6c0 5 3.5 8 8 9 4.5-1 8-4 8-9V6z", 1.8f)
    val Play = line("play", "M7 5v14l12-7z", 1.8f)
    val Check = line("check", "m5 12 5 5 9-10", 1.8f)
    val Helm = line("helm", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 9.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5M12 3v6.5M4.5 15.5l5.3-2.2M19.5 15.5l-5.3-2.2", 1.8f)
}
