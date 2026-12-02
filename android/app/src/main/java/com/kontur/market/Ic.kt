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

    val Bell = line("bell", "M5 17c2-2 2-4 2-8a5 5 0 0 1 10 0c0 4 0 6 2 8zM10 20a2 2 0 0 0 4 0")
    val Sliders = line("sliders", "M3 6h7M14 6h7M3 12h11M18 12h3M3 18h3M10 18h11M10 4v4M14 10v4M6 16v4")
    val Home = line("home", "M3 10l9-7 9 7v10H15v-7H9v7H3z")
    val Chart = line("chart", "M3 3v18h18M6 15l5-5 4 3 6-8")
    val Menu = line("menu", "M3 6h18M3 12h18M3 18h18")
    val Search = line("search", "M10 3a7 7 0 1 0 0 14a7 7 0 1 0 0-14zM15 15l6 6")
    val Wallet = line("wallet", "M3 7h15a3 3 0 0 1 3 3v7a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V7zM3 7l12-3v3M16 13.5h2")
    val Pilot = line("pilot", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 12l4-4M12 6.5v1M6.5 12h1M16.5 12h1")
    val Grid = line("grid", "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z")
    val People = line("people", "M9 11a4 4 0 1 0 0-8a4 4 0 1 0 0 8zM2 21v-1a6 6 0 0 1 12 0v1M16 3.5a4 4 0 0 1 0 7.5M22 21v-1a6 6 0 0 0-4-5.6")
    val More = line("more", "M5 12h.01M12 12h.01M19 12h.01", 3.2f)
    val Next = line("next", "M9 18l6-6-6-6")
    val Back = line("back", "M15 18l-6-6l6-6")
}
