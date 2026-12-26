package com.kare

import android.graphics.*
import android.net.Uri
import android.os.Looper
import android.widget.*
import eu.kanade.tachiyomi.source.model.SChapter
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="tr-rTR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkflowTest {
    private val app get()=RuntimeEnvironment.getApplication() as KareApp
    private val s=Series("pkg",124,"Örnek","/moon","Ay İstasyonu",saved=55L)
    private fun ch(n:Int)=SChapter.create().apply { url="/$n";name="Bölüm $n" }

    @Test fun exportedImagesReopenAndMatch() {
        val image=Bitmap.createBitmap(320,510,Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.rgb(12,45,82))
        Canvas(image).drawCircle(80f,200f,70f,Paint().apply { color=Color.YELLOW })
        // Native Android ABIs cannot run inside the host JVM.
        for(format in Format.available().filterNot { it==Format.AVIF || it==Format.JXL }) {
            val staged=PageExport.stage(app,image,format)
            val dest=File.createTempFile("export",".${format.ext}",app.cacheDir)
            assertFalse(dest.inputStream().use { PageExport.matches(staged,it) })
            PageExport.save(app.contentResolver,Uri.fromFile(dest),staged)
            assertEquals(staged.length(),dest.length())
            val decoded=BitmapFactory.decodeFile(dest.path)
            assertEquals(320,decoded.width);assertEquals(510,decoded.height)
            assertFalse(PageExport.matches(staged,staged.readBytes().dropLast(1).toByteArray().inputStream()))
        }
    }

    @Test fun screentoneAndNameSafety() {
        val b=Bitmap.createBitmap(420,180,Bitmap.Config.ARGB_8888)
        val c=Canvas(b)
        c.drawColor(Color.WHITE)
        for(y in 0..179 step 4) c.drawRect(0f,y.toFloat(),420f,y+2f,Paint().apply { color=Color.GRAY })
        c.drawRect(98f,45f,266f,86f,Paint().apply { color=Color.WHITE })
        c.drawText("YOUR PLAN",100f,80f,Paint().apply { textSize=27f })
        assertTrue(repairTone(b,Rect(98,45,266,86)))
        for(y in 45 until 86) assertEquals(b.getPixel(10,y),b.getPixel(120,y))
        assertEquals("",checkedText("YOICHI ISAGI","Yoichi, Isagi"))
        assertEquals("",checkedText("THAT PASS","SSYA1L 1301NOM"))
        assertEquals("Evet!",checkedText("YES!","Evet!"))
    }

    @Test fun backupRestoresShelfButNotCredentials() {
        val shelf=Shelf(app)
        val book=shelf.progress(s.copy(total=4,unread=4),ch(3),1,2)
        app.tags.edit().putStringSet("Favori",setOf(s.key)).apply()
        app.optionsStore.edit().putString("secret","not-exported").apply()
        val bytes=Snapshot.capture(app).bytes()
        assertFalse(bytes.decodeToString().contains("not-exported"))
        for(name in listOf("series","finished","categories","reader")) app.getSharedPreferences(name,0).edit().clear().apply()
        Snapshot.parse(bytes).restore(app)
        assertEquals(book,shelf.find(s.key))
        assertEquals(setOf("/3"),shelf.finished(s))
        assertEquals(setOf(s.key),app.members("Favori"))
        assertEquals(1,app.getSharedPreferences("reader",0).getInt("page."+digest(s.key+"//3"),-1))
        assertThrows(Exception::class.java) { Snapshot.parse("{}".toByteArray()) }
    }

    @Test fun releaseIndexAndScreens() {
        val ctrl=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=ctrl.get()
        val index=Releases(a)
        a.shelf.write(s)
        assertTrue(index.record(s,listOf(ch(2),ch(1))).isEmpty())
        assertEquals(listOf("/3"),index.record(s,listOf(ch(3),ch(2),ch(1))).map { it.url })
        assertEquals(3,index.rows(s).size)
        fun capture(name:String) {
            repeat(10) { shadowOf(Looper.getMainLooper()).idle();Thread.sleep(25) }
            val decor=a.window.decorView
            val image=Bitmap.createBitmap(decor.width,decor.height,Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(image))
            File("build/$name.png").outputStream().use { Format.PNG.write(image,it) }
        }
        a.updates()
        capture("updates")
        a.more()
        capture("more")
        a.settings()
        capture("preferences")
        a.storage()
        capture("storage")
        a.queue()
        capture("queue")
        a.manageCategories()
        ctrl.pause().stop().destroy()
    }
}
