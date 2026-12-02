package com.kontur.market

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

/** Numbers as the site writes them: $1 234,56, +2,4 %, −$3,10. */
object Fmt {
    private val sym = DecimalFormatSymbols(Locale("ru")).apply { groupingSeparator = ' '; decimalSeparator = ',' }
    private val money = DecimalFormat("#,##0.00", sym)
    private val pct = DecimalFormat("0.0", sym)
    private val num = DecimalFormat("#,##0.##", sym)
    private const val MINUS = "−"

    fun usd(v: Double): String = if (DisplayPrefs.masked) "••••" else (if (v < 0) MINUS else "") + "$" + money.format(abs(v))
    fun wholeMoney(v: Double, signed: Boolean = false): String {
        if (DisplayPrefs.masked) return "••••"
        val sign = if (v < 0) MINUS else if (signed && v > 0) "+" else ""
        return sign + "$" + DecimalFormat("#,##0", sym).format(abs(v))
    }
    fun signedUsd(v: Double): String = if (DisplayPrefs.masked) "••••" else (if (v > 0.004) "+" else if (v < -0.004) MINUS else "") + "$" + money.format(abs(v))
    /** A share (0.024) as percent: +2,4 % */
    fun signedPct(share: Double): String = (if (share > 0.0004) "+" else if (share < -0.0004) MINUS else "") + pct.format(abs(share * 100)) + " %"
    fun pctPlain(share: Double): String = pct.format(share * 100) + " %"
    fun cents(price: Double): String = DecimalFormat("0.#", sym).format(price * 100) + " ¢"
    fun oneDecimal(v: Double): String = DecimalFormat("#,##0.#", sym).format(v)
    fun shares(v: Double): String = num.format(v)

    /** Big sums short: $748,7 млн, $150,2 тыс. */
    fun compact(v: Double): String = if (DisplayPrefs.masked) "••••" else when {
        abs(v) >= 1e9 -> "$" + pct.format(v / 1e9) + "\u00A0млрд"
        abs(v) >= 1e6 -> "$" + pct.format(v / 1e6) + "\u00A0млн"
        abs(v) >= 1e3 -> "$" + pct.format(v / 1e3) + "\u00A0тыс."
        else -> usd(v)
    }

    /** A price as chance: 0.1715 → 17 %, below 1 % → «<1 %». */
    fun chance(p: Double): String = when {
        p < 0.005 -> "<1\u00A0%"
        p > 0.995 -> ">99\u00A0%"
        else -> "${Math.round(p * 100)}\u00A0%"
    }

    /** Polymarket's default name (the address with a number, one word of 53 characters) shows as a short address. */
    fun nameOf(name: String?, wallet: String?): String {
        val w = wallet ?: ""
        val short = if (w.length > 10) w.take(6) + "…" + w.takeLast(4) else w
        val n = name?.trim().orEmpty()
        if (n.isEmpty()) return short
        if (n.length >= 50 && n.startsWith("0x") && !n.contains(' ')) return short
        return n
    }

    private val defaultName = Regex("0x[0-9a-fA-F]{40}-\\d+")

    /** Polymarket's default names inside a sentence (journal, reasons) shortened to an address, as nameOf does. */
    fun cleanNames(text: String): String = defaultName.replace(text) { m -> m.value.take(6) + "…" + m.value.substring(38, 42) }
        .replace(Regex("\\(балл (\\d+)\\)"), "(оценка $1)")

    /** «через 3 ч», «через 2 дн», «вчера» — how far a moment is from now. */
    fun until(ts: Double): String {
        val s = ts - System.currentTimeMillis() / 1000.0
        if (s <= 0) return "решается"
        val m = (s / 60).toInt()
        return when {
            m < 60 -> "через $m мин"
            m < 60 * 24 -> "через ${m / 60} ч"
            else -> "через ${m / 60 / 24} дн"
        }
    }
}
