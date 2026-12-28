package com.kare

import android.app.*
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.text.InputType
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import java.io.File

open class MainActivity : Activity() {
    internal val shelf by lazy { Shelf(this) }
    internal val plugins by lazy { Plugins(this) }
    private val shell by lazy { FrameLayout(this).apply { setBackgroundColor(ink) } }
    private var bottomInset=0
    private var dockInsets:((Int)->Unit)?=null
    private val prefs by lazy { getSharedPreferences("kare", MODE_PRIVATE) }
    var apiAuto=false
    var options = Options("en")
    var format = Format.available().first()
    var scope = MainScope()
    private var back: (() -> Unit)? = null
    private var pending:File?=null
    private var exporting=false
    internal var afterFolder:((String)->Unit)?=null
    internal var pendingChapter:File?=null
    internal var onPreferencesClosed:(()->Unit)?=null
    private val sample by lazy { assets.open("istasyon.webp").use { BitmapFactory.decodeStream(it)!! } }

    private val sampleCover by lazy { Bitmap.createBitmap(sample,0,0,sample.width,621) }

    override fun onCreate(state: Bundle?) {
        setPalette()
        super.onCreate(state)
        pending=state?.getString("pendingPage")?.takeIf { it.startsWith("kare-page-") && '/' !in it }?.let { File(cacheDir,it) }
        cacheDir.listFiles()?.filter { it.name.startsWith("kare-page-") && it!=pending &&
            System.currentTimeMillis()-it.lastModified()>86400000L }?.forEach { it.delete() }
        @Suppress("DEPRECATION")
        if(Build.VERSION.SDK_INT>=29) window.isNavigationBarContrastEnforced=false
        @Suppress("DEPRECATION")
        window.navigationBarColor=ink
        shell.setOnApplyWindowInsetsListener { view, i ->
            @Suppress("DEPRECATION")
            bottomInset=i.systemWindowInsetBottom
            view.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,
                if(dockInsets==null) bottomInset else 0)
            dockInsets?.invoke(bottomInset)
            i
        }
        setContentView(shell)
        options = loadTranslationOptions()
        format = Format.available().find { it.name == prefs.getString("format","") } ?: format
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { goBack() }
        if(this !is AlertActivity) cacheDir.listFiles()?.filter { it.name.startsWith("chapter") || it.name.startsWith("source") }?.forEach { it.delete() }
        applyPrivacy()
        home()
        if(this !is AlertActivity && !optionsStore.getBoolean("guided",false)) guide()
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==NOTIFY_REQUEST && grantResults.firstOrNull()!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
            optionsStore.edit().putBoolean(CHAPTERS,false).putBoolean(EXTENSIONS,false).apply()
            toast("Bildirim izni verilmedi. Android bildirim ayarlarından izin verebilirsin.")
            notificationSettings()
        }
    }
    @Deprecated("Legacy Android")
    override fun onBackPressed() = goBack()
    private fun goBack() { back?.invoke() ?: finish() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    fun toast(message: String) = Toast.makeText(this,tr(message),Toast.LENGTH_LONG).show()

    fun show(view: View, previous: (() -> Unit)? = null) {
        scope.cancel()
        scope = MainScope()
        back = previous
        dockInsets=null
        shell.setPadding(shell.paddingLeft,shell.paddingTop,shell.paddingRight,bottomInset)
        shell.removeAllViews()
        shell.addView(view,full,full)
    }

    // The pill is a sibling of the full-height content, never a footer.
    // Only scroll range and the pill itself reserve the system bar inset.
    internal fun dock(selected:Int,scroll:ViewGroup) {
        val pill=nav(selected)
        val side=dp(14)
        val gap=dp(12)
        val base=scroll.paddingBottom
        val height=dp(if(largeScreen) 70 else 64)
        val params=FrameLayout.LayoutParams(full,height,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        params.setMargins(side,0,side,gap+bottomInset)
        scroll.clipToPadding=false
        shell.setPadding(shell.paddingLeft,shell.paddingTop,shell.paddingRight,0)
        shell.addView(pill,params)
        dockInsets={ inset ->
            val bottom=gap+inset
            if(params.bottomMargin!=bottom) {
                params.bottomMargin=bottom
                pill.requestLayout()
            }
            scroll.setPadding(scroll.paddingLeft,scroll.paddingTop,scroll.paddingRight,base+height+bottom+dp(6))
        }
        dockInsets?.invoke(bottomInset)
    }

    internal fun tabPage(body:View,selected:Int,previous:(()->Unit)?=null) {
        val scroll=ScrollView(this).apply { addView(body) }
        show(scroll,previous)
        dock(selected,scroll)
    }

    fun <T> fetch(task: suspend () -> T, success: (T) -> Unit) = scope.launch {
        try {
            val data = withContext(Dispatchers.IO) { task() }
            success(data)
        } catch (e: CancellationException) { throw e }
        catch (e: LinkageError) { toast("Eklenti bu sürümle uyumlu değil.") }
        catch (e: Exception) { toast(e.message?.let(::tr)?.take(240) ?: "İşlem tamamlanamadı.") }
    }

    internal fun screen(title: String, previous: () -> Unit): LinearLayout {
        val content = column().apply { pad(20,16) }
        show(ScrollView(this).apply { addView(content) },previous)
        content.put(row().apply {
            put(button("‹") { previous() }.apply { contentDescription=tr("Geri"); textSize=26f },dp(48),dp(48))
            put(label(title,24,white,800),0,wrap,1f,14)
        })
        return content
    }

    private fun LinearLayout.caption(text: String) = put(label(text,13,lime,750).apply { letterSpacing=.08f },gap=26)

    internal fun home() {
        val body = column().apply { pad(20,20) }
        tabPage(body,-1)
        body.put(row().apply {
            put(ImageView(context).apply { setImageResource(R.drawable.icon) },dp(35),dp(35))
            put(label("Kare",33,white,850).apply { letterSpacing=-.04f },0,wrap,1f,10)
            put(button("Ayarlar") { settings() },wrap,dp(48))
        })
        val recent=shelf.all().maxByOrNull { it.visited }?.takeIf { it.visited>0 }
        if(recent==null) body.put(FrameLayout(this).apply {
            background = round(panel,22)
            clipToOutline = true
            addView(ImageView(context).apply {
                setImageBitmap(sampleCover)
                scaleType=ImageView.ScaleType.CENTER_CROP
            },full,full)
            addView(View(context).apply {
                background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,intArrayOf(0xf0090b0c.toInt(),0x35000000,0))
            }, full,full)
            addView(label("ÖRNEK SAYFA",11,ink,850).apply {
                background=round(lime,8); pad(10,6); letterSpacing=.07f
            }, FrameLayout.LayoutParams(wrap,wrap).apply { setMargins(dp(16),dp(16),0,0) })
            addView(row().apply {
                pad(18)
                put(column().apply {
                    put(label("Son Tren",29,Color.WHITE,830))
                    put(label("Dizgiyi dene",15,Color.WHITE,550),gap=2)
                },0,wrap,1f)
                put(label("↗",27,ink).apply { background=round(lime,24); gravity=Gravity.CENTER },dp(48),dp(48))
            },FrameLayout.LayoutParams(full,wrap,Gravity.BOTTOM))
            setOnClickListener { openReader(Book("Son Tren",1) { sample },::home,true) }
        },full,dp(225),gap=24)
        else {
            body.caption("KALDIĞIN YERDEN")
            body.put(row().apply {
                action { reopen(recent,true,::home) }
                pad(12)
                val cover=put(ImageView(context).apply {
                    background=round(Covers.color(recent),10)
                    clipToOutline=true
                    scaleType=ImageView.ScaleType.CENTER_CROP
                },dp(84),dp(122))
                Covers.bind(this@MainActivity,cover,recent,null)
                put(column().apply {
                    put(label(recent.title,19,white,780).apply { maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END })
                    put(label("${recent.chapterName} · ${recent.page+1}/${recent.count}",14,muted),gap=6)
                    put(label(tr("Devam et")+"  ›",16,lime,750),gap=12)
                },0,wrap,1f,14)
            },gap=12)
        }
        body.caption("OKUMAYA BAŞLA")
        body.put(link("＋","Dosya aç","PDF, CBZ veya birden çok görsel") { pick(1) },gap=12)
        body.put(link("▤","Klasörlerim","Klasör ekle veya kaldığın yerden aç",::folders),gap=10)
        body.put(link("◎","Kaynaklar","Mihon eklentileriyle manga ara") { sources() },gap=10)
        if(recent!=null) body.put(link("↗","Son Tren","Örnek sayfada dizgiyi dene") {
            openReader(Book("Son Tren",1) { sample },::home,true)
        },gap=10)
        body.put(row().apply {
            pad(6,16)
            put(label(tr(languages[options.lang].orEmpty())+"  →  "+languageName(options.target),14,white,650),0,wrap,1f)
            put(label(engines[options.provider],14,muted),wrap)
            setOnClickListener { settings() }
        },gap=10)
    }

    internal fun settings() {
        val body = screen("Ayarlar",::home)
        settingsLinks(body)
        var lang = options.lang
        var provider = options.provider
        var output = format
        body.caption("KAYNAK DİL")
        body.put(selector(languages.values.toTypedArray(),languages.keys.indexOf(lang)) { lang = languages.keys.elementAt(it) },height=dp(54))
        val outputLanguage=TargetPicker(this,prefs)
        outputLanguage.update(provider)
        body.caption(tr("Çeviri dili").uppercase(displayLocale()))
        body.put(outputLanguage.view,height=dp(58))
        var ocr=options.ocr
        body.caption("METİN TANIMA")
        val choices=ocrChoices()
        body.put(selector(choices.map { ocrLabels[it] }.toTypedArray(),choices.indexOf(ocr).coerceAtLeast(0)) {
            ocr=choices[it]
        },height=dp(55))
        body.put(label("Birlikte çalışan motorlar daha fazla pil ve bellek kullanır. Tesseract ve English Mobile yalnızca İngilizce içindir.",14,muted))
        body.put(button("Cihazda PaddleOCR · Modeller",false,::modelScreen),gap=10)
        val paddle=body.put(CheckBox(this).apply {
            text=tr("PaddleOCR · Kendi sunucum");isChecked=options.paddle.isNotBlank()
        },gap=14)
        val remote=body.put(column())
        remote.put(label("Açarsan sayfa görselleri ve Webtoon birleşim şeritleri belirtilen sunucuya gönderilir. Yalnız güvendiğin PaddleOCR 3.x sunucusunu kullan. Bu ayar oturum sonunda kapanır.",14,muted))
        val address=remote.put(field("https://sunucu/ocr",options.paddle).apply { isSaveEnabled=false },gap=8)
        val token=remote.put(field("Paddle erişim anahtarı · isteğe bağlı",options.paddleToken).apply {
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled=false;importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        },gap=8)
        remote.visibility=if(paddle.isChecked) View.VISIBLE else View.GONE
        paddle.setOnCheckedChangeListener { _,value -> remote.visibility=if(value) View.VISIBLE else View.GONE }
        body.caption("ÇEVİRİ MOTORU")
        val fields = column()
        val info = label("",14,muted)
        val model = field("Model",options.model)
        val key = field("API anahtarı",options.key).apply {
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled=false
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        }
        val refresh=button(tr("Çeviri dili")+" · "+tr("Yenile")) {
            val secret=key.text.toString().trim()
            val plan=model.text.toString().trim()
            if(secret.isBlank()) toast("Model ve API anahtarı gerekli.")
            else scope.launch {
                try {
                    val targets=Translate.deepLTargets(secret,plan)
                    if(provider==8 && fields.isAttachedToWindow && key.text.toString().trim()==secret && model.text.toString().trim()==plan) {
                        outputLanguage.update(provider,targets)
                        outputLanguage.view.performClick()
                    }
                } catch(e:CancellationException) { throw e }
                catch(_:Exception) { toast("Çeviri başarısız. Bağlantıyı ve motor ayarlarını kontrol et.") }
            }
        }.apply { visibility=if(provider==8) View.VISIBLE else View.GONE }
        body.put(selector(engines,provider) { index ->
            if (index != provider) {
                key.setText("")
                model.setText(defaults[index])
            }
            model.hint=if(index==8) tr("Plan · free veya pro") else "Model"
            provider = index
            refresh.visibility=if(index==8) View.VISIBLE else View.GONE
            outputLanguage.update(index)
            fields.visibility=if(index==0) View.GONE else View.VISIBLE
            info.text=tr(if(index==0) "Ücretsiz. İlk kullanımda gereken modeller indirilir. Çeviri cihazda çalışır."
                else "Okunan metin sağlayıcıya gider. API ücretli olabilir. Anahtar yalnızca bu oturumda tutulur.")
        },height=dp(54))
        body.put(info,gap=6)
        body.put(fields)
        fields.put(model,gap=12)
        fields.put(key,gap=10)
        fields.put(refresh,gap=10)
        body.caption("OKUYUCU")
        val readerPrefs=getSharedPreferences("reader",MODE_PRIVATE)
        val editing=body.put(Switch(this).apply {
            text=tr("Balon düzenleme")
            textSize=17f
            isChecked=readerPrefs.getBoolean("editing",false)
            setTextColor(white)
        },height=dp(50))
        body.put(label("Açıldığında balona uzun basabilir ve elle alan seçebilirsin.",14,muted))
        body.caption("GÖRSEL BİÇİMİ")
        val formats = Format.available()
        body.put(selector(formats.map { it.label }.toTypedArray(),formats.indexOf(format)) { output=formats[it] },height=dp(54))
        body.put(button("Kaydet",true) {
            val endpoint=if(paddle.isChecked) address.text.toString().trim() else ""
            val target=outputLanguage.target
            if(sameLanguage(lang,target)) toast(tr("KAYNAK DİL")+" ≠ "+tr("Çeviri dili"))
            else if(ocr>=3 && paddle.isChecked) toast("Yerel motor seçiliyken sunucu seçeneğini kapat.")
            else if(ocr in listOf(3,5,7) && lang!="en") toast("English Mobile için İngilizceyi veya çok dilli PP-OCRv6 modelini seç.")
            else if(paddle.isChecked && !Paddle.valid(endpoint)) toast("Geçerli bir HTTPS PaddleOCR adresi gerekli.")
            else if (provider != 0 && (model.text.isBlank() || key.text.isBlank())) toast("Model ve API anahtarı gerekli.")
            else {
                if(endpoint!=options.paddle || provider!=options.provider || model.text.toString().trim()!=options.model || key.text.toString().trim()!=options.key) apiAuto=false
                options = Options(lang,provider,key.text.toString().trim(),model.text.toString().trim(),ocr,endpoint,if(paddle.isChecked) token.text.toString().trim() else "",target)
                prefs.edit().putInt("ocr",ocr).apply()
                format=output
                readerPrefs.edit().putBoolean("editing",editing.isChecked).apply()
                prefs.edit().putString("language",lang).putString("translationLanguage",outputLanguage.selection).putString("format",format.name).apply()
                home()
            }
        },gap=24)
        body.put(button("Açık kaynak lisansları") {
            val files = assets.list("")!!.filter { it.endsWith(".txt") }.toTypedArray()
            AlertDialog.Builder(this).setItems(files) { _,i ->
                AlertDialog.Builder(this).setTitle(files[i]).setMessage(assets.open(files[i]).bufferedReader().use { it.readText() })
                    .setPositiveButton(tr("Kapat"),null).show()
            }.show()
        },gap=12)
    }

    private fun pick(request: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        if (request==1) intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true)
        startActivityForResult(intent,request)
    }

    override fun onSaveInstanceState(outState:Bundle) {
        super.onSaveInstanceState(outState)
        pending?.let { outState.putString("pendingPage",it.name) }
    }

    fun save(page: Bitmap, index: Int) {
        if(exporting || pending!=null) return
        val chosen=format
        exporting=true
        fetch({ PageExport.stage(this,page,chosen) }) { file ->
            pending=file
            try {
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/${chosen.ext}").putExtra(Intent.EXTRA_TITLE,"Kare-${index+1}.${chosen.ext}"),3)
            } catch(e:Exception) { file.delete();pending=null;throw e }
        }.invokeOnCompletion { exporting=false }
    }

    @Deprecated("Platform activity result")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (request==5) {
            val reload=onPreferencesClosed
            onPreferencesClosed=null
            reload?.invoke()
            return
        }
        if(request==23 && result!=RESULT_OK) afterFolder=null
        if (result!=RESULT_OK || data==null) {
            pending?.delete()
            pending=null
            pendingChapter?.delete()
            pendingChapter=null
            return
        }
        val uri = data.data
        if(request==IMPORT_MODELS && uri!=null) { importModels(uri);return }
        if(request==PICK_FOLDER && uri!=null) { receiveFolder(uri);return }
        if(request in 20..24 && uri!=null) { storageResult(request,uri);return }
        when (request) {
            1 -> {
                val list = data.clipData?.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } }
                    ?: listOfNotNull(uri)
                if (list.isNotEmpty()) fetch({ localBook(this,list) }) { openReader(it,::home) }
            }
            2 -> if (uri!=null) fetch({ plugins.prepare(uri) }) { confirmPlugin(it) { sources() } }
            4 -> {
                val file=pendingChapter ?: return
                pendingChapter=null
                if(uri!=null) fetch({
                    try {
                        contentResolver.openOutputStream(uri,"wt")!!.use { out ->
                            file.inputStream().use { it.copyTo(out) }
                        }
                    } finally { file.delete() }
                }) { toast("Bölüm kaydedildi. Dosya aç ile çevrimdışı okuyabilirsin.") }
                else file.delete()
            }
            3 -> {
                val file=pending
                pending=null
                if(file==null || uri==null) { toast("Görsel kaydedilemedi. Tekrar dene.");return }
                val app=applicationContext
                // Changing screens must not cancel a write to an already created document.
                CoroutineScope(Dispatchers.IO).launch {
                    val result=runCatching { PageExport.save(app.contentResolver,uri,file) }
                    file.delete()
                    withContext(Dispatchers.Main) {
                        Toast.makeText(app,tr(result.exceptionOrNull()?.message ?: "Görsel kaydedildi ve doğrulandı."),Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private val repositories by lazy { Repositories(this) }

    internal fun confirmPlugin(candidate:Plugin,done:()->Unit) {
        AlertDialog.Builder(this).setTitle(tr("Bu eklentiye güveniyor musun?"))
            .setMessage("${candidate.pkg}\n\n"+tr("Eklenti Kare ile aynı yetkilere sahip olur. Dosyalarına ve açık API anahtarına erişebilir. İmzayı yayıncıdan doğrula.")+"\n\nSHA-256\n${candidate.fingerprint}")
            .setPositiveButton(tr("Güven ve ekle")) { _,_ ->
                fetch({ try { plugins.install(candidate) } finally { candidate.file.delete() } }) { done() }
            }
            .setNegativeButton(tr("Vazgeç")) { _,_ -> candidate.file.delete() }
            .setOnCancelListener { candidate.file.delete() }.show()
    }

    private fun openPlugin(file:File) {
        fetch({ plugins.sources(plugins.inspect(file)) }) { choices ->
            if (choices.size==1) browse(choices.first(),file.nameWithoutExtension)
            else AlertDialog.Builder(this).setItems(choices.map { it.toString() }.toTypedArray()) { _,i -> browse(choices[i],file.nameWithoutExtension) }.show()
        }
    }

    private val catalogs by lazy { CatalogScreen(this,repositories,plugins,::sources,::openPlugin,::confirmPlugin) }

    internal fun sources() {
        val body=column().apply { pad(18,12) }
        tabPage(body,3,::home)
        body.put(row().apply {
            put(button("‹") { home() }.apply { textSize=26f;contentDescription=tr("Geri") },dp(46),dp(46))
            put(label("Kaynaklar",24,white,800),0,wrap,1f,13)
        })
        body.put(row().apply {
            put(button("Depo ekle",true) { catalogs.add() },0,dp(50),1.3f)
            put(button("APK seç") { pick(2) },0,dp(50),1f,10)
        },gap=22)
        body.put(button("Genel arama") { globalSearch() },gap=10)
        body.put(button("Kullanıcı aracısı ve DNS") { userAgent(::sources) },gap=10)
        val installed=plugins.installed().sortedByDescending { optionsStore.getBoolean("pin."+it.name,false) }
        if(installed.isNotEmpty()) option(body,R.drawable.ic_sync,"Eklenti güncellemeleri",click=::pluginUpdates)
        body.caption("EKLENTİ DEPOLARI")
        val repos=repositories.list()
        if(repos.isEmpty()) body.put(label("Bir Mihon deposu ekleyip listeden istediğin eklentileri indirebilirsin.",15,muted),gap=10)
        for(repo in repos) body.put(row().apply {
            put(button(repo.name) { catalogs.load(repo.url,repo) },0,wrap,1f)
            put(button("Kaldır") {
                AlertDialog.Builder(this@MainActivity).setTitle(repo.name)
                    .setMessage("${repo.url}\n\n"+tr("Bu depo kaldırılsın mı? Kurulu eklentiler korunur."))
                    .setPositiveButton(tr("Kaldır")) { _,_ -> repositories.remove(repo); sources() }
                    .setNegativeButton(tr("Vazgeç"),null).show()
            },wrap,gap=8)
        },gap=10)
        body.caption("KURULU EKLENTİLER")
        if(installed.isEmpty()) body.put(label("Henüz eklenti yok.",15,muted),gap=10)
        installed.forEach { file ->
            body.put(row().apply {
                put(row().apply {
                    action { openPlugin(file) }
                    pad(10)
                    val icon=put(ExtensionIcon(this@MainActivity),dp(42),dp(42))
                    val short=file.nameWithoutExtension.substringAfterLast("extension.")
                    val name=put(label(short,16,white,700).apply { maxLines=2 },0,wrap,1f,12)
                    icon.bind(file,null,name)
                },0,wrap,1f)
                val key="pin."+file.name
                val pinned=optionsStore.getBoolean(key,false)
                put(button(if(pinned) "★" else "☆") { optionsStore.edit().putBoolean(key,!pinned).apply();sources() }
                    .apply { contentDescription=tr(if(pinned) "Sabitlemeyi kaldır" else "Kaynağı sabitle");textSize=22f },dp(50),dp(48),gap=5)
                put(button("Sil") {
                    AlertDialog.Builder(this@MainActivity).setMessage(tr("Eklenti kaldırılsın mı?"))
                        .setPositiveButton(tr("Kaldır")) { _,_ -> file.delete(); sources() }.setNegativeButton(tr("Vazgeç"),null).show()
                },wrap,gap=8)
            },gap=12)
        }
    }

    internal fun openReader(book: Book, previous: () -> Unit, demo: Boolean = false) {
        require(book.count in 1..2500) { "Bölüm 1–2500 sayfa içermeli." }
        Reader(this,book,demo).start(previous)
    }
}
