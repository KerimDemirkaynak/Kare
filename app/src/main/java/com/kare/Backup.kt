package com.kare

import android.app.AlertDialog
import android.app.job.*
import android.content.*
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.widget.*
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.text.DateFormat
import java.util.Date

@Serializable
internal data class Snapshot(
    val version:Int,
    val series:List<Series>,
    val read:Map<String,Set<String>>,
    val pages:Map<String,Int>,
    val categories:Map<String,Set<String>>
) {
    fun bytes()=Json.encodeToString(serializer(),this).toByteArray()
    fun restore(c:Context) {
        validate()
        val shelf=Shelf(c)
        val marks=c.getSharedPreferences("finished",0).edit()
        for(s in series) {
            val old=shelf.find(s.key)
            val merged=if(old==null) s.copy(memo=JsonObject(emptyMap())) else
                (if(old.visited>s.visited) old else s.copy(memo=old.memo)).copy(saved=maxOf(old.saved,s.saved))
            val done=shelf.finished(s)+read[s.key].orEmpty()
            shelf.write(merged.copy(unread=(merged.total-done.size).coerceAtLeast(0)))
            marks.putStringSet(s.key,done)
        }
        marks.apply()
        val prefs=c.getSharedPreferences("reader",0)
        val pageEdit=prefs.edit()
        for((k,v) in pages) if(!prefs.contains(k)) pageEdit.putInt(k,v)
        for(s in series) if(s.chapter!=null && shelf.find(s.key)?.visited==s.visited)
            pageEdit.putInt("page."+digest(s.key+"/"+s.chapter),s.page)
        pageEdit.apply()
        val tags=c.tags.edit()
        for((name,keys) in categories) tags.putStringSet(name,c.members(name)+keys)
        tags.apply()
    }
    private fun validate() {
        require(version==1 && series.size<=30000 && series.all {
            it.url.isNotBlank() && it.url.length<=8192 && it.pkg.matches(Regex("[A-Za-z0-9_.]+")) &&
                it.title.length<=4096 && it.page in 0..2499 && it.count in 0..2500 &&
                it.total>=0 && it.saved>=0 && it.visited>=0
        } && pages.all { it.key.matches(Regex("page[.][a-f0-9]{64}")) && it.value in 0..2499 } &&
            categories.keys.all { it.isNotBlank() && it.length<=50 }) { "Geçersiz Kare yedeği." }
    }
    companion object {
        fun capture(c:Context):Snapshot {
            val shelf=Shelf(c)
            val entries=shelf.all().map { it.copy(memo=JsonObject(emptyMap())) }
            val pages=c.getSharedPreferences("reader",0).all.mapNotNull { (key,value) ->
                if(key.startsWith("page.") && value is Int) key to value else null
            }.toMap()
            return Snapshot(1,entries,entries.associate { it.key to shelf.finished(it) },pages,c.categories().associateWith(c::members))
        }
        fun parse(bytes:ByteArray)=Json.decodeFromString<Snapshot>(bytes.decodeToString()).also { it.validate() }
    }
}

private const val BACKUP=9401
private const val UPDATE=9402
private val periods=listOf(0,6,12,24,72,168)

internal fun MainActivity.scheduleSetting(body:LinearLayout,backup:Boolean) {
    val id=if(backup) BACKUP else UPDATE
    val key="period$id"
    body.put(label(if(backup) "Otomatik yedekleme" else "Kitaplık kontrolü",16,lime,720),gap=23)
    val selected=periods.indexOf(optionsStore.getInt(key,0)).coerceAtLeast(0)
    val spinner=selector(arrayOf("Kapalı","6 saatte bir","12 saatte bir","Her gün","3 günde bir","Haftada bir"),selected) { i ->
        if(periods[i]!=optionsStore.getInt(key,0)) {
            val scheduler=getSystemService(JobScheduler::class.java)
            if(i==0) {
                scheduler.cancel(id)
                optionsStore.edit().putInt(key,0).apply()
            } else if(backup && !optionsStore.contains("folder")) {
                toast("Otomatik yedek için önce bir klasör seç.")
                storage()
            } else {
                val job=JobInfo.Builder(id,ComponentName(this,LibraryJob::class.java))
                    .setPeriodic(periods[i]*3600000L).setPersisted(true)
                    .setRequiredNetworkType(if(backup) JobInfo.NETWORK_TYPE_NONE else JobInfo.NETWORK_TYPE_ANY).build()
                if(scheduler.schedule(job)==JobScheduler.RESULT_SUCCESS)
                    optionsStore.edit().putInt(key,periods[i]).apply()
                else toast("Zamanlama kaydedilemedi.")
            }
        }
    }
    body.put(spinner,height=dp(53))
    body.put(label("Android pil ve bağlantı koşullarına göre işlemi erteleyebilir.",13,muted))
}

class LibraryJob:JobService() {
    private val jobs=mutableMapOf<Int,Job>()
    override fun onStartJob(params:JobParameters):Boolean {
        jobs[params.jobId]=CoroutineScope(Dispatchers.Main).launch {
            var retry=false
            try {
                withContext(Dispatchers.IO) {
                    if(params.jobId==BACKUP) {
                        val tmp=File.createTempFile("backup",".json",cacheDir)
                        try {
                            val now=System.currentTimeMillis()
                            tmp.writeBytes(Snapshot.capture(this@LibraryJob).bytes())
                            copyToFolder(tmp,"Kare-$now.json","application/json")
                            optionsStore.edit().putLong("lastBackup",now).apply()
                        } finally { tmp.delete() }
                    } else refreshLibrary { _,_ -> }
                }
            } catch(e:CancellationException) { throw e }
              catch(_:Exception) { retry=true }
            finally {
                if(isActive) { jobs.remove(params.jobId);jobFinished(params,retry) }
            }
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean {
        jobs.remove(params.jobId)?.cancel()
        return true
    }
}

internal fun MainActivity.storage() {
    val body=screen("Veri ve depolama",::home)
    val tree=optionsStore.getString("folder",null)
    option(body,R.drawable.ic_folder,"Depolama konumu",tree?.let {
        DocumentsContract.getTreeDocumentId(Uri.parse(it))
    } ?: "Uygulamanın özel klasörü") {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),20)
    }
    body.put(label("Yeni CBZ indirmeleri ve otomatik yedekler seçtiğin klasöre yazılır. Eski dosyalar taşınmaz.",14,muted),gap=6)
    if(tree!=null) body.put(button("Uygulama klasörüne dön") {
        getSystemService(JobScheduler::class.java).cancel(BACKUP)
        optionsStore.edit().remove("folder").putInt("period$BACKUP",0).apply()
        storage()
    },gap=12)
    body.put(label("Yedekle ve geri yükle",16,lime,720),gap=25)
    body.put(row().apply {
        put(button("Yedek oluştur") {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE,"Kare-${System.currentTimeMillis()}.json"),21)
        },0,wrap,1f)
        put(button("Geri yükle") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),22)
        },0,wrap,1f,8)
    },gap=14)
    body.put(label("Kare yedeğinde kitaplık, geçmiş, sayfa konumları ve kategoriler bulunur. Dosya şifrelenmez. Yalnızca güvendiğin yedekleri aç.",14,muted),gap=14)
    scheduleSetting(body,true)
    val last=optionsStore.getLong("lastBackup",0L)
    if(last>0L) body.put(label(tr("Son otomatik yedek")+" · "+dateLabel(last,true),14,muted),gap=10)
    body.put(label("Cihaz depolaması",16,lime,720),gap=23)
    val fs=StatFs(filesDir.absolutePath)
    if(fs.totalBytes<=0L) { body.put(label("Depolama bilgisi alınamadı.",14,muted),gap=8);return }
    body.put(ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
        progress=(100-100*fs.availableBytes/fs.totalBytes).toInt()
    },gap=13)
    body.put(label("${tr("Kullanılabilir")} ${Formatter.formatFileSize(this,fs.availableBytes)} / ${tr("Toplam")} ${Formatter.formatFileSize(this,fs.totalBytes)}",14,muted),gap=8)
}

internal fun MainActivity.storageResult(request:Int,uri:Uri) {
    when(request) {
        20,23 -> try {
            contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            if(request==23) {
                val callback=afterFolder
                afterFolder=null
                callback?.invoke(uri.toString()) ?: storage()
            } else {
                optionsStore.edit().putString("folder",uri.toString()).apply()
                storage()
            }
        } catch(_:SecurityException) { toast("Bu klasöre kalıcı erişim alınamadı.") }
        21 -> fetch({
            val data=Snapshot.capture(this).bytes()
            require(data.size<=32*1024*1024) { "Yedek 32 MB sınırını aşıyor." }
            contentResolver.openOutputStream(uri,"wt")!!.use { it.write(data) }
        }) { toast("Yedek kaydedildi.") }
        22 -> fetch({
            val out=java.io.ByteArrayOutputStream()
            contentResolver.openInputStream(uri)!!.use { it.copyBounded(out,32*1024*1024) }
            try { Snapshot.parse(out.toByteArray()) } catch(_:Exception) { error("Geçerli bir Kare yedeği seç.") }
        }) { snapshot ->
            AlertDialog.Builder(this).setTitle(tr("Yedeği geri yükle"))
                .setMessage(tr("Seri kayıtları mevcut kayıtlarla birleştirilecek. Kurulu eklentiler değişmeyecek.")+" · "+snapshot.series.size)
                .setPositiveButton(tr("Birleştir")) { _,_ -> fetch({ snapshot.restore(this) }) { library(false) } }
                .setNegativeButton(tr("Vazgeç"),null).show()
        }
    }
}
