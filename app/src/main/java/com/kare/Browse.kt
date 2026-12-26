package com.kare

import android.app.AlertDialog
import android.content.Intent
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.ResolvableSource
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.*

internal fun MainActivity.browse(source:Source,pkg:String,query:String="",filters:FilterList?=null,latest:Boolean=false) {
    val series=linkedMapOf<String,SManga>()
    var page=1
    var more=true
    var position=0
    fun reset()=browse(source,pkg,query,filters,latest)
    fun display() {
        val body=column()
        show(body,::sources)
        lateinit var grid:CoverGrid
        fun details(m:SManga) {
            position=grid.firstVisiblePosition
            val item=Series.from(pkg,source,m)
            SeriesScreen(this,source,m,shelf.find(item.key)?.enrich(m) ?: item,::display).load()
        }
        grid=CoverGrid(this,source) { item -> series[item.url]?.let { details(it) } }
        val input=field("Manga ara veya bağlantı yapıştır",query).apply { isSingleLine=true }
        input.visibility=if(query.isEmpty()) View.GONE else View.VISIBLE
        fun search() {
            val text=input.text.toString().trim()
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken,0)
            if(source is ResolvableSource && text.startsWith("https://") && source.isResolvable(text)) {
                fetch({ source.resolve(text) }) { result -> if(result is ResolvableSource.Resource.Manga) details(result.manga) }
            } else browse(source,pkg,text,filters)
        }
        input.imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        input.setOnEditorActionListener { _,_,_ -> search();true }
        val tools=mutableListOf<Pair<String,()->Unit>>()
        if(source is HttpSource) tools.add("WebView" to { sourceWebView(source,{source.getHomeUrl()},::reset) })
        if(source is HttpSource) tools.add("Kaynak adresi · Custom base URL" to { baseUrl(source,::reset) })
        tools.add("Kullanıcı aracısı ve DNS" to { userAgent(::reset) })
        if(source is ConfigurableSource) tools.add("Eklenti ayarları" to {
            (application as KareApp).preferencesSource=source
            onPreferencesClosed=::reset
            startActivityForResult(Intent(this,ExtensionPreferences::class.java),5)
        })
        tools.add("Yenile" to ::reset)
        body.put(header(source.name,::sources).apply {
            put(tool(R.drawable.ic_search,"Ara") {
                if(input.visibility==View.VISIBLE && query.isNotEmpty()) browse(source,pkg)
                else searchToggle(input)
            },dp(44),dp(46))
            put(tool(R.drawable.ic_view_module_filled,"Izgara boyutu",grid::toggle),dp(44),dp(46))
            put(tool(R.drawable.ic_more_vert,"Kaynak seçenekleri") {
                AlertDialog.Builder(this@browse).setTitle(source.name).setItems(tools.map { tr(it.first) }.toTypedArray()) { _,i -> tools[i].second() }.show()
            },dp(44),dp(46))
        })
        body.put(row().apply { pad(14,0);put(input) })
        body.put(row().apply {
            pad(14,6)
            fun tab(name:String,active:Boolean,click:()->Unit) {
                put(label(name,14,if(active) ink else white,720).apply {
                    action(if(active) lime else panel,13,click)
                    gravity=Gravity.CENTER
                },0,dp(41),1f,if(childCount>0) 7 else 0)
            }
            tab("Popüler",query.isBlank() && !latest && filters==null) { browse(source,pkg) }
            if(source.supportsLatest) tab("Yeni",latest) { browse(source,pkg,latest=true) }
            tab("Filtreler",filters!=null) {
                fetch({source.getFilterList()}) { fresh ->
                    sourceFilters(fresh) { selected -> browse(source,pkg,input.text.toString().trim(),selected) }
                }
            }
        })
        body.put(grid,full,0,1f)
        val state=body.put(label("",15,muted).apply { gravity=Gravity.CENTER;pad(14);visibility=View.GONE })
        var busy=false
        var failed=false
        fun render() {
            grid.display(series.values.map { m ->
                val entry=Series.from(pkg,source,m)
                shelf.find(entry.key)?.enrich(m) ?: entry
            })
        }
        fun load() {
            if(!more || busy) return
            busy=true
            state.visibility=View.VISIBLE
            state.text=tr("Yükleniyor…")
            scope.launch {
                try {
                    val result=withContext(Dispatchers.IO) {
                        when {
                            latest -> source.getLatestUpdates(page)
                            filters!=null || query.isNotBlank() -> source.getSearchManga(page,query,filters ?: source.getFilterList())
                            else -> source.getPopularManga(page)
                        }
                    }
                    val old=series.size
                    result.mangas.forEach { series[it.url]=it }
                    more=result.hasNextPage && series.size>old
                    page++
                    render()
                    state.text=tr("Sonuç yok")
                    state.visibility=if(series.isEmpty()) View.VISIBLE else View.GONE
                    failed=false
                } catch(e:CancellationException) { throw e }
                  catch(e:Exception) { failed=true;toast(e.message?.let(::tr)?.take(240) ?: "Kaynak açılamadı.") }
                  catch(_:LinkageError) { failed=true;toast("Eklenti bu sürümle uyumlu değil.") }
                finally {
                    busy=false
                    if(failed) state.text=tr("Yüklenemedi · Tekrar dene")
                }
            }
        }
        state.setOnClickListener { if(failed) load() }
        grid.setOnScrollListener(object:AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view:AbsListView,state:Int) {}
            override fun onScroll(view:AbsListView,start:Int,count:Int,total:Int) {
                if(!failed && total>0 && start+count>=total-3) load()
            }
        })
        if(series.isEmpty()) load() else { render();grid.setSelection(position) }
    }
    display()
}
