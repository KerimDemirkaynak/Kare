package com.kare

import android.graphics.*
import android.os.Looper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderTest {
    private fun sample(color:Int) = Bitmap.createBitmap(300,400,Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
    private val app get()=RuntimeEnvironment.getApplication()

    @Test fun stripLayoutAndTransitions() {
        val images=listOf(sample(Color.RED),sample(Color.GREEN),sample(Color.BLUE))
        val reader=Strip(app,3,ReadingMode.RTL)
        reader.layout(0,0,300,600)
        reader.image={images[it]}
        images.indices.forEach { reader.setArea(it,Rect(0,0,300,400)) }
        fun at(y:Int):Int {
            val bmp=Bitmap.createBitmap(300,600,Bitmap.Config.ARGB_8888)
            reader.draw(Canvas(bmp))
            return bmp.getPixel(150,y)
        }
        assertEquals(Color.RED,at(300))
        assertEquals(Color.BLACK,at(550))
        reader.go(1)
        for(mode in ReadingMode.entries) {
            reader.changeMode(mode)
            assertEquals(1,reader.index)
            assertEquals(Color.GREEN,at(300))
        }
        assertEquals(Color.BLACK,at(402))
        reader.changeMode(ReadingMode.WEBTOON)
        assertEquals(Color.GREEN,at(399))
        assertEquals(Color.BLUE,at(400))
        reader.go(2)
        assertEquals(2,reader.index)
        assertEquals(Color.BLUE,at(490))
        reader.changeMode(ReadingMode.VERTICAL)
        assertEquals(2,reader.index)
    }

    @Test fun cropDoesNotChangeSource() {
        val image=sample(Color.WHITE)
        Canvas(image).drawRect(30f,18f,285f,383f,Paint().apply { color=Color.RED })
        assertEquals(Rect(30,18,285,383),marginBounds(image))
        assertEquals(Color.WHITE,image.getPixel(0,0))
    }
}
