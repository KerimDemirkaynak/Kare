package com.kare

import android.app.Application
import android.graphics.*
import android.os.Looper
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import java.io.File
import java.net.URI

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="tr-rTR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FeatureTest {
    private val app:Application get()=RuntimeEnvironment.getApplication()

    @Test fun webtoonTwoFilesGiveOneBubble() {
        val image=Bitmap.createBitmap(560,600,Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.DKGRAY)
        val canvas=Canvas(image)
        canvas.drawOval(130f,196f,430f,404f,Paint().apply { color=Color.WHITE })
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize=36f;textAlign=Paint.Align.CENTER }
        canvas.drawText("STAY",280f,290f,p)
        canvas.drawText("HERE!",280f,335f,p)
        val cut=318
        val first=Bitmap.createBitmap(image,0,0,560,cut)
        val last=Bitmap.createBitmap(image,0,cut,560,600-cut)
        assertTrue(edgeHasDetail(first,true))
        val seam=joinEdges(first,last)
        val fragments=listOf(Fragment("STAY",Rect(232,263,328,293)),Fragment("HERE!",Rect(224,307,336,338)))
        fragments.forEach { it.box.offset(0,-seam.offset) }
        val items=Detector(seam.band).detect(fragments,false).filter(seam::crosses)
        assertEquals("STAY HERE!",items.single().original)
        val translated=listOf(items.first().copy(translation="Burada kal!"))
        val rendered=Typesetter(app).render(seam.band,translated)
        val patches=seam.patches(0,rendered,translated)
        assertEquals(2,patches.size)
        assertEquals(cut,patches.first().bounds.bottom)
        assertEquals(0,patches.last().bounds.top)
        val joined=image.copy(Bitmap.Config.ARGB_8888,true)
        for(patch in patches) {
            val r=Rect(patch.bounds)
            if(patch.page==1) r.offset(0,cut)
            Canvas(joined).drawBitmap(patch.pixels,null,r,null)
        }
        assertTrue(Bitmap.createBitmap(joined,0,seam.offset,560,seam.band.height).sameAs(rendered))
        assertFalse(image.sameAs(joined))
        listOf(image,joined).forEachIndexed { i,b ->
            File("build/seam$i.png").outputStream().use { Format.PNG.write(b,it) }
        }
    }
    @Test fun filtersAndRewrittenHostNeverForwardCredentials() {
        val rules=HostRules()
        listOf("||ads.example.org^","@@||good.ads.example.org^","||track.test^$"+"third-party","##scriptlet()").forEach(rules::parse)
        assertTrue(rules.blocks("a.ads.example.org","news.example.org"))
        assertFalse(rules.blocks("good.ads.example.org","news.example.org"))
        assertFalse(rules.blocks("notads.example.org","news.example.org"))
        assertTrue(rules.blocks("track.test","reader.test"))
        val r=Request.Builder().url("https://source.example.org/a?q=a%20b").header("Authorization","secret")
            .header("Cookie","session").header("X-Api-Key","key").build()
        assertSame(r,app.rewrite(r))
        app.optionsStore.edit().putString("base.source.example.org","https://new.example.org/")
            .putString("sourceProxy","http://127.0.0.1:8181").apply()
        val changed=app.rewrite(r)
        assertEquals("https://new.example.org/a?q=a%20b",changed.url.toString())
        assertTrue(changed.headers.size==0)
        assertEquals(java.net.Proxy.Type.HTTP,SourceProxy(app).select(URI("https://test.example")).single().type())
        assertEquals(11,filterLists.size)
    }
    @Test fun providersUseSeparateKeysAndParseFixtures() {
        for(i in 1..8) {
            val r=translationRequest(Options("en",i,"test",defaults[i]),listOf("Hello"))
            assertTrue(r.url.isHttps)
            assertFalse(r.url.toString().contains("test"))
            assertEquals(if(i==7) "test" else null,r.header("x-api-key"))
            val fixture=when(i) {
                7 -> """{"content":[{"text":"{\"0\":\"Merhaba\"}"}]}"""
                8 -> """{"translations":[{"text":"Merhaba"}]}"""
                else -> """{"choices":[{"message":{"content":"{\"0\":\"Merhaba\"}"}}]}"""
            }
            assertEquals("Merhaba",translations(i,1,JSONObject(fixture)).single())
        }
        assertFalse(Paddle.valid("http://example.org/ocr"))
        val paddle=JSONObject("""{"result":{"ocrResults":[{"prunedResult":{"rec_texts":["HELLO"],"rec_scores":[0.95],"rec_polys":[[[2,4],[62,4],[62,19],[2,19]]]}}]}}""")
        assertEquals(Rect(2,4,62,19),Paddle.parse(paddle,80,32).single().box)
    }
    @Test fun appLanguageThemeAndGenres() {
        val ctrl=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=ctrl.get()
        val f=object:Filter.TriState("Action") {}
        assertTrue(activateGenre(FilterList(object:Filter.Group<Filter.TriState>("Genres",listOf(f)){}),"Action"))
        assertTrue(f.isIncluded())
        assertFalse(activateGenre(FilterList(f),"Fantasy"))
        assertEquals("Kitaplık",a.ui("Kitaplık"))
        assertEquals("Türkçe",a.languageName("tr"))
        val dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dialog.isShowing)
        fun save(name:String,v:android.view.View) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600))
            val bmp=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
            v.draw(Canvas(bmp))
            File("build/$name.png").outputStream().use { Format.PNG.write(bmp,it) }
        }
        save("guide",dialog.window!!.decorView)
        dialog.dismiss()
        a.firstChoice(false,Options("en")) { _,_-> }
        val choice=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        save("choice",choice.window!!.decorView)
        choice.dismiss()
        a.optionsStore.edit().putString("locale","en").putInt("theme",1).apply()
        a.setPalette()
        assertEquals("Library",a.ui("Kitaplık"))
        assertTrue(light(ink)>230)
        a.optionsStore.edit().putString("locale","tr").putInt("theme",0).apply()
        a.setPalette()
        ctrl.pause().stop().destroy()
    }
}
