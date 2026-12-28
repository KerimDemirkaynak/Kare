package com.kare

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.widget.*
import kotlinx.coroutines.*

internal const val IMPORT_MODELS=36
internal val ocrLabels=listOf("Google · ML Kit","Tesseract · İngilizce","ML Kit + Tesseract",
    "PP-OCRv5 · English Mobile","PP-OCRv6 · Small","ML Kit + PP-OCRv5","ML Kit + PP-OCRv6","PP-OCRv6 Small + PP-OCRv5 English")

internal fun Context.ocrChoices()=ocrLabels.indices.filter { mode ->
    when(mode) {
        1,2 -> ExtraOcr.available
        else -> detectorPair(mode).all { it.exists(this) }
    }
}

private fun MainActivity.selectEngine(mode:Int) {
    val lang=if(mode in listOf(3,5,7)) "en" else options.lang
    if(sameLanguage(lang,options.target)) {
        toast(tr("KAYNAK DİL")+" ≠ "+tr("Çeviri dili"))
        return
    }
    options=options.copy(lang=lang,ocr=mode,paddle="",paddleToken="")
    apiAuto=false
    getSharedPreferences("kare",0).edit().putInt("ocr",mode).putString("language",lang).apply()
    modelScreen()
}

private fun MainActivity.modelTransfer(uri:Uri?=null,mode:Int=0) {
    val pane=column().apply { pad(20,14) }
    val bar=pane.put(ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
        max=100;isIndeterminate=uri!=null
    },height=dp(16))
    val note=pane.put(label("Dosyalar kontrol ediliyor…",15,muted),gap=8)
    val dialog=AlertDialog.Builder(this).setTitle(tr(if(uri==null) "Model indiriliyor" else "Model paketi açılıyor"))
        .setView(pane).setNegativeButton(tr("İptal"),null).show()
    val job=scope.launch {
        try {
            withContext(Dispatchers.IO) {
                if(uri!=null) contentResolver.openInputStream(uri)?.use { PaddleModels.unpack(this@modelTransfer,it) }
                    ?: error("Dosya açılamadı.")
                else {
                    var last=-1
                    PaddleModels.download(this@modelTransfer,mode) { pct ->
                        if(pct!=last) {
                            last=pct
                            bar.post { bar.progress=pct;note.text=tr("İndiriliyor")+" · %$pct" }
                        }
                    }
                }
            }
            toast("Modeller doğrulandı. Okuma motorunu seçebilirsin.")
        } catch(e:CancellationException) { throw e }
          catch(e:Exception) { toast(if(uri==null) "İndirme tamamlanamadı. Model ZIP dosyasını da seçebilirsin." else "Model paketi okunamadı veya doğrulama başarısız.") }
        finally { dialog.dismiss() }
        modelScreen()
    }
    dialog.setOnCancelListener { job.cancel() }
    dialog.getButton(-2).setOnClickListener { job.cancel();dialog.dismiss() }
}

internal fun MainActivity.importModels(uri:Uri)=modelTransfer(uri)

internal fun MainActivity.modelScreen() {
    val b=screen("Cihazda PaddleOCR",::settings)
    b.put(label("Etkin motor",14,muted),gap=18)
    b.put(label(ocrLabels[options.ocr],20,lime,780),gap=4)
    b.put(label("Yerel modeller görselleri telefonda okur. İnternet yalnızca dosyaları indirirken gerekir. Harici çeviri seçtiysen tanınan metin o hizmete gider.",15,muted),gap=12)
    fun mb(bytes:Long)=String.format(java.util.Locale.forLanguageTag("tr"),"%.1f MB",bytes/1000000.0)
    for(mode in listOf(3,4)) {
        val files=detectorPair(mode)
        val model=files.last()
        val missing=files.filterNot { it.exists(this) }.sumOf { it.bytes }
        val card=b.put(column().apply { background=round(panel,20);pad(16) },gap=18)
        card.put(label(if(mode==3) "PP-OCRv5 English Mobile" else "PP-OCRv6 Small",18,white,770))
        card.put(label(if(mode==3) "İngilizce metinler için. Seçince kaynak dili İngilizce olur." else
            "Çok dilli okuma. Kaynak dilini çeviri ayarlarından seç.",14,muted),gap=5)
        if(missing>0) {
            card.put(button(tr("İndir")+" · "+mb(missing),true) { modelTransfer(mode=mode) },gap=12)
        } else {
            fun choose(i:Int,title:String) {
                val active=options.ocr==i
                card.put(button(if(active) "✓  "+tr(title) else title,active) { selectEngine(i) },gap=8)
            }
            choose(mode,"Yalnız PaddleOCR")
            choose(mode+2,"ML Kit ile birlikte")
            card.put(button("Modeli kaldır") {
                AlertDialog.Builder(this).setMessage(tr("Bu modeli cihazdan kaldırmak istiyor musun?"))
                    .setNegativeButton(tr("Vazgeç"),null).setPositiveButton(tr("Kaldır")) { _,_ ->
                        fetch({ LocalPaddle.clear(this,model) }) {
                            if(model in detectorPair(options.ocr)) selectEngine(0) else modelScreen()
                        }
                    }.show()
            },gap=8)
        }
    }
    val pair=detectorPair(7)
    val missing=pair.filterNot { it.exists(this) }.sumOf { it.bytes }
    val dual=b.put(column().apply { background=round(panel,20);pad(16) },gap=18)
    dual.put(label(ocrLabels[7],17,white,770))
    dual.put(label("İngilizce metinler için. Seçince kaynak dili İngilizce olur.",14,muted),gap=5)
    if(missing>0) dual.put(button(tr("İndir")+" · "+mb(missing),true) { modelTransfer(mode=7) },gap=10)
    else dual.put(button((if(options.ocr==7) "✓  " else "")+tr("İki modeli birlikte kullan"),options.ocr==7) { selectEngine(7) },gap=10)
    val size=Model.entries.filter { it.exists(this) }.sumOf { it.bytes }
    b.put(label(tr("Cihazda")+" · "+mb(size)+"\n"+tr("Ortak metin bulucu PP-OCRv6 Small. İki motor birlikte çalışırsa pil tüketimi artabilir."),14,muted),gap=18)
    b.put(button("Model ZIP dosyası seç") {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),IMPORT_MODELS)
    },gap=12)
    if(options.ocr>=3) b.put(button("Google ML Kit’e dön") { selectEngine(0) },gap=8)
    b.put(label("PaddlePaddle · Apache 2.0\n"+tr("Modeller Hugging Face üzerinden indirilir. İndirmelerde dosya boyutu ve SHA-256 doğrulanır."),13,muted),gap=16)
}
