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
            if (action.name == "handle") inspect()
            null
        }
    } as SnapshotHandler
}
