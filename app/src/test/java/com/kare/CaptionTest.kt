package com.kare

import android.graphics.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CaptionTest {
    @Test fun openDarkCaptionAndInverseRetry() {
        val image=Bitmap.createBitmap(780,390,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(image)
        canvas.drawColor(Color.rgb(4,4,8))
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=Color.WHITE
            typeface=Typeface.createFromAsset(RuntimeEnvironment.getApplication().assets,"comicrelief.ttf")
            textSize=32f
            setShadowLayer(10f,0f,0f,Color.RED)
        }
        val lines=listOf("HE WAS THE MOST POWERFUL","BEING IN THE ENTIRE WORLD...")
        val boxes=lines.mapIndexed { i,text ->
            val x=(780-paint.measureText(text))/2
            val y=116+i*43
            canvas.drawText(text,x,y.toFloat(),paint)
            val b=Rect().apply { paint.getTextBounds(text,0,text.length,this); offset(x.toInt(),y);inset(-2,-2) }
            Fragment(text,b)
        }
        canvas.drawCircle(390f,350f,74f,Paint().apply { color=Color.rgb(98,77,154) })
        val fragments=runBlocking { readCaptions(image) { scan ->
            if(Color.red(scan.getPixel(0,0))>200) boxes else emptyList()
        } }
        val found=Detector(image).detect(fragments,true,true)
        assertEquals(1,found.size)
        assertTrue(found.single().caption)
        assertEquals(lines.joinToString(" "),found.single().original)
        val page=Typesetter(RuntimeEnvironment.getApplication()).render(image,
            listOf(found.single().copy(translation="O, dünyadaki en güçlü varlıktı...")))
        assertFalse(image.sameAs(page))
        assertEquals(image.getPixel(390,345),page.getPixel(390,345))
        assertEquals(image.getPixel(20,130),page.getPixel(20,130))
        listOf(image,page).forEachIndexed { i,b ->
            File("build/caption$i.png").outputStream().use { Format.PNG.write(b,it) }
        }
    }

    @Test fun lightNarrationAndBalloonRemainSeparate() {
        val image=Bitmap.createBitmap(650,600,Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.WHITE)
        val c=Canvas(image)
        val p=Paint().apply { textSize=26f }
        c.drawText("THE NEXT DAY",140f,80f,p)
        c.drawOval(90f,270f,390f,460f,Paint().apply { style=Paint.Style.STROKE;strokeWidth=4f })
        c.drawText("HELLO!",187f,370f,p)
        val items=Detector(image).detect(listOf(Fragment("THE NEXT DAY",Rect(139,58,319,83)),
            Fragment("HELLO!",Rect(184,348,280,373))),false)
        assertEquals(2,items.size)
        assertTrue(items.first().caption)
        assertFalse(items.last().caption)
    }
    @Test fun pageWideLinkedSpeakersAreTranslatedSeparately() {
        val page=Bitmap.createBitmap(580,640,Bitmap.Config.ARGB_8888)
        page.eraseColor(Color.rgb(18,37,49))
        val c=Canvas(page)
        val white=Paint().apply { color=Color.WHITE }
        c.drawOval(249f,60f,575f,428f,white)
        c.drawOval(33f,300f,360f,606f,white)
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign=Paint.Align.CENTER
            textSize=25f
            typeface=Typeface.createFromAsset(RuntimeEnvironment.getApplication().assets,"barlowcondensed.ttf")
        }
        val fragments=mutableListOf<Fragment>()
        fun put(x:Int,y:Int,words:List<String>) {
            for((i,t) in words.withIndex()) {
                val base=y+32*i
                c.drawText(t,x.toFloat(),base.toFloat(),p)
                val dx=(p.measureText(t)/2).toInt()+1
                fragments+=Fragment(t,Rect(x-dx,base-22,x+dx,base+2))
            }
        }
        put(414,125,listOf("GENERALLY","SPEAKING,","REINCARNATION","IS ALL ABOUT","BECOMING","HANDSOME, AND","MAKING YOUR","HAREM!"))
        put(194,425,listOf("AND I DON'T","EVEN HAVE","LIMBS!!"))
        val found=Detector(page).detect(fragments,true,true)
        assertEquals(found.map { it.original }.toString(),2,found.size)
        assertTrue(found.first().original.endsWith("HAREM!"))
        assertEquals("AND I DON'T EVEN HAVE LIMBS!!",found.last().original)
        val rendered=Typesetter(RuntimeEnvironment.getApplication()).render(page,listOf(
            found[0].copy(translation="Genelde yeniden doğunca yakışıklı olup kendine bir harem kurarsın!"),
            found[1].copy(translation="Benimse kolum bacağım bile yok!")))
        listOf(page,rendered).forEachIndexed { i,b ->
            File("build/linked$i.png").outputStream().use { Format.PNG.write(b,it) }
        }
        val missing=Detector(page).detect(fragments.take(8),true,true)
        assertTrue(missing.any { it.retry!=null && it.area.centerX()<250 })
    }

    @Test fun croppedPointedBubblesShareWhitePaper() {
        val bitmap=Bitmap.createBitmap(576,480,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(10,64,132))
        val c=Canvas(bitmap)
        val path=Path().apply {
            moveTo(0f,210f);lineTo(50f,170f);lineTo(45f,110f);lineTo(276f,130f)
            lineTo(225f,104f);lineTo(286f,65f);lineTo(280f,0f);lineTo(576f,0f)
            lineTo(576f,205f);lineTo(332f,192f);lineTo(400f,260f);lineTo(270f,320f)
            lineTo(295f,415f);lineTo(220f,343f);lineTo(67f,316f);close()
        }
        c.drawPath(path,Paint().apply { color=Color.WHITE })
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize=21f;textSkewX=-.26f }
        val boxes=mutableListOf<Fragment>()
        fun put(x:Int,y:Int,text:String) {
            c.drawText(text,x.toFloat(),y.toFloat(),p)
            boxes+=Fragment(text,Rect(x-2,y-17,x+p.measureText(text).toInt()+6,y+3))
        }
        put(300,76,"ARE YOU KIDDING");put(300,104,"ME?! WHAT THE");put(310,132,"HELL IS THIS!!")
        put(90,223,"NO! I TURNED");put(87,253,"INTO A TREE...")
        val result=Detector(bitmap).detect(boxes,true,true)
        assertEquals(listOf("ARE YOU KIDDING ME?! WHAT THE HELL IS THIS!!","NO! I TURNED INTO A TREE..."),result.map { it.original })
        val rendered=Typesetter(RuntimeEnvironment.getApplication()).render(bitmap,listOf(
            result[0].copy(translation="Dalga mı geçiyorsun?! Bu da ne böyle?!"),
            result[1].copy(translation="Hayır! Bir ağaca dönüştüm...")))
        listOf(bitmap,rendered).forEachIndexed { i,b ->
            File("build/spiky$i.png").outputStream().use { Format.PNG.write(b,it) }
        }
    }
}
