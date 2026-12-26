package com.kare

import android.view.*
import android.widget.*
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.*
import eu.kanade.tachiyomi.source.model.Filter
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal fun activateGenre(filters:FilterList,genre:String):Boolean {
    fun find(items:List<*>):Boolean {
        for(f in items) when(f) {
            is Filter.Group<*> -> if(find(f.state)) return true
            is Filter.Select<*> -> {
                val pos=f.values.indexOfFirst { it.toString().equals(genre,true) }
                if(pos>=0) { f.state=pos;return true }
            }
            is Filter.CheckBox -> if(f.name.equals(genre,true)) { f.state=true;return true }
            is Filter.TriState -> if(f.name.equals(genre,true)) { f.state=Filter.TriState.STATE_INCLUDE;return true }
        }
        return false
    }
    return find(filters)
}
internal fun MainActivity.genre(source:Source,pkg:String,name:String) {
    fetch({ source.getFilterList() }) { filters ->
        if(activateGenre(filters,name)) browse(source,pkg,filters=filters)
        else {
            toast("Bu kaynak tür filtresi sunmuyor. Adla aranıyor.")
            browse(source,pkg,name)
        }
    }
}

internal fun MainActivity.globalSearch(q:String="") {
    val b=screen("Genel arama",::sources)
    val box=field("Tüm kurulu kaynaklarda ara",q).apply { isSingleLine=true }
    fun search() {
        val query=box.text.toString().trim()
        if(query.isNotBlank()) globalSearch(query)
    }
    b.put(row().apply {
        put(box,0,dp(52),1f)
        put(button("Ara",true,::search),wrap,dp(52),gap=8)
    },gap=16)
    box.setOnEditorActionListener { _,_,_->search();true }
    if(q.isBlank()) {
        b.put(label("Arama metni kurulu eklentilerin kaynaklarına gönderilir.",14,muted),gap=14)
        box.requestFocus()
        return
    }
    val state=b.put(label("Kaynaklar kontrol ediliyor…",14,muted),gap=16)
    val files=plugins.installed().sortedByDescending { optionsStore.getBoolean("pin."+it.name,false) }
    val slots=Semaphore(3)
    scope.launch {
        var completed=0;var failed=0;var total=0
        fun status() { state.text="$completed / ${files.size} "+tr("eklenti")+"  ·  $total "+tr("sonuç")+"  ·  $failed "+tr("hata") }
        status()
        val list=b.put(LinearLayout(this@globalSearch).apply { orientation=LinearLayout.VERTICAL })
        files.map { file -> launch {
            slots.withPermit {
                val pkg=file.nameWithoutExtension
                val sources=try { withContext(Dispatchers.IO) { plugins.sources(plugins.inspect(file)) } }
                    catch(e:CancellationException) { throw e }
                    catch(_:Exception) { failed++;emptyList() }
                    catch(_:LinkageError) { failed++;emptyList() }
                for(src in sources) {
                    ensureActive()
                    try {
                        val page=withTimeoutOrNull(35000L) { withContext(Dispatchers.IO) {
                            src.getSearchManga(1,q,src.getFilterList())
                        } }
                        if(page==null) { failed++;continue }
                        val items=page.mangas.distinctBy { it.url }
                        if(items.isEmpty()) continue
                        total+=items.size
                        globalResult(list,src,pkg,q,items)
                    } catch(e:CancellationException) { throw e }
                      catch(_:Exception) { failed++ }
                      catch(_:LinkageError) { failed++ }
                    status()
                }
                completed++;status()
            }
        } }.joinAll()
    }
}

internal fun MainActivity.globalResult(list:LinearLayout,src:Source,pkg:String,q:String,items:List<SManga>) {
    option(list,R.drawable.ic_search,src.name,"${items.size} "+tr("sonuç")+" · "+tr("Tümünü gör")) { browse(src,pkg,q) }
    val covers=row()
    val width=dp(if(largeScreen) 162 else 128)
    for(m in items.take(8)) {
        val entry=Series.from(pkg,src,m)
        val series=shelf.find(entry.key)?.enrich(m) ?: entry
        covers.put(CoverCard(this@globalResult).apply {
            bind(series,src,true)
            contentDescription=series.title
            isFocusable=true
            setOnClickListener {
                SeriesScreen(this@globalResult,src,m,series) { globalSearch(q) }.load()
            }
        },width,wrap,gap=if(covers.childCount==0) 0 else 9)
    }
    list.put(HorizontalScrollView(this@globalResult).apply {
        isHorizontalScrollBarEnabled=false
        addView(covers)
    },gap=5)
}
