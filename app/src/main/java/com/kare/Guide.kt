package com.kare

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.*
import android.widget.*

internal fun MainActivity.firstChoice(auto:Boolean,o:Options,done:(Boolean,Int)->Unit) {
    val body=column().apply { pad(22,10) }
    val automatic=body.put(CheckBox(this).apply {
        text=tr("Okurken otomatik çevir");isChecked=auto
    })
    body.put(label(if(o.paddle.isNotBlank()) "Görseller PaddleOCR sunucuna, metinler seçtiğin çeviri hizmetine gönderilir." else if(o.provider==0) "Görünen sayfalar cihazda çevrilir. Gerekli modeller bir kez indirilir."
        else engines[o.provider]+" · "+tr("Bu oturumda okuduğun sayfaların metni seçilen hizmete gönderilir. Her sayfa ücret oluşturabilir."),14,muted))
    body.put(label(languageName(o.lang)+" → "+languageName(o.target),15,lime,700),gap=8)
    val dual=if(ExtraOcr.available && o.lang=="en" && o.ocr<3) body.put(CheckBox(this).apply {
        text=tr("Birlikte · ML Kit + Tesseract");isChecked=o.ocr==2
    },gap=16) else null
    if(dual!=null) body.put(label("İki motorun sonuçlarını birleştirmek farklı fontlarda eksik okumayı azaltabilir. Daha çok pil, zaman ve bellek kullanır.",14,muted))
    body.put(label("Ortaya dokunarak araçları aç. Sol alttaki okuma modu simgesinden Webtoon’u seçebilirsin.",15,lime),gap=20)
    AlertDialog.Builder(this).setTitle(tr("Okurken çevirelim mi?")).setView(ScrollView(this).apply { addView(body) })
        .setPositiveButton(tr("Uygula")) { _,_ -> done(automatic.isChecked,if(dual==null) o.ocr else if(dual.isChecked) 2 else if(o.ocr==2) 0 else o.ocr) }
        .setNegativeButton(tr("Şimdilik geç")) { _,_ -> done(auto,o.ocr) }.setOnCancelListener { done(auto,o.ocr) }.show()
}

internal fun MainActivity.guide() {
    val steps=listOf(
        Triple(R.drawable.ic_explore,"Okumaya başla","Göz at → Depo ekle ile güvenilir bir kaynağı bağla. Cihazındaki sayfalar için ana ekrandan Klasörlerim’i aç."),
        Triple(R.drawable.ic_collections_bookmark,"Kitaplığın","Bir kapağa dokun ve Kitaplığa ekle’yi seç. Güncellemeler yeni bölümleri, Geçmiş kaldığın sayfayı gösterir."),
        Triple(R.drawable.ic_book,"Webtoon’a geç","Sayfanın ortasına dokun. Alt soldaki okuma modu simgesini aç ve Webtoon’u seç. Sayfalar boşluksuz kayar."),
        Triple(R.drawable.ic_autorenew,"Çeviri ve kayıt","Çevir ile tek sayfa çevir. Otomatik çeviri için okuyucudaki dişliye dokun. Üstteki indirme simgesiyle özgün veya çevrilmiş sayfayı kaydet."),
        Triple(R.drawable.ic_settings,"Tercihlerini değiştir","Daha çok → Ayarlar bölümünden bildirimleri, çeviri motorunu ve görünümü ayarla. Bu rehberi aynı menüden yeniden açabilirsin.")
    )
    val box=column().apply { pad(24) }
    val pic=box.put(ImageView(this).apply { setColorFilter(lime) },dp(46),dp(46))
    val counter=box.put(label("",13,muted),gap=20)
    val title=box.put(label("",23,white,780),gap=8)
    val message=box.put(label("",17,white).apply { setLineSpacing(0f,1.16f) },gap=12)
    val dialog=AlertDialog.Builder(this).setView(ScrollView(this).apply { addView(box) })
        .setNegativeButton(tr("Atla"),null).setNeutralButton(tr("Geri"),null).setPositiveButton(tr("İleri"),null).show()
    val next=dialog.getButton(-1)
    val prev=dialog.getButton(-3)
    var i=0
    fun render() {
        val step=steps[i]
        pic.setImageResource(step.first)
        counter.text="KARE   ·   ${i+1} / ${steps.size}"
        title.text=ui(step.second)
        message.text=ui(step.third)
        prev.isEnabled=i>0
        next.text=ui(if(i==steps.lastIndex) "Başla" else "İleri")
    }
    prev.setOnClickListener { i--;render() }
    next.setOnClickListener { if(i==steps.lastIndex) dialog.dismiss() else { i++;render() } }
    dialog.setOnDismissListener { optionsStore.edit().putBoolean("guided",true).apply() }
    render()
}
internal fun MainActivity.credits() {
    val b=screen("Katkıda bulunanlar",::settings)
    option(b,R.drawable.ic_code,"Kerim Demirkaynak","github.com/KerimDemirkaynak") {
        startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/KerimDemirkaynak")))
    }
    b.put(label("Kare · Apache License 2.0\n"+tr("Mihon ve Tachiyomi katkıcıları · Kaynak API’si, ağ bileşenleri, simgeler ve arayüz çevirileri. Bağımlılıkların ve yazı tiplerinin lisansları saklıdır."),15,muted),gap=24)
}
