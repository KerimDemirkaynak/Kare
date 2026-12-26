package com.kare

import android.content.Context
import android.graphics.*
import android.util.LruCache
import android.widget.*
import androidx.core.graphics.drawable.toBitmap
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

private data class Artwork(val label:String?,val bitmap:Bitmap?)

// Installed sources are private APKs, not packages registered with Android.
// Load only their resources here. No extension classes are initialized by scrolling.
private fun installedArt(context:Context,file:File):Artwork {
    val pm=context.packageManager
    val info=runCatching { pm.getPackageArchiveInfo(file.path,0)?.applicationInfo }.getOrNull()
    info?.sourceDir=file.path
    info?.publicSourceDir=file.path
    val name=runCatching { info?.loadLabel(pm)?.toString() }.getOrNull()
        ?.removePrefix("Tachiyomi: ")?.removePrefix("Mihon: ")?.takeIf { it.isNotBlank() && it!=info?.packageName }
    val icon=runCatching {
        if(info!=null && info.icon!=0) pm.getResourcesForApplication(info).getDrawable(info.icon,null).toBitmap(144,144)
        else null
    }.getOrNull() ?: runCatching { archiveIcon(file) }.getOrNull()
    return Artwork(name,icon)
}

internal fun archiveIcon(file:File):Bitmap? = ZipFile(file).use { zip ->
    // Some Android builds cannot resolve resources from uninstalled packages.
    val entries=zip.entries().asSequence().filter { it.name.startsWith("res/") &&
        (it.name.endsWith(".png") || it.name.endsWith(".webp")) && it.size in 1L..524288L
    }.take(24).sortedByDescending { it.name.contains("ic_launcher") }.toList()
    entries.mapNotNull { e -> zip.getInputStream(e).use { decodeIcon(it) } }
        .filter { it.width==it.height }.maxByOrNull { it.width }
}

internal fun decodeIcon(input:InputStream):Bitmap? {
    val data=ByteArrayOutputStream().also { input.copyBounded(it,524288) }.toByteArray()
    val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    BitmapFactory.decodeByteArray(data,0,data.size,opts)
    if(opts.outWidth !in 1..2048 || opts.outHeight !in 1..2048) return null
    opts.inJustDecodeBounds=false
    opts.inSampleSize=1
    while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize>192) opts.inSampleSize*=2
    return BitmapFactory.decodeByteArray(data,0,data.size,opts)
}

class ExtensionIcon(private val a:MainActivity):ImageView(a) {
    companion object {
        private val recent=object:LruCache<String,Artwork>(5*1024*1024) {
            override fun sizeOf(key:String,value:Artwork)=256+(value.bitmap?.allocationByteCount ?: 0)
        }
        private val slots=Semaphore(4)
        // Never send WebView cookies or a source's credentials to icon servers.
        private val client=OkHttpClient.Builder().followSslRedirects(false)
            .callTimeout(12,TimeUnit.SECONDS).build()
    }
    private var task:Job?=null
    private var key:String?=null
    init {
        scaleType=ScaleType.FIT_CENTER
        background=a.round(panel,10)
        clipToOutline=true
    }
    fun bind(file:File?,remote:HttpUrl?,title:TextView?=null) {
        val next=file?.let { "${it.path}:${it.length()}:${it.lastModified()}" } ?: remote?.toString() ?: ""
        if(key==next) return
        key=next
        task?.cancel()
        setImageResource(R.drawable.ic_image)
        setColorFilter(muted)
        pad(8)
        fun drawArt(art:Artwork) {
            art.label?.let { title?.text=it }
            art.bitmap?.let { clearColorFilter(); pad(1); setImageBitmap(it) }
        }
        recent.get(next)?.let { drawArt(it); return }
        if(next.isEmpty()) return
        task=a.scope.launch {
            val art=try {
                withContext(Dispatchers.IO) {
                    slots.withPermit {
                        val local=file?.let { installedArt(context,it) }
                        if(local?.bitmap!=null || remote==null) local
                        else client.newCall(Request.Builder().url(remote).build()).awaitSuccess().use {
                            Artwork(local?.label,decodeIcon(it.body.byteStream()))
                        }
                    }
                }
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { null }
            if(art!=null && next==key) {
                if(art.bitmap!=null) recent.put(next,art)
                drawArt(art)
            }
        }
    }
    fun release() {
        task?.cancel()
        task=null
        key=null
    }
}
