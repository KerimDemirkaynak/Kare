package com.kare

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SChapter
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

internal val Context.optionsStore get()=getSharedPreferences("preferences",0)
internal val Context.privateReading get()=optionsStore.getBoolean("private",false)
internal val Context.downloadedOnly get()=optionsStore.getBoolean("offline",false)

@Serializable
internal data class Release(val url:String,val name:String,val time:Long,val locked:Boolean=false)
@Serializable
private data class ChapterSnapshot(val rows:List<Release>)

internal class Releases(val context:Context) {
    private val store=context.getSharedPreferences("chapters",0)
    fun rows(s:Series):List<Release> {
        val data=store.getString(s.key,null) ?: return emptyList()
        return runCatching { Json.decodeFromString<ChapterSnapshot>(data).rows }.getOrDefault(emptyList())
    }
    fun record(s:Series,chapters:List<SChapter>):List<Release> {
        val old=rows(s).associateBy { it.url }
        val now=System.currentTimeMillis()
        val list=chapters.map {
            val before=old[it.url]
            val stamp=before?.time ?: it.date_upload.takeIf { d -> d in 1..now } ?: now
            Release(it.url,it.name,stamp,it.locked())
        }
        store.edit().putString(s.key,Json.encodeToString(ChapterSnapshot.serializer(),ChapterSnapshot(list))).apply()
        return if(old.isEmpty()) emptyList() else list.filter { !it.locked && it.url !in old }
    }
    fun remove(s:Series) { store.edit().remove(s.key).apply() }
}

internal fun Context.sourceFor(s:Series):Source {
    val plugins=Plugins(this)
    val file=plugins.installed().firstOrNull { it.nameWithoutExtension==s.pkg } ?: error(tr("Eklenti kurulu değil.")+" · "+s.sourceName)
    return plugins.sources(plugins.inspect(file)).firstOrNull { it.id==s.sourceId }
        ?: error("Kaynak eklentide bulunamadı.")
}

private val refreshing=Mutex()
internal suspend fun Context.refreshLibrary(onItem:(Int,Int)->Unit):Int = refreshing.withLock {
    val shelf=Shelf(this)
    val library=shelf.all().filter { it.saved>0 }
    val index=Releases(this)
    var errors=0
    val sources=mutableMapOf<Pair<String,Long>,Source>()
    for((i,s) in library.withIndex()) {
        currentCoroutineContext().ensureActive()
        onItem(i+1,library.size)
        try {
            val src=sources.getOrPut(s.pkg to s.sourceId) { sourceFor(s) }
            val ch=src.getMangaUpdate(s.manga(),emptyList(),false,true).chapters().distinctBy { it.url }
            if(ch.isEmpty() && s.total>0) error("Bölüm bulunamadı")
            val current=shelf.find(s.key)?.takeIf { it.saved>0 } ?: continue
            val added=index.record(current,ch)
            shelf.sync(current,ch)
            if(added.isNotEmpty()) runCatching { Alerts(this).chapters(current,added) }
            if(optionsStore.getBoolean("autoDownload",false)) {
                val new=added.map { it.url }.toSet()
                ch.filter { it.url in new }.take(5).forEach { Downloads.enqueue(this,current,it,src) }
            }
        } catch(e:CancellationException) { throw e }
          catch(_:Exception) { errors++ }
          catch(_:LinkageError) { errors++ }
        if(i<library.lastIndex) delay(450)
    }
    if(optionsStore.getBoolean(EXTENSIONS,false)) {
        val result=scanExtensions()
        runCatching { Alerts(this).extensions(result) }
    }
    optionsStore.edit().putLong("updated",System.currentTimeMillis()).putInt("failed",errors).apply()
    errors
}

internal fun Context.copyToFolder(file:File,name:String,mime:String,location:String?=optionsStore.getString("folder",null)):Uri {
    val tree=Uri.parse(location ?: error("Önce bir klasör seç."))
    val parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
    val target=DocumentsContract.createDocument(contentResolver,parent,mime,name) ?: error("Dosya oluşturulamadı.")
    try {
        contentResolver.openOutputStream(target,"wt")!!.use { out -> file.inputStream().use { it.copyTo(out) } }
    } catch(e:Exception) {
        runCatching { DocumentsContract.deleteDocument(contentResolver,target) }
        throw e
    }
    return target
}

@Serializable
internal data class ChapterCopy(val uri:String,val pages:Int)

@Serializable
internal data class Transfer(val series:Series,val url:String,val name:String,val stamp:Long,
    val file:String?=null,val failure:String?=null,val destination:String?=null,
    // Older versions had exactly one Turkish file.
    val translatedFile:String?=null,val translatedPages:Int=0,
    val copies:Map<String,ChapterCopy> = emptyMap()) {
    fun translations():Map<String,ChapterCopy> =
        if(translatedFile!=null) mapOf("tr" to ChapterCopy(translatedFile,translatedPages))+copies else copies
    fun withTranslation(tag:String,uri:String,count:Int)=copy(
        translatedFile=null,translatedPages=0,copies=translations()+(tag to ChapterCopy(uri,count)))
    val key get()=digest(series.key+"/"+url)
}

internal object Downloads {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val mutex=Mutex()
    private val workers=java.util.concurrent.ConcurrentHashMap<String,Job>()
    private val progress=java.util.concurrent.ConcurrentHashMap<String,String>()
    private fun db(c:Context)=c.getSharedPreferences("downloads",0)
    private fun parse(data:String?)=data?.let { runCatching { Json.decodeFromString<Transfer>(it) }.getOrNull() }
    fun list(c:Context)=db(c).all.values.mapNotNull { parse(it as? String) }.sortedByDescending { it.stamp }
    fun downloaded(c:Context,s:Series)=list(c).filter { it.series.key==s.key && it.file!=null }
    fun get(c:Context,s:Series,url:String)=parse(db(c).getString(digest(s.key+"/"+url),null))
    private fun save(c:Context,t:Transfer)=db(c).edit().putString(t.key,Json.encodeToString(Transfer.serializer(),t)).apply()
    fun running(t:Transfer)=workers.containsKey(t.key)
    fun status(c:Context,t:Transfer)=when {
        running(t) -> progress[t.key] ?: "Sırada"
        t.failure!=null -> t.failure
        t.translations().isNotEmpty() -> t.translations().entries.joinToString(" · ") { (tag,file) ->
            c.languageName(tag)+" · ${file.pages} "+tr("Sayfa")
        }
        t.file!=null -> t.failure ?: "İndirildi"
        else -> t.failure ?: "Duraklatıldı"
    }
    fun cancel(t:Transfer) { workers[t.key]?.cancel() }
    fun forget(c:Context,t:Transfer) {
        if(running(t)) return
        if(t.file!=null && Uri.parse(t.file).scheme=="file") File(c.filesDir,"offline/${t.key}.cbz").delete()
        for((tag,copy) in t.translations()) if(Uri.parse(copy.uri).scheme=="file" && tag==languageTag(tag)) {
            File(c.filesDir,"offline/${t.key}-$tag.cbz").delete()
        }
        db(c).edit().remove(t.key).apply()
    }
    fun enqueue(context:Context,s:Series,ch:SChapter,src:Source?=null,
                destination:String?=context.optionsStore.getString("folder",null),translate:Options?=null) {
        val c=context.applicationContext
        val existing=get(c,s,ch.url)?.takeIf { it.file!=null }
        if(existing==null && ch.locked() || existing!=null && (translate==null || translate.target in existing.translations())) return
        val task=existing?.copy(failure=null) ?: Transfer(s,ch.url,ch.name,System.currentTimeMillis(),destination=destination)
        val key=task.key
        val worker=scope.launch(start=CoroutineStart.LAZY) {
            var ready=task
            try {
                mutex.withLock {
                    val dir=File(c.filesDir,"offline").apply { mkdirs() }
                    val tmp=File(dir,"$key.part")
                    val output=File(dir,"$key-translated.part")
                    fun publish(file:File,suffix:String):String {
                        val uri=if(task.destination!=null) {
                            c.copyToFolder(file,(s.title+" - "+ch.name).replace('/','-').take(110)+suffix+".cbz",
                                "application/vnd.comicbook+zip",task.destination)
                        } else {
                            val final=File(dir,key+suffix+".cbz")
                            check(file.renameTo(final))
                            Uri.fromFile(final)
                        }
                        return uri.toString()
                    }
                    try {
                        if(task.file==null) {
                            progress[key]="Hazırlanıyor"
                            val source=src ?: c.sourceFor(s)
                            val chapter=if(src!=null) ch else source.getMangaUpdate(s.manga(),emptyList(),false,true).chapters()
                                .firstOrNull { it.url==task.url && !it.locked() } ?: error("Bölüm erişime açık değil.")
                            tmp.outputStream().use { out -> archiveChapter(source,chapter,out) { done,total ->
                                progress[key]="$done / $total "+c.ui("Sayfa")
                            } }
                            ensureActive()
                            ready=task.copy(file=publish(tmp,""))
                            save(c,ready)
                        }
                        if(translate!=null) {
                            ensureActive()
                            progress[key]=c.ui("Metin okunuyor…")
                            val uri=Uri.parse(ready.file!!)
                            val input=if(uri.scheme=="file") File(uri.path!!) else {
                                if(!tmp.exists()) c.contentResolver.openInputStream(uri)!!.use { stream ->
                                    tmp.outputStream().use { stream.copyBounded(it,512*1024*1024) }
                                }
                                tmp
                            }
                            val count=c.translateChapterFile(task,input,output,translate) { done,total ->
                                progress[key]=c.ui("Çeviri")+" · $done / $total"
                            }
                            ensureActive()
                            save(c,ready.withTranslation(translate.target,publish(output,"-${translate.target}"),count))
                        }
                    } finally { tmp.delete();output.delete() }
                }
            } catch(e:CancellationException) { save(c,ready.copy(failure="İptal edildi"));throw e }
              catch(_:Exception) { save(c,ready.copy(failure=if(ready.file!=null) "Çeviri başarısız" else "İndirilemedi")) }
              catch(_:LinkageError) { save(c,ready.copy(failure=if(ready.file!=null) "Çeviri başarısız" else "Uyumsuz eklenti")) }
        }
        if(workers.putIfAbsent(key,worker)!=null) { worker.cancel();return }
        worker.invokeOnCompletion { progress.remove(key);workers.remove(key,worker) }
        save(c,task)
        worker.start()
    }
}

internal fun MainActivity.readOffline(t:Transfer,previous:(()->Unit)?=null,next:(()->Unit)?=null,original:Boolean=false,back:()->Unit) {
    val selected=if(original) null else t.translations()[options.target]
    val uri=(selected?.uri ?: t.file)?.let { Uri.parse(it) } ?: return
    fetch({ localBook(this,listOf(uri)) }) { stored ->
        var s=shelf.find(t.series.key) ?: t.series.copy(saved=0)
        val ch=SChapter.create().apply { url=t.url;name=t.name }
        val downloaded=Downloads.downloaded(this,s).associateBy { it.url }
        val ordered=Releases(this).rows(s).mapNotNull { downloaded[it.url] }
        val pos=ordered.indexOfFirst { it.url==t.url }
        fun adjacent(step:Int):(() -> Unit)? {
            if(pos<0) return null
            val target=ordered.getOrNull(pos+step) ?: return null
            return { readOffline(target,original=original,back=back) }
        }
        val book=stored.copy(title=s.title,chapter=t.name,key=s.key+"/"+t.url,seriesKey=s.key,pretranslated=selected!=null,
            previous=previous ?: adjacent(1),next=next ?: adjacent(-1),
            onRead={ index,count -> s=shelf.progress(s,ch,index,count) })
        openReader(book,back)
    }
}
