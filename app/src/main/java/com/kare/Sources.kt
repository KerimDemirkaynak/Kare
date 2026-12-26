package com.kare

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import mihon.data.dalvik.DelegateLastClassLoaderCompat
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.SourceFactory
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import java.io.*
import java.security.MessageDigest
import java.util.zip.ZipFile

class KareApp : Application() {
    val network by lazy { NetworkHelper(this) }
    var preferencesSource:Source?=null
    override fun onCreate() {
        super.onCreate()
        loadLanguage()
        Injekt = InjektScope(ExtensionRegistrar(this))
    }
}

data class Plugin(val file: File, val pkg: String, val classes: List<String>, val fingerprint: String, val version:Long)
class Plugins(private val context: Context) {
    val dir = File(context.filesDir,"extensions").apply { mkdirs() }

    // ART stores optimized dex files in an adjacent oat/ directory.
    fun installed():List<File> = dir.listFiles().orEmpty().filter {
        it.isFile && it.extension.equals("apk",ignoreCase=true)
    }.sortedBy { it.name }

    // Version badges need no signature parsing. Opening and replacing an APK
    // still require inspect() and installation enforces the signer.
    fun installedVersion(file:File):Long {
        val info=context.packageManager.getPackageArchiveInfo(file.path,0) ?: return 0L
        return androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)
    }

    fun prepare(uri: Uri): Plugin = context.contentResolver.openInputStream(uri)!!.use { prepare(it) }

    fun prepare(input:InputStream):Plugin {
        val f = File.createTempFile("source", ".apk", context.cacheDir)
        try {
            f.outputStream().use { out ->
                check(f.setReadOnly())
                input.copyBounded(out,32*1024*1024)
            }
            return inspect(f)
        } catch (e: Exception) { f.delete(); throw e }
    }

    @Suppress("DEPRECATION")
    fun inspect(file: File): Plugin {
        val pm = context.packageManager
        val signingFlags=if(android.os.Build.VERSION.SDK_INT>=28)
            PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val pkg = pm.getPackageArchiveInfo(file.path, PackageManager.GET_META_DATA or
            PackageManager.GET_CONFIGURATIONS or signingFlags) ?: error("APK okunamadı.")
        require(pkg.reqFeatures?.any { it.name == "tachiyomi.extension" } == true) { "Mihon kaynak eklentisi bulunamadı." }
        val names = pkg.applicationInfo?.metaData?.getString("tachiyomi.extension.class")
            ?.split(';')?.map { it.trim() } ?: error("Kaynak sınıfı eksik.")
        val signers=if(android.os.Build.VERSION.SDK_INT>=28) pkg.signingInfo?.apkContentsSigners else pkg.signatures
        val signer = signers?.singleOrNull() ?: error("Tek bir APK imzası gerekli.")
        val digest = MessageDigest.getInstance("SHA-256").digest(signer.toByteArray())
        return Plugin(file,pkg.packageName,names,digest.joinToString(":") { "%02X".format(it) },
            androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pkg))
    }

    fun install(plugin: Plugin) {
        val target = File(dir,plugin.pkg+".apk")
        require(target.canonicalFile.parentFile == dir.canonicalFile)
        if (target.exists()) {
            val old=inspect(target)
            require(old.fingerprint==plugin.fingerprint) { "İmza değişti." }
            require(plugin.version>=old.version) { "Daha yeni sürüm zaten kurulu." }
        }
        check(plugin.file.renameTo(target)) { "Eklenti kaydedilemedi." }
    }

    // Only explicitly approved files in application-private storage are loaded.
    fun sources(plugin: Plugin): List<Source> {
        require(plugin.file.parentFile == dir && !plugin.file.canWrite())
        val loader = DelegateLastClassLoaderCompat(plugin.file.path,null,context.classLoader)
        return plugin.classes.flatMap {
            val name = if (it.startsWith(".")) plugin.pkg + it else it
            when (val src = loader.loadClass(name).getDeclaredConstructor().newInstance()) {
                is Source -> listOf(src)
                is SourceFactory -> src.createSources()
                else -> emptyList()
            }
        }.also { require(it.isNotEmpty()) { "Uyumlu kaynak yok." } }
    }
}

fun InputStream.copyBounded(out: OutputStream, limit: Int) {
    val buffer = ByteArray(16384)
    var total = 0L
    while (true) {
        val count = read(buffer)
        if (count == -1) return
        total += count
        require(total <= limit) { "Dosya çok büyük." }
        out.write(buffer,0,count)
    }
}

data class Book(
    val title: String,
    val count: Int,
    val key: String = title,
    val chapter: String? = null,
    val previous: (() -> Unit)? = null,
    val next: (() -> Unit)? = null,
    val onRead: ((Int,Int)->Unit)? = null,
    val initialPage:Int?=null,
    val seriesKey:String?=null,
    val pretranslated:Boolean=false,
    val load: suspend (Int) -> Bitmap
)

private fun documentTitle(ctx:Context, uri:Uri, fallback:String):String {
    val column=android.provider.OpenableColumns.DISPLAY_NAME
    return runCatching {
        ctx.contentResolver.query(uri,arrayOf(column),null,null,null)?.use {
            if(it.moveToFirst()) it.getString(0)?.substringBeforeLast('.') else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallback
}

fun decode(input: InputStream): Bitmap {
    val bytes = ByteArrayOutputStream().also { input.use { src -> src.copyBounded(it, 32*1024*1024) } }.toByteArray()
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
    if(opts.outWidth<=0 || opts.outHeight<=0) {
        return ca.mpreg.imagedecoder.ImageDecoder.open(bytes.inputStream()).use { native ->
            var sample=1
            while(native.width.toLong()*native.height/sample/sample>5_000_000 ||
                maxOf(native.width,native.height)/sample>12000) sample*=2
            native.decodeToBitmap(null,sample)
        }
    }
    opts.inJustDecodeBounds = false
    opts.inSampleSize = 1
    while (opts.outWidth.toLong()*opts.outHeight / opts.inSampleSize / opts.inSampleSize > 5_000_000 ||
        maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize > 12000) opts.inSampleSize *= 2
    return BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts) ?: error("Görsel açılamadı.")
}

fun localBook(ctx: Context, uris: List<Uri>): Book {
    val resolver = ctx.contentResolver
    val first = uris.first()
    if (uris.size == 1 && resolver.openInputStream(first)!!.use { it.read()==37 && it.read()==80 }) return pdfBook(ctx,first)
    if (uris.size == 1 && resolver.openInputStream(first)!!.use { it.read()==80 && it.read()==75 }) {
        val file = File.createTempFile("chapter",".cbz",ctx.cacheDir)
        resolver.openInputStream(first)!!.use { input -> file.outputStream().use { input.copyBounded(it,512*1024*1024) } }
        val entries = ZipFile(file).use { zip ->
            zip.entries().asSequence().map { it.name }
                .filter { !it.startsWith("__MACOSX") && it.substringAfterLast('.').lowercase() in listOf("jpg","webp","jpeg","png","gif","avif","heic","heif","jxl","jp2","jpx") }
                .sortedBy { Regex("[0-9]+").replace(it) { m -> m.value.padStart(12,'0') } }.toList()
        }
        require(entries.isNotEmpty()) { "Arşivde sayfa bulunamadı." }
        return Book(documentTitle(ctx,first,"Yerel bölüm"),entries.size,first.toString()) { i -> ZipFile(file).use { decode(it.getInputStream(it.getEntry(entries[i]))) } }
    }
    return Book(if(uris.size==1) documentTitle(ctx,first,"Görsel") else "Yerel sayfalar",uris.size,uris.joinToString()) { i -> decode(resolver.openInputStream(uris[i])!!) }
}

fun pdfBook(ctx: Context, uri: Uri): Book {
    val file = File.createTempFile("chapter",".pdf",ctx.cacheDir)
    ctx.contentResolver.openInputStream(uri)!!.use { src -> file.outputStream().use { src.copyBounded(it,512*1024*1024) } }
    fun open() = android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(file,android.os.ParcelFileDescriptor.MODE_READ_ONLY))
    val count = open().use { it.pageCount }
    return Book(documentTitle(ctx,uri,"PDF"),count,uri.toString()) { index ->
        open().use { pdf ->
            pdf.openPage(index).use { page ->
                val scale = minOf(1400.0/page.width, kotlin.math.sqrt(4400000.0/page.width/page.height),10000.0/page.height)
                Bitmap.createBitmap((page.width*scale).toInt(),(page.height*scale).toInt(),Bitmap.Config.ARGB_8888).apply {
                    eraseColor(android.graphics.Color.WHITE)
                    page.render(this,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
    }
}
