package com.kare

import android.graphics.*
import android.os.Looper
import org.robolectric.Shadows.shadowOf
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="tr-rTR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PaddleLocalTest {
    @Test fun nativeEndToEnd() {
        val dir=File("../fixtures/models")
        val pack=File("../fixtures/PaddleOCR.zip")
        org.junit.Assume.assumeTrue(pack.exists() || File(dir,"v6.onnx").isFile)
        val app=RuntimeEnvironment.getApplication()
        if(pack.exists()) runBlocking { pack.inputStream().use { PaddleModels.unpack(app,it) } }
        for(model in Model.entries) {
            if(!pack.exists()) File(dir,model.id+".onnx").inputStream().use { model.install(app,it) }
            assertTrue(model.checked(app).isFile)
        }
        val image=Bitmap.createBitmap(800,440,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(image)
        canvas.drawColor(Color.GRAY)
        canvas.drawOval(45f,40f,755f,395f,Paint().apply { color=Color.WHITE })
        val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize=61f; textAlign=Paint.Align.CENTER }
        canvas.drawText("HELLO WORLD",400f,180f,pen)
        canvas.drawText("STAY HERE",400f,267f,pen)
        File("build/paddle-input.png").outputStream().use { Format.PNG.write(image,it) }
        val report=File("build/local-results.txt")
        report.writeText("")
        for(engine in listOf(3,4)) {
            val results=runBlocking { Translate.read(app,image,Options("en",ocr=engine)) }
            report.appendText("$engine $results\n")
            val text=results.joinToString(" ") { it.text }.uppercase()
            assertTrue(text,text.contains("HELLO") && text.contains("STAY"))
            val sample=BitmapFactory.decodeFile("build/letter0.png")
            if(sample!=null) {
                report.appendText("lettering $engine "+runBlocking { LocalPaddle.read(app,engine,sample,false) }+"\n")
                val lines=runBlocking { Translate.balloons(app,sample,Options("en",ocr=engine),true) }
                report.appendText("blocks $engine "+lines.map { it.original }+"\n")
            }
            val chapter=BitmapFactory.decodeFile("../fixtures/pages/page14.png")
            if(chapter!=null) {
                val start=System.nanoTime()
                val lines=runBlocking { Translate.balloons(app,chapter,Options("en",ocr=engine),true) }
                report.appendText("chapter $engine "+(System.nanoTime()-start)/1000000+"ms "+lines.map { it.original }+"\n")
                assertFalse(lines.any { "FUNNY" in it.original && "DRAGON" in it.original })
                assertFalse(lines.any { "CRAZY" in it.original && "GOTTA" in it.original })
                assertTrue(lines.any { "FUNNY" in it.original })
                assertTrue(lines.any { "DRAGON" in it.original })
                assertTrue(lines.isNotEmpty())
            }
        }
        val ctrl=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=ctrl.get()
        a.modelScreen()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600))
        val v=a.window.decorView
        val bmp=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        File("build/local-models.png").outputStream().use { Format.PNG.write(bmp,it) }
        ctrl.pause().stop().destroy()
        runBlocking { LocalPaddle.clear(app,Model.EN) }
        assertTrue(Model.DET.exists(app))
        runBlocking { LocalPaddle.clear(app,Model.V6) }
        assertFalse(Model.DET.exists(app))
    }
    @Test fun restoreOnlyVisibleSpaces() {
        val image=Bitmap.createBitmap(100,30,Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.WHITE)
        val c=Canvas(image)
        for(x in listOf(5f,17f,29f,51f,63f,75f)) c.drawRect(x,5f,x+10f,25f,Paint())
        val area=Rect(0,0,100,30)
        assertEquals("FOR THE",restoreGaps(image,area,"FORTHE"))
        assertEquals("FOR THE",restoreGaps(image,area,"FOR THE"))
        assertEquals("HELLO",restoreGaps(image,area,"HELLO"))
    }
    @Test fun rejectMergedDuplicate() {
        fun block(text:String,x:Int,w:Int)=Rect(x,5,x+w,60).let {
            Balloon(text,listOf(it),it,Color.WHITE,IntArray(55){w})
        }
        val a=block("Come back!",10,75)
        val b=block("Right now",90,70)
        val c=block("Come right back now",10,150)
        val elsewhere=block(c.original,200,150)
        assertEquals(listOf(a,b,elsewhere),pruneOverlaps(listOf(a,c,b,elsewhere)))
        assertEquals(listOf(a,c),pruneOverlaps(listOf(a,c)))
    }
    @Test fun rejectTruncationAndMapCoordinates() {
        val app=RuntimeEnvironment.getApplication()
        assertThrows(IllegalStateException::class.java) {
            Model.EN.install(app,byteArrayOf(1,2,3).inputStream())
        }
        assertFalse(Model.EN.exists(app))
        val scores=FloatArray(128*64)
        for(y in 16..24) for(x in 20..56) scores[128*y+x]=.91f
        val r=detectLines(scores,128,64,256,128).single()
        assertTrue(r.contains(76,40))
        assertTrue(r.left<40 && r.right>112)
    }
}
