package com.kare

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.*
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SChapter
import kotlinx.coroutines.*
import java.util.zip.ZipInputStream

internal fun MainActivity.startDownload(s:Series,ch:SChapter,src:Source?=null) {
    val saved=Downloads.get(this,s,ch.url)?.takeIf { it.file!=null }
    var translate:Options?=null
    val tree=optionsStore.getString("folder",null)
    val current=if(tree==null) "Uygulama klasörü" else DocumentsContract.getTreeDocumentId(Uri.parse(tree))
    fun runDownload(dest:String?) {
        Downloads.enqueue(this,s,ch,src,dest,translate)
        val b=column().apply { pad(24,14) }
        b.put(label(ch.name,17,white,750))
        b.put(label(if(dest==null) "Uygulama klasörü" else DocumentsContract.getTreeDocumentId(Uri.parse(dest)),14,muted),gap=8)
        val bar=b.put(ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate=true },height=dp(18),gap=15)
        val status=b.put(label("Hazırlanıyor…",16,lime),gap=8)
        val dialog=AlertDialog.Builder(this).setTitle(s.title).setView(b)
            .setNegativeButton(tr("Gizle"),null).setPositiveButton(tr("Kuyruk")) { _,_->queue() }
            .setNeutralButton(tr("İptal et")) { _,_->Downloads.get(this,s,ch.url)?.let { Downloads.cancel(it) } }.show()
        val watcher=scope.launch {
            while(isActive && dialog.isShowing) {
                val t=Downloads.get(this@startDownload,s,ch.url) ?: break
                val value=Downloads.status(this@startDownload,t)
                status.text=ui(value)
                val parts=Regex("""(\d+) / (\d+)""").find(value)?.groupValues
                if(parts!=null) {
                    bar.isIndeterminate=false
                    bar.max=parts[2].toInt()
                    bar.setProgress(parts[1].toInt(),!optionsStore.getBoolean("reduceMotion",false))
                }
                if(!Downloads.running(t)) {
                    bar.isIndeterminate=false
                    bar.setProgress(if(t.file!=null && t.failure==null) bar.max else 0,true)
                    dialog.getButton(-3).isEnabled=false
                    dialog.getButton(-2).text=tr("Kapat")
                    break
                }
                delay(240)
            }
        }
        dialog.setOnDismissListener { watcher.cancel() }
    }
    val prompt=column().apply { pad(20,12) }
    val enabled=prompt.put(CheckBox(this).apply {
        text=ui("Bölümü çevir")+" · "+languageName(options.target)
        isChecked=saved!=null
        isEnabled=saved==null
    })
    prompt.put(label("Orijinal CBZ korunur. Çeviri ayrı bir dosyaya kaydedilir.",14,muted),gap=4)
    val warning=prompt.put(label(if(options.paddle.isNotBlank()) "Görseller PaddleOCR sunucuna, metinler seçtiğin çeviri hizmetine gönderilir."
        else if(options.provider!=0) "Okunan metin sağlayıcıya gider. API ücretli olabilir. Anahtar yalnızca bu oturumda tutulur."
        else "Görünen sayfalar cihazda çevrilir. Gerekli modeller bir kez indirilir.",14,lime),gap=10)
    warning.visibility=if(saved!=null) android.view.View.VISIBLE else android.view.View.GONE
    enabled.setOnCheckedChangeListener { _,checked ->
        warning.visibility=if(checked) android.view.View.VISIBLE else android.view.View.GONE
    }
    val choices=arrayOf(current,"Başka klasör seç…") + if(tree!=null) arrayOf("Uygulama klasörü") else emptyArray<String>()
    var index=0
    if(saved==null) prompt.put(selector(choices,0) { index=it },height=dp(54))
    AlertDialog.Builder(this).setTitle(ui(if(saved==null) "Bölüm nereye indirilsin?" else "Bölümü çevir"))
        .setView(ScrollView(this).apply { addView(prompt) })
        .setPositiveButton(ui(if(enabled.isChecked) "Çevir" else "İndir")) { _,_ ->
            if(enabled.isChecked) translate=options
            when(index) {
                0 -> runDownload(if(saved!=null) saved.destination else tree)
                1 -> {
                    afterFolder=::runDownload
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),23)
                }
                else -> runDownload(null)
            }
        }.setNegativeButton(ui("Vazgeç"),null).show()
}
internal fun MainActivity.checkDownloads() {
    val b=screen("İndirmeleri kontrol et",::settings)
    val state=b.put(label("CBZ dosyaları denetleniyor…",16,lime),gap=22)
    fetch({
        val tasks=Downloads.list(this).filter { it.file!=null }
        val bad=tasks.filter { t ->
            currentCoroutineContext().ensureActive()
            !runCatching {
                val input=contentResolver.openInputStream(Uri.parse(t.file!!)) ?: return@runCatching false
                ZipInputStream(input.buffered()).use { zip ->
                    var pages=0
                    var size=0L
                    val bytes=ByteArray(16384)
                    while(true) {
                        val entry=zip.nextEntry ?: break
                        if(entry.isDirectory) continue
                        var n=0
                        while(true) {
                            val read=zip.read(bytes)
                            if(read<0) break
                            n+=read;size+=read
                            require(size<=512L*1024*1024)
                        }
                        require(n>0)
                        pages++
                    }
                    pages>0
                }
            }.getOrDefault(false)
        }
        tasks.size to bad
    }) { (count,bad) ->
        state.text="$count "+tr("dosya")+" · ${bad.size} "+tr("Sorun")
        for(t in bad) b.put(label(t.series.title+" · "+t.name,15,white),gap=14)
        b.put(label("Erişilemeyen, boş veya bozuk arşivler listelenir. Dosyalar silinmez.",14,muted),gap=16)
        option(b,R.drawable.ic_download,"İndirme kuyruğu") { queue() }
    }
}
