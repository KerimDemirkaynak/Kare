package com.kare

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.provider.Settings
import android.view.*
import android.widget.*

internal fun MainActivity.applyPrivacy() {
    if(optionsStore.getBoolean("secure",false)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
}

internal fun MainActivity.option(body:LinearLayout,icon:Int,title:String,subtitle:String="",click:()->Unit) {
    body.put(row().apply {
        action(Color.TRANSPARENT,12,click);pad(4,12)
        put(ImageView(context).apply { setImageResource(icon);setColorFilter(lime) },dp(25),dp(25))
        put(column().apply {
            put(label(title,17,white,660))
            if(subtitle.isNotEmpty()) put(label(subtitle,14,muted),gap=4)
        },0,wrap,1f,15)
        put(label("›",24,muted),wrap,gap=8)
    },gap=5)
}

internal fun MainActivity.switchRow(body:LinearLayout,title:String,summary:String,key:String,after:()->Unit={}) {
    body.put(row().apply {
        pad(4,10)
        put(column().apply {
            put(label(title,16,white,700))
            put(label(summary,13,muted),gap=3)
        },0,wrap,1f)
        val toggle=put(Switch(context).apply {
            contentDescription=tr(title)
            isChecked=optionsStore.getBoolean(key,false)
            setOnCheckedChangeListener { _,checked -> optionsStore.edit().putBoolean(key,checked).apply();after() }
        },wrap,dp(48),gap=10)
        setOnClickListener { toggle.toggle() }
    },gap=5)
}

internal fun MainActivity.moreItems(body:LinearLayout) {
    switchRow(body,"Yalnızca indirilenler","Kitaplık ve geçmişi cihazdaki bölümlerle sınırlar.","offline")
    switchRow(body,"Gizli mod","Geçmiş, sayfa ve okundu kaydını duraklatır.","private")
    option(body,R.drawable.ic_download,"İndirme kuyruğu") { queue() }
    option(body,R.drawable.ic_folder,"Klasörlerim",click=::folders)
    option(body,R.drawable.ic_bookmark,"Kategoriler") { manageCategories() }
    option(body,R.drawable.ic_format_list_numbered,"İstatistikler") {
        val all=shelf.all()
        val b=screen("İstatistikler",::home)
        for((labelText,n) in listOf("Kitaplıktaki seri" to all.count { it.saved>0 },
            "Geçmişteki seri" to all.count { it.visited>0 },
            "Okunan bölüm" to all.sumOf { shelf.finished(it).size },
            "Kitaplıkta okunmamış bölüm" to all.filter { it.saved>0 }.sumOf { it.unread },
            "İndirilen bölüm" to Downloads.list(this).count { it.file!=null },
            "Kitaplıktaki kaynak" to all.filter { it.saved>0 }.map { it.sourceId }.distinct().size)) {
            b.put(row().apply {
                put(label(labelText,16),0,wrap,1f)
                put(label(n.toString(),23,lime,750),wrap)
            },gap=24)
        }
    }
    option(body,R.drawable.ic_storage,"Veri ve depolama",click=::storage)
    option(body,R.drawable.ic_settings,"Ayarlar",click=::settings)
}

internal fun MainActivity.settingsLinks(b:LinearLayout) {
    option(b,R.drawable.ic_palette,"Görünüm","Kapak ızgarası ve okuma görünümü") {
        val view=screen("Görünüm",::settings)
        appearance(view)
        for((name,key) in listOf("Kitaplık" to "shelfDense","Kaynaklar" to "catalogDense")) {
            val prefs=getSharedPreferences("display",0)
            view.put(label(name,15,lime),gap=22)
            view.put(selector(arrayOf("İki sütun","Üç sütun"),if(prefs.getBoolean(key,false)) 1 else 0) {
                prefs.edit().putBoolean(key,it==1).apply()
            },height=dp(50))
        }
    }
    option(b,R.drawable.ic_mobile,"Cihazda PaddleOCR",ocrLabels[options.ocr],::modelScreen)
    option(b,R.drawable.ic_collections_bookmark,"Kitaplık","Kategoriler ve güncellemeler") {
        val body=screen("Kitaplık",::settings)
        option(body,R.drawable.ic_bookmark,"Kategoriler") { manageCategories() }
        option(body,R.drawable.ic_sync,"Güncellemeler") { updates() }
        scheduleSetting(body,false)
    }
    option(b,R.drawable.ic_sync,"Bildirimler","Yeni bölümler ve eklenti güncellemeleri",::notificationSettings)
    option(b,R.drawable.ic_book,"Okuyucu","Varsayılan okuma modu ve sayfa sayacı") {
        val body=screen("Okuyucu",::settings)
        body.put(label("Varsayılan okuma modu",16,lime),gap=24)
        body.put(selector((listOf("Dile göre")+ReadingMode.entries.map { it.title }).toTypedArray(),
            optionsStore.getInt("mode",-1)+1) { optionsStore.edit().putInt("mode",it-1).apply() },height=dp(50))
        switchRow(body,"E-mürekkep","Kaydırma ve geçiş animasyonlarını kapatır.","eink")
        switchRow(body,"Ses tuşlarıyla sayfa çevir","Ses kısma sonraki sayfaya geçer.","volume")
        switchRow(body,"Çift dokunmayı kapat","Yakınlaştırma için iki parmak kullan.","noDouble")
        switchRow(body,"Sayfayı genişliğe sığdır","Uzun sayfalarda yukarı ve aşağı kaydır.","fitWidth")
        val prefs=getSharedPreferences("reader",0)
        for((name,key) in listOf("Sayfa sayacı" to "counter","Kenarları kırp" to "crop","Otomatik çeviri · ML Kit" to "auto")) {
            body.put(Switch(this).apply {
                text=tr(name);setTextColor(white);textSize=16f
                isChecked=prefs.getBoolean(key,key=="counter")
                setOnCheckedChangeListener { _,checked -> prefs.edit().putBoolean(key,checked).apply() }
            },height=dp(58))
        }
    }
    option(b,R.drawable.ic_download,"İndirmeler","Sıra ve otomatik indirme") {
        val body=screen("İndirmeler",::settings)
        option(body,R.drawable.ic_download,"İndirme kuyruğu") { queue() }
        switchRow(body,"Yeni bölümleri indir","Kitaplık kontrolünde seri başına en fazla 5 yeni bölümü indirir. Mobil veri kullanabilir.","autoDownload")
        option(body,R.drawable.ic_folder,"Depolama konumu",click=::storage)
    }
    option(b,R.drawable.ic_explore,"Ağ ve WebView","Proxy ve içerik filtreleri",::networkOptions)
    option(b,R.drawable.ic_explore,"Göz at","Kaynaklar, WebView ve ağ ayarları",::sources)
    option(b,R.drawable.ic_storage,"Veri ve depolama","Yedek oluştur ve geri yükle",::storage)
    option(b,R.drawable.ic_security,"Güvenlik ve gizlilik") {
        val body=screen("Güvenlik ve gizlilik",::settings)
        switchRow(body,"Gizli mod","Okuma ilerlemesi ve geçmiş kaydedilmez. Ağ istekleri devam eder.","private")
        switchRow(body,"Güvenli ekran","Ekran görüntülerini ve son uygulamalar önizlemesini engeller.","secure",::applyPrivacy)
    }
    option(b,R.drawable.ic_book,"Başlangıç rehberi",click=::guide)
    option(b,R.drawable.ic_info,"Katkıda bulunanlar","Kerim Demirkaynak",::credits)
    option(b,R.drawable.ic_code,"Gelişmiş","Sürüm, tanılama ve bildirimler") {
        val body=screen("Gelişmiş",::settings)
        option(body,R.drawable.ic_book,"Başlangıç rehberi",click=::guide)
        option(body,R.drawable.ic_download,"İndirmeleri kontrol et",click=::checkDownloads)
        val info="Kare ${BuildConfig.VERSION_NAME} · Android ${android.os.Build.VERSION.RELEASE}\n"+
            "${android.os.Build.SUPPORTED_ABIS.first()} · ${extensionCount(plugins.installed().size)}\n"+
            (if(ExtraOcr.available) "ML Kit + Tesseract" else "ML Kit")
        body.put(label(info,15,muted),gap=24)
        option(body,R.drawable.ic_info,"Tanılama bilgisini paylaş","Yalnızca yukarıdaki teknik bilgiler") {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT,info),"Paylaş"))
        }
        option(body,R.drawable.ic_settings,"Bildirimleri yönet") {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
        }
        option(body,R.drawable.ic_mobile,"Uygulama bilgileri","Depolama, pil ve izinler") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))
        }
    }
}

internal val Context.tags get()=getSharedPreferences("categories",0)
internal fun Context.categories()=tags.all.keys.sorted()
internal fun Context.members(name:String)=tags.getStringSet(name,emptySet()).orEmpty().toSet()
internal fun MainActivity.chooseCategories(s:Series,done:()->Unit) {
    val names=categories()
    if(names.isEmpty()) { manageCategories();return }
    val checked=names.map { s.key in members(it) }.toBooleanArray()
    AlertDialog.Builder(this).setTitle(tr("Kategoriler")).setMultiChoiceItems(names.toTypedArray(),checked) { _,i,on -> checked[i]=on }
        .setPositiveButton(tr("Kaydet")) { _,_ ->
            val edit=tags.edit()
            names.forEachIndexed { i,name ->
                edit.putStringSet(name,if(checked[i]) members(name)+s.key else members(name)-s.key)
            }
            edit.apply();done()
        }.setNegativeButton(tr("Vazgeç"),null).show()
}

internal fun MainActivity.manageCategories() {
    val body=screen("Kategoriler",::home)
    val input=field("Kategori adı").apply { isSingleLine=true }
    body.put(row().apply {
        put(input,0,wrap,1f)
        put(button("Ekle",true) {
            val name=input.text.toString().trim().take(50)
            if(name.isEmpty() || name in categories() || name=="Tümü") toast("Farklı bir kategori adı gir.")
            else { tags.edit().putStringSet(name,emptySet()).apply();manageCategories() }
        },wrap,gap=10)
    },gap=20)
    body.put(label("Serileri gruplamak için bir kategori seç veya kitaplıktaki kapağa uzun bas.",14,muted),gap=15)
    for(name in categories()) {
        val all=shelf.all().filter { it.saved>0 }.sortedBy { it.title }
        val checked=all.map { it.key in members(name) }.toBooleanArray()
        option(body,R.drawable.ic_bookmark,name,"${checked.count { it }} / ${all.size}") {
            AlertDialog.Builder(this).setTitle(name).setMultiChoiceItems(all.map { it.title }.toTypedArray(),checked) { _,i,v -> checked[i]=v }
                .setPositiveButton(tr("Kaydet")) { _,_ ->
                    tags.edit().putStringSet(name,all.filterIndexed { i,_ -> checked[i] }.map { it.key }.toSet()).apply()
                    manageCategories()
                }.setNegativeButton(tr("Vazgeç"),null)
                .setNeutralButton(tr("Kaldır")) { _,_ ->
                    AlertDialog.Builder(this).setMessage(tr("Kategori kaldırılsın mı? Seriler korunur."))
                        .setPositiveButton(tr("Kaldır")) { _,_ -> tags.edit().remove(name).apply(); manageCategories() }
                        .setNegativeButton(tr("Vazgeç"),null).show()
                }.show()
        }
    }
}

internal fun MainActivity.more() {
    val body=column().apply { pad(20,16) }
    tabPage(body,0,::home)
    body.put(row().apply {
        put(ImageView(context).apply { setImageResource(R.drawable.icon) },dp(36),dp(36))
        put(label("Kare",30,white,840),0,wrap,1f,12)
        put(button("Ana sayfa") { home() },wrap,dp(46))
    },gap=10)
    body.put(View(this).apply { setBackgroundColor(panel) },full,dp(1),gap=22)
    moreItems(body)
    body.put(label("Kare ${BuildConfig.VERSION_NAME}",13,muted),gap=20)
}
