package com.kare

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[34],qualifiers="tr-rTR-w390dp-h844dp-xxhdpi")
class FolderTest {
    private fun walk(v:View):Sequence<View> = sequence {
        yield(v)
        if(v is ViewGroup) for(i in 0 until v.childCount) yieldAll(walk(v.getChildAt(i)))
    }
    @Test fun naturalOrderAndFoldersFirst() {
        val items=listOf("10.jpg","2.WEBP","01.png","2.txt","A.cbz","z","B.PDF","4.zip").map {
            LocalItem(Uri.EMPTY,it,it=="z")
        }
        assertEquals(listOf("z","01.png","2.WEBP","4.zip","10.jpg","A.cbz","B.PDF"),localOrder(items).map { it.title })
    }
    @Test fun tapMiddleImageAndResumeAfterInsert() {
        val ctrl=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=ctrl.get()
        val decor=a.window.decorView
        fun pump() { repeat(28) { shadowOf(Looper.getMainLooper()).idle();Thread.sleep(35) } }
        fun capture(name:String) {
            pump()
            val bmp=Bitmap.createBitmap(decor.width,decor.height,Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(bmp))
            File("build/$name.png").outputStream().use { Format.PNG.write(bmp,it) }
        }
        val tree=Uri.parse("content://local.documents/tree/primary%3APictures%2FSonTren")
        val path=listOf("primary:Pictures/SonTren" to "Son Tren")
        val files=(0..5).map { i ->
            val file=File(a.cacheDir,"sayfa-$i.webp")
            a.assets.open("istasyon.webp").use { src -> file.outputStream().use { src.copyTo(it) } }
            LocalItem(Uri.fromFile(file),"0$i.webp")
        }
        a.getSharedPreferences("local-folders",0).edit().putString(tree.toString(),"Son Tren").apply()
        a.folders()
        capture("folders")
        a.folderList(tree,path,files.drop(1))
        pump()
        val list=walk(decor).filterIsInstance<ListView>().single()
        list.performItemClick(list.getChildAt(1),1,1)
        pump()
        assertEquals(1,walk(decor).filterIsInstance<Strip>().single().index)
        a.folderList(tree,path,files)
        capture("folder-pages")
        val resume=walk(decor).filterIsInstance<Button>().first { it.text.startsWith("Devam et") }
        assertTrue(resume.text.contains("3 / 6"))
        resume.performClick()
        pump()
        assertEquals(2,walk(decor).filterIsInstance<Strip>().single().index)
        ctrl.pause().stop().destroy()
    }
}
