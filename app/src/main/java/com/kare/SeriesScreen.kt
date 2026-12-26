package com.kare

import android.app.AlertDialog
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.*
import android.widget.*
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

internal class SeriesScreen(
    private val a:MainActivity, private val source:Source,private val original:SManga,
    private var item:Series, private val back:()->Unit
) {
    private var chapters=listOf<SChapter>()
    private var onlyUnread=false
    private var reverse=false
    private var expanded=false
    private var first=0
    private var offset=0
    private var loading:Job?=null
    private val shelf get()=a.shelf
    private val date=SimpleDateFormat("d MMM yyyy",Locale.forLanguageTag("tr"))
    private val status=listOf("","Devam ediyor","Tamamlandı","Lisanslı","Yayını bitti",
        "İptal edildi","Ara verildi","Bırakıldı","Yakında")

    fun load(direct:Boolean=false,request:String?=null) {
        display("Seri bilgileri yükleniyor…")
        a.scope.launch {
            var missing=false
            try {
                val data=withContext(Dispatchers.IO) {
                    try {
                        val update=source.getMangaUpdate(original,emptyList(),true,true)
                        val info=update.manga()
                        info to update.chapters()
                    } catch(e:CancellationException) { throw e }
                      catch(_:Exception) {
                        missing=true
                        original to source.getMangaUpdate(original,emptyList(),false,true).chapters()
                    }
                }
                item=item.enrich(data.first)
                chapters=data.second.distinctBy { it.url }
                item=withContext(Dispatchers.IO) {
                    if(item.saved>0) Releases(a).record(item,chapters)
                    shelf.sync(item,chapters)
                }
                display()
                if(missing) a.toast("Seri ayrıntıları alınamadı. Bölümler yüklendi.")
                if(request!=null) {
                    val target=chapters.indexOfFirst { it.url==request }
                    if(target>=0) open(target) else a.toast("Bölüm artık listede yok.")
                } else if(direct) resume()
            } catch(e:CancellationException) { throw e }
              catch(e:Exception) { display(e.message?.let(::tr)?.take(240) ?: "Bölümler alınamadı.",true) }
              catch(_:LinkageError) { display("Eklenti bu sürümle uyumlu değil.",true) }
        }
    }

    private fun target()=nextChapter(chapters,item.chapter,shelf.finished(item))
    private fun resume() {
        val pos=target() ?: chapters.indices.reversed().firstOrNull { !chapters[it].locked() }
        if(pos==null) a.toast("Okunabilir bölüm yok.")
        else {
            if(target()==null && !a.privateReading) item=shelf.mark(item,listOf(chapters[pos].url),false)
            open(pos)
        }
    }

    private fun open(pos:Int) {
        if(loading?.isActive==true) return
        val chapter=chapters[pos]
        fun neighbor(step:Int):(() -> Unit)? {
            var i=pos+step
            while(i in chapters.indices) {
                val ch=chapters[i]
                if(!ch.locked() && (!a.downloadedOnly || Downloads.get(a,item,ch.url)?.file!=null)) {
                    val target=i
                    return { open(target) }
                }
                i+=step
            }
            return null
        }
        val local=Downloads.get(a,item,chapter.url)
        if(local?.file!=null) {
            a.readOffline(local,previous=neighbor(1),next=neighbor(-1)) { item=shelf.find(item.key) ?: item; display() }
            return
        }
        if(chapter.locked()) { a.toast("Bu bölüm kaynakta kilitli.");return }
        loading=a.fetch({source.getPageList(chapter)}) { pages ->
            val book=Book(item.title,pages.size,item.key+"/"+chapter.url,chapter.name,
                previous=neighbor(1),next=neighbor(-1),seriesKey=item.key,
                onRead={ index,count ->
                    if(item.visited==0L) Covers.remember(a,item)
                    item=shelf.progress(item,chapter,index,count)
                }
            ) { i -> source.pageResponse(pages[i]).use { decode(it.body.byteStream()) } }
            a.openReader(book,{display()})
        }
    }

    private fun download(chapter:SChapter) {
        a.downloadChapter(source,chapter) { file ->
            a.pendingChapter=file
            val title=(item.title+" - "+chapter.name).replace('/','-').take(100)
            a.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/vnd.comicbook+zip")
                .putExtra(Intent.EXTRA_TITLE,"$title.cbz"),4)
        }
    }

    private fun display(message:String?=null,failed:Boolean=false):Unit = with(a) {
        val root=column()
        show(root,back)
        val list=ListView(a).apply {
            divider=null
            dividerHeight=0
            isVerticalScrollBarEnabled=false
        }
        root.put(list,full,0,1f)
        val head=column()
        val top=FrameLayout(a)
        val backdrop=ImageView(a).apply { scaleType=ImageView.ScaleType.CENTER_CROP; alpha=.28f }
        top.addView(backdrop,full,full)
        top.addView(View(a).apply {
            background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(125,Color.red(ink),Color.green(ink),Color.blue(ink)),ink))
        },full,full)
        val info=column()
        info.put(row().apply {
            pad(6,4)
            put(tool(R.drawable.ic_arrow_back,"Geri",back),dp(46),dp(46))
            put(label(item.sourceName,15,white,700).apply { isSingleLine=true; ellipsize=TextUtils.TruncateAt.END },0,wrap,1f,5)
            put(tool(R.drawable.ic_autorenew,"Seriyi yenile") { load() },dp(46),dp(46))
        })
        info.put(row().apply {
            pad(16,12)
            val cover=put(ImageView(a).apply {
                background=round(Covers.color(item),10);clipToOutline=true
                scaleType=ImageView.ScaleType.CENTER_CROP
            },dp(110),dp(162))
            Covers.bind(a,cover,item,source) { backdrop.setImageBitmap(it) }
            put(column().apply {
                put(label(item.title,23,white,820))
                if(item.creators.isNotBlank()) put(label(item.creators,15,white,620),gap=9)
                val meta=listOfNotNull(status.getOrNull(item.status)?.ifBlank { null }?.let(::tr),item.score?.let { "★ $it/100" })
                if(meta.isNotEmpty()) put(label(meta.joinToString("  ·  "),14,lime,650),gap=8)
            },0,wrap,1f,16)
        })
        top.addView(info,full,wrap)
        head.put(top)
        val content=head.put(column().apply { pad(16,0) })
        val saved=item.saved>0L
        fun toggle() {
            item=shelf.save(item,!saved)
            if(!saved) {
                Covers.remember(a,item)
                Releases(a).record(item,chapters)
            } else Releases(a).remove(item)
            display(message,failed)
        }
        content.put(row().apply {
            put(button(if(saved) "Kitaplıkta" else "Kitaplığa ekle") {
                if(saved) AlertDialog.Builder(a).setMessage(tr("Kitaplıktan çıkarılsın mı? Okuma konumun korunur."))
                    .setPositiveButton(tr("Çıkar")) { _,_ -> toggle() }.setNegativeButton(tr("Vazgeç"),null).show()
                else toggle()
            }.apply {
                isEnabled=message==null || failed
                setCompoundDrawablesRelativeWithIntrinsicBounds(if(saved) R.drawable.ic_favorite_filled else R.drawable.ic_favorite,0,0,0)
                compoundDrawablesRelative.first()?.setTint(if(saved) lime else white)
                compoundDrawablePadding=dp(6)
            },0,dp(48),1f)
            if(source is HttpSource) put(button("WebView") {
                sourceWebView(source,{ runCatching { source.getMangaUrl(original) }.getOrElse {source.getHomeUrl()} }) { load() }
            },wrap,dp(48),gap=10)
        },gap=6)
        item.description?.trim()?.takeIf { it.isNotEmpty() }?.let { description ->
            val summary=content.put(label(description,15,white).apply {
                setLineSpacing(dp(3).toFloat(),1f)
                maxLines=if(expanded) Int.MAX_VALUE else 4
                ellipsize=TextUtils.TruncateAt.END
            },gap=18)
            if(description.length>135 || description.count { it=='\n' }>=4) {
                val more=content.put(label(tr(if(expanded) "Daha az" else "Devamını göster"),14,lime,680).apply {
                    gravity=Gravity.CENTER_VERTICAL
                },height=dp(39))
                more.setOnClickListener {
                    expanded=!expanded
                    summary.maxLines=if(expanded) Int.MAX_VALUE else 4
                    more.text=tr(if(expanded) "Daha az" else "Devamını göster")
                }
                summary.setOnClickListener { more.performClick() }
            } else summary.maxLines=Int.MAX_VALUE
        }
        if(item.genres.isNotEmpty()) content.put(HorizontalScrollView(a).apply {
            isHorizontalScrollBarEnabled=false
            addView(row().apply {
                item.genres.take(32).forEach { genre ->
                    put(label(genre,13,white,630).apply { pad(11,7);action(panel,9) { a.genre(source,item.pkg,genre) } },wrap,gap=if(childCount>0) 6 else 0)
                }
            })
        },gap=12)
        if(message!=null) {
            content.put(label(message,15,muted),gap=22)
            if(failed) content.put(button("Tekrar dene") { load() },gap=12)
        }
        val read=shelf.finished(item)
        fun resetList() { first=0;offset=0;display() }
        if(message==null) content.put(row().apply {
            put(label(if(onlyUnread) "${item.unread} "+tr("Okunmamış") else "${chapters.size} "+tr("bölüm"),18,white,780),0,wrap,1f)
            put(tool(R.drawable.ic_filter_list,"Okunmamışları filtrele") {
                onlyUnread=!onlyUnread; resetList()
            }.apply { if(onlyUnread) setColorFilter(lime) },dp(44),dp(46))
            put(tool(if(reverse) R.drawable.ic_arrow_upward else R.drawable.ic_arrow_downward,"Bölüm sırasını değiştir") {
                reverse=!reverse;resetList()
            },dp(44),dp(46))
        },gap=15)
        list.addHeaderView(head,null,false)
        val indices=if(message!=null) emptyList() else chapters.indices.filter { !onlyUnread || chapters[it].url !in read }
            .let { if(reverse) it.reversed() else it }
        fun position() {
            first=list.firstVisiblePosition
            offset=list.getChildAt(0)?.top ?: 0
        }
        list.adapter=object:BaseAdapter() {
            override fun getCount()=indices.size
            override fun getItem(i:Int)=chapters[indices[i]]
            override fun getItemId(i:Int)=indices[i].toLong()
            override fun getView(i:Int,old:View?,parent:ViewGroup):View {
                val index=indices[i]
                val ch=getItem(i)
                val seen=ch.url in read
                val here=ch.url==item.chapter
                val tags=listOfNotNull(if(ch.locked()) tr("Kilitli") else if(seen) tr("Okundu") else if(here) tr("Sayfa")+" ${item.page+1}" else null,
                    if(ch.date_upload>0) a.dateLabel(ch.date_upload) else null,ch.scanlators.joinToString().ifBlank { null })
                return row().apply {
                    pad(12,4)
                    put(column().apply {
                        action(if(here) panel else Color.TRANSPARENT,12) { position();open(index) }
                        pad(9,12)
                        put(label(ch.name,16,when { here -> lime; seen || ch.locked() -> muted;else -> white },700))
                        if(tags.isNotEmpty()) put(label(tags.joinToString(" · "),13,muted),gap=4)
                        setOnLongClickListener {
                            val options=arrayOf(if(seen) "Okunmadı olarak işaretle" else "Okundu olarak işaretle",
                                "Bu ve önceki bölümleri okundu işaretle")
                            AlertDialog.Builder(a).setTitle(ch.name).setItems(options.map { tr(it) }.toTypedArray()) { _,which ->
                                position()
                                val urls=if(which==0) listOf(ch.url) else chapters.drop(index).map { it.url }
                                item=shelf.mark(item,urls,which==1 || !seen)
                                display()
                            }.show()
                            true
                        }
                    },0,wrap,1f)
                    if(!ch.locked()) {
                        val transfer=Downloads.get(a,item,ch.url)
                        put(tool(if(transfer?.file!=null) R.drawable.ic_check else R.drawable.ic_download,tr("İndir")+" · "+ch.name) {
                            if(transfer!=null) queue() else {
                                a.startDownload(item,ch,source)
                            }
                        }.apply {
                            setColorFilter(if(transfer?.file!=null) lime else muted)
                            setOnLongClickListener { download(ch); true }
                        },dp(48),dp(48))
                    }
                }
            }
        }
        if(message==null && (first>0 || offset!=0)) list.setSelectionFromTop(first.coerceAtMost(indices.size),offset)
        if(message==null && chapters.any { !it.locked() }) {
            val pos=target()
            val label=when {
                pos==null -> "Baştan oku"
                chapters[pos].url==item.chapter -> tr("Devam et")+"  ·  "+tr("s.")+" ${item.page+1}"
                item.chapter==null && read.isEmpty() -> "Başla"
                else -> "Sıradaki bölüm"
            }
            root.put(row().apply {
                pad(16,10)
                put(this@with.label((pos?.let { chapters[it] } ?: chapters.last { !it.locked() }).name,14,white,650).apply {
                    maxLines=2;ellipsize=TextUtils.TruncateAt.END
                },0,wrap,1f)
                put(button(label,true) { position();resume() }.apply {
                    setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_play_arrow_filled,0,0,0)
                    compoundDrawablesRelative.first()?.setTint(ink)
                    compoundDrawablePadding=dp(4)
                },wrap,dp(50),gap=10)
            })
        }
    }
}
