package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty
import androidx.compose.ui.graphics.asComposePath
import androidx.graphics.shapes.toPath
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test

/** 3.22: Lottie marks, confetti, colours from pictures, morphing shapes, the zoom viewer, reordering and the Glance widget. */
class Block322Test {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, theme = "android:Theme.Material.Light.NoActionBar")

    @Test fun lottieMarksLoadAndLastTheirTime() {
        val done = LottieCompositionFactory.fromRawResSync(paparazzi.context, R.raw.nb_done).value
        val wait = LottieCompositionFactory.fromRawResSync(paparazzi.context, R.raw.nb_wait).value
        assertNotNull(done)
        assertNotNull(wait)
        assertEquals(1000f, done!!.duration, 1f)
        assertEquals(2000f, wait!!.duration, 1f)
    }

    /** The animations frame by frame: each row is one mark at 0 %, 20 %, 40 %, 60 % and 100 %. */
    @Test fun lottieMarksFrames() {
        val steps = listOf(0f, .2f, .4f, .6f, 1f)
        paparazzi.snapshot {
            NebulaTheme {
                Column(Modifier.background(Nb.card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(R.raw.nb_done to Nb.green, R.raw.nb_wait to Nb.brand).forEach { (res, ink) ->
                        val composition = LottieCompositionFactory.fromRawResSync(paparazzi.context, res).value!!
                        val paint = rememberLottieDynamicProperties(
                            rememberLottieDynamicProperty(LottieProperty.STROKE_COLOR, ink.toArgb(), "**"),
                            rememberLottieDynamicProperty(LottieProperty.COLOR, ink.toArgb(), "**"),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            steps.forEach { p -> LottieAnimation(composition, { p }, Modifier.size(64.dp), dynamicProperties = paint) }
                        }
                    }
                    CompositionLocalProvider(LocalStill provides true) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            NbMark(NbMarkKind.Done, Nb.green, 40.dp)
                            NbMark(NbMarkKind.Wait, Nb.brand, 40.dp)
                            Text("Куплено 10 акц. по $0,52", color = Nb.green, fontSize = 16.sp)
                        }
                    }
                }
            }
        }
    }

    /** Confetti after a sale only above the average buying price, after fees; never for a purchase or an unfilled order. */
    @Test fun saleGainComparesWithBuyingPrice() {
        val sold = ticketResult(JSONObject().put("status", "filled").put("filled", 10).put("avg", .6).put("fees", .1), buy = false)
        assertEquals(.9, saleGain(sold, .5)!!, 1e-9)
        assertTrue(saleGain(sold, .6)!! < 0)
        assertNull(saleGain(sold, null))
        val bought = ticketResult(JSONObject().put("status", "filled").put("filled", 10).put("avg", .6), buy = true)
        assertNull(saleGain(bought, .5))
        val waiting = ticketResult(JSONObject().put("status", "open").put("filled", 0), buy = false)
        assertNull(saleGain(waiting, .5))
        val rejected = ticketResult(JSONObject().put("status", "rejected").put("reason", "нет цены"), buy = false)
        assertNull(saleGain(rejected, .5))
    }

    @Test fun confettiFromBothLowerCorners() {
        val parties = winParties()
        assertEquals(2, parties.size)
        assertEquals(listOf(300, 240), parties.map { it.angle })
        assertTrue(parties.all { it.colors == CONFETTI_COLOURS && it.timeToLive in 1500..4000 })
    }

    @Test fun aWinIsCelebratedOnce() {
        var stored = ""
        assertFalse(Prefs.celebratedIn(stored, "win|a"))
        stored = Prefs.celebratedWith(stored, "win|a")
        assertTrue(Prefs.celebratedIn(stored, "win|a"))
        assertEquals("win|a", Prefs.celebratedWith(stored, "win|a"))
        repeat(205) { stored = Prefs.celebratedWith(stored, "win|filler-$it") }
        assertFalse("старые ключи вытесняются", Prefs.celebratedIn(stored, "win|a"))
        assertTrue(Prefs.celebratedIn(stored, "win|filler-204"))
        assertEquals(200, stored.split('\n').size)
    }

    /** The cover's colour: grey pictures keep the palette, any other gives an ink readable on a card and on its label. */
    @Test fun coverTintIsReadable() {
        assertNull(coverTintOf(0x808080))
        assertNull(coverTintOf(0xF4F4F6))
        listOf(0xFFE600, 0x00C2FF, 0xE53935, 0x2E7D32, 0x7048E0, 0xFF9800, 0x1A237E).forEach { rgb ->
            val tint = coverTintOf(rgb)!!
            assertTrue("ink on card for ${Integer.toHexString(rgb)}", contrast(tint.ink, Nb.card) >= 4.5)
            assertTrue("ink on label for ${Integer.toHexString(rgb)}", contrast(tint.ink, tint.soft) >= 4.5)
            assertEquals(1f, tint.soft.alpha, 0f)
        }
    }

    /** How the tint looks: the label of «Рынок дня» and the light behind a cover, for several covers. */
    @Test fun coverTintSamples() {
        paparazzi.snapshot {
            NebulaTheme {
                Column(Modifier.background(Nb.bg).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    listOf(0xFFE600, 0x00C2FF, 0xE53935, 0x2E7D32, 0x1A237E).forEach { rgb ->
                        val tint = coverTintOf(rgb)
                        Row(Modifier.coverGlow(tint, 22.dp, 22.dp, 90.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            androidx.compose.foundation.layout.Box(Modifier.size(44.dp).background(androidx.compose.ui.graphics.Color(rgb or (0xFF shl 24)),
                                androidx.compose.foundation.shape.RoundedCornerShape(12.dp)))
                            Text("Рынок дня · Политика", Modifier.background(tint!!.soft, androidx.compose.foundation.shape.CircleShape)
                                .padding(horizontal = 10.dp, vertical = 4.dp), color = tint.ink, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    /** The places 1–3 on their shapes, the 4th and later on a circle; the loading mark at 0, ½ and 1 of its flow. */
    @Test fun shapesOfPlacesAndLoading() {
        assertTrue(rankShape(1) is PolygonShape && rankShape(3) is PolygonShape)
        assertEquals(androidx.compose.foundation.shape.CircleShape, rankShape(4))
        listOf(NbShapes.sun, NbShapes.cookie, NbShapes.pentagon, NbShapes.scallop, NbShapes.pinwheel).forEach { p ->
            val b = p.calculateBounds()
            assertTrue(b[0] >= -1e-3f && b[1] >= -1e-3f && b[2] <= 1.001f && b[3] <= 1.001f)
        }
        val morph = androidx.graphics.shapes.Morph(NbShapes.scallop, NbShapes.pinwheel)
        paparazzi.snapshot {
            NebulaTheme {
                Column(Modifier.background(Nb.card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        (1..5).forEach { RankBadge(it, 26.dp, medalColors.getOrNull(it - 1) ?: Nb.muted) }
                        RankBadge(1, 44.dp, medalColors[0])
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf(0f, .25f, .5f, .75f, 1f).forEach { t ->
                            androidx.compose.foundation.Canvas(Modifier.size(36.dp)) {
                                val path = morph.toPath(t, android.graphics.Path()).asComposePath()
                                path.transform(androidx.compose.ui.graphics.Matrix().apply { scale(size.width, size.height) })
                                drawPath(path, Nb.brand)
                            }
                        }
                    }
                }
            }
        }
    }
}

