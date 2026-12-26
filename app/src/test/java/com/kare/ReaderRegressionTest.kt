package com.kare

import android.app.*
import android.graphics.*
import android.os.Looper
import android.view.*
import android.widget.*
import eu.kanade.tachiyomi.source.model.SChapter
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="tr-rTR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderRegressionTest {
    private val app get()=RuntimeEnvironment.getApplication()
    private fun View.children():List<View> = listOf(this)+if(this is ViewGroup)
        (0 until childCount).flatMap { getChildAt(it).children() } else emptyList()
    @Test fun localizedActions() {
        for((locale,expected) in listOf("en" to "Download","de" to "Herunterladen","tr" to "İndir")) {
            app.optionsStore.edit().putString("locale",locale).putBoolean("guided",true).apply()
            val ctrl=Robolectric.buildActivity(MainActivity::class.java).setup()
            val a=ctrl.get()
            val entry=Listing("Example","test.reader","https://example.org/demo.apk".toHttpUrl(),"1.0",1L,setOf("en"),"",false)
            val catalog=Catalog(Repo("https://example.org","Example",""),listOf(entry))
            CatalogScreen(a,Repositories(a),Plugins(a),{},{},{_,_->}).display(catalog)
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200))
            val decor=a.window.decorView
            val list=decor.children().filterIsInstance<ListView>().first()
            val row=list.adapter.getView(0,null,list)
            assertEquals(expected,row.children().filterIsInstance<TextView>().last().text.toString())
            val bitmap=Bitmap.createBitmap(decor.width,decor.height,Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(bitmap))
            File("build/catalog-$locale.png").outputStream().use { Format.PNG.write(bitmap,it) }
            bitmap.recycle()
            val s=Series("test",7,"Example","/example","Example")
            a.startDownload(s,SChapter.create().apply { name="Example";url="/test" })
            val dialog=ShadowAlertDialog.getLatestAlertDialog()
            assertEquals(expected,dialog.getButton(-1).text.toString())
            assertTrue(dialog.window!!.decorView.children().filterIsInstance<TextView>().any { it.text.toString()==tr("Bölüm nereye indirilsin?") })
            dialog.dismiss()
            ctrl.pause().stop().destroy()
        }
    }

    @Test fun twoReadsOfSameInk() {
        fun block(text:String,x:Int) = Rect(x,10,x+100,90).let {
            Balloon(text,listOf(it),it,Color.WHITE,IntArray(80){100})
        }
        val a=block("Your next move",10)
        val b=block("Your next 7 move",12)
        val c=block(a.original,125)
        assertEquals(listOf(a),pruneOverlaps(listOf(a,b)))
        assertEquals(listOf(a,c),pruneOverlaps(listOf(b,c,a)))
        assertEquals(listOf(a,c),pruneOverlaps(listOf(a,c)))
    }

    @Test fun toneOutsideFrameStaysOutside() {
        val bmp=Bitmap.createBitmap(170,120,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint=Paint()
        for(y in 0..119 step 4) canvas.drawRect(0f,y.toFloat(),170f,y+2f,paint.apply { color=Color.GRAY })
        canvas.drawRect(31f,9f,139f,114f,paint.apply { color=Color.BLACK })
        canvas.drawRect(33f,11f,137f,112f,paint.apply { color=Color.WHITE })
        val r=Rect(35,44,135,80)
        assertFalse(repairTone(bmp,r))
        val b=Balloon("Sample",listOf(r),Rect(36,17,134,100),Color.WHITE,IntArray(83){98},"Örnek")
        val result=Typesetter(app).render(bmp,listOf(b))
        for(y in 10..112) for(x in listOf(31,32,137,138)) assertEquals(Color.BLACK,result.getPixel(x,y))
    }

    @Test fun separateStackedWordsAndPreserveScores() {
        val image=Bitmap.createBitmap(99,68,Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.WHITE)
        for(y in listOf(6,38)) Canvas(image).drawText("HELLO",8f,y+20f,Paint().apply { textSize=23f })
        val r=Rect(0,0,99,68)
        assertEquals(2,splitInkRows(image,r).size)
        val score=Fragment("18",r,confidence=.99f)
        assertEquals(score,chooseEnglish(score,Fragment("IB",r,confidence=.8f)))
        assertEquals("ACT",chooseEnglish(Fragment("A7",r,confidence=.57f),Fragment("ACT",r,confidence=.95f))?.text)
    }
}
