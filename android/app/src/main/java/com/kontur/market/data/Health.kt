package com.kontur.market

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 3.18: one line of the app's own log — a crash or a screen that froze. */
internal data class HealthEntry(val at: Long, val kind: String, val screen: String, val text: String, val ms: Long = 0) {
    fun json(): JSONObject = JSONObject().put("at", at).put("kind", kind).put("screen", screen).put("text", text).put("ms", ms)

    companion object {
        fun of(o: JSONObject) = HealthEntry(o.optLong("at"), o.optString("kind"), o.optString("screen"), o.optString("text"), o.optLong("ms"))
    }
}

/**
 * 3.18: the app watches itself, on the phone only. A crash leaves a short record (what broke and where, no data of the
 * person); a frame that took longer than [SLOW_MS] is noted with the screen it happened on. The settings show the log
 * and can share it. With the person's consent, the app also sends the server's speed panel bare numbers — how long
 * frames took per section — like the site does; never the log, names, sums or addresses.
 */
internal object Health {
    const val SLOW_MS = 700L
    private const val KEEP = 40
    /** RUM's «long frame» threshold — the same 50 ms as the site's long animation frames. */
    private const val LONG_FRAME_MS = 50L

    @Volatile
    var screen: String = "home"
    private var file: File? = null
    private val pending = mutableListOf<JSONObject>()
    private var lastSlowAt = 0L

    /** Where crash records go; the previous handler (the system's) still runs after. */
    fun install(context: Context) {
        if (file != null) return
        file = File(context.filesDir, "health.jsonl")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { add(crashEntry(error, thread.name, screen, System.currentTimeMillis())) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** A frame finished: slow ones go to the log (at most one a second), long ones to the numbers for the server. */
    fun frame(ms: Long, now: Long = System.currentTimeMillis()) {
        if (ms >= SLOW_MS && now - lastSlowAt > 1000) {
            lastSlowAt = now
            runCatching { add(HealthEntry(now, "slow", screen, "Экран подвис на ${ms} мс", ms)) }
        }
        if (ms >= LONG_FRAME_MS) synchronized(pending) {
            if (pending.size < 60) pending += JSONObject().put("m", "loaf").put("p", rumPage(screen)).put("v", ms)
        }
    }

    /** The app's first frame after a cold start. */
    fun started(ms: Long) = synchronized(pending) {
        pending += JSONObject().put("m", "lcp").put("p", rumPage(screen)).put("v", ms.coerceIn(0, 120_000))
    }

    /** What is ready to go to the server's speed panel — taken once. */
    fun takeNumbers(): JSONObject? = synchronized(pending) {
        if (pending.isEmpty()) return null
        val items = JSONArray(pending.toList())
        pending.clear()
        JSONObject().put("device", "mobile").put("items", items)
    }

    fun entries(): List<HealthEntry> = read(file)

    fun clear() { runCatching { file?.delete() } }

    /** The log as plain text to share with whoever looks after the app. */
    fun report(version: String): String = buildString {
        appendLine("Nebula $version · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MODEL}")
        for (e in entries().asReversed()) appendLine("${Fmt.ago(e.at / 1000)} · ${e.screen} · ${e.text}")
    }

    @Synchronized
    private fun add(entry: HealthEntry) {
        val f = file ?: return
        val kept = (read(f) + entry).takeLast(KEEP)
        f.writeText(kept.joinToString("\n") { it.json().toString() })
    }

    private fun read(f: File?): List<HealthEntry> = runCatching {
        f?.takeIf { it.exists() }?.readLines()?.mapNotNull { line -> runCatching { HealthEntry.of(JSONObject(line)) }.getOrNull() }
    }.getOrNull().orEmpty()
}

/** A crash in a few words: the error, its message, and the first lines of our own code where it happened. */
internal fun crashEntry(error: Throwable, thread: String, screen: String, at: Long): HealthEntry {
    val root = generateSequence(error) { it.cause?.takeIf { c -> c !== it } }.last()
    val ours = root.stackTrace.filter { it.className.startsWith("com.kontur.market") }.take(4)
        .joinToString(" ← ") { it.className.substringAfterLast('.') + "." + it.methodName + ":" + it.lineNumber }
    val message = root.message?.take(160)?.let { ": $it" }.orEmpty()
    return HealthEntry(at, "crash", screen, "Сбой ${root.javaClass.simpleName}$message" + (if (ours.isNotEmpty()) " · $ours" else "") +
        (if (thread != "main") " · поток $thread" else ""))
}

/** The server's speed panel knows these sections; anything else is «other». */
internal fun rumPage(screen: String): String {
    val path = screen.substringBefore('?').trimEnd('/')
    return when {
        path.isEmpty() || path == "home" || path == "/" -> "home"
        path.startsWith("/event") || path == "event" -> "event"
        path.startsWith("/trader/") -> "trader"
        else -> path.trimStart('/').substringBefore('/').takeIf {
            it in setOf("traders", "markets", "tags", "watchlist", "search", "portfolio", "autopilot", "admin", "join")
        } ?: if (path.trimStart('/') == "copy") "copy-trading" else "other"
    }
}
