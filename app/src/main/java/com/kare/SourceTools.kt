package com.kare

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.KeyEvent
import android.view.Window
import android.webkit.*
import android.widget.*
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.*
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private val MainActivity.network get()=(application as KareApp).network

fun MainActivity.userAgent(refresh:()->Unit) {
    val input=field("Boş bırakırsan cihazın WebView değeri kullanılır",network.customAgent)
    var selectedDns=network.dnsProvider
    var rating=eu.kanade.tachiyomi.AppInfo.getMaxContentRating().ordinal
    val content=column().apply {
        pad(22)
        put(label("Tüm kaynaklarda özel User-Agent kullanmak için bir değer gir. Varsayılana dönmek için alanı boşalt.",15,muted))
        put(input,gap=14)
        put(label(tr("Etkin")+"\n"+network.defaultUserAgentProvider(),13,muted),gap=12)
        put(label("HTTPS üzerinden DNS",15,lime,700),gap=20)
        put(selector(arrayOf("Sistem varsayılanı","Cloudflare","Google","AdGuard","Quad9",
            "AliDNS","DNSPod","360","Quad101","Mullvad","Control D","Njalla","Shecan"),selectedDns) {
            selectedDns=it
        },height=dp(50))
        put(label("Seçilen sağlayıcı, eklentilerin ziyaret ettiği alan adlarını alır. WebView kendi DNS ayarını kullanır.",13,muted))
        put(label("Kaynağa iletilen içerik sınırı",15,lime,700),gap=20)
        put(selector(arrayOf("Herkes","Genç","Olgun","Yetişkin"),rating) { rating=it },height=dp(50))
        put(label("Yalnızca bu ayarı destekleyen kaynaklarda geçerlidir.",13,muted))
    }
    val dialog=AlertDialog.Builder(this).setTitle(tr("Ağ ve kaynak ayarları"))
        .setView(ScrollView(this).apply { addView(content) })
        .setPositiveButton(tr("Kaydet"),null).setNegativeButton(tr("Vazgeç"),null).show()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val text=input.text.toString().trim()
        if(text.length>1024 || text.any { it.code !in 32..126 }) input.error="Yalnızca tek satırlık ASCII metni gir."
        else {
            network.customAgent=text
            if(network.dnsProvider!=selectedDns) network.dnsProvider=selectedDns
            getSharedPreferences("source_network",0).edit().putInt("rating",rating).apply()
            dialog.dismiss()
            refresh()
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
fun MainActivity.sourceWebView(source:HttpSource, url:()->String, refresh:()->Unit) {
    val address=runCatching { url().toHttpUrlOrNull() }.getOrNull()
    if(address==null || !address.isHttps) { toast("Geçerli bir HTTPS adresi gerekli."); return }
    val dialog=Dialog(this,android.R.style.Theme_Material_NoActionBar)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val web=try {
        val agent=network.customAgent.ifEmpty {
            runCatching { source.headers["User-Agent"] }.getOrNull() ?: network.defaultUserAgentProvider()
        }
        eu.kanade.tachiyomi.network.interceptor.WebViewInterceptor.create(this,agent)
    } catch (_:Exception) { toast("Android System WebView açılamadı."); return }
    val target=rewrite(okhttp3.Request.Builder().url(address).build()).url
    val rules=java.util.concurrent.atomic.AtomicReference<HostRules>()
    val currentHost=java.util.concurrent.atomic.AtomicReference(target.host)
    if(optionsStore.getBoolean("popups",false)) {
        web.settings.javaScriptCanOpenWindowsAutomatically=false
        web.settings.setSupportMultipleWindows(true)
    }
    val domain=label(target.host,15,white,700).apply { isSingleLine=true }
    val loading=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal)
    val host=column().apply {
        setBackgroundColor(ink)
        put(row().apply {
            pad(6)
            put(tool(R.drawable.ic_close,"Kapat") { dialog.dismiss() },dp(48),dp(48))
            put(domain,0,wrap,1f,6)
            put(tool(R.drawable.ic_autorenew,"Yenile") { web.reload() },dp(48),dp(48))
            put(button("Tamam",true) { dialog.dismiss() },wrap,dp(44))
        })
        put(loading,full,dp(3))
        put(web,full,0,1f)
    }
    web.webChromeClient=object:WebChromeClient() {
        override fun onProgressChanged(view:WebView,newProgress:Int) { loading.progress=newProgress }
    }
    web.webViewClient=object:WebViewClient() {
        override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse? {
            if(!request.isForMainFrame && rules.get()?.blocks(request.url.host.orEmpty(),currentHost.get())==true)
                return WebResourceResponse("text/plain","UTF-8",java.io.ByteArrayInputStream(byteArrayOf()))
            return null
        }
        override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest) =
            request.url.scheme!="https"
        override fun onPageStarted(view:WebView,url:String,icon:android.graphics.Bitmap?) {
            domain.text=Uri.parse(url).host.orEmpty()
            currentHost.set(domain.text.toString())
        }
    }
    dialog.setOnKeyListener { _,code,event ->
        if(code==KeyEvent.KEYCODE_BACK && web.canGoBack()) {
            if(event.action==KeyEvent.ACTION_UP) web.goBack()
            true
        } else false
    }
    dialog.setOnDismissListener {
        web.stopLoading()
        host.removeView(web)
        web.destroy()
        if(!isDestroyed && !isFinishing) fetch({ CookieManager.getInstance().flush() }) { refresh() }
    }
    dialog.setContentView(host)
    dialog.show()
    if(optionsStore.getBoolean("blockHosts",false)) fetch({ hostRules() }) {
        rules.set(it)
        if(dialog.isShowing) web.loadUrl(target.toString())
    } else web.loadUrl(target.toString())
}

internal suspend fun Source.pageResponse(page:Page):okhttp3.Response {
    if(this is HttpSource) {
        if(page.imageUrl.isNullOrBlank()) page.imageUrl=getImageUrl(page)
        return getImage(page)
    }
    val url=(page.imageUrl?.takeIf { it.isNotBlank() } ?: page.url).toHttpUrlOrNull()
    require(url!=null && url.isHttps) { "Kaynak bu sayfa için geçerli bir görsel bağlantısı vermedi." }
    return Injekt.get<NetworkHelper>().client.newCall(okhttp3.Request.Builder().url(url).build()).awaitSuccess()
}

suspend fun archiveChapter(source:Source,chapter:SChapter,out:OutputStream,progress:(Int,Int)->Unit) {
    val pages=source.getPageList(chapter)
    require(pages.size in 1..2500) { "Bölüm boş veya çok büyük." }
    var size=0L
    ZipOutputStream(out.buffered()).use { zip ->
        zip.setLevel(0)
        pages.forEachIndexed { index,page ->
            currentCoroutineContext().ensureActive()
            val data=source.pageResponse(page).use { response ->
                ByteArrayOutputStream().also { response.body.byteStream().copyBounded(it,32*1024*1024) }.toByteArray()
            }
            size+=data.size
            require(size<510L*1024*1024) { "Bölüm 510 MB sınırını aşıyor." }
            val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
            BitmapFactory.decodeByteArray(data,0,data.size,opts)
            val ext=when(opts.outMimeType) {
                "image/jpeg" -> "jpg"
                "image/webp" -> "webp"
                "image/png" -> "png"
                "image/gif" -> "gif"
                "image/avif" -> "avif"
                "image/heif","image/heic" -> "heif"
                else -> ca.mpreg.imagedecoder.ImageDecoder.open(data.inputStream()).use {
                    when(it.format.name) {
                        "JPEG" -> "jpg"
                        "HEIF","AVIF","JXL","JP2","JPX","PNG","WEBP","GIF" -> it.format.name.lowercase()
                        else -> error(tr("Geçersiz sayfa görseli.")+" · "+(index+1))
                    }
                }
            }
            zip.putNextEntry(ZipEntry((index+1).toString().padStart(4,'0')+".$ext"))
            zip.write(data)
            zip.closeEntry()
            progress(index+1,pages.size)
        }
    }
}

fun MainActivity.downloadChapter(source:Source,chapter:SChapter,ready:(File)->Unit) {
    val label=label("Sayfalar hazırlanıyor…",16)
    val progress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal)
    val content=column().apply {
        pad(22)
        put(label)
        put(progress,gap=16)
    }
    val dialog=AlertDialog.Builder(this).setTitle(chapter.name).setView(content)
        .setNegativeButton(tr("İptal"),null).show()
    val job=scope.launch {
        var file:File?=null
        try {
            val temp=File.createTempFile("chapter",".cbz",cacheDir)
            file=temp
            withContext(Dispatchers.IO) {
                temp.outputStream().use { out ->
                    archiveChapter(source,chapter,out) { done,total ->
                        label.post {
                            label.text=tr("İndirildi")+" · $done / $total"
                            progress.max=total
                            progress.progress=done
                        }
                    }
                }
            }
            ready(temp)
            file=null
        } catch (e:CancellationException) { throw e }
        catch (e:Exception) { toast(tr("İndirme başarısız.")+" "+tr(e.message.orEmpty()).take(160)) }
        catch (e:LinkageError) { toast("Eklentinin bu işlevi desteklenmiyor.") }
        finally { file?.delete(); dialog.dismiss() }
    }
    dialog.setOnCancelListener { job.cancel() }
    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { job.cancel(); dialog.dismiss() }
}
