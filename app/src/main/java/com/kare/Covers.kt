package com.kare

import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.LruCache
import android.view.*
import android.widget.*
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import kotlin.math.max

internal object Covers {
    private val memory=object:LruCache<String,Bitmap>(12*1024*1024) {
        override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
    }
    private val slots=Semaphore(4)
    private val palette=listOf(0xff244146,0xff473051,0xff483532,0xff24385a,0xff38462a)
    fun color(s:Series)=palette[Math.floorMod(s.title.hashCode(),palette.size)].toInt()
    fun bind(a:MainActivity,view:ImageView,s:Series,source:Source?,onImage:((Bitmap)->Unit)?=null) {
        (view.tag as? Job)?.cancel()
        view.setImageDrawable(null)
        val url=s.cover?.takeIf(String::isNotBlank) ?: return
        val key=digest(s.key)
        val token=key+url
        fun set(b:Bitmap) { view.setImageBitmap(b); onImage?.invoke(b) }
        memory.get(token)?.let { set(it);return }
        view.tag=a.scope.launch {
            val result=try {
                withContext(Dispatchers.IO) { slots.withPermit {
                    val dir=File(a.cacheDir,"covers")
                    val file=File(dir,key+".webp")
                    val cached=if(file.isFile) BitmapFactory.decodeFile(file.path) else null
                    if(cached!=null && (source==null || System.currentTimeMillis()-file.lastModified()<86400000L)) return@withPermit cached
                    if(source==null) return@withPermit null
                    val http=source as? HttpSource
                    val target=url.toHttpUrlOrNull() ?: http?.baseUrl?.toHttpUrlOrNull()?.resolve(url)
                    if(target==null || !target.isHttps) return@withPermit cached
                    val request=Request.Builder().url(target).apply {
                        if(http!=null) headers(http.headers)
                    }.build()
                    val client=http?.client ?: (a.application as KareApp).network.client
                    val raw=client.newCall(request).awaitSuccess().use { decode(it.body.byteStream()) }
                    val factor=max(raw.width/420f,raw.height/680f).coerceAtLeast(1f)
                    val bmp=Bitmap.createScaledBitmap(raw,(raw.width/factor).toInt().coerceAtLeast(1),
                        (raw.height/factor).toInt().coerceAtLeast(1),true)
                    if(raw!==bmp) raw.recycle()
                    if(a.shelf.find(s.key)!=null) cache(a,s,bmp)
                    bmp
                } }
            } catch(e:CancellationException) { throw e }
              catch(_:Exception) { null } catch(_:LinkageError) { null }
            if(result!=null) { memory.put(token,result); set(result) }
        }
    }
    fun remember(a:MainActivity,s:Series) {
        val image=memory.get(digest(s.key)+s.cover) ?: return
        a.scope.launch(Dispatchers.IO) { cache(a,s,image) }
    }
    @Suppress("DEPRECATION")
    private fun cache(a:MainActivity,s:Series,image:Bitmap) {
        runCatching {
            val dir=File(a.cacheDir,"covers").apply { mkdirs() }
            val file=File(dir,digest(s.key)+".webp")
            if(file.exists() && System.currentTimeMillis()-file.lastModified()<86400000L) return
            val tmp=File.createTempFile("thumb",".tmp",dir)
            try {
                tmp.outputStream().use { check(image.compress(Bitmap.CompressFormat.WEBP,84,it)) }
                tmp.renameTo(file)
            } finally { tmp.delete() }
            val files=dir.listFiles()?.filter { it.extension=="webp" }.orEmpty()
            if(files.size>450) files.sortedBy { it.lastModified() }.take(files.size-425).forEach { it.delete() }
        }
    }
}

internal class CoverGrid(val a:MainActivity,val source:Source?,val choose:(Series)->Unit):GridView(a) {
    var rows:List<Series> = emptyList()
    private val settings=a.getSharedPreferences("display",0)
    private val densityKey=if(source==null) "shelfDense" else "catalogDense"
    private var dense=settings.getBoolean(densityKey,false)
    private val cards=object:BaseAdapter() {
        override fun getCount()=rows.size
        override fun getItem(i:Int)=rows[i]
        override fun getItemId(i:Int)=i.toLong()
        override fun getView(i:Int,old:View?,parent:ViewGroup):View {
            val card=old as? CoverCard ?: CoverCard(a)
            card.bind(rows[i],source,dense)
            return card
        }
    }
    init {
        pad(14,8)
        clipToPadding=false
        horizontalSpacing=a.dp(10)
        verticalSpacing=a.dp(13)
        numColumns=if(a.largeScreen) (if(dense) 6 else 4) else if(dense) 3 else 2
        stretchMode=STRETCH_COLUMN_WIDTH
        isVerticalScrollBarEnabled=false
        selector=android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        adapter=cards
        onItemClickListener=OnItemClickListener { _,_,i,_ -> rows.getOrNull(i)?.let(choose) }
    }
    fun toggle() {
        dense=!dense
        settings.edit().putBoolean(densityKey,dense).apply()
        numColumns=if(a.largeScreen) (if(dense) 6 else 4) else if(dense) 3 else 2
        cards.notifyDataSetChanged()
    }
    fun display(data:List<Series>) { rows=data; cards.notifyDataSetChanged() }
}

internal class CoverCard(val a:MainActivity):FrameLayout(a) {
    private val initial=a.label("",46,0x55ffffff,850).apply { gravity=Gravity.CENTER }
    private val image=ImageView(a).apply { scaleType=ImageView.ScaleType.CENTER_CROP }
    private val title=a.label("",15,Color.WHITE,750).apply { maxLines=2;ellipsize=TextUtils.TruncateAt.END }
    private val sub=a.label("",12,Color.WHITE,640).apply { isSingleLine=true;ellipsize=TextUtils.TruncateAt.END }
    private val badge=a.label("",12,ink,800).apply { background=a.round(lime,7); pad(7,4) }
    init {
        clipToOutline=true
        addView(initial,full,full)
        addView(image,full,full)
        addView(View(a).apply { background=GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
            intArrayOf(0xfa080a0c.toInt(),0xca080a0c.toInt(),0x35080a0c,0,0)) },full,full)
        addView(a.column().apply {
            pad(10)
            put(title);put(sub,gap=3)
        },LayoutParams(full,wrap,Gravity.BOTTOM))
        addView(badge,LayoutParams(wrap,wrap,Gravity.TOP or Gravity.START).apply { topMargin=a.dp(8);marginStart=a.dp(8) })
        foreground=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff),null,null)
    }
    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) =
        super.onMeasure(widthMeasureSpec,MeasureSpec.makeMeasureSpec((MeasureSpec.getSize(widthMeasureSpec)*1.47).toInt(),MeasureSpec.EXACTLY))
    fun bind(s:Series,source:Source?,dense:Boolean) {
        background=a.round(Covers.color(s),11)
        title.text=s.title
        title.textSize=if(dense) 13f else 15f
        initial.text=s.title.take(1).uppercase()
        sub.text=if(s.visited>0) listOfNotNull(s.chapterName,tr("s.")+" ${s.page+1}").joinToString(" · ") else ""
        sub.visibility=if(sub.text.isBlank()) GONE else VISIBLE
        badge.text=when {
            s.saved==0L -> ""
            source!=null -> "✓"
            s.unread>0 -> s.unread.toString()
            else -> ""
        }
        badge.visibility=if(badge.text.isBlank()) GONE else VISIBLE
        badge.contentDescription=if(source!=null) tr("Kitaplıkta") else "${s.unread} "+tr("Okunmamış bölümler")
        Covers.bind(a,image,s,source)
    }
}
