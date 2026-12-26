package com.kare

import android.graphics.*
import android.os.Looper
import android.view.*
import android.widget.*
import eu.kanade.tachiyomi.source.model.*
import eu.kanade.tachiyomi.source.online.HttpSource
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import rx.Observable
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="tr-rTR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShelfTest {
    private val app get()=RuntimeEnvironment.getApplication() as KareApp
    private val chapters=(6 downTo 1).map { n -> SChapter.create().apply {
        url="/book/$n";name="Bölüm $n";date_upload=1724000000000L+n*86400000L;scanlators=listOf("Gece Ekibi")
    } }
    private val series=Series("pkg",45L,"Bulut","/book","Son Tren")
    @Test fun shelfAndResumeSurviveRecreation() {
        val shelf=Shelf(app)
        val s=shelf.save(shelf.sync(series,chapters),true)
        val last=chapters.last()
        shelf.progress(s,last,2,4)
        val restored=Shelf(app).all().single()
        assertEquals(2,restored.page)
        assertEquals(5,nextChapter(chapters,restored.chapter,shelf.finished(restored)))
        val done=shelf.progress(restored,last,3,4)
        assertEquals(5,done.unread)
        assertEquals(4,nextChapter(chapters,done.chapter,shelf.finished(done)))
        chapters[4].contentAccess=SChapter.ContentAccess.Locked
        assertEquals(3,nextChapter(chapters,done.chapter,shelf.finished(done)))
        val removed=shelf.save(done,false)
        assertEquals(0L,removed.saved)
        assertEquals(3,Shelf(app).all().single().page)
        assertNull(shelf.find(series.copy(sourceId=46L).key))
        shelf.removeHistory(removed)
        assertTrue(shelf.all().isEmpty())
    }
    @Test fun oldReaderKeys() {
        val key=digest("45//book//book/2")
        app.getSharedPreferences("reader",0).edit().putInt("page.$key",6).apply()
        val old=Shelf(app).sync(series,chapters)
        assertEquals("/book/2",old.chapter)
        assertEquals(6,old.page)
    }

    private fun walk(view:View):Sequence<View> = sequence {
        yield(view)
        if(view is ViewGroup) for(i in 0 until view.childCount) yieldAll(walk(view.getChildAt(i)))
    }
    private fun waitFor(done:()->Boolean) {
        repeat(140) {
            shadowOf(Looper.getMainLooper()).idle()
            if(done()) return
            Thread.sleep(30)
        }
        fail("Ekran yüklenmedi")
    }
    @Suppress("DEPRECATION","OVERRIDE_DEPRECATION")
    @Test fun coversDetailsAndReading() {
        val ctrl=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=ctrl.get()
        val decor=a.window.decorView
        val titles=listOf("Son Tren","Ay İstasyonu","Uzak Şehir","Dönüş Yolu","Günün Sonu","Yol Ayrımı")
        val covers=titles.mapIndexed { i,title ->
            val image=Bitmap.createBitmap(360,540,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(image)
            val p=Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader=LinearGradient(0f,0f,300f,465f,Color.HSVToColor(floatArrayOf(i*53f+15,.74f,.84f)),
                Color.rgb(12,22,46),Shader.TileMode.CLAMP)
            canvas.drawPaint(p)
            p.shader=null
            p.color=0xffffe4a3.toInt()
            canvas.drawCircle(238f,215f,89f,p)
            p.color=0xff25283f.toInt()
            for(k in 0..12) canvas.drawRect(k*30f,200f+(k*k+3*i)%7*18,30f*k+32,540f,p)
            p.textSize=34f;p.typeface=Typeface.DEFAULT_BOLD;p.color=Color.WHITE
            canvas.drawText(title.uppercase(),22f,64f,p)
            java.io.ByteArrayOutputStream().also { Format.PNG.write(image,it) }.toByteArray()
        }
        val mangas=titles.mapIndexed { i,t -> SManga.create().apply {
            title=t; url="/book$i";thumbnail_url="https://example.org/$i"
        } }
        val source=object:HttpSource() {
            override val name="Bulut"
            override val lang="tr"
            override val baseUrl="https://example.org"
            override val supportsLatest=true
            override val client=app.network.client.newBuilder().addInterceptor { chain ->
                val index=chain.request().url.pathSegments.last().toIntOrNull() ?: 0
                Response.Builder().code(200).message("OK").request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .body(covers[index].toResponseBody()).build()
            }.build()
            override fun fetchPopularManga(page:Int)=Observable.just(MangasPage(mangas,false))
            override fun fetchMangaDetails(manga:SManga)=Observable.just(manga.copy().apply {
                author="Deniz Kaya";artist="Ece Işık";status=SManga.ONGOING
                description="Son trenin hiç durmadığı bir şehre yolculuk eden iki arkadaş, boş bir vagonda yıllar önce kaybolan bir harita bulur. Yol boyunca haritanın sırlarını çözmeleri gerekecek."
                genres=listOf("Macera","Gizem","Bilim kurgu")
            })
            override fun fetchChapterList(manga:SManga)=Observable.just(chapters)
            override fun fetchPageList(chapter:SChapter)=Observable.just((0..3).map { Page(it,"/p$it",baseUrl+"/$it") })
        }
        fun find(t:String)=walk(decor).filterIsInstance<TextView>().firstOrNull { it.text.toString()==t }
        fun capture(name:String) {
            repeat(12) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(40) }
            val bmp=Bitmap.createBitmap(decor.width,decor.height,Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(bmp))
            File("build/$name.png").outputStream().use { Format.PNG.write(bmp,it) }
        }
        val body=a.screen("Genel arama",a::sources)
        a.globalResult(body,source,"pkg","Son",mangas)
        waitFor { walk(decor).filterIsInstance<CoverCard>().count()==6 &&
            walk(body).filterIsInstance<ImageView>().count { it.drawable is android.graphics.drawable.BitmapDrawable }>=2 }
        capture("global")
        a.browse(source,"pkg")
        waitFor { find("Son Tren")!=null }
        capture("series")
        val grid=walk(decor).filterIsInstance<GridView>().single()
        grid.performItemClick(grid.getChildAt(0),0,0)
        waitFor { find("Başla")!=null }
        assertNotNull(find("Deniz Kaya • Ece Işık"))
        find("Kitaplığa ekle")!!.performClick()
        capture("details")
        assertTrue(a.shelf.all().single().saved>0)
        find("Başla")!!.performClick()
        waitFor { a.shelf.all().single().visited>0 }
        val strip=walk(decor).filterIsInstance<Strip>().single()
        strip.go(2)
        waitFor { a.shelf.all().single().page==2 }
        a.onBackPressed()
        waitFor { find("Devam et  ·  s. 3")!=null }
        val saved=Shelf(app).all().single()
        assertEquals("Bölüm 1",saved.chapterName)
        SeriesScreen(a,source,saved.manga(),saved,{a.home()}).load(true)
        waitFor { walk(decor).filterIsInstance<Strip>().firstOrNull()?.index==2 }
        a.onBackPressed()
        a.home()
        capture("continue")
        a.library(false)
        waitFor { find("Son Tren")!=null }
        capture("one-book")
        val single=walk(decor).filterIsInstance<GridView>().single()
        assertEquals(2,single.numColumns)
        assertTrue(single.getChildAt(0).width in (single.width*0.40).toInt()..single.width/2)
        mangas.drop(1).forEachIndexed { i,m ->
            val savedItem=Series.from("pkg",source,m).copy(total=i+7,unread=i+7,saved=i+1L)
            a.shelf.write(savedItem)
        }
        a.library(false)
        waitFor { find("Son Tren")!=null }
        capture("books")
        assertEquals(2,walk(decor).filterIsInstance<GridView>().single().numColumns)
        Downloads.enqueue(a,saved,chapters.last(),source)
        waitFor { Downloads.downloaded(a,saved).isNotEmpty() }
        val offline=Downloads.downloaded(a,saved).single()
        a.optionsStore.edit().putBoolean("private",true).apply()
        a.readOffline(offline) { a.home() }
        waitFor { walk(decor).filterIsInstance<Strip>().firstOrNull()?.index==2 }
        walk(decor).filterIsInstance<Strip>().single().go(3)
        repeat(8) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(25) }
        assertEquals(2,a.shelf.find(saved.key)!!.page)
        assertEquals(2,a.getSharedPreferences("reader",0).getInt("page."+digest(saved.key+"/"+offline.url),-1))
        ctrl.pause().stop().destroy()
    }
}
