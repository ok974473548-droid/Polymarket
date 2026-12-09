package com.kontur.market

import app.cash.paparazzi.SnapshotHandler
import java.lang.reflect.Proxy

// Gradle's Android compile boot classpath omits java.desktop, which supplies Paparazzi's BufferedImage signature.
internal fun discardFrames(inspect: () -> Unit): SnapshotHandler {
    val handler = SnapshotHandler::class.java
    val frame = SnapshotHandler.FrameHandler::class.java
    return Proxy.newProxyInstance(handler.classLoader, arrayOf(handler)) { _, method, _ ->
        if (method.name != "newFrameHandler") null
        else Proxy.newProxyInstance(frame.classLoader, arrayOf(frame)) { _, action, _ ->
            if (action.name == "handle") {
                frameworkThreads
                inspect()
            }
            null
        }
    } as SnapshotHandler
}

/**
 * 3.21: layoutlib 16.2 starts every HandlerThread by setting its priority through Thread.setPosixNicenessInternal, which
 * the desktop JVM lacks: the thread dies at once and Paparazzi fails the running test with that error. A focused field
 * asks for the keyboard, and the framework uses two such threads, one each for the whole run: InsetsAnimationThread
 * (the keyboard's slide) and BackgroundThread (the keyboard's latency log). Started here once, inside a render, with only
 * that start-up error swallowed, later fields reuse them. Their loopers never run, which only means the keyboard does
 * not slide in and nothing is logged; a snapshot has no keyboard anyway.
 */
private val frameworkThreads: Unit by lazy {
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        if (error !is NoSuchMethodError) previous?.uncaughtException(thread, error)
    }
    try {
        for (name in listOf("android.view.InsetsAnimationThread", "com.android.internal.os.BackgroundThread")) {
            runCatching { Class.forName(name).getMethod("get").invoke(null) as Thread }.getOrNull()?.join(2_000)
        }
        Unit
    } finally {
        Thread.setDefaultUncaughtExceptionHandler(previous)
    }
}
