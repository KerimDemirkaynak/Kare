package com.kare

import android.graphics.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecoveryTest {
    @Test fun missedShortBubbleIsOnlyAProposalUntilRead() {
        val page=Bitmap.createBitmap(560,500,Bitmap.Config.ARGB_8888)
        page.eraseColor(Color.BLACK)
        val c=Canvas(page)
        c.drawOval(160f,100f,270f,244f,Paint().apply { color=Color.WHITE })
        for(x in listOf(190f,210f,230f)) c.drawRect(x,160f,x+11f,183f,Paint())
        val candidates=Detector(page).detect(emptyList(),true,true)
        val candidate=candidates.single()
        assertTrue(candidate.original.isEmpty())
        assertEquals(3,candidate.retry!!.size)
        val noText=runBlocking { recoverLines(page,candidates) { emptyList() } }
        assertTrue(noText.isEmpty())
    }

    @Test fun incompleteRecognitionIsRetriedWithoutPanelInk() {
        val image=Bitmap.createBitmap(450,360,Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.WHITE)
        val canvas=Canvas(image)
        canvas.drawOval(105f,45f,345f,315f,Paint().apply { style=Paint.Style.STROKE; strokeWidth=4f })
        val black=Paint()
        for(y in listOf(120,154,188)) for(x in 176..272 step 16)
            canvas.drawRect(x.toFloat(),y.toFloat(),x+10f,y+25f,black)
        val initial=Detector(image).detect(listOf(Fragment("THE RED",Rect(176,154,282,179))),true)
        assertEquals(21,initial.single().retry!!.size)
        val missed=runBlocking { recoverLines(image,initial) { emptyList() } }
        assertTrue(missed.isEmpty())
        val recovered=runBlocking {
            recoverLines(image,initial) { crop ->
                assertEquals(Color.WHITE,crop.getPixel(0,0))
                assertEquals(Color.BLACK,crop.getPixel(24,24))
                listOf(Fragment("I'M THE RED KEEPER!",Rect(16,16,crop.width-16,crop.height-16)))
            }
        }
        val bubble=recovered.single()
        assertEquals("I'M THE RED KEEPER!",bubble.original)
        val result=Typesetter(RuntimeEnvironment.getApplication()).render(image,listOf(bubble.copy(translation="Ben!")))
        assertEquals(image.getPixel(105,180),result.getPixel(105,180))
        assertEquals(Color.WHITE,result.getPixel(178,122))
        assertEquals(Color.BLACK,image.getPixel(178,122))
    }
}
