package com.kare

import android.app.AlertDialog
import android.graphics.Color
import android.text.TextUtils
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import java.util.Locale

internal fun MainActivity.header(title:String,onBack:()->Unit)=row().apply {
    pad(4,7)
    put(tool(R.drawable.ic_arrow_back,"Geri",onBack),dp(46),dp(46))
    put(label(title,22,white,780).apply { maxLines=1;ellipsize=TextUtils.TruncateAt.END },0,wrap,1f,4)
}

internal fun MainActivity.nav(selected:Int):LinearLayout=object:LinearLayout(this) {
    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
        val width=minOf(MeasureSpec.getSize(widthMeasureSpec),context.dp(520))
        super.onMeasure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),heightMeasureSpec)
    }
}.apply {
    tag="kare.dock"
    gravity=Gravity.CENTER
    background=round(if(Color.red(ink)>180) Color.WHITE else Color.rgb(44,46,50),48)
    elevation=dp(5).toFloat()
    clipToOutline=true
    isClickable=true
    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    pad(6,5)
    fun tab(icon:Int,title:String,n:Int,open:()->Unit) {
        val active=n==selected
        val tint=if(active) ink else if(Color.red(ink)>180) muted else Color.rgb(221,223,227)
        put(column().apply {
            gravity=Gravity.CENTER
            action(if(active) lime else Color.TRANSPARENT,32) { if(!active) open() }
            contentDescription=ui(title)
            isSelected=active
            put(ImageView(context).apply { setImageResource(icon); setColorFilter(tint) },dp(22),dp(22))
            val narrow=title=="Güncellemeler" && ui(title)==title && !largeScreen
            put(label(if(narrow) "Güncel" else title,11,tint,700).apply {
                isSingleLine=true
                ellipsize=TextUtils.TruncateAt.END
                gravity=Gravity.CENTER
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },full,gap=3)
        },0,full,1f)
    }
    tab(R.drawable.ic_collections_bookmark,"Kitaplık",1) { library(false) }
    tab(R.drawable.ic_sync,"Güncellemeler",4) { updates() }
    tab(R.drawable.ic_schedule,"Geçmiş",2) { library(true) }
    tab(R.drawable.ic_explore,"Göz at",3) { sources() }
    tab(R.drawable.ic_more_vert,"Daha çok",0) { more() }
}

internal fun MainActivity.searchToggle(input:EditText) {
    if(input.visibility!=View.VISIBLE) {
        input.visibility=View.VISIBLE
        input.requestFocus()
        input.post { getSystemService(InputMethodManager::class.java).showSoftInput(input,0) }
    } else {
        input.text.clear()
        input.visibility=View.GONE
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken,0)
    }
}

internal fun MainActivity.reopen(s:Series,direct:Boolean,previous:()->Unit) {
    val local=Downloads.downloaded(this,s)
    if(downloadedOnly || direct && local.any { it.url==s.chapter }) {
        val recent=local.firstOrNull { it.url==s.chapter }
        if(direct && recent!=null && recent.url !in shelf.finished(s)) { readOffline(recent,back=previous);return }
        if(downloadedOnly) { queue(s);return }
    }
    val file=plugins.installed().firstOrNull { it.nameWithoutExtension==s.pkg }
    if(file==null) {
        if(local.isNotEmpty()) { queue(s);return }
        AlertDialog.Builder(this).setTitle(s.sourceName)
            .setMessage(tr("Bu serinin eklentisi kurulu değil. Kaynaklar’dan tekrar ekleyebilirsin. Okuma konumun korunuyor."))
            .setPositiveButton(tr("Kaynaklar")) { _,_ -> sources() }.setNegativeButton(tr("Vazgeç"),null).show()
        return
    }
    fetch({
        plugins.sources(plugins.inspect(file)).firstOrNull { it.id==s.sourceId }
            ?: error("Bu kaynak artık eklentide bulunmuyor.")
    }) { src -> SeriesScreen(this,src,s.manga(),s,previous).load(direct) }
}

internal fun MainActivity.library(history:Boolean,query:String="",filter:Int=0,first:Int=0) {
    val offline=if(downloadedOnly) Downloads.list(this).filter { it.file!=null }.map { it.series.key }.toSet() else null
    val records=shelf.all().filter { (if(history) it.visited>0 else it.saved>0) && (offline==null || it.key in offline) }
    val container=column()
    show(container,::home)
    val input=field("Seri, yazar veya kaynak ara",query).apply {
        isSingleLine=true
        visibility=if(query.isEmpty()) View.GONE else View.VISIBLE
    }
    lateinit var grid:CoverGrid
    var order=filter
    fun reload()=library(history,input.text.toString(),order,grid.firstVisiblePosition)
    grid=CoverGrid(this,null) { s -> reopen(s,history,::reload) }
    val state=label("",15,muted).apply { gravity=Gravity.CENTER; pad(18) }
    val locale=Locale.forLanguageTag("tr")
    fun render() {
        val term=input.text.toString().trim().lowercase(locale)
        val category=categories().getOrNull(order-3)
        val members=category?.let { members(it) }
        val result=records.filter { s ->
            (members==null || s.key in members) &&
            (order!=2 || s.unread>0) && listOf(s.title,s.sourceName,s.creators).any { it.lowercase(locale).contains(term) }
        }
        grid.display(when {
            order==1 -> result.sortedBy { it.title.lowercase(locale) }
            history -> result.sortedByDescending { it.visited }
            else -> result.sortedByDescending { maxOf(it.saved,it.visited) }
        })
        state.text=tr(when {
            records.isEmpty() && downloadedOnly -> "İndirilen seri yok. Daha çok ekranında indirme filtresini kapatabilirsin."
            records.isNotEmpty() -> "Eşleşen seri bulunamadı."
            history -> "Okuduğun seriler ve son sayfan burada görünecek."
            else -> "Bir seri açıp “Kitaplığa ekle”ye dokun."
        })
        state.visibility=if(result.isEmpty()) View.VISIBLE else View.GONE
    }
    grid.onItemLongClickListener=AdapterView.OnItemLongClickListener { _,_,i,_ ->
        val s=grid.rows[i]
        AlertDialog.Builder(this).setTitle(s.title).setItems(arrayOf("Seri ayrıntıları","Okumaya devam et",
            if(history) "Geçmişten kaldır" else "Kitaplıktan çıkar","Kategoriler").map(::tr).toTypedArray()) { _,n ->
            if(n==3) chooseCategories(s,::reload) else if(n<2) reopen(s,n==1,::reload)
            else {
                if(history) shelf.removeHistory(s) else shelf.save(s,false)
                reload()
            }
        }.show()
        true
    }
    container.put(header(if(history) "Geçmiş" else "Kitaplık",::home).apply {
        put(tool(R.drawable.ic_search,"Ara") { searchToggle(input) },dp(44),dp(46))
        put(tool(R.drawable.ic_view_module_filled,"Izgara boyutu",grid::toggle),dp(44),dp(46))
        put(tool(R.drawable.ic_filter_list,"Sırala ve filtrele") {
            AlertDialog.Builder(this@library).setTitle(tr("Sırala ve filtrele"))
                .setSingleChoiceItems(arrayOf("En son","Ada göre","Okunmamış bölümü olanlar").map(::tr).toTypedArray(),order) { dialog,i ->
                    order=i;render();grid.setSelection(0);dialog.dismiss()
                }.show()
        },dp(44),dp(46))
    })
    container.put(row().apply { pad(14,0);put(input) })
    if(!history) {
        val names=categories()
        if(names.isNotEmpty()) container.put(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled=false
            addView(row().apply {
                pad(9,0)
                (listOf("Tümü")+names).forEachIndexed { i,name ->
                    put(button(name,order==i+2 && i>0 || i==0 && order<3) {
                        library(false,input.text.toString(),if(i==0) 0 else i+2)
                    }.apply { textSize=13f },wrap,dp(42),gap=5)
                }
            })
        })
    }
    input.doAfterTextChanged { render(); grid.setSelection(0) }
    container.put(state,gap=16)
    if(records.isEmpty()) container.put(row().apply { pad(18,0);put(button("Kaynaklara göz at",true) { sources() }) })
    container.put(grid,full,0,1f)
    dock(if(history) 2 else 1,grid)
    render()
    if(first>0) grid.setSelection(first.coerceAtMost(grid.count-1).coerceAtLeast(0))
}
