package com.kare

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import eu.kanade.tachiyomi.source.model.SChapter
import kotlinx.coroutines.CancellationException
import java.io.File
import java.util.UUID

internal const val CHAPTERS="notify.chapters"
internal const val EXTENSIONS="notify.extensions"
internal const val NOTIFY_REQUEST=456
private const val NEW_CHAPTER=10
private const val NEW_VERSION=11
private const val FLAGS=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

internal fun MainActivity.notificationSettings() {
    val body=screen("Bildirimler",::settings)
    body.put(label("Elle yenilediğinde ve aşağıdaki aralıklarla kontrol edilir. Otomatik kontrol kapalıysa Güncellemeler ekranından yenileyebilirsin.",15,muted),gap=20)
    fun toggle(channel:String,title:String,summary:String) {
        switchRow(body,title,summary,channel) {
            if(!optionsStore.getBoolean(channel,false)) Alerts(this).clear(channel)
            else if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),NOTIFY_REQUEST)
            else if(!getSystemService(NotificationManager::class.java).areNotificationsEnabled())
                toast("Android ayarlarından Kare bildirimlerine izin ver.")
        }
    }
    toggle(CHAPTERS,"Yeni bölümler","Kitaplıktaki her seri için ayrı bildirim")
    toggle(EXTENSIONS,"Eklenti güncellemeleri","Eklediğin depolardaki yeni sürümler")
    scheduleSetting(body,false)
    option(body,R.drawable.ic_settings,"Android bildirim ayarları") {
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
    }
}

internal data class Upgrade(val repo:Repo,val item:Listing)
internal data class Scan(val updates:List<Upgrade>,val failures:Int)

internal suspend fun Context.scanExtensions():Scan {
    val plugins=Plugins(this)
    val versions=plugins.installed().associate { file ->
        file.nameWithoutExtension to runCatching { plugins.installedVersion(file) }.getOrDefault(0L)
    }
    val repos=Repositories(this)
    val candidates=mutableListOf<Upgrade>()
    var failed=0
    if(versions.isNotEmpty()) for(repo in repos.list()) {
        try {
            val catalog=repos.load(repo.url,repo)
            catalog.items.filter { (versions[it.pkg] ?: 0L) in 1L until it.code }.forEach {
                candidates.add(Upgrade(repo,it))
            }
        } catch(e:CancellationException) { throw e }
          catch(_:Exception) { failed++ }
    }
    return Scan(candidates.sortedByDescending { it.item.code }.distinctBy { it.item.pkg }.sortedBy { it.item.name },failed)
}

internal fun MainActivity.pluginUpdates() {
    val body=screen("Eklenti güncellemeleri",::sources)
    val status=body.put(label("Eklediğin depolar kontrol ediliyor…",15,muted),gap=19)
    fetch({ scanExtensions() }) { result ->
        status.text=when {
            result.failures>0 -> tr("Kontrol edilemeyen depo sayısı")+" · "+result.failures
            result.updates.isEmpty() -> tr("Kayıtlı depolarda kurulu eklentiler için güncelleme bulunamadı.")
            else -> tr("Güncellemek istediğin eklentiyi seç.")
        }
        for((repo,item) in result.updates) {
            option(body,R.drawable.ic_download,item.name,"${repo.name} · ${item.version}") {
                fetch({ Repositories(this).download(plugins,repo,item) }) { candidate ->
                    confirmPlugin(candidate) { pluginUpdates() }
                }
            }
        }
    }
}

private val chapterNumber=Regex("""(?i)^(?:(?:chapter|ch\.?|bölüm)\s*#?\s*)?(\d+(?:[.,]\d+)?)$""")
internal fun chapterText(items:List<Release>):String {
    val numbers=items.mapNotNull { chapterNumber.matchEntire(it.name.trim())?.groupValues?.get(1) }
    return if(numbers.size==items.size) numbers.sortedBy { it.replace(',','.').toDoubleOrNull() }
        .joinToString(", ",prefix=tr("Bölüm")+" ",limit=20)
    else items.joinToString(" • ",limit=12) { it.name }
}

internal class Alerts(private val c:Context) {
    private val manager=c.getSystemService(NotificationManager::class.java)
    private val pending=c.getSharedPreferences("pendingAlerts",0)
    private fun enabled(channel:String):Boolean {
        if(!c.optionsStore.getBoolean(channel,false) || !manager.areNotificationsEnabled()) return false
        if(Build.VERSION.SDK_INT>=33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) return false
        val title=if(channel==CHAPTERS) "Yeni bölümler" else "Eklenti güncellemeleri"
        manager.createNotificationChannel(NotificationChannel(channel,tr(title),NotificationManager.IMPORTANCE_DEFAULT))
        return manager.getNotificationChannel(channel)?.importance!=NotificationManager.IMPORTANCE_NONE
    }
    private fun builder(channel:String,title:String,text:String,open:PendingIntent)=
        Notification.Builder(c,channel).setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open)
            .setSmallIcon(if(channel==CHAPTERS) R.drawable.ic_collections_bookmark else R.drawable.ic_sync)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setColor(lime).setAutoCancel(true).setOnlyAlertOnce(true)

    fun clear(channel:String) {
        if(channel==EXTENSIONS) {
            manager.cancel(NEW_VERSION)
            pending.edit().remove("versions").apply()
        } else {
            val editor=pending.edit()
            for(key in pending.all.keys) if(key!="versions") {
                if(key.startsWith("urls.")) manager.cancel(key.substringAfter('.'),NEW_CHAPTER)
                editor.remove(key)
            }
            editor.apply()
        }
    }

    fun chapters(s:Series,added:List<Release>) {
        if(added.isEmpty() || s.saved==0L || c.privateReading || !enabled(CHAPTERS)) return
        val tag=digest(s.key)
        val urls=pending.getStringSet("urls.$tag",emptySet()).orEmpty()+added.map { it.url }
        val read=Shelf(c).finished(s)
        val rows=Releases(c).rows(s).filter { !it.locked && it.url in urls && it.url !in read }.distinctBy { it.url }
        if(rows.none { it in added }) return
        val token=UUID.randomUUID().toString()
        fun click(action:String,background:Boolean):PendingIntent {
            val intent=Intent(c,if(background) ChapterAction::class.java else AlertActivity::class.java)
                .setAction(action).setData(Uri.parse("kare://chapters/$token")).putExtra("series",s.key)
            return if(background) PendingIntent.getBroadcast(c,0,intent,FLAGS)
                else PendingIntent.getActivity(c,0,intent,FLAGS)
        }
        val view=click("view",false)
        val n=builder(CHAPTERS,s.title,chapterText(rows),view)
            .setDeleteIntent(click("dismiss",true))
            .addAction(Notification.Action.Builder(null,tr("Okundu olarak işaretle"),click("read",true)).build())
            .addAction(Notification.Action.Builder(null,tr("Bölümleri gör"),view).build())
            .addAction(Notification.Action.Builder(null,tr("İndir"),click("download",false)).build())
        val cover=File(c.cacheDir,"covers/$tag.webp")
        if(cover.isFile) BitmapFactory.decodeFile(cover.path,BitmapFactory.Options().apply { inSampleSize=2 })?.let { n.setLargeIcon(it) }
        pending.edit().putStringSet("urls.$tag",rows.map { it.url }.toSet()).putString("token.$tag",token).apply()
        manager.notify(tag,NEW_CHAPTER,n.build())
    }

    fun consume(intent:Intent):Pair<Series,List<Release>>? {
        val key=intent.getStringExtra("series") ?: return null
        val tag=digest(key)
        val token=pending.getString("token.$tag",null) ?: return null
        if(intent.data?.lastPathSegment!=token) return null
        val urls=pending.getStringSet("urls.$tag",emptySet()).orEmpty()
        pending.edit().remove("token.$tag").remove("urls.$tag").apply()
        manager.cancel(tag,NEW_CHAPTER)
        if(intent.action=="dismiss") return null
        val s=Shelf(c).find(key)?.takeIf { it.saved>0 } ?: return null
        return s to Releases(c).rows(s).filter { !it.locked && it.url in urls }
    }

    fun extensions(scan:Scan) {
        if(!enabled(EXTENSIONS)) return
        val items=scan.updates.map { it.item }
        val versions=items.map { it.pkg+"@"+it.code }.toSet()
        val old=pending.getStringSet("versions",emptySet()).orEmpty()
        if(items.isEmpty()) {
            if(scan.failures==0) clear(EXTENSIONS)
            return
        }
        if(scan.failures>0 && old.containsAll(versions)) return
        if(versions==old) return
        val open=PendingIntent.getActivity(c,1,Intent(c,AlertActivity::class.java).setAction(EXTENSIONS),FLAGS)
        val names=items.joinToString(", ",limit=20) { it.name }
        if(!old.containsAll(versions) || manager.activeNotifications.any { it.id==NEW_VERSION })
            manager.notify(NEW_VERSION,builder(EXTENSIONS,tr("Eklenti güncellemeleri")+" · "+items.size,names,open).build())
        pending.edit().putStringSet("versions",if(scan.failures>0) versions+old else versions).apply()
    }
}

// Only explicit immutable PendingIntents can enter these non-exported components.
class ChapterAction:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val (s,rows)=Alerts(context).consume(intent) ?: return
        if(intent.action=="read" && !context.privateReading) Shelf(context).mark(s,rows.map { it.url },true)
    }
}

class AlertActivity:MainActivity() {
    override fun onCreate(state:android.os.Bundle?) {
        super.onCreate(state)
        if(intent.action==EXTENSIONS) { pluginUpdates();return }
        val (s,rows)=Alerts(this).consume(intent) ?: run { updates();return }
        if(intent.action=="download") {
            for(r in rows) Downloads.enqueue(this,s,SChapter.create().apply { url=r.url;name=r.name })
            queue(s)
        } else reopen(s,false) { updates() }
    }
}
