package com.kare

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.ListView
import android.graphics.drawable.BitmapDrawable
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34], qualifiers="tr-rTR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExtensionCompatibilityTest {
    private val app get()=RuntimeEnvironment.getApplication() as KareApp
    private val request=Request.Builder().url("https://example.org/").build()

    @Test fun mihonExtensionApiClassesAreAvailable() {
        val rules=javaClass.getResourceAsStream("/mihon-extension-api.pro")!!
            .bufferedReader().use { it.readLines() }.filter { it.startsWith("-keep") }
        assertTrue(rules.isNotEmpty())
        for (rule in rules) {
            val name=rule.substringAfter(" class ").substringBefore(' ').removeSuffix("*")
            Class.forName(if (name.endsWith('$')) name+"Select" else name,false,app.classLoader)
        }
        assertEquals(BuildConfig.VERSION_NAME,eu.kanade.tachiyomi.AppInfo.getVersionName())
        assertTrue("image/webp" in eu.kanade.tachiyomi.AppInfo.getSupportedImageMimeTypes())
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @Test fun extensionServicesAreRegistered() {
        assertSame(app,Injekt.get<android.app.Application>())
        assertSame(app,Injekt.get<android.content.Context>())
        assertSame(app.network,Injekt.get<eu.kanade.tachiyomi.network.NetworkHelper>())
        assertNotNull(Injekt.get<eu.kanade.tachiyomi.network.JavaScriptEngine>())
        assertNotNull(Injekt.get<nl.adaptivity.xmlutil.serialization.XML>())
        assertNotNull(Injekt.get<kotlinx.serialization.protobuf.ProtoBuf>())
        val config=Injekt.get<kotlinx.serialization.json.Json>().configuration
        assertTrue(config.ignoreUnknownKeys)
        assertFalse(config.explicitNulls)
    }

    @Test fun defaultClientSatisfiesExtensionBuilder() {
        val builder=app.network.client.newBuilder()
        val expected=listOf("UncaughtExceptionInterceptor","UserAgentInterceptor","CloudflareInterceptor")
        assertEquals(expected,builder.interceptors().map { it.javaClass.simpleName })
        assertFalse(builder.networkInterceptors().any { it.javaClass.simpleName in listOf("IgnoreGzipInterceptor","BrotliInterceptor") })
        assertSame(app.network.client,app.network.cloudflareClient)
        val compression=Class.forName("okhttp3.CompressionInterceptor")
        val algorithm=Class.forName("okhttp3.CompressionInterceptor\$DecompressionAlgorithm")
        val values=java.lang.reflect.Array.newInstance(algorithm,3)
        listOf("okhttp3.Gzip","okhttp3.brotli.Brotli","okhttp3.zstd.Zstd").forEachIndexed { i,name ->
            java.lang.reflect.Array.set(values,i,Class.forName(name).getField("INSTANCE").get(null))
        }
        builder.addInterceptor(compression.getConstructor(values.javaClass).newInstance(values) as Interceptor)
        val client=builder.addInterceptor { chain ->
            assertTrue(chain.request().header("User-Agent")!!.isNotBlank())
            Response.Builder().code(200).protocol(Protocol.HTTP_1_1).message("OK")
                .body("ok".toResponseBody()).request(chain.request()).build()
        }.build()
        client.newCall(request).execute().use { assertEquals("ok",it.body.string()) }
    }

    @Test fun challengeAndRuntimeFailureAreReportedAsIo() {
        val client=app.network.client.newBuilder().addInterceptor { chain ->
            Response.Builder().code(403).protocol(Protocol.HTTP_1_1).message("Check")
                .header("cf-mitigated","challenge").body("check".toResponseBody()).request(chain.request()).build()
        }.build()
        val challenge=assertThrows(IOException::class.java) { client.newCall(request).execute() }
        assertTrue(challenge.message!!.contains("WebView"))
        val broken=app.network.client.newBuilder().addInterceptor { error("broken") }.build()
        val io=assertThrows(IOException::class.java) { broken.newCall(request).execute() }
        assertEquals("broken",io.cause?.message)
    }

    @Test fun pageAndIconDecodersStartWithAValidSampleSize() {
        val bytes=app.assets.open("istasyon.webp").use { it.readBytes() }
        val page=decode(bytes.inputStream())
        assertEquals(1024,page.width)
        val sample=Bitmap.createBitmap(480,480,Bitmap.Config.ARGB_8888)
        val out=java.io.ByteArrayOutputStream()
        Format.PNG.write(sample,out)
        val icon=decodeIcon(out.toByteArray().inputStream())!!
        assertTrue(icon.width in 1..192 && icon.height in 1..192)
    }

    @Test fun directoriesAndNonApksStayOutOfBothLists() {
        val plugins=Plugins(app)
        File(plugins.dir,"oat").mkdir()
        File(plugins.dir,"directory.apk").mkdir()
        File(plugins.dir,"incomplete.tmp").writeText("data")
        val file=File(plugins.dir,"tr.example.apk").apply { writeText("test") }
        assertEquals(listOf(file),plugins.installed())
    }

    // Optional offline check. The two archives are read as resources, never executed.
    @Test fun repositoryAndInstalledArtwork() {
        val dir=File("../fixtures/extensions")
        val index=File(dir,"index.pb")
        Assume.assumeTrue(index.isFile)
        val entries=runBlocking { RepoReader { index.readBytes() }.read("https://github.com/keiyoushi/extensions/raw/repo/index.pb") }
        assertEquals("Keiyoushi",entries.repo.name)
        val chosen=entries.items.filter { it.pkg.endsWith(".tr.siyahmelek") || it.pkg.endsWith(".en.allanime") }
        assertEquals(2,chosen.size)
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=controller.get()
        val plugins=Plugins(a)
        File(plugins.dir,"oat").mkdir()
        chosen.forEach { item ->
            assertTrue(item.icon!!.isHttps)
            val apk=File(dir,item.apk.pathSegments.last())
            val local=apk.copyTo(File(plugins.dir,item.pkg+".apk"))
            assertNotNull(archiveIcon(local))
        }
        val decor=a.window.decorView
        fun walk(v:View):Sequence<View> = sequence {
            yield(v)
            if(v is ViewGroup) for(i in 0 until v.childCount) yieldAll(walk(v.getChildAt(i)))
        }
        val sources=walk(decor).filterIsInstance<TextView>().first { it.text=="Kaynaklar" }
        Repositories(a).save(entries.repo)
        (sources.parent.parent as View).performClick()
        fun capture(file:String) {
            repeat(30) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(30) }
            val icons=walk(decor).filterIsInstance<ExtensionIcon>().toList()
            assertEquals(2,icons.size)
            assertTrue(icons.all { it.drawable is BitmapDrawable })
            val image=Bitmap.createBitmap(decor.width,decor.height,Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(image))
            File("build/$file.png").outputStream().use { Format.PNG.write(image,it) }
        }
        capture("installed")
        CatalogScreen(a,Repositories(a),plugins,{},{},{_,_->}).display(entries.copy(items=chosen))
        capture("catalog")
        controller.pause().stop().destroy()
    }
}
