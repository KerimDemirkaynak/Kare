package com.kare

import eu.kanade.tachiyomi.source.model.*
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import rx.Observable

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk=[34])
class SourceTest {
    @Suppress("DEPRECATION","OVERRIDE_DEPRECATION")
    @Test fun legacySourceToImage() {
        val network=(RuntimeEnvironment.getApplication() as KareApp).network
        network.customAgent="KareTester/2.0"
        val bytes = RuntimeEnvironment.getApplication().assets.open("istasyon.webp").use { it.readBytes() }
        val source = object : HttpSource() {
            override val baseUrl = "https://example.org"
            override val name = "Local fixture"
            override val lang = "en"
            override val supportsLatest = false
            override val client = network.client.newBuilder().addInterceptor {
                assertEquals("KareTester/2.0",it.request().header("User-Agent"))
                Response.Builder().code(200).protocol(Protocol.HTTP_1_1).message("OK").request(it.request())
                    .body(bytes.toResponseBody()).build()
            }.build()
            override fun fetchSearchManga(page:Int,query:String,filters:FilterList) =
                Observable.just(MangasPage(listOf(SManga.create().apply { title=query; url="/train" }),false))
            override fun fetchChapterList(manga:SManga) =
                Observable.just(listOf(SChapter.create().apply { name="1"; url=manga.url+"/1" }))
            override fun fetchPageList(chapter:SChapter) = Observable.just(listOf(Page(0,chapter.url+"/p1"),Page(1,chapter.url+"/p2")))
            override fun fetchImageUrl(page:Page) = Observable.just(baseUrl+page.url+".webp")
        }
        runBlocking {
            val manga=source.getSearchManga(1,"Son Tren",source.getFilterList()).mangas.single()
            val chapter=source.getMangaUpdate(manga,emptyList(),false,true).chapters().single()
            val page=source.getPageList(chapter).first()
            page.imageUrl=source.getImageUrl(page)
            assertEquals("https://example.org/train/1/p1.webp",page.imageUrl)
            source.getImage(page).use { assertArrayEquals(bytes,it.body.bytes()) }
            val buffer=java.io.ByteArrayOutputStream()
            val states=mutableListOf<Int>()
            archiveChapter(source,chapter,buffer) { done,total -> assertEquals(2,total); states.add(done) }
            assertEquals(listOf(1,2),states)
            java.util.zip.ZipInputStream(buffer.toByteArray().inputStream()).use { zip ->
                for (name in listOf("0001.webp","0002.webp")) {
                    assertEquals(name,zip.nextEntry.name)
                    assertArrayEquals(bytes,zip.readBytes())
                }
                assertNull(zip.nextEntry)
            }
            network.customAgent=""
        }
    }
}
