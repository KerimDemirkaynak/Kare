package com.kare

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.LruCache
import android.view.*
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Locale

internal const val PICK_FOLDER=30
internal data class LocalItem(val uri:Uri,val title:String,val directory:Boolean=false,val modified:Long=0) {
    val ext get()=title.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val image get()=!directory && ext in imageExt
    val readable get()=directory || image || ext in listOf("pdf","cbz","zip")
    companion object {
        private val imageExt=setOf("jpg","jpeg","png","webp","gif","avif","heif","heic","jxl","jp2","jpx","bmp")
    }
}

private val digits=Regex("[0-9]+")
internal fun localOrder(items:List<LocalItem>):List<LocalItem> {
    // Compare numeric runs by length then digits, even for long scan IDs.
    return items.filter { it.readable }.map { file ->
        file to digits.replace(file.title.lowercase(Locale.ROOT)) { match ->
            val value=match.value.trimStart('0').ifEmpty { "0" }
            value.length.toString().padStart(6,'0')+value
        }
    }.sortedWith(compareByDescending<Pair<LocalItem,String>> { it.first.directory }
        .thenBy { it.second }.thenBy { it.first.title }).map { it.first }
}

internal fun Context.childrenOf(tree:Uri,parent:String):List<LocalItem> {
    val uri=DocumentsContract.buildChildDocumentsUriUsingTree(tree,parent)
    val projection=arrayOf(Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE,Document.COLUMN_LAST_MODIFIED)
    val files=mutableListOf<LocalItem>()
    val cursor=contentResolver.query(uri,projection,null,null,null) ?: error("Klasör okunamadı.")
    cursor.use {
        while(it.moveToNext()) {
            val id=it.getString(0) ?: continue
            val name=it.getString(1) ?: continue
            if(name.startsWith(".") || id==parent) continue
            val path=DocumentsContract.buildDocumentUriUsingTree(tree,id)
            files+=LocalItem(path,name,it.getString(2)==Document.MIME_TYPE_DIR,it.getLong(3))
        }
    }
    return localOrder(files)
}

private val Context.roots get()=getSharedPreferences("local-folders",0)
private val Context.positions get()=getSharedPreferences("local-cursors",0)
internal fun MainActivity.chooseFolder() {
    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),PICK_FOLDER)
}

internal fun MainActivity.receiveFolder(tree:Uri) {
    if(!DocumentsContract.isTreeUri(tree)) { toast("Bir klasör seç.");return }
    try { contentResolver.takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    catch(_:SecurityException) { toast("Klasöre kalıcı okuma izni verilmedi.");return }
    val id=DocumentsContract.getTreeDocumentId(tree)
    val folder=DocumentsContract.buildDocumentUriUsingTree(tree,id)
    fetch({
        runCatching {
            contentResolver.query(folder,arrayOf(Document.COLUMN_DISPLAY_NAME),null,null,null)?.use {
                if(it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: id.substringAfterLast('/').substringAfterLast(':').ifBlank { "Klasör" }
    }) { title ->
        roots.edit().putString(tree.toString(),title).apply()
        openFolder(tree,listOf(id to title))
    }
}

private class LocalCover(val a:MainActivity):ImageView(a) {
    private var job:Job?=null
    private val fallback=R.drawable.ic_folder
    companion object {
        val reads=Semaphore(3)
        val memory=object:LruCache<String,Bitmap>(6*1024*1024) {
            override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
        }
    }
    init { background=a.round(panel,8);clipToOutline=true }
    fun bind(item:LocalItem,root:Boolean=false) {
        job?.cancel()
        setColorFilter(lime)
        scaleType=ScaleType.CENTER_INSIDE
        setImageResource(if(item.directory) fallback else if(item.image) R.drawable.ic_image else R.drawable.ic_book)
        if(!item.image && !root) return
        job=a.scope.launch {
            try {
                val bmp=withContext(Dispatchers.IO) {
                    reads.withPermit {
                        val pic=if(root) a.childrenOf(item.uri,DocumentsContract.getTreeDocumentId(item.uri)).firstOrNull { it.image } else item
                        pic ?: return@withPermit null
                        val key=pic.uri.toString()+"@"+pic.modified
                        memory.get(key)?.let { return@withPermit it }
                        val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true;inSampleSize=1 }
                        a.contentResolver.openInputStream(pic.uri)?.use { BitmapFactory.decodeStream(it,null,opts) }
                        if(opts.outWidth<1 || opts.outHeight<1) return@withPermit null
                        while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize>360) opts.inSampleSize*=2
                        opts.inJustDecodeBounds=false
                        a.contentResolver.openInputStream(pic.uri)?.use { BitmapFactory.decodeStream(it,null,opts) }
                            ?.also { memory.put(key,it) }
                    }
                }
                if(bmp!=null) { clearColorFilter();scaleType=ScaleType.CENTER_CROP;setImageBitmap(bmp) }
            } catch(e:CancellationException) { throw e }
              catch(_:Exception) { /* Leave an icon for unsupported thumbnail formats. */ }
        }
    }
}

private class FolderRow(private val a:MainActivity):LinearLayout(a) {
    private val image=LocalCover(a)
    private val title=a.label("",16,white,710).apply { maxLines=2;ellipsize=TextUtils.TruncateAt.END }
    private val info=a.label("",13,muted).apply { maxLines=2;ellipsize=TextUtils.TruncateAt.MIDDLE }
    private val marker=a.label("",14,lime,700)
    init {
        gravity=Gravity.CENTER_VERTICAL
        pad(16,7)
        put(image,a.dp(50),a.dp(68))
        put(a.column().apply { put(title);put(info,gap=5) },0,wrap,1f,14)
        put(marker,wrap,gap=9)
    }
    fun bind(item:LocalItem,roots:Boolean,selected:Boolean) {
        image.bind(item,roots)
        title.text=item.title
        title.setTextColor(if(selected) lime else white)
        info.text=when {
            roots -> DocumentsContract.getTreeDocumentId(item.uri).replace("primary:",tr("Dahili depolama")+" / ")
            item.directory -> tr("Klasör")
            else -> listOfNotNull(item.ext.uppercase(Locale.ROOT),
                if(item.modified>0) DateFormat.getDateFormat(a).format(java.util.Date(item.modified)) else null).joinToString("  ·  ")
        }
        marker.text=if(selected) tr("Kaldığın yer") else if(item.directory) "›" else ""
    }
}

internal fun MainActivity.folders() {
    val items=roots.all.map { LocalItem(Uri.parse(it.key),it.value.toString(),true) }.sortedBy { it.title }
    folderList(null,emptyList(),items)
}

private fun MainActivity.openFolder(tree:Uri,path:List<Pair<String,String>>,position:Int=0) {
    val root=column()
    fun back() { if(path.size==1) folders() else openFolder(tree,path.dropLast(1)) }
    show(root,::back)
    root.put(header(path.last().second,::back))
    val state=root.put(label("Klasör okunuyor…",15,muted).apply { pad(18) })
    scope.launch {
        try {
            val files=withContext(Dispatchers.IO) { childrenOf(tree,path.last().first) }
            folderList(tree,path,files,position)
        } catch(e:CancellationException) { throw e }
          catch(_:Exception) {
            state.text=tr("Klasör taşınmış veya okuma izni kaldırılmış olabilir.")
            root.put(button("Yeniden seç",true,::chooseFolder))
        }
    }
}

internal fun MainActivity.folderList(tree:Uri?,path:List<Pair<String,String>>,files:List<LocalItem>,position:Int=0) {
    val root=column()
    val rootsView=tree==null
    fun back() {
        when {
            tree==null -> home()
            path.size<=1 -> folders()
            else -> openFolder(tree,path.dropLast(1))
        }
    }
    show(root,::back)
    val title=path.lastOrNull()?.second ?: "Klasörlerim"
    val key=if(tree==null) "" else digest(tree.toString()+"|"+path.last().first)
    val last=positions.getString(key,null)
    val images=files.filter { it.image }
    val resume=images.indexOfFirst { it.uri.toString()==last }
    val list=ListView(this).apply { divider=null }
    val input=field("Klasörde ara").apply { visibility=View.GONE;isSingleLine=true }
    fun reload() {
        if(tree==null) folders() else openFolder(tree,path,list.firstVisiblePosition)
    }
    fun open(item:LocalItem) {
        when {
            tree==null -> openFolder(item.uri,listOf(DocumentsContract.getTreeDocumentId(item.uri) to item.title))
            item.directory -> openFolder(tree,path+(DocumentsContract.getDocumentId(item.uri) to item.title))
            item.image -> {
                val start=images.indexOf(item).coerceAtLeast(0)
                val base=start/2500*2500
                val pages=images.subList(base,minOf(base+2500,images.size))
                val book=Book(title,pages.size,"folder/$key/$base",seriesKey="folder/$key",initialPage=start-base,
                    onRead={ index,_ -> positions.edit().putString(key,pages[index].uri.toString()).apply() }
                ) { index -> decode(contentResolver.openInputStream(pages[index].uri) ?: error("Görsel açılamadı.")) }
                openReader(book,::reload)
            }
            else -> fetch({ localBook(this,listOf(item.uri)) }) { openReader(it,::reload) }
        }
    }
    root.put(header(title,::back).apply {
        put(tool(R.drawable.ic_search,"Klasörde ara") { searchToggle(input) },dp(46),dp(46))
        if(rootsView) put(tool(R.drawable.ic_add,"Klasör ekle",::chooseFolder),dp(46),dp(46))
        else put(tool(R.drawable.ic_autorenew,"Yenile",::reload),dp(46),dp(46))
    })
    root.put(row().apply { pad(16,0);put(input) })
    val summary=if(tree==null) {
        if(files.isEmpty()) "Klasör seçerek içindeki görselleri, PDF ve CBZ dosyalarını doğrudan okuyabilirsin."
        else "Listeden çıkarmak için klasöre uzun bas. Dosyaların korunur."
    } else {
        val dirs=files.count { it.directory }
        "${path.joinToString(" / ") { it.second }}\n$dirs ${tr("klasör")}  ·  ${files.size-dirs} ${tr("dosya")}"
    }
    root.put(label(summary,14,muted).apply { pad(16,10); maxLines=3;ellipsize=TextUtils.TruncateAt.MIDDLE })
    if(images.isNotEmpty()) root.put(row().apply {
        pad(16,6)
        put(button(if(resume>=0) tr("Devam et")+" · ${resume+1} / ${images.size}" else tr("Okumaya başla")+" · ${images.size} "+tr("görsel"),true) {
            open(images[resume.coerceAtLeast(0)])
        },0,dp(48),1f)
    })
    if(rootsView && files.isEmpty()) root.put(row().apply { pad(16,10);put(button("Klasör ekle",true,::chooseFolder)) })
    var visible=files
    val adapter=object:BaseAdapter() {
        override fun getCount()=visible.size
        override fun getItem(i:Int)=visible[i]
        override fun getItemId(i:Int)=i.toLong()
        override fun getView(i:Int,old:View?,parent:ViewGroup):View {
            val item=getItem(i)
            return (old as? FolderRow ?: FolderRow(this@folderList)).apply {
                bind(item,rootsView,item.uri.toString()==last)
            }
        }
    }
    list.adapter=adapter
    list.setOnItemClickListener { _,_,i,_ -> open(visible[i]) }
    if(rootsView) list.setOnItemLongClickListener { _,_,i,_ ->
        val item=visible[i]
        AlertDialog.Builder(this).setTitle(item.title).setMessage(tr("Bu klasör listeden çıkarılsın mı? Dosyaların silinmez."))
            .setPositiveButton(tr("Çıkar")) { _,_ ->
                roots.edit().remove(item.uri.toString()).apply()
                val used=optionsStore.getString("folder",null)==item.uri.toString() ||
                    Downloads.list(this).any { it.file?.startsWith(item.uri.toString()+"/")==true }
                if(!used) runCatching { contentResolver.releasePersistableUriPermission(item.uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                folders()
            }.setNegativeButton(tr("Vazgeç"),null).show()
        true
    }
    input.doAfterTextChanged { term ->
        visible=files.filter { it.title.contains(term.toString(),ignoreCase=true) }
        adapter.notifyDataSetChanged()
    }
    root.put(list,full,0,1f)
    if(position>0) list.setSelection(position.coerceAtMost(maxOf(0,files.lastIndex)))
    if(rootsView) dock(-1,list)
}
