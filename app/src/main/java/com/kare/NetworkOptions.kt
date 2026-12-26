package com.kare

import android.app.AlertDialog
import android.content.Context
import android.widget.*
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.network.awaitSuccess
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.*
import java.net.Proxy
import java.net.ProxySelector
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.net.URI
import kotlinx.coroutines.CancellationException

internal class SourceProxy(private val c:Context):ProxySelector() {
    private val system=ProxySelector.getDefault()
    override fun select(uri:URI):List<Proxy> {
        val proxy=c.optionsStore.getString("sourceProxy","").orEmpty()
        if(proxy.isBlank()) return system?.select(uri).orEmpty().ifEmpty { listOf(Proxy.NO_PROXY) }
        val address=proxy.toHttpUrlOrNull() ?: error("Proxy adresi geçersiz.")
        return listOf(Proxy(Proxy.Type.HTTP,InetSocketAddress.createUnresolved(address.host,address.port)))
    }
    override fun connectFailed(uri:URI,sa:SocketAddress,ioe:IOException) {}
}
internal fun Context.rewrite(req:Request):Request {
    val u=req.url
    if(!u.isHttps || req.method !in setOf("GET","HEAD")) return req
    val base=optionsStore.getString("base."+u.host,null)?.toHttpUrlOrNull() ?: return req
    if(!base.isHttps || base.username.isNotEmpty() || base.password.isNotEmpty()) return req
    val target=u.newBuilder().host(base.host).port(base.port).build()
    val changed=req.newBuilder().url(target).headers(Headers.Builder().build())
    for(key in listOf("User-Agent","Accept","Accept-Language","Cache-Control","Range","Accept-Encoding")) {
        req.header(key)?.let { changed.header(key,it) }
    }
    if(req.header("Referer")!=null) changed.header("Referer",base.toString())
    if(req.header("Origin")!=null) changed.header("Origin",base.toString().trimEnd('/'))
    return changed.build()
}
internal fun MainActivity.baseUrl(source:HttpSource,refresh:()->Unit) {
    val old=source.baseUrl.toHttpUrlOrNull() ?: return toast("Kaynak adresi geçersiz.")
    val key="base."+old.host
    val body=column().apply { pad(22,12) }
    val input=body.put(field("https://yeni.site",optionsStore.getString(key,"").orEmpty()))
    body.put(label("Yalnızca güvendiğin HTTPS alan adını yaz. Bu alan adını kullanan tüm kaynakların GET ve HEAD istekleri yeni sunucuya gider. Adreslerde özel bilgiler olabilir. Gövde içeren istekler yönlendirilmez.",14,muted),gap=12)
    AlertDialog.Builder(this).setTitle(tr("Kaynak adresi ·")+" "+old.host).setView(body)
        .setNegativeButton(tr("Vazgeç"),null).setNeutralButton(tr("Sıfırla")) { _,_->optionsStore.edit().remove(key).apply();refresh() }
        .setPositiveButton(tr("Kaydet")) { _,_->
            val u=input.text.toString().trim().toHttpUrlOrNull()
            if(u==null || !u.isHttps || u.encodedPath!="/" || u.username.isNotEmpty() || u.password.isNotEmpty() || u.query!=null || u.fragment!=null)
                toast(tr("Şu adres biçimini kullan.")+" https://example.org")
            else { optionsStore.edit().putString(key,u.toString()).apply();refresh() }
        }.show()
}
private const val AD="https://raw.githubusercontent.com/AdguardTeam/FiltersRegistry/master/filters/"
private const val EASY="https://easylist-downloads.adblockplus.org/"
private const val UB="https://raw.githubusercontent.com/uBlockOrigin/uAssets/refs/heads/master/filters/"
internal val filterLists=linkedMapOf(
    "EasyList" to EASY+"easylist.txt","AdGuard Türkçe" to AD+"filter_13_Turkish/filter.txt",
    "EasyPrivacy" to EASY+"easyprivacy.txt","Anti-Adblock" to EASY+"antiadblockfilters.txt",
    "uBlock" to UB+"filters.txt","uBlock 2026" to UB+"filters-2026.txt",
    "AdGuard Base" to AD+"filter_2_Base/filter.txt","AdGuard Popups" to AD+"filter_19_Annoyances_Popups/filter.txt",
    "AdGuard Mobile App" to AD+"filter_20_Annoyances_MobileApp/filter.txt",
    "AdGuard Cookies" to AD+"filter_18_Annoyances_Cookies/filter.txt","AdGuard Mobile" to AD+"filter_11_Mobile/filter.txt")
internal class HostRules {
    private val allow=hashSetOf<String>()
    private val deny=hashSetOf<String>()
    private val rule=Regex("""^(@@)?\|\|([a-z0-9.-]+)\^(?:\x24third-party)?$""")
    private val third=hashSetOf<String>()
    fun parse(raw:String) {
        if(raw.length>300 || !raw.startsWith("||") && !raw.startsWith("@@||")) return
        val match=rule.matchEntire(raw.lowercase()) ?: return
        val host=match.groupValues[2]
        if('.' !in host || host.startsWith('.') || host.endsWith('.')) return
        when {
            raw.startsWith("@@") -> allow+=host
            raw.endsWith("third-party") -> third+=host
            else -> deny+=host
        }
    }
    fun count()=deny.size+third.size
    fun blocks(host:String,main:String):Boolean {
        if(host.isBlank() || main==host) return false
        var part=host.lowercase()
        var blocked=false
        while('.' in part) {
            if(part in allow) return false
            if(part in deny || part in third && main!=part && !main.endsWith(".$part")) blocked=true
            part=part.substringAfter('.')
        }
        return blocked
    }
}
internal fun Context.hostRules():HostRules {
    val rules=HostRules()
    for(i in filterLists.keys.indices) {
        if(!optionsStore.getBoolean("filter.$i",false)) continue
        val f=File(filesDir,"hosts-$i")
        if(f.isFile) f.forEachLine { rules.parse(it) }
    }
    return rules
}
internal fun MainActivity.networkOptions() {
    val b=screen("Ağ ve WebView",::settings)
    b.put(label("Kaynaklar için HTTP proxy",17,lime),gap=20)
    val proxy=b.put(field("http://sunucu:8080",optionsStore.getString("sourceProxy","").orEmpty()),gap=10)
    b.put(label("Eklentilerin ortak ağ istemcisine uygulanır. WebView, çeviri ve depo istekleri ayrı çalışır. Kullanıcı adı ve parola desteklenmez. Kapatmak için alanı boşalt.",14,muted),gap=10)
    b.put(button("Proxy ayarını kaydet") {
        val text=proxy.text.toString().trim()
        val u=text.toHttpUrlOrNull()
        if(text.isNotEmpty() && (u==null || u.isHttps || u.username!="" || u.password!="" || u.query!=null || u.fragment!=null || u.encodedPath!="/"))
            toast(tr("Şu adres biçimini kullan.")+" http://example.org:8080")
        else {
            optionsStore.edit().putString("sourceProxy",text).apply()
            (application as KareApp).network.client.connectionPool.evictAll()
            toast("Proxy ayarı kaydedildi.")
        }
    },gap=12)
    switchRow(b,"Açılır pencereleri engelle","WebView sitelerinin yeni pencere açmasını sınırlar.","popups")
    switchRow(b,"Alan adı filtreleri","Seçili listelerin indirilen kopyalarını WebView içinde kullan.","blockHosts")
    b.put(label("Yalnız alan adı kuralları, üçüncü taraf kuralları ve basit istisnalar uygulanır. Betikler ve görünüm kuralları çalıştırılmaz. Listeleri seçip indir.",14,muted),gap=10)
    val state=b.put(label("",14,lime),gap=12)
    val button=b.put(button("Seçili listeleri indir",true) {},gap=10)
    button.setOnClickListener {
        button.isEnabled=false
        state.text=tr("Listeler güncelleniyor…")
        fetch({
            val client=OkHttpClient.Builder().followSslRedirects(false).build()
            var ok=0;var failures=0
            for((i,url) in filterLists.values.withIndex()) {
                if(!optionsStore.getBoolean("filter.$i",false)) continue
                val tmp=File.createTempFile("hosts","tmp",cacheDir)
                try {
                    client.newCall(Request.Builder().url(url).build()).awaitSuccess().use { r ->
                        tmp.outputStream().use { r.body.byteStream().copyBounded(it,16*1024*1024) }
                    }
                    require(tmp.useLines { lines -> lines.any { it.startsWith("||") } })
                    check(tmp.renameTo(File(filesDir,"hosts-$i")))
                    ok++
                } catch(e:CancellationException) { throw e }
                  catch(_:Exception) { failures++ }
                finally { tmp.delete() }
            }
            "$ok ${tr("İndirilen listeler")} · $failures ${tr("hata")} · ${hostRules().count()} ${tr("Alan adı")}"
        }) { state.text=it }.invokeOnCompletion { runOnUiThread { button.isEnabled=true } }
    }
    filterLists.keys.forEachIndexed { i,title ->
        val f=File(filesDir,"hosts-$i")
        switchRow(b,title,if(f.isFile) dateLabel(f.lastModified(),true) else "İndirilmedi","filter.$i")
    }
}
