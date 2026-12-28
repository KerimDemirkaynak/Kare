package com.kare

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.graphics.Color
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

private data class UpdateRow(val s:Series,val r:Release,val seen:Boolean,val date:String?)

internal fun MainActivity.updates(unread:Boolean=false,day:String?=null) {
    val root=column()
    show(root,::home)
    val status=label("",14,muted).apply { pad(17,10) }
    val fmt=SimpleDateFormat("dd.MM.yyyy",Locale.forLanguageTag("tr"))
    fun date(timestamp:Long)=dateLabel(timestamp,false,false)
    val releases=Releases(this)
    var refreshing=false
    val bar=header("Güncellemeler",::home)
    bar.put(tool(R.drawable.ic_filter_list,"Okunmamışları filtrele") { updates(!unread,day) }
        .apply { if(unread) setColorFilter(lime) },dp(42),dp(44))
    bar.put(tool(R.drawable.ic_calendar_month,"Tarihe göre filtrele") {
        if(day!=null) updates(unread,null)
        else DatePickerDialog(this,{ _,y,m,d ->
            updates(unread,date(Calendar.getInstance().apply { set(y,m,d) }.timeInMillis))
        },Calendar.getInstance().get(Calendar.YEAR),Calendar.getInstance().get(Calendar.MONTH),
            Calendar.getInstance().get(Calendar.DAY_OF_MONTH)).show()
    }.apply { if(day!=null) setColorFilter(lime) },dp(42),dp(44))
    bar.put(tool(R.drawable.ic_autorenew,"Kitaplığı güncelle") {
        if(!refreshing) {
            refreshing=true
            status.text=tr("Kitaplık kontrol ediliyor…")
            fetch({ refreshLibrary { i,n -> status.post { status.text=tr("Seriler kontrol ediliyor")+" · $i / $n" } } }) {
                if(it>0) toast(tr("Güncellenemeyen seri sayısı")+" · "+it)
                updates(unread,day)
            }.invokeOnCompletion { refreshing=false }
        }
    },dp(42),dp(44))
    root.put(bar)
    root.put(status)
    val last=optionsStore.getLong("updated",0)
    status.text=when {
        day!=null -> "$day · "+tr("Tarihe göre filtrele")
        last>0 -> tr("Son kontrol")+" · "+dateLabel(last,true)
        else -> tr("Kitaplığı kontrol etmek için yenileye dokun.")
    }
    val list=root.put(ListView(this).apply { divider=null;dividerHeight=0 },full,0,1f)
    dock(4,list)
    fetch({
        val result=mutableListOf<UpdateRow>()
        for(s in shelf.all().filter { it.saved>0 }) {
            val read=shelf.finished(s)
            for(r in releases.rows(s)) {
                if(unread && r.url in read || day!=null && day!=date(r.time)) continue
                result+=UpdateRow(s,r,r.url in read,null)
            }
        }
        var stamp=""
        result.sortedByDescending { it.r.time }.map {
            val current=date(it.r.time)
            if(stamp==current) it else {
                stamp=current
                it.copy(date=if(optionsStore.getBoolean("relative",true) && DateUtils.isToday(it.r.time)) "Bugün" else current)
            }
        }
    }) { rows ->
        if(rows.isEmpty()) status.text=tr(if(day!=null || unread) "Bu filtrede bölüm yok." else "Kitaplığa eklediğin serilerin bölümleri burada görünür.")
        list.adapter=object:BaseAdapter() {
            override fun getCount()=rows.size
            override fun getItem(i:Int)=rows[i]
            override fun getItemId(i:Int)=i.toLong()
            override fun getView(i:Int,old:View?,parent:ViewGroup):View {
                val (s,r,seen,stamp)=rows[i]
                val local=Downloads.get(this@updates,s,r.url)
                return column().apply {
                    if(stamp!=null) put(label(stamp,15,lime,720).apply { pad(17,10) })
                    put(row().apply {
                        pad(12,5)
                        put(row().apply {
                            pad(4)
                            action(Color.TRANSPARENT) {
                                when {
                                    local?.file!=null -> readOffline(local) { updates(unread,day) }
                                    r.locked -> reopen(s,false) { updates(unread,day) }
                                    else -> fetch({sourceFor(s)}) { source ->
                                        SeriesScreen(this@updates,source,s.manga(),s) { updates(unread,day) }.load(request=r.url)
                                    }
                                }
                            }
                            val cover=put(ImageView(context).apply {
                                background=round(Covers.color(s),7);clipToOutline=true;scaleType=ImageView.ScaleType.CENTER_CROP
                                setOnClickListener { reopen(s,false) { updates(unread,day) } }
                            },dp(48),dp(64))
                            Covers.bind(this@updates,cover,s,null)
                            put(column().apply {
                                put(label(s.title,16,if(seen) muted else white,720).apply { maxLines=2;ellipsize=TextUtils.TruncateAt.END })
                                put(label((if(seen) tr("Okundu")+" · " else if(r.locked) tr("Kilitli")+" · " else "•  ")+r.name,14,
                                    if(seen) muted else lime),gap=5)
                            },0,wrap,1f,13)
                        },0,wrap,1f)
                        if(!r.locked) put(tool(if(local?.file!=null) R.drawable.ic_check else R.drawable.ic_download,tr("İndir")+" · "+r.name) {
                            if(local!=null) queue() else {
                                val ch=eu.kanade.tachiyomi.source.model.SChapter.create().apply { name=r.name;url=r.url }
                                startDownload(s,ch)
                            }
                        },dp(45),dp(45))
                    })
                }
            }
        }
    }
}

internal fun MainActivity.queue(series:Series?=null) {
    val root=column()
    val previous:()->Unit=if(series==null) ({home()}) else ({library(false)})
    show(root,previous)
    root.put(header(series?.title ?: "İndirme kuyruğu",previous))
    val list=root.put(ListView(this).apply { divider=null },full,0,1f)
    val empty=root.put(label("İndirme yok.",15,muted).apply { pad(20);gravity=Gravity.CENTER })
    list.emptyView=empty
    var data=emptyList<Transfer>()
    val adapter=object:BaseAdapter() {
        override fun getCount()=data.size
        override fun getItem(i:Int)=data[i]
        override fun getItemId(i:Int)=i.toLong()
        override fun getView(i:Int,old:View?,parent:ViewGroup):View {
            val t=data[i]
            val active=Downloads.running(t)
            return row().apply {
                pad(16,7)
                put(column().apply {
                    action(Color.TRANSPARENT) {
                        if(active) Downloads.cancel(t)
                        else if(t.file!=null) readOffline(t) { queue(series) }
                        else Downloads.enqueue(context,t.series,eu.kanade.tachiyomi.source.model.SChapter.create().apply {
                            name=t.name;url=t.url
                        },destination=t.destination)
                    }
                    pad(4,9)
                    put(label(t.series.title,16,white,710))
                    put(label(t.name+" · "+ui(Downloads.status(context,t)),14,lime),gap=5)
                    put(label(if(active) "İptal et" else if(t.file!=null) "Oku" else "Yeniden dene",13,muted),gap=3)
                },0,wrap,1f)
                if(!active && t.file!=null) {
                    val translated=options.target in t.translations()
                    put(button(if(translated) "Aslı" else "Çevir") {
                        if(translated) readOffline(t,original=true) { queue(series) }
                        else startDownload(t.series,eu.kanade.tachiyomi.source.model.SChapter.create().apply {
                            name=t.name;url=t.url
                        })
                    },wrap,dp(48))
                }
                if(!active) put(tool(R.drawable.ic_close,"Kaldır") {
                    AlertDialog.Builder(this@queue).setTitle(t.name)
                        .setMessage(tr("Listeden kaldırılsın mı? Uygulamadaki yerel kopya silinir. Seçtiğin klasördeki CBZ korunur."))
                        .setPositiveButton(tr("Kaldır")) { _,_ -> Downloads.forget(context,t); queue(series) }
                        .setNegativeButton(tr("Vazgeç"),null).show()
                },dp(44),dp(44))
            }
        }
    }
    list.adapter=adapter
    scope.launch {
        do {
            data=Downloads.list(this@queue).filter { series==null || it.series.key==series.key }
            adapter.notifyDataSetChanged()
            delay(900)
        } while(isActive && data.any { Downloads.running(it) })
    }
}
