package com.kare

import android.graphics.*
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[34], qualifiers="tr-rTR-w390dp-h844dp-xxhdpi")
class ScreenTest {
    private fun children(v: View): Sequence<View> = sequence {
        yield(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(children(v.getChildAt(i)))
    }
    @Test fun catalogFilterAndPersistence() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=controller.get()
        val data="""[{"name":"Demo A","pkg":"test.one","apk":"a.apk","lang":"all","version":"1.4.1","code":1,"sources":[{"name":"Bulut","lang":"tr"}]},
            {"name":"Demo B","pkg":"test.two","apk":"b.apk","lang":"en","version":"1.4.8","code":8}]"""
        val catalog=kotlinx.coroutines.runBlocking { RepoReader {
            (if(it.encodedPath.endsWith("repo.json")) """{"meta":{"name":"Test"}}""" else data).toByteArray()
        }.read("https://example.org/index.min.json") }
        val repos=Repositories(a)
        repos.save(catalog.repo)
        assertEquals(catalog.repo,Repositories(a).list().single())
        assertThrows(IllegalArgumentException::class.java) { repos.save(catalog.repo.copy(key="12".repeat(32))) }
        CatalogScreen(a,repos,Plugins(a),{},{},{_,_->}).display(catalog)
        shadowOf(Looper.getMainLooper()).idle()
        val views=children(a.window.decorView)
        val list=views.filterIsInstance<android.widget.ListView>().single()
        assertEquals(2,list.count)
        views.filterIsInstance<android.widget.EditText>().first().setText("bulut")
        assertEquals(1,list.count)
        assertEquals("test.one",(list.getItemAtPosition(0) as Listing).pkg)
        repos.remove(catalog.repo)
        assertTrue(repos.list().isEmpty())
        controller.pause().stop().destroy()
    }

    @Test fun floatingDockAndInstantTabs() {
        val ctrl=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=ctrl.get()
        val root=a.window.decorView
        val titles=listOf("Son Tren","İz","Düş Kapanı","Kül","Kayıp Renkler","Ufuk","Yolcu","Gölge","Yıldız","Atlas")
        titles.forEachIndexed { i,t -> a.shelf.save(Series("test",5L,"Bulut","/book/$i",t),true) }
        a.library(false)
        fun layout()=shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
        fun dock()=children(root).single { it.tag=="kare.dock" } as ViewGroup
        layout()
        val pill=dock()
        val grid=children(root).filterIsInstance<CoverGrid>().single()
        assertFalse(grid.clipToPadding)
        assertTrue(grid.paddingBottom>pill.height)
        assertTrue(pill.left>0 && pill.bottom<(pill.parent as View).height)
        assertSame(grid.parent,pill.parent.let { (it as ViewGroup).getChildAt(0) })
        assertTrue(grid.bottom>pill.bottom)
        assertEquals(5,pill.childCount)
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/dock.png").outputStream().use { Format.PNG.write(bitmap,it) }
        grid.setSelection(grid.count-1)
        layout()
        val last=grid.getChildAt(grid.childCount-1)
        assertTrue(last.bottom+grid.top<=pill.top)
        for(i in listOf(2,3,4,1,0)) {
            dock().getChildAt(i).performClick()
            val bar=dock()
            val content=(bar.parent as ViewGroup).getChildAt(0)
            assertTrue(bar.getChildAt(i).isSelected)
            assertEquals(1f,content.alpha,0f)
            assertEquals(0f,content.translationY,0f)
            assertEquals(1f,content.scaleX,0f)
            layout()
        }
        a.settings()
        assertFalse(children(root).any { it.tag=="kare.dock" })
        ctrl.pause().stop().destroy()
    }
    @Test fun navigateAndRender() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=controller.get()
        val decor=a.window.decorView
        fun capture(name:String) {
            shadowOf(Looper.getMainLooper()).idle()
            val bitmap=Bitmap.createBitmap(decor.width,decor.height,Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(bitmap))
            File("build/$name.png").outputStream().use { Format.PNG.write(bitmap,it) }
        }
        fun find(value:String)=children(decor).filterIsInstance<TextView>().first { it.text.toString()==value }
        capture("home")
        find("Ayarlar").performClick()
        if(ExtraOcr.available) {
            val ocr=children(decor).filterIsInstance<android.widget.Spinner>().first {
                it.count==3 && it.getItemAtPosition(2).toString().contains("Tesseract")
            }
            ocr.setSelection(2)
            shadowOf(Looper.getMainLooper()).idle()
        }
        capture("settings")
        assertFalse((find("Balon düzenleme") as android.widget.Switch).isChecked)
        find("Kaydet").performClick()
        assertEquals(if(ExtraOcr.available) 2 else 0,a.options.ocr)
        find("Kaynaklar").let { (it.parent.parent as View).performClick() }
        assertTrue(find("Depo ekle").isShown)
        assertTrue(find("APK seç").isShown)
        capture("sources")
        find("‹").performClick()
        find("ÖRNEK SAYFA").let { (it.parent as View).performClick() }
        repeat(30) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(60) }
        capture("reader")
        assertTrue(find("Aslı").isEnabled)
        find("Aslı").performClick()
        assertTrue(find("Türkçe").isShown)
        val strip=children(decor).filterIsInstance<Strip>().single()
        strip.performClick()
        capture("immersive")
        assertFalse(find("Çevir").isShown)
        strip.performClick()
        children(decor).first { it.contentDescription=="Okuma modu" }.performClick()
        capture("modes")
        (find("Webtoon").parent.parent as View).performClick()
        assertEquals(ReadingMode.WEBTOON,strip.mode)
        fun tap(label:String) { children(decor).first { it.contentDescription==label }.performClick() }
        fun option(label:String) { (find(label).parent.parent as View).performClick() }
        strip.onHold(0,40,40)
        assertFalse(children(decor).filterIsInstance<TextView>().any { it.text=="Sayfaya git" })
        tap("Sayfa işlemleri")
        assertFalse(children(decor).filterIsInstance<TextView>().any { it.text=="Alan seç" })
        a.onBackPressed()
        tap("Okuyucu ayarları")
        capture("reader-settings")
        option("Otomatik çeviri")
        val preferences=a.getSharedPreferences("reader",0)
        assertTrue(preferences.getBoolean("auto",false))
        tap("Okuyucu ayarları")
        option("Balon düzenleme")
        assertTrue(preferences.getBoolean("editing",false))
        tap("Sayfa işlemleri")
        assertTrue(find("Alan seç").isShown)
        controller.pause().stop().destroy()
    }
}
