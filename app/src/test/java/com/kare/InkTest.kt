package com.kare

import android.graphics.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun originalInkIsReplacedInPng() {
        val image = app.assets.open("istasyon.webp").use { BitmapFactory.decodeStream(it) }
        val bubbles = Detector(image).detect(listOf(
            Fragment("AGAIN.",Rect(765,879,949,925)),
            Fragment("LET’S",Rect(77,1154,241,1213)),
            Fragment("THE",Rect(804,708,906,754)),
            Fragment("TRAIN IS",Rect(744,765,969,812)),
            Fragment("LATE",Rect(791,823,925,870)),
            Fragment("WALK",Rect(74,1225,247,1280)),
            Fragment("TO THE",Rect(52,1290,270,1347)),
            Fragment("SEA!",Rect(87,1356,234,1417))
        ), false)
        assertEquals(listOf("THE TRAIN IS LATE AGAIN.", "LET’S WALK TO THE SEA!"), bubbles.map { it.original })
        val page = Typesetter(app).render(image, listOf(
            bubbles[0].copy(translation="Tren yine gecikti."),
            bubbles[1].copy(translation="Hadi denize yürüyelim!")
        ))
        val file = File("build/ink.png")
        file.outputStream().use { page.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val baked = BitmapFactory.decodeFile(file.path)
        val webp = File("build/ink.webp")
        webp.outputStream().use { Format.LOSSLESS.write(page,it) }
        assertTrue(page.sameAs(BitmapFactory.decodeFile(webp.path)))
        var changes = 0
        for (y in 0 until image.height step 2) for (x in 0 until image.width step 2) {
            if (image.getPixel(x,y) != baked.getPixel(x,y)) {
                assertTrue(Rect(727,658,981,994).contains(x,y) || Rect(40,1090,278,1475).contains(x,y))
                changes++
            }
        }
        assertTrue(changes > 5000)
    }

    @Test fun verticalColumnsAndOpenBackground() {
        val image = Bitmap.createBitmap(500,400,Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.WHITE)
        val canvas = Canvas(image)
        canvas.drawOval(80f,50f,320f,350f,Paint().apply { style=Paint.Style.STROKE; strokeWidth=5f })
        val found = Detector(image).detect(listOf(
            Fragment("左",Rect(140,120,190,275),true),
            Fragment("右",Rect(205,120,250,275),true),
            Fragment("outside",Rect(350,50,445,80))
        ),true)
        assertEquals("右左",found.single().original)
    }

    @Test fun erasingInkPreservesPanelFrame() {
        val image = Bitmap.createBitmap(350,270,Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.WHITE)
        val c = Canvas(image)
        c.drawRect(30f,0f,39f,270f,Paint())
        c.drawRect(100f,60f,111f,74f,Paint())
        val b = Detector(image).manual(Rect(25,50,300,200)).copy(translation="Merhaba")
        val out = Typesetter(app).render(image,listOf(b))
        assertEquals(Color.BLACK,out.getPixel(34,100))
        assertEquals(Color.WHITE,out.getPixel(105,68))
        assertEquals(Color.BLACK,image.getPixel(105,68))
    }

    @Test fun twoSpeakersOnOneLine() {
        val row = splitLine(listOf(
            Fragment("YOU’RE",Rect(871,1262,945,1284)),
            Fragment("THE",Rect(953,1262,997,1284)),
            Fragment("RIGHT.",Rect(1022,1265,1103,1292))
        ))
        assertEquals(listOf("YOU’RE THE","RIGHT."), row.map { it.text })
    }
}
