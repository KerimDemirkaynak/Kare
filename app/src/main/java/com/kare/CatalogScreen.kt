package com.kare

import android.app.AlertDialog
import android.text.InputType
import android.view.*
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import java.io.File

class CatalogScreen(
    private val a:MainActivity,
    private val stores:Repositories,
    private val plugins:Plugins,
    private val back:()->Unit,
    private val open:(File)->Unit,
    private val confirm:(Plugin,()->Unit)->Unit
) {
    fun add() = with(a) {
        val input=field("https://…/index.min.json").apply {
            isSingleLine=true
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val body=column().apply {
            pad(20,12)
            put(label("Güvendiğin bir Mihon deposunun HTTPS bağlantısını yapıştır.",15,muted))
            put(input,gap=14)
        }
        AlertDialog.Builder(a).setTitle(tr("Depo ekle")).setView(body)
            .setPositiveButton(tr("Listeyi getir")) { _,_ -> load(input.text.toString()) }
            .setNegativeButton(tr("Vazgeç"),null).show()
    }

    private fun <T> request(message:String,task:suspend ()->T,done:(T)->Unit) {
        val dialog=AlertDialog.Builder(a).setMessage(tr(message)).setNegativeButton(tr("İptal"),null).show()
        val job=a.fetch(task) { dialog.dismiss(); done(it) }
        dialog.setOnCancelListener { job.cancel() }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { job.cancel(); dialog.dismiss() }
        job.invokeOnCompletion { a.runOnUiThread { dialog.dismiss() } }
    }

    fun load(url:String,known:Repo?=null) {
        request("Depo listesi alınıyor…",{ stores.load(url,known) }) { catalog ->
            val repo=catalog.repo
            if(known!=null) display(catalog)
            else {
                val key=if(repo.key.isBlank()) tr("Depo imza bilgisi sunmuyor. Her eklentinin imzasını ayrıca kontrol et.")
                    else tr("Yayıncının imzasıyla karşılaştır.")+"\nSHA-256\n${repo.key}"
                AlertDialog.Builder(a).setTitle(repo.name)
                    .setMessage("${extensionCount(catalog.items.size)}\n${repo.url}\n\n$key")
                    .setPositiveButton(tr("Depoyu ekle")) { _,_ -> stores.save(repo); display(catalog) }
                    .setNegativeButton(tr("Vazgeç"),null).show()
            }
        }
    }

    fun display(catalog:Catalog) = with(a) {
        val body=column().apply { pad(16,12) }
        show(body,back)
        body.put(row().apply {
            put(tool(R.drawable.ic_arrow_back,"Geri",back),dp(48),dp(48))
            put(label(catalog.repo.name,21,white,750).apply { maxLines=2 },0,wrap,1f,6)
            put(tool(R.drawable.ic_autorenew,"Listeyi yenile") { load(catalog.repo.url,catalog.repo) },dp(48),dp(48))
        })
        val search=body.put(field("Eklenti veya kaynak ara").apply { isSingleLine=true },gap=12)
        val languages=catalog.items.flatMap { it.languages }.filter { it.isNotBlank() }.distinct().sorted()
        val countLabel=label("",14,muted)
        val list=ListView(a)
        val installed=mutableMapOf<String,Long>()
        fun target(entry:Listing)=File(plugins.dir,entry.pkg+".apk")
        var rows=catalog.items
        val adapter=object:BaseAdapter() {
            override fun getCount()=rows.size
            override fun getItem(position:Int)=rows[position]
            override fun getItemId(position:Int)=position.toLong()
            override fun getView(position:Int,convertView:View?,parent:ViewGroup):View {
                val row=convertView as? LinearLayout ?: row().apply {
                    pad(6,12)
                    put(ExtensionIcon(a),dp(42),dp(42))
                    put(column().apply {
                        put(label("",17,white,720))
                        put(label("",13,muted).apply { maxLines=2 },gap=4)
                    },0,wrap,1f,12)
                    put(label("",15,lime,700),wrap,gap=10)
                }
                val item=getItem(position)
                val title=row.getChildAt(1) as LinearLayout
                (row.getChildAt(0) as ExtensionIcon).bind(if(item.pkg in installed) target(item) else null,item.icon)
                (title.getChildAt(0) as TextView).text=item.name
                val langs=item.languages.joinToString(", ").uppercase()
                (title.getChildAt(1) as TextView).text=listOfNotNull(langs.takeIf { it.isNotEmpty() },item.version,
                    if(item.adult) "18+" else null).joinToString("  ·  ")
                val version=installed[item.pkg]
                (row.getChildAt(2) as TextView).text=when {
                    version==null -> tr("İndir")
                    version<item.code -> tr("Güncelle")
                    else -> tr("Aç")
                }
                return row
            }
        }
        var lang:String?=null
        fun filter() {
            val q=search.text.toString().trim()
            rows=catalog.items.filter {
                (lang==null || lang in it.languages) &&
                    (it.name.contains(q,true) || it.aliases.contains(q,true) || it.pkg.contains(q,true))
            }
            countLabel.text=extensionCount(rows.size)
            adapter.notifyDataSetChanged()
            list.setSelection(0)
        }
        body.put(row().apply {
            put(selector((listOf("Tüm diller")+languages.map { languageName(it) }.map { it.uppercase() }).toTypedArray(),0) {
                lang=languages.getOrNull(it-1)
                filter()
            },0,dp(50),1f)
            put(countLabel,wrap)
        })
        body.put(list,full,0,1f)
        list.setRecyclerListener { row -> ((row as LinearLayout).getChildAt(0) as ExtensionIcon).release() }
        list.adapter=adapter
        search.doAfterTextChanged { filter() }
        filter()
        val files=plugins.installed()
        if(files.isNotEmpty()) fetch({
            files.associate { it.nameWithoutExtension to runCatching { plugins.installedVersion(it) }.getOrDefault(0L) }
        }) { installed.putAll(it); adapter.notifyDataSetChanged() }
        list.setOnItemClickListener { _,_,pos,_ ->
            val item=adapter.getItem(pos)
            if((installed[item.pkg] ?: 0)>=item.code) open(target(item))
            else request(tr("İndiriliyor")+"… · "+item.name,{ stores.download(plugins,catalog.repo,item) }) { candidate ->
                confirm(candidate) {
                    installed[item.pkg]=candidate.version
                    adapter.notifyDataSetChanged()
                    toast(tr("Eklenti eklendi.")+" · "+item.name)
                }
            }
        }
    }
}
