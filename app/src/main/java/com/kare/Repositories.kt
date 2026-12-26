// Schema adapted from https://github.com/mihonapp/mihon
// Copyright Mihon contributors, Apache-2.0
@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.kare

import android.content.Context
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

@Serializable
data class Repo(val url:String,val name:String,val key:String)

data class Catalog(val repo:Repo,val items:List<Listing>)
data class Listing(
    val name:String,val pkg:String,val apk:HttpUrl,val version:String,val code:Long,
    val languages:Set<String>,val aliases:String,val adult:Boolean,val icon:HttpUrl?=null
) {
    fun verify(plugin:Plugin,repo:Repo) {
        require(plugin.pkg==pkg) { "İndirilen eklentinin paket adı farklı." }
        require(code==plugin.version) { "APK sürümü depo listesiyle eşleşmiyor. Listeyi yenile." }
        require(repo.key.isEmpty() || repo.key==fingerprint(plugin.fingerprint)) { "APK imzası depoyla eşleşmiyor." }
    }
}

@Serializable private class Legacy(
    val pkg:String,val apk:String,val name:String,val lang:String,val version:String,val code:Long,
    val nsfw:Int=0,val sources:List<LegacySource>?=null
)
@Serializable private class LegacySource(val name:String="",val lang:String="")
@Serializable private class Meta(val name:String="",val signingKeyFingerprint:String="")
@Serializable private class Index(
    @ProtoNumber(1) val name:String="",
    @ProtoNumber(3) val signingKey:String="",
    @ProtoNumber(101) val extensionList:ExtensionList?=null,
    @ProtoNumber(102) val extensionListUrl:String?=null,
    @ProtoNumber(190) val meta:Meta?=null,
    @ProtoNumber(191) val index_v2:String?=null
)
@Serializable private class ExtensionList(@ProtoNumber(1) val extensions:List<Entry>)
@Serializable private class Entry(
    @ProtoNumber(1) val name:String,
    @ProtoNumber(2) val packageName:String,
    @ProtoNumber(3) val resources:Resources,
    @ProtoNumber(5) val versionCode:Long,
    @ProtoNumber(6) val versionName:String,
    @ProtoNumber(8) val sources:List<Source> = emptyList(),
    @ProtoNumber(7) val contentWarning:Rating=Rating.UNSPECIFIED
)
@Serializable private enum class Rating {
    @kotlinx.serialization.json.JsonNames("CONTENT_WARNING_UNSPECIFIED") UNSPECIFIED,
    @kotlinx.serialization.json.JsonNames("CONTENT_WARNING_SAFE") SAFE,
    @kotlinx.serialization.json.JsonNames("CONTENT_WARNING_MIXED") MIXED,
    @kotlinx.serialization.json.JsonNames("CONTENT_WARNING_NSFW") NSFW
}
@Serializable private class Source(@ProtoNumber(2) val name:String="",@ProtoNumber(3) val language:String="")
@Serializable private class Resources(
    @ProtoNumber(1) val apkUrl:String,
    @ProtoNumber(2) val iconUrl:String?=null
)

private val json=Json { ignoreUnknownKeys=true; coerceInputValues=true }
private fun fingerprint(raw:String):String {
    val value=raw.replace(":","").trim().uppercase()
    require(value.isEmpty() || value.matches(Regex("[A-F0-9]{64}"))) { "Depo imzası geçersiz." }
    return value
}
private fun HttpUrl?.secure():HttpUrl {
    require(this!=null && isHttps && username.isBlank() && password.isBlank()) { "Geçerli bir HTTPS depo bağlantısı gir." }
    return this
}

class Repositories(context:Context) {
    private val prefs=context.getSharedPreferences("extension_repos",Context.MODE_PRIVATE)
    fun list():List<Repo> = json.decodeFromString(prefs.getString("stores","[]")!!)
    fun save(repo:Repo) {
        val old=list()
        require(old.none { it.url==repo.url && it.key!=repo.key }) { "Depo imzası değişti." }
        prefs.edit().putString("stores",json.encodeToString(old.filterNot { it.url==repo.url }+repo)).apply()
    }
    fun remove(repo:Repo) = prefs.edit().putString("stores",json.encodeToString(list().filterNot { it.url==repo.url })).apply()
    suspend fun load(url:String,known:Repo?=null):Catalog {
        val result=RepoReader { address ->
            client.newCall(Request.Builder().url(address).build()).awaitSuccess().use { response ->
                val out=ByteArrayOutputStream()
                response.body.byteStream().copyBounded(out,12*1024*1024)
                out.toByteArray()
            }
        }.read(url)
        val pinned=known ?: list().find { it.url==result.repo.url }
        require(pinned==null || result.repo.key==pinned.key) { "Depo imzası değişti. İndirme durduruldu." }
        return result
    }
    suspend fun download(plugins:Plugins,repo:Repo,listing:Listing):Plugin {
        val staged=client.newCall(Request.Builder().url(listing.apk).build()).awaitSuccess().use {
            plugins.prepare(it.body.byteStream())
        }
        try {
            listing.verify(staged,repo)
            return staged
        } catch (e:Exception) { staged.file.delete(); throw e }
    }
    companion object {
        // Repositories never receive source cookies, provider keys or custom authentication headers.
        private val client=OkHttpClient.Builder().followSslRedirects(false).callTimeout(90,TimeUnit.SECONDS).build()
    }
}

class RepoReader(private val fetch:suspend (HttpUrl)->ByteArray) {
    private suspend fun data(url:HttpUrl):ByteArray {
        val bytes=fetch(url)
        if(bytes.size<2 || bytes[0]!=31.toByte() || bytes[1]!=139.toByte()) return bytes
        val output=ByteArrayOutputStream()
        GZIPInputStream(bytes.inputStream()).use { it.copyBounded(output,16*1024*1024) }
        return output.toByteArray()
    }

    private inline fun <reified T> parse(bytes:ByteArray):T {
        val first=bytes.firstOrNull { it.toInt() !in listOf(9,10,13,32) }?.toInt()?.toChar()
        return if(first=='{' || first=='[') json.decodeFromString(bytes.decodeToString())
            else ProtoBuf.decodeFromByteArray(bytes)
    }

    suspend fun read(input:String):Catalog {
        val initial=input.trim().toHttpUrlOrNull().secure()
        val start=if(initial.encodedPath.endsWith('/')) initial.resolve("repo.json").secure() else initial
        val raw=data(start)
        val array=raw.firstOrNull { it.toInt()>32 }?.toInt()==91
        var indexUrl=start
        val index=if(array) {
            indexUrl=start.resolve("repo.json").secure()
            try { parse<Index>(data(indexUrl)) }
            catch(e:HttpException) { if(e.code==404) Index() else throw e }
        } else parse<Index>(raw)
        val catalogUrl=index.index_v2?.let { indexUrl.resolve(it).secure() } ?: indexUrl
        val store=if(index.index_v2!=null) parse<Index>(data(catalogUrl)) else index
        val name=store.name.ifBlank { index.meta?.name.orEmpty() }.ifBlank { start.host }
        val key=fingerprint(store.signingKey.ifEmpty { index.meta?.signingKeyFingerprint.orEmpty() })
        val repo=Repo(start.toString(),name,key)
        val items=if(store.extensionList!=null || store.extensionListUrl!=null) {
            val listUrl=store.extensionListUrl?.let { catalogUrl.resolve(it).secure() } ?: catalogUrl
            val list=store.extensionList ?: parse<ExtensionList>(data(listUrl))
            list.extensions.map {
                Listing(it.name,it.packageName,listUrl.resolve(it.resources.apkUrl).secure(),it.versionName,it.versionCode,
                    it.sources.map { src -> src.language }.toSet(),it.sources.joinToString { src -> src.name },it.contentWarning==Rating.NSFW,
                    it.resources.iconUrl?.takeIf(String::isNotBlank)?.let { path ->
                        listUrl.resolve(path)?.takeIf { u -> u.isHttps && u.username.isEmpty() && u.password.isEmpty() }
                    })
            }
        } else {
            require(array || index.meta!=null) { "Mihon depo biçimi tanınamadı." }
            val entries=parse<List<Legacy>>(if(array) raw else data(indexUrl.resolve("index.min.json").secure()))
            entries.map {
                require(it.apk.endsWith(".apk") && it.apk.none { c -> c=='/' || c=='\\' })
                val url=indexUrl.resolve("apk/").secure().newBuilder().addPathSegment(it.apk).build()
                Listing(it.name.removePrefix("Tachiyomi: "),it.pkg,url,it.version,it.code,
                    (it.sources.orEmpty().map { src -> src.lang }+it.lang).toSet(),
                    it.sources.orEmpty().joinToString { src -> src.name },it.nsfw==1,
                    indexUrl.resolve("icon/")?.newBuilder()?.addPathSegment(it.pkg+".png")?.build())
            }
        }
        require(items.isNotEmpty()) { "Depoda eklenti bulunamadı." }
        require(items.all { it.pkg.matches(Regex("[A-Za-z0-9_]+([.][A-Za-z0-9_]+)+")) && it.code>0 })
        return Catalog(repo,items.distinctBy { it.pkg }.sortedBy { it.name.lowercase() })
    }
}
