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
class LetteringTest {
    private val app get()=RuntimeEnvironment.getApplication()
    @Test fun sentenceCaseAndUntranslatedFragments() {
        assertEquals("But he didn't sense that...",sentenceForTranslation("BUT HE DIDN’ T SENSE THAT..."))
        assertEquals("When I'd make the unknown happen!",sentenceForTranslation("WHEN I'D MAKE THE UNKNOWN HAPPEN!"))
        assertEquals("",checkedText("THAT'S WHY HIS OFF-THE-BALL FOOTWORK WAS SO EFFECTIVE!",
            "Bu yüzden top-top-off-the footwork çok etkili oldu!"))
        assertEquals("Ama bunu sezmedi...",checkedText("BUT HE DIDN'T SENSE THAT...", "Ama bunu sezmedi..."))
    }
    @Test fun acrossTwoTonesWithMissedLines() {
        val image=Bitmap.createBitmap(900,380,Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.BLACK)
        val c=Canvas(image)
        val pen=Paint()
        for(y in 0..379) {
            pen.color=if(y%6<2) Color.rgb(103,103,103) else Color.rgb(226,226,226)
            c.drawRect(0f,y.toFloat(),276f,y+1f,pen)
            c.drawRect(460f,y.toFloat(),900f,y+1f,pen)
        }
        c.drawRect(432f,0f,440f,380f,Paint().apply { color=Color.WHITE })
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface=Typeface.createFromAsset(app.assets,"comicrelief.ttf")
            isFakeBoldText=true
            textSize=38f;textSkewX=-.19f;textScaleX=.91f;textAlign=Paint.Align.CENTER
        }
        val fragments=mutableListOf<Fragment>()
        val originals=listOf(listOf("...AND","WAITING","FOR THE","MOMENT..."),listOf("BUT HE","DIDN'T","SENSE","THAT..."))
        val answers=listOf("Ve o anı beklerken...","Ama bunu sezmedi...")
        for((k,lines) in originals.withIndex()) {
            val center=if(k==0) 265 else 682
            for((j,line) in lines.withIndex()) {
                val y=122+45*j
                c.drawText(line,center.toFloat(),y.toFloat(),Paint(p).apply {
                    color=Color.WHITE;style=Paint.Style.STROKE;strokeWidth=7f;strokeJoin=Paint.Join.ROUND
                })
                c.drawText(line,center.toFloat(),y.toFloat(),p)
                val dx=(p.measureText(line)/2).toInt()
                if(j!=2) fragments+=Fragment(line,Rect(center-dx,y-30,center+dx,y+1))
            }
        }
        fun save(im:Bitmap,name:String) { File("build/$name.png").outputStream().use { Format.PNG.write(im,it) } }
        save(image,"letter0")
        val initial=Detector(image).detect(fragments,false,true)
        val info=initial.map { "${it.original} ${it.area} ${it.lines.size} ${it.letterInk?.size}" }.toString()
        assertEquals(info,2,initial.size)
        assertTrue(info,initial.all { it.letterInk!=null && it.lines.size==4 })
        val incomplete=runBlocking { recoverLines(image,initial) { emptyList() } }
        assertTrue(incomplete.isEmpty())
        var index=0
        val found=runBlocking { recoverLines(image,initial) { crop ->
            val k=index++
            save(crop,"isolated$k")
            val b=initial[k]
            val scale=48f/b.referenceSize
            b.lines.mapIndexed { j,r ->
                fun x(n:Int)=((n-b.area.left)*scale+24f).toInt()
                fun y(n:Int)=((n-b.area.top)*scale+24f).toInt()
                Fragment(originals[k][j],Rect(x(r.left),y(r.top),x(r.right),y(r.bottom)))
            }
        } }
        assertEquals(originals.map { it.joinToString(" ") },found.map { it.original })
        val result=Typesetter(app).render(image,found.mapIndexed { i,b -> b.copy(translation=answers[i]) })
        save(result,"letter1")
        assertFalse(image.sameAs(result))
        for(y in 0..379) assertEquals(image.getPixel(436,y),result.getPixel(436,y))
        val clear=image.copy(Bitmap.Config.ARGB_8888,true)
        found.forEach { restoreLettering(clear,it) }
        for(y in 70..280) for(x in 582 until 780)
            assertEquals("stripe $x $y",image.getPixel(860,y),clear.getPixel(x,y))
    }
}
