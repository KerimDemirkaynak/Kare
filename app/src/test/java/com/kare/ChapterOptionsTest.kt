package com.kare

import android.graphics.*
import android.os.Looper
import android.view.*
import android.widget.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import java.io.File
import java.util.zip.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[34],qualifiers="tr-rTR-w390dp-h844dp-xxhdpi")
class ChapterOptionsTest {
    private fun tree(v:View):Sequence<View> = sequence {
        yield(v)
        if(v is ViewGroup) for(i in 0 until v.childCount) yieldAll(tree(v.getChildAt(i)))
    }
    @Test fun roundedBrandAndLauncher() {
        val app=RuntimeEnvironment.getApplication()
        val logo=app.getDrawable(R.drawable.icon)!!
        val launcher=app.getDrawable(R.mipmap.kare)!!
        assertTrue(launcher is android.graphics.drawable.AdaptiveIconDrawable)
        val bmp=Bitmap.createBitmap(320,320,Bitmap.Config.ARGB_8888)
        logo.setBounds(0,0,320,320)
        logo.draw(Canvas(bmp))
        for(x in listOf(1,318)) for(y in listOf(1,318))
            assertEquals(0,Color.alpha(bmp.getPixel(x,y)))
        assertEquals(255,Color.alpha(bmp.getPixel(160,8)))
        File("build/kare-logo.png").outputStream().use { Format.PNG.write(bmp,it) }
        val pair=Bitmap.createBitmap(700,360,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(pair)
        canvas.drawColor(Color.rgb(18,19,21))
        canvas.drawBitmap(bmp,20f,20f,null)
        launcher.setBounds(360,20,680,340)
        launcher.draw(canvas)
        File("build/kare-icons.png").outputStream().use { Format.PNG.write(pair,it) }
    }

    @Test fun readerModeSurvivesAcrossChapterKeys() {
        val ctrl=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=ctrl.get()
        val prefs=a.getSharedPreferences("reader",0)
        prefs.edit().putBoolean("firstChoice",true).apply()
        val root=a.window.decorView
        fun book(n:Int)=Book("Test",1,"a/$n","Chapter $n",seriesKey="a") {
            Bitmap.createBitmap(140,290,Bitmap.Config.ARGB_8888)
        }
        a.optionsStore.edit().putInt("mode",ReadingMode.LTR.ordinal).apply()
        a.openReader(book(1),{})
        fun strip()=tree(root).filterIsInstance<Strip>().single()
        assertEquals(ReadingMode.LTR,strip().mode)
        tree(root).first { it.contentDescription=="Okuma modu" }.performClick()
        (tree(root).filterIsInstance<TextView>().first { it.text=="Webtoon" }.parent.parent as View).performClick()
        a.openReader(book(2),{})
        assertEquals(ReadingMode.WEBTOON,strip().mode)
        assertEquals(ReadingMode.LTR,a.seriesReadingMode("b","en"))
        for(mode in ReadingMode.entries) {
            prefs.edit().putString("mode."+digest("a"),mode.name).apply()
            assertEquals(mode,a.seriesReadingMode("a","en","a/3"))
        }
        ctrl.pause().stop().destroy()
    }

    @Test fun webtoonPullAtBoundary() {
        val a=RuntimeEnvironment.getApplication()
        val strip=Strip(a,1,ReadingMode.WEBTOON)
        strip.layout(0,0,1000,1800)
        strip.setArea(0,Rect(0,0,1000,1800))
        val edges=mutableListOf<Int>()
        strip.onEdge={ edges.add(it) }
        fun pull(from:Float,to:Float,time:Long) {
            for((i,action) in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP).withIndex()) {
                val e=MotionEvent.obtain(time,time+100*i,action,500f,if(i==0) from else to,0)
                strip.onTouchEvent(e)
                e.recycle()
            }
        }
        pull(1100f,1000f,1000)
        assertTrue(edges.isEmpty())
        pull(1200f,600f,2000)
        pull(600f,1200f,3000)
        assertEquals(listOf(1,-1),edges)
    }

    @Test fun translatedCbzPreservesOriginalAndBlankPage() {
        val app=RuntimeEnvironment.getApplication()
        val inFile=File(app.cacheDir,"in.cbz")
        val result=File(app.cacheDir,"out.cbz")
        val page=Bitmap.createBitmap(420,360,Bitmap.Config.ARGB_8888)
        page.eraseColor(Color.WHITE)
        ZipOutputStream(inFile.outputStream()).use { zip ->
            for(i in 1..2) {
                zip.putNextEntry(ZipEntry("000$i.png"))
                Format.PNG.write(page,zip)
                zip.closeEntry()
            }
        }
        val original=inFile.readBytes()
        var runs=0
        val events=mutableListOf<Int>()
        val changed=runBlocking {
            translatedArchive(app,inFile,result,false,{i,_ -> events.add(i) }) { _,accept ->
                runs++
                if(runs==1) listOf(Balloon("HELLO",listOf(Rect(100,145,315,205)),Rect(50,70,370,290),
                    Color.WHITE,IntArray(220){320},translation="MERHABA")).filter(accept) else emptyList()
            }
        }
        assertEquals(2,runs)
        assertEquals(2,events.last())
        assertEquals(1,changed)
        assertArrayEquals(original,inFile.readBytes())
        ZipFile(result).use { zip ->
            assertEquals(2,zip.size())
            val bmp=zip.getInputStream(zip.getEntry("0001.webp")).use { decode(it) }
            assertEquals(420,bmp.width)
            assertFalse(page.sameAs(bmp))
            assertTrue(zip.getEntry("0002.png").size>0)
        }
    }

    @Test fun languageChangeWithProgress() {
        val ctrl=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=ctrl.get()
        a.shelf.write(Series("test",7L,"Source","/1","Atlas",visited=100L,chapterName="Chapter 3",page=3,count=20))
        val root=a.window.decorView
        for((lang,label) in listOf("en" to "Continue","de" to "Weiterlesen","es" to "Continuar","tr" to "Devam et")) {
            a.optionsStore.edit().putString("locale",lang).apply()
            a.setPalette()
            a.home()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(tree(root).filterIsInstance<TextView>().any { it.text.toString()=="$label  ›" })
            if(lang=="en") {
                val bmp=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
                root.draw(Canvas(bmp))
                File("build/english.png").outputStream().use { Format.PNG.write(bmp,it) }
                a.settings()
                assertTrue(tree(root).filterIsInstance<Switch>().none { it.text=="Balon düzenleme" })
            }
        }
        ctrl.pause().stop().destroy()
    }
}
