package com.kontur.market

import app.cash.paparazzi.Paparazzi
import android.graphics.Bitmap
import coil3.BitmapImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

/** 3.21: pictures go through Coil with our loader — the same picture is downloaded once, then served from the caches. */
class RemoteImageTest {
    @get:Rule val paparazzi = Paparazzi()

    private fun png(side: Int) = ByteArrayOutputStream().apply {
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        try { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, this)) } finally { bitmap.recycle() }
    }.toByteArray()

    private fun loader() = Pictures.loader(paparazzi.context, Files.createTempDirectory("pictures").toFile()) { coil3.network.ConnectivityChecker.ONLINE }

    private suspend fun coil3.ImageLoader.width(url: String, px: Int): Int {
        // the same request as RemoteImage makes
        val result = execute(ImageRequest.Builder(paparazzi.context).data(url).size(px).precision(coil3.size.Precision.INEXACT).build())
        if (result is coil3.request.ErrorResult) throw AssertionError("picture failed", result.throwable)
        return ((result as SuccessResult).image as BitmapImage).bitmap.width
    }

    @Test fun aLargerAvatarAfterTheTickerIsDecodedAgainWithoutDownloadingAgain() {
        val bytes = png(256)
        val requests = AtomicInteger()
        LocalServer().use { server ->
            server.createContext("/avatar") { exchange ->
                requests.incrementAndGet()
                exchange.reply(200, "image/png", bytes)
            }
            val url = "http://127.0.0.1:${server.port}/avatar"
            val pictures = loader()
            runBlocking {
                val ticker = pictures.width(url, 18)
                val profile = pictures.width(url, 96)
                assertTrue("Ticker decoded at $ticker px", ticker < 96)
                assertTrue("Profile reused a $profile px thumbnail", profile >= 96)
                assertEquals(256, pictures.width(url, 320))
                assertEquals("the disk cache answers every later size", 1, requests.get())
            }
        }
    }

    @Test fun manyRowsAskingForOnePictureDownloadItOnce() {
        val bytes = png(64)
        val requests = AtomicInteger()
        LocalServer().use { server ->
            server.createContext("/icon") { exchange ->
                requests.incrementAndGet()
                Thread.sleep(150)
                exchange.reply(200, "image/png", bytes)
            }
            val url = "http://127.0.0.1:${server.port}/icon"
            val pictures = loader()
            runBlocking {
                val rows = (1..12).map { async(Dispatchers.IO) { pictures.width(url, 40) } }.awaitAll()
                assertTrue(rows.all { it > 0 })
                assertEquals(1, requests.get())
            }
        }
    }

    @Test fun onlyPolymarketPicturesGoThroughTheProxy() {
        assertEquals(null, Pictures.proxied("https://x", "https://evil.example/a.png"))
        assertEquals(null, Pictures.proxied("https://x", null))
        assertEquals("https://x/img?u=https%3A%2F%2Fpolymarket-upload.s3.us-east-2.amazonaws.com%2Fa.png",
            Pictures.proxied("https://x", "https://polymarket-upload.s3.us-east-2.amazonaws.com/a.png"))
    }
}
