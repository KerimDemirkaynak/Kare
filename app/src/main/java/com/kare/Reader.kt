package com.kare

import android.app.AlertDialog
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.*
import android.view.*
import android.widget.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.mlkit.common.MlKitException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class Reader(private val a: MainActivity, private val book: Book, private val demo: Boolean) {
    private val prefs=a.getSharedPreferences("reader",Context.MODE_PRIVATE)
    private val id=digest(book.key)
    private var options=a.options
    private val modeKey=book.seriesKey ?: book.key
    private val firstMode=a.seriesReadingMode(modeKey,options.lang,book.key)
    private val root=FrameLayout(a)
    private val sheet=ReaderSheet(root)
    private val strip=Strip(a,book.count,firstMode)
    private val top=a.row()
    private val bottom=a.column()
    private val indicator=a.label("",12,white,650).apply {
        background=a.round(panel,14)
        pad(10,5)
    }
    private val status=a.label("",14,white).apply {
        background=a.round(panel,15)
        gravity=Gravity.CENTER
        pad(14,9)
    }
    private val slider=SeekBar(a)
    private val number=a.label("",14,white,650)
    private val subtitle=a.label("",13,muted)
    private val modeButton=a.tool(firstMode.icon,"Okuma modu") { modes() }
    private val rotateButton=a.tool(R.drawable.ic_mobile_rotate,"Ekran yönü") { orientation() }
    private val cropButton=a.tool(R.drawable.ic_crop,"Kenarları kırp") { crop() }
    private val toggle:Button=a.button("Aslı") {
        original=!original
        strip.invalidate()
        refresh()
    }
    private val translate=a.button("Çevir",true) { translatePage() }
    private val pages=Array(book.count) { PageView(it) }
    private val setter=Typesetter(a,options.target)
    private val processing=Mutex()
    private val loading=Mutex()
    private var current=0
    private var showing=true
    private var tracking=false
    private var cropped=prefs.getBoolean("crop",false)
    private var showCount=prefs.getBoolean("counter",true)
    private var editing=prefs.getBoolean("editing",false)
    private var original=false
    private var auto=if(book.pretranslated) false else if(options.provider==0 && options.paddle.isBlank()) prefs.getBoolean("auto",false) else a.apiAuto
    private var rtl=options.lang !in listOf("ko","zh")
    private var orientationIndex=prefs.getInt("orientation",0)
    private val orientations=listOf(
        Triple("Sistem ayarı",R.drawable.ic_mobile_rotate,ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED),
        Triple("Dikey",R.drawable.ic_mobile_lock_portrait,ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT),
        Triple("Yatay",R.drawable.ic_mobile_lock_landscape,ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
    )
    private val bars=WindowCompat.getInsetsController(a.window,a.window.decorView)
    private val hide=Runnable { if(!sheet.open && !tracking) controls(false) }

    fun start(previous:()->Unit) = with(a) {
        val resume=(book.initialPage ?: prefs.getInt("page.$id",0)).coerceIn(pages.indices)
        fun leave() {
            root.removeCallbacks(hide)
            bars.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            previous()
        }
        root.setBackgroundColor(Color.BLACK)
        root.addView(strip,full,full)
        root.isFocusableInTouchMode=true
        root.setOnKeyListener { _,key,e ->
            val step=when(key) {
                KeyEvent.KEYCODE_DPAD_LEFT -> -1
                KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_PAGE_DOWN -> if(strip.mode==ReadingMode.RTL) -1 else 1
                KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_PAGE_UP -> if(strip.mode==ReadingMode.RTL) 1 else -1
                KeyEvent.KEYCODE_VOLUME_DOWN,KeyEvent.KEYCODE_VOLUME_UP -> if(!optionsStore.getBoolean("volume",false)) return@setOnKeyListener false
                    else (if(key==KeyEvent.KEYCODE_VOLUME_DOWN) 1 else -1)*(if(strip.mode==ReadingMode.RTL) -1 else 1)
                KeyEvent.KEYCODE_DPAD_CENTER -> 0
                else -> return@setOnKeyListener false
            }
            if(e.action==KeyEvent.ACTION_DOWN) { if(step==0) controls(!showing) else strip.step(step) }
            true
        }
        val tint=panel
        top.apply {
            setBackgroundColor(tint)
            isClickable=true
            pad(5,6)
            put(tool(R.drawable.ic_arrow_back,"Geri") { leave() },dp(48),dp(48))
            put(column().apply {
                put(label(book.title,18,white,730).apply {
                    isSingleLine=true
                    ellipsize=android.text.TextUtils.TruncateAt.END
                })
                put(subtitle.apply { isSingleLine=true; ellipsize=android.text.TextUtils.TruncateAt.END },gap=3)
                setOnClickListener { jump() }
            },0,wrap,1f,6)
            put(tool(R.drawable.ic_download,"Kaydet") { savePage() },dp(46),dp(48))
            put(tool(R.drawable.ic_more_vert,"Sayfa işlemleri") { actions() },dp(46),dp(48))
        }
        root.addView(top,FrameLayout.LayoutParams(full,wrap,Gravity.TOP))
        slider.apply {
            max=book.count-1
            isEnabled=book.count>1
            contentDescription=tr("Sayfaya git")
            progressTintList=ColorStateList.valueOf(lime)
            thumbTintList=ColorStateList.valueOf(lime)
            progressBackgroundTintList=ColorStateList.valueOf(0xff595d62.toInt())
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(view:SeekBar,value:Int,user:Boolean) {
                    if(user) {
                        number.text="${value+1} / ${book.count}"
                        if(!tracking) strip.go(value)
                    }
                }
                override fun onStartTrackingTouch(view:SeekBar) { tracking=true }
                override fun onStopTrackingTouch(view:SeekBar) { tracking=false; strip.go(view.progress) }
            })
        }
        bottom.apply {
            setBackgroundColor(tint)
            isClickable=true
            pad(8,5)
            put(row().apply {
                val remote=book.chapter!=null
                val left=if(remote) R.drawable.ic_skip_previous else R.drawable.ic_keyboard_arrow_left
                val right=if(remote) R.drawable.ic_skip_next else R.drawable.ic_keyboard_arrow_right
                put(tool(left,"Önceki") { navigate(-1) },dp(42),dp(44))
                put(slider,0,dp(44),1f)
                put(number.apply { gravity=Gravity.CENTER; setOnClickListener { jump() } },wrap,dp(44))
                put(tool(right,"Sonraki") { navigate(1) },dp(42),dp(44))
            })
            put(row().apply {
                put(modeButton,0,dp(52),1f)
                put(rotateButton,0,dp(52),1f)
                put(cropButton,0,dp(52),1f)
                put(tool(R.drawable.ic_settings,"Okuyucu ayarları") { this@Reader.settings() },0,dp(52),1f)
                put(toggle,wrap,dp(41),gap=4)
                put(translate,wrap,dp(41),gap=5)
            })
        }
        root.addView(bottom,FrameLayout.LayoutParams(full,wrap,Gravity.BOTTOM))
        root.addView(indicator,FrameLayout.LayoutParams(wrap,wrap,Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM)
            .apply { bottomMargin=dp(10) })
        root.addView(status,FrameLayout.LayoutParams(wrap,wrap,Gravity.CENTER_HORIZONTAL or Gravity.TOP)
            .apply { marginStart=dp(12); marginEnd=dp(12) })
        status.setOnClickListener {
            if(strip.selecting) selectMode(false)
            else if(pages[current].error!=null) {
                if(pages[current].raw==null) reload() else actions()
            }
        }
        strip.image={ i -> pages[i].let { if(original) it.raw else it.baked ?: it.raw } }
        strip.onVisible=::visible
        strip.onMove={ if(showing) controls(false) }
        strip.onTap={ controls(!showing) }
        strip.onEdge={ direction ->
            if(direction>0) book.next?.invoke() ?: toast("Son sayfa")
            else book.previous?.invoke() ?: toast("İlk sayfa")
        }
        strip.onHold=hold@{ i,x,y ->
            if(!editing) return@hold
            val page=pages[i]
            val pos=page.bubbles?.indexOfLast { it.area.contains(x,y) } ?: -1
            if(pos>=0) page.edit(page.bubbles!![pos],pos)
            else { controls(true); actions() }
        }
        strip.onRegion={ i,r ->
            val page=pages[i]
            val src=page.raw
            if(src!=null && !page.busy) {
                selectMode(false)
                fetch({ Detector(src).manual(r) }) { page.edit(it,-1) }
            }
        }
        show(root) {
            when {
                sheet.open -> sheet.dismiss()
                strip.selecting -> selectMode(false)
                strip.zoom>1f -> strip.resetZoom()
                else -> leave()
            }
        }
        bars.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        root.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v:View) {}
            override fun onViewDetachedFromWindow(v:View) { v.removeCallbacks(hide) }
        })
        requestedOrientation=orientations[orientationIndex].third
        root.requestFocus()
        strip.go(resume)
        controls(true)
        root.postDelayed(hide,3200)
        if(!demo && !book.pretranslated && !prefs.getBoolean("firstChoice",false)) {
            root.removeCallbacks(hide)
            firstChoice(auto,options) { automatic,choice ->
                options=options.copy(ocr=choice)
                a.options=options
                a.getSharedPreferences("kare",0).edit().putInt("ocr",choice).apply()
                prefs.edit().putBoolean("firstChoice",true).apply()
                if(auto!=automatic) setAutomatic(automatic)
                controls(true)
                root.postDelayed(hide,6000)
            }
        }
    }

    private fun navigate(step:Int) {
        val direction=if(strip.mode==ReadingMode.RTL) -step else step
        if(book.chapter!=null) strip.onEdge(direction) else strip.step(direction)
    }

    private fun controls(show:Boolean) {
        root.removeCallbacks(hide)
        showing=show
        top.visibility=if(show) View.VISIBLE else View.GONE
        bottom.visibility=top.visibility
        if(show) bars.show(WindowInsetsCompat.Type.systemBars()) else bars.hide(WindowInsetsCompat.Type.systemBars())
        refresh()
    }

    private fun modes() {
        sheet.show("Okuma modu") {
            option(R.drawable.ic_settings,"Varsayılan",a.defaultReadingMode(options.lang).title) {
                prefs.edit().putString("mode."+digest(modeKey),"default").apply()
                strip.changeMode(a.defaultReadingMode(options.lang))
                controls(true)
            }
            ReadingMode.entries.forEach { mode ->
                val hint=when(mode) {
                    ReadingMode.WEBTOON -> "Boşluksuz, kesintisiz kaydırma"
                    ReadingMode.GAPS -> "Sayfalar arasında boşluk bırakır"
                    else -> null
                }
                option(mode.icon,mode.title,hint,strip.mode==mode) {
                    prefs.edit().putString("mode."+digest(modeKey),mode.name).apply()
                    strip.changeMode(mode)
                    controls(true)
                }
            }
        }
    }

    private fun orientation() {
        sheet.show("Ekran yönü") {
            orientations.forEachIndexed { i,(name,icon,request) ->
                option(icon,name,checked=i==orientationIndex) {
                    orientationIndex=i
                    prefs.edit().putInt("orientation",i).apply()
                    a.requestedOrientation=request
                    refresh()
                }
            }
        }
    }

    private fun crop() {
        cropped=!cropped
        prefs.edit().putBoolean("crop",cropped).apply()
        pages.forEach { it.applyBounds() }
        refresh()
        a.toast(if(cropped) "Kenar boşlukları kırpılıyor" else "Tam sayfa gösteriliyor")
    }

    private fun defaults() {
        sheet.show("Varsayılan okuma modu") {
            val selected=a.optionsStore.getInt("mode",-1)
            fun applyDefault(value:Int) {
                a.optionsStore.edit().putInt("mode",value).apply()
                prefs.edit().putString("mode."+digest(modeKey),"default").apply()
                strip.changeMode(a.defaultReadingMode(options.lang))
                controls(true)
            }
            option(R.drawable.ic_settings,"Dile göre",checked=selected<0) { applyDefault(-1) }
            ReadingMode.entries.forEachIndexed { n,m ->
                option(m.icon,m.title,checked=n==selected) { applyDefault(n) }
            }
        }
    }

    private fun settings() {
        sheet.show("Okuyucu ayarları") {
            option(strip.mode.icon,"Okuma modu",strip.mode.title) { modes() }
            option(R.drawable.ic_settings,"Varsayılan okuma modu",a.defaultReadingMode(options.lang).title) { defaults() }
            option(orientations[orientationIndex].second,"Ekran yönü",orientations[orientationIndex].first) { orientation() }
            option(R.drawable.ic_crop,"Kenar boşluklarını kırp",checked=cropped) { crop() }
            option(R.drawable.ic_image,"Sayfa numarasını göster",checked=showCount) {
                showCount=!showCount
                prefs.edit().putBoolean("counter",showCount).apply()
                refresh()
            }
            option(R.drawable.ic_edit,"Balon düzenleme","Uzun basma ve elle alan seçimi",editing) {
                editing=!editing
                prefs.edit().putBoolean("editing",editing).apply()
                a.toast(if(editing) "Düzenleme açık" else "Düzenleme kapalı")
            }
            option(R.drawable.ic_autorenew,"Otomatik çeviri",tr("Görünen sayfalar")+" · "+engines[options.provider],auto) {
                if(auto || options.provider==0 && options.paddle.isBlank()) setAutomatic(!auto)
                else AlertDialog.Builder(a).setTitle(tr("Otomatik çeviri açılsın mı?"))
                    .setMessage(if(options.paddle.isNotBlank()) tr("Otomatik çeviri, sayfa görsellerini seçtiğin PaddleOCR sunucusuna gönderir. Çeviri hizmetinin ücreti olabilir.") else engines[options.provider]+" · "+tr("Bu oturumda okuduğun sayfaların metni seçilen hizmete gönderilir. Her sayfa ücret oluşturabilir."))
                    .setPositiveButton(tr("Aç")) { _,_ -> setAutomatic(true) }
                    .setNegativeButton(tr("Vazgeç"),null).show()
            }
            option(if(rtl) R.drawable.ic_reader_right_to_left else R.drawable.ic_reader_left_to_right,
                "Balon sırası",if(rtl) "Sağdan sola" else "Soldan sağa") {
                rtl=!rtl
                a.toast(if(rtl) "Sağdan sola" else "Soldan sağa")
            }
        }
    }

    private fun setAutomatic(enabled:Boolean) {
        auto=enabled
        if(options.provider==0 && options.paddle.isBlank()) prefs.edit().putBoolean("auto",enabled).apply() else a.apiAuto=enabled
        if(enabled) original=false
        else pages.forEach { it.stopAutomatic() }
        visible(current,lastVisible)
        strip.invalidate()
        a.toast(if(enabled) "Otomatik çeviri açık" else "Otomatik çeviri kapalı")
    }

    private fun actions() {
        sheet.show("Sayfa ${current+1}") {
            if(editing) option(R.drawable.ic_edit,"Alan seç","Yazının çevresini çizerek düzenle") { selectMode(true) }
            if(editing) option(R.drawable.ic_visibility,"Balonları düzenle","Balona uzun basarak da açabilirsin") {
                val page=pages[current]
                val list=page.bubbles.orEmpty()
                if(list.isEmpty()) selectMode(true)
                else AlertDialog.Builder(a).setItems(list.map { it.translation.ifBlank { it.original } }.toTypedArray()) { _,j ->
                    page.edit(list[j],j)
                }.show()
            }
            option(R.drawable.ic_download,"Özgün sayfayı kaydet",a.format.label) { savePage(false) }
            if(pages[current].baked!=null) option(R.drawable.ic_download,"Çevrilmiş sayfayı kaydet",a.format.label) { savePage(true) }
            option(R.drawable.ic_image,"Sayfaya git") { jump() }
            option(R.drawable.ic_autorenew,"Yeniden yükle") { reload() }
        }
    }

    private fun savePage(translated:Boolean?=null) {
        val page=pages[current]
        if(translated==null && page.baked!=null) {
            AlertDialog.Builder(a).setTitle(tr("Sayfayı kaydet")).setItems(arrayOf(tr("Özgün sayfa"),tr("Çevrilmiş sayfa"))) { _,i -> savePage(i==1) }.show()
            return
        }
        val image=if(translated==true) page.baked else page.raw
        if(image!=null) a.save(image,current) else a.toast("Sayfa hâlâ yükleniyor.")
    }

    private fun reload() = pages[current].run { unload(); load() }

    private fun translatePage() {
        val p=pages[current]
        if(p.busy || p.raw==null) return
        if(p.bubbles!=null) {
            AlertDialog.Builder(a).setMessage(tr("Bu sayfadaki düzenlemeler silinip yeniden çevrilsin mi?"))
                .setPositiveButton(tr("Çevir")) { _,_ -> p.process() }.setNegativeButton(tr("Vazgeç"),null).show()
        } else p.process()
    }

    private fun jump() {
        val field=a.field("Sayfa numarası").apply { inputType=android.text.InputType.TYPE_CLASS_NUMBER }
        AlertDialog.Builder(a).setTitle(tr("Sayfaya git")).setView(field).setPositiveButton(tr("Git")) { _,_ ->
            strip.go((field.text.toString().toIntOrNull() ?: 1).coerceIn(1,book.count)-1)
        }.show()
    }

    private fun selectMode(enabled:Boolean) {
        strip.selecting=enabled
        controls(!enabled)
    }

    private var recorded=-1
    private fun record(index:Int) {
        if(a.privateReading || index!=current || index==recorded || pages[index].raw==null) return
        recorded=index
        prefs.edit().putInt("page.$id",index).apply()
        book.onRead?.invoke(index,book.count)
    }

    private var lastVisible=0..0
    private var retained=emptySet<Int>()
    private fun visible(index:Int,range:IntRange) {
        current=index
        lastVisible=range
        record(index)
        val active=range.toMutableSet()
        if(!strip.mode.continuous) {
            if(index+1<book.count) active.add(index+1)
            if(index>0) active.add(index-1)
        }
        for(i in retained-active) pages[i].unload()
        retained=active
        for(i in active) {
            val page=pages[i]
            if(page.raw==null && page.job==null) page.load()
            if(auto && i in range && page.raw!=null && page.bubbles==null && !page.busy && page.error==null) page.process(true)
        }
        refresh()
    }

    private fun refresh() {
        val page=pages[current]
        val count="${current+1} / ${book.count}"
        if(!tracking) {
            number.text=count
            slider.progress=current
        }
        slider.layoutDirection=if(strip.mode==ReadingMode.RTL) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        indicator.text=count
        indicator.visibility=if(showCount && !showing && !strip.selecting) View.VISIBLE else View.GONE
        subtitle.text=listOfNotNull(book.chapter,tr(strip.mode.title),if(auto) tr("Otomatik çeviri") else null).joinToString("  ·  ")
        modeButton.setImageResource(strip.mode.icon)
        modeButton.setColorFilter(lime)
        rotateButton.setImageResource(orientations[orientationIndex].second)
        cropButton.setImageResource(if(cropped) R.drawable.ic_crop else R.drawable.ic_crop_off)
        cropButton.setColorFilter(if(cropped) lime else white)
        toggle.text=if(original) a.languageName(options.target) else tr("Aslı")
        toggle.visibility=if(page.baked!=null) View.VISIBLE else View.GONE
        translate.isEnabled=!page.busy && page.raw!=null
        translate.alpha=if(translate.isEnabled) 1f else .5f
        val message=when {
            strip.selecting -> "Alan çiz  ·  İptal etmek için buraya dokun"
            page.error!=null -> page.error
            page.busy -> page.stage
            page.raw==null -> "Sayfa yükleniyor…"
            else -> null
        }
        status.text=message?.let(::tr)
        status.visibility=if(message==null) View.GONE else View.VISIBLE
        val params=status.layoutParams as? FrameLayout.LayoutParams
        val margin=a.dp(if(showing) 72 else 14)
        if(params!=null && params.topMargin!=margin) {
            params.topMargin=margin
            status.layoutParams=params
        }
    }

    private val edges=object:LinkedHashMap<Int,List<EdgePatch>>(16,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Int,List<EdgePatch>>?)=size>12
    }
    private fun patches(index:Int)=listOf(index-1,index).flatMap { edges[it].orEmpty() }.filter { it.page==index }
    private suspend fun joined(index:Int,src:Bitmap) {
        if(strip.mode!=ReadingMode.WEBTOON || book.count<2) return
        for(k in listOf(index-1,index)) {
            if(k<0 || k+1>=book.count || edges.containsKey(k)) continue
            val neighbor=if(k==index) k+1 else k
            val other=pages[neighbor].raw
            if(other==null && !edgeHasDetail(src,k==index)) continue
            val adjacent=other ?: try { loading.withLock { withContext(Dispatchers.IO) { book.load(neighbor) } } }
                catch(e:CancellationException) { throw e } catch(_:Exception) { continue }
            val band=if(k==index) joinEdges(src,adjacent) else joinEdges(adjacent,src)
            try {
                val found=withContext(Dispatchers.Default) {
                    Translate.balloons(a,band.band,options,rtl).filter(band::crosses)
                }
                if(found.isEmpty()) { edges[k]=emptyList();continue }
                val words=Translate.words(options,found.map { it.original })
                val items=found.mapIndexed { i,b -> b.copy(translation=checkedText(b.original,words[i])) }
                val changes=withContext(Dispatchers.Default) {
                    val rendered=setter.render(band.band,items)
                    band.patches(k,rendered,items)
                }
                edges[k]=changes
                pages[neighbor].applyPatches()
            } finally { band.band.recycle() }
        }
    }

    private inner class PageView(val index:Int) {
        var raw:Bitmap?=null
        var baked:Bitmap?=null
        var bubbles:List<Balloon>?=null
        var job:Job?=null
        var busy=false
        var stage=""
        var error:String?=null
        var trim:Rect?=null
        fun applyPatches() {
            val image=raw ?: return
            val changes=patches(index)
            if(changes.isEmpty()) return
            val out=baked ?: image.copy(Bitmap.Config.ARGB_8888,true)
            val canvas=Canvas(out)
            changes.forEach { canvas.drawBitmap(it.pixels,null,it.bounds,Paint(Paint.FILTER_BITMAP_FLAG)) }
            baked=out
            display()
        }
        fun display() = strip.invalidate()
        fun applyBounds() {
            val image=raw ?: return
            val bounds=if(cropped) trim else null
            strip.setArea(index,bounds ?: Rect(0,0,image.width,image.height))
        }
        fun unload() {
            job?.cancel()
            job=null
            raw=null
            baked=null
            busy=false
        }
        fun load() {
            job=a.scope.launch {
                error=null
                try {
                    val src=loading.withLock { withContext(Dispatchers.IO) { book.load(index) } }
                    trim=withContext(Dispatchers.Default) { marginBounds(src) }
                    if(demo && options.target=="tr" && bubbles==null) bubbles=withContext(Dispatchers.Default) { demoPage(src) }
                    bubbles?.let { list -> baked=withContext(Dispatchers.Default) { setter.render(src,list) } }
                    raw=src
                    applyPatches()
                    applyBounds()
                    record(index)
                    display()
                    if(auto && index in lastVisible && bubbles==null && !busy) process(true)
                } catch(e:CancellationException) { throw e }
                catch(e:Exception) { error="Sayfa açılamadı. Yeniden yüklemek için dokun." }
                catch(e:LinkageError) { error="Eklentiyle uyumsuz sayfa." }
                refresh()
            }
        }
        private var automatic=false
        fun stopAutomatic() {
            if(!automatic || !busy) return
            job?.cancel()
            busy=false
        }
        fun process(background:Boolean=false) {
            val src=raw ?: return
            busy=true
            automatic=background
            error=null
            if(!background) original=false
            stage="Metin okunuyor…"
            refresh()
            job=a.scope.launch {
                try {
                    processing.withLock {
                        if(options.provider==0 && !Translate.ready(options)) {
                            stage="Çeviri modeli indiriliyor…"
                            refresh()
                            Translate.prepare(options)
                            stage="Metin okunuyor…"
                            refresh()
                        }
                        joined(index,src)
                        val regions=patches(index).map { it.bounds }
                        val groups=withContext(Dispatchers.Default) {
                            Translate.balloons(a,src,options,rtl).filterNot { b ->
                                regions.any { r -> b.lines.any { r.contains(it.centerX(),it.centerY()) } }
                            }
                        }
                        if(groups.isEmpty()) {
                            if(regions.isEmpty()) error="Okunabilir metin bulunamadı."
                            else applyChanges(emptyList())
                            return@withLock
                        }
                        stage="Metin çevriliyor…"
                        refresh()
                        val words=Translate.words(options,groups.map { it.original })
                        val translated=groups.mapIndexed { i,b -> b.copy(translation=checkedText(b.original,words[i])) }
                        applyChanges(translated)
                        if(translated.all { it.translation.isBlank() }) error="Güvenilir çeviri bulunamadı."
                    }
                } catch(e: CancellationException) { throw e }
                catch(e: LinkageError) { error="Metin tanıma motoru açılamadı." }
                catch(e: ai.onnxruntime.OrtException) { error="Yerel PaddleOCR çalışmadı. Modeli yeniden indir veya ML Kit seç." }
                catch(e: MlKitException) { error="Model hazır değil. İnterneti ve Google Play Hizmetleri’ni kontrol et." }
                catch(e: Exception) { error="Çeviri başarısız. Bağlantıyı ve motor ayarlarını kontrol et." }
                finally { if(isActive) { busy=false; refresh() } }
            }
        }
        private suspend fun applyChanges(list: List<Balloon>) {
            val src=raw ?: return
            val image=withContext(Dispatchers.Default) { setter.render(src,list) }
            bubbles=list
            baked=image
            applyPatches()
            if(!busy || !automatic) original=false
            display()
            refresh()
        }
        fun edit(item: Balloon, pos: Int) {
            if(!editing || busy) return
            val content=a.column().apply { pad(20) }
            if (item.original.isNotEmpty()) content.put(a.label(item.original,14,muted))
            val text=content.put(a.field(a.languageName(options.target),item.translation),gap=12)
            var font=item.font
            content.put(a.selector(fontNames.toTypedArray(),font) { font=it },height=a.dp(52))
            val size=content.put(SeekBar(a).apply { max=50; progress=(item.scale*100).toInt()-50 })
            content.put(a.label("Yazı boyutu  ·  %50 – %100",13,muted),gap=6)
            if(pos<0) content.put(a.button("Seçimi oku ve çevir") {
                val src=raw ?: return@button
                val r=item.area
                val crop=Bitmap.createBitmap(src,r.left,r.top,r.width(),r.height())
                a.fetch({
                    val lines=Translate.read(a,crop,options)
                    require(lines.isNotEmpty()) { "Metin bulunamadı." }
                    Translate.words(options,listOf(lines.joinToString(" ") { it.text })).first()
                }) { text.setText(it) }
            },gap=8)
            fun change(remove: Boolean) {
                val next=bubbles.orEmpty().toMutableList()
                val updated=item.copy(translation=text.text.toString(),font=font,scale=(size.progress+50)/100f)
                when {
                    remove -> next.removeAt(pos)
                    updated.translation.isBlank() -> return
                    pos<0 -> next.add(updated)
                    else -> next[pos]=updated
                }
                job=a.scope.launch {
                    busy=true
                    stage="Diziliyor…"
                    error=null
                    applyChanges(next)
                    busy=false
                    refresh()
                }
            }
            val dialog=AlertDialog.Builder(a).setTitle(tr("Balon düzenle")).setView(ScrollView(a).apply { addView(content) })
                .setPositiveButton(tr("Uygula")) { _,_ -> change(false) }.setNegativeButton(tr("Vazgeç"),null)
            if(pos>=0) dialog.setNeutralButton(tr("Sil")) { _,_ -> change(true) }
            dialog.show()
        }
    }
}
