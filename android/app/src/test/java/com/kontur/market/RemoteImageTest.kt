package com.kontur.market

import app.cash.paparazzi.Paparazzi
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger

class RemoteImageTest {
    @get:Rule val paparazzi = Paparazzi()

    @Test fun openingALargerAvatarAfterTheTickerLoadsTheRequiredResolution() {
        val bytes = ByteArrayOutputStream().apply {
            val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            try {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, this))
            } finally {
                bitmap.recycle()
            }
        }.toByteArray()
        val requests = AtomicInteger()
        LocalServer().use { server ->
            server.createContext("/avatar") { exchange ->
                requests.incrementAndGet()
                exchange.reply(200, "image/png", bytes)
            }
            val url = "http://127.0.0.1:${server.port}/avatar"
            runBlocking {
                val ticker = requireNotNull(Pictures.load(url, 18))
                val profile = requireNotNull(Pictures.load(url, 96))
                assertTrue("Ticker decoded at ${ticker.width} px", ticker.width < 96)
                assertTrue("Profile reused a ${profile.width} px thumbnail", profile.width >= 96)
                assertSame(profile, Pictures.load(url, 24))
                assertEquals(2, requests.get())
                val original = requireNotNull(Pictures.load(url, 320))
                assertEquals(256, original.width)
                assertSame(original, Pictures.load(url, 500))
                assertEquals(3, requests.get())
            }
        }
    }

    @Test fun manyRowsAskingForOnePictureDownloadItOnce() {
        val bytes = ByteArrayOutputStream().apply {
            val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            try { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, this)) } finally { bitmap.recycle() }
        }.toByteArray()
        val requests = AtomicInteger()
        LocalServer().use { server ->
            server.createContext("/icon") { exchange ->
                requests.incrementAndGet()
                Thread.sleep(150)
                exchange.reply(200, "image/png", bytes)
            }
            val url = "http://127.0.0.1:${server.port}/icon"
            runBlocking {
                val rows = (1..12).map { async(Dispatchers.IO) { Pictures.load(url, 40) } }.awaitAll()
                assertTrue(rows.all { it != null })
                assertEquals(1, requests.get())
            }
        }
    }
}
