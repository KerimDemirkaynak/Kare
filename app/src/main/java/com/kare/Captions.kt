package com.kare

import android.graphics.*
import kotlin.math.*
import kotlinx.coroutines.CancellationException

// Negative copy for OCR only. Preserve page coordinates for both engines.
internal suspend fun readCaptions(image:Bitmap, read:suspend (Bitmap)->List<Fragment>):List<Fragment> {
    val first=read(image)
    var dark=0
    var total=0
    for(y in 0 until image.height step max(1,image.height/90)) {
        var row=0
        var count=0
        for(x in 0 until image.width step max(1,image.width/64)) {
            if(light(image.getPixel(x,y))<94) row++
            count++
        }
        if(row>.56*count) dark++
        total++
    }
    if(dark==0 || (first.isNotEmpty() && dark<total*.05)) return first
    val negative=Bitmap.createBitmap(image.width,image.height,Bitmap.Config.ARGB_8888)
    return try {
        Canvas(negative).drawBitmap(image,0f,0f,Paint().apply {
            colorFilter=ColorMatrixColorFilter(floatArrayOf(
                -.36f,-.72f,-.12f,0f,276f, -.36f,-.72f,-.12f,0f,276f,
                -.36f,-.72f,-.12f,0f,276f, 0f,0f,0f,1f,0f))
        })
        val extra=read(negative).filter {
            val b=it.box
            if(!Rect(0,0,image.width,image.height).contains(b) || b.isEmpty) false
            else (0..8).count { i ->
                light(image.getPixel(b.left+(b.width()-1)*i/8,(b.top-2).coerceAtLeast(0)))<128
            }>=5
        }
        mergeReadings(first,extra)
    } catch(e:CancellationException) { throw e }
    catch(e:Exception) { first }
    finally { negative.recycle() }
}

// Text without a closed contour. Require contrast in the recognized lines,
// then cluster by baseline, line spacing and alignment, never by page color.
internal fun captions(pixels:IntArray,w:Int,h:Int,input:List<Fragment>,used:List<Balloon>):List<Balloon> {
    data class Line(val f:Fragment,val bg:Int)
    val lines=mutableListOf<Line>()
    for(f in input.sortedWith(compareBy<Fragment>{it.box.top}.thenBy{it.box.left})) {
        val b=f.box
        if(f.vertical || b.width()<8 || b.height()<6 || f.confidence<.28f ||
            !Rect(0,0,w,h).contains(b) || !f.text.any(Char::isLetter) ||
            used.any { it.area.contains(b.centerX(),b.centerY()) || it.lines.any { r -> r.contains(b.centerX(),b.centerY()) } }) continue
        val sample=ArrayList<Int>()
        for(y in b.top until b.bottom step max(1,b.height()/32))
            for(x in b.left until b.right step max(1,b.width()/144)) sample+=pixels[y*w+x]
        sample.sortBy(::light)
        val lo=sample[sample.size/18]
        val hi=sample[sample.size*17/18]
        if(light(hi)-light(lo)<66) continue
        val surround=(0..31).flatMap { i ->
            val x=b.left+(b.width()-1)*i/31
            listOf(pixels[(b.top-2).coerceAtLeast(0)*w+x],pixels[min(h-1,b.bottom+1)*w+x])
        }.map(::light).sorted()[32]
        val bg=if(surround<(light(lo)+light(hi))/2) lo else hi
        lines+=Line(f,bg)
    }
    val groups=mutableListOf<MutableList<Line>>()
    for(line in lines) {
        val b=line.f.box
        val neighbor=groups.lastOrNull { g ->
            val a=g.last().f.box
            val size=max(a.height(),b.height())
            val gap=max(a.left,b.left)-min(a.right,b.right)
            abs(light(g.last().bg)-light(line.bg))<62 &&
                min(a.height(),b.height())>=size*.48 &&
                if(abs(a.centerY()-b.centerY())<size*.42) gap in 0..size
                else b.top-a.bottom<=size*.85 && gap<0 &&
                    (abs(a.centerX()-b.centerX())<max(a.width(),b.width())*.44 || abs(a.left-b.left)<size)
        }
        if(neighbor==null) groups.add(mutableListOf(line)) else neighbor.add(line)
    }
    return groups.mapNotNull { g ->
        val ordered=g.sortedWith(compareBy<Line>{it.f.box.centerY()/max(1,g.first().f.box.height()/2)}.thenBy{it.f.box.left})
        val text=ordered.joinToString(" ") { it.f.text.trim() }.replace(Regex("(?<=\\p{L})- (?=\\p{L})"),"")
        if(text.count(Char::isLetter)<3 && text.none { it.code>0x300 && it.isLetter() }) return@mapNotNull null
        val boxes=g.map { it.f.box }
        val area=Rect().apply { boxes.forEach { union(it) } }
        val size=boxes.map { it.height() }.average().toFloat()
        if(light(g.first().bg)<=245) area.inset(-(size*.38f).toInt(),-(size*.24f).toInt())
        area.intersect(0,0,w,h)
        val bg=g.first().bg
        if(light(bg)>245) {
            // Grow into verified empty paper only. Do not expand through an
            // outline or into another caption on the same contour.
            val expanded=Rect(area)
            for(d in 1..(size*.68f).toInt()) {
                expanded.inset(-1,-1)
                if(!Rect(0,0,w,h).contains(expanded)) break
                val left=expanded.left;val right=expanded.right-1
                val top=expanded.top;val bottom=expanded.bottom-1
                if((left..right).any { light(pixels[top*w+it])<225 || light(pixels[bottom*w+it])<225 } ||
                    (top..bottom).any { light(pixels[it*w+left])<225 || light(pixels[it*w+right])<225 }) break
                area.set(expanded)
            }
        }
        val face=if(g.size>=4 && light(bg)>220) 2 else 1
        Balloon(text,boxes,area,bg,IntArray(area.height()){area.width()},font=face,
            referenceSize=size,caption=true)
    }
}

// Reconstruct only high-contrast strokes from nearby background samples.
// The soft colored glow behind white lettering stays in the image.
internal fun clearCaption(bitmap:Bitmap,box:Rect,paper:Int) {
    val pad=(box.height()/10).coerceIn(2,5)
    val r=Rect(box).apply { inset(-pad,-pad); intersect(0,0,bitmap.width,bitmap.height) }
    val w=r.width()
    val h=r.height()
    val src=IntArray(w*h)
    bitmap.getPixels(src,0,w,r.left,r.top,w,h)
    val out=src.copyOf()
    val base=light(paper)
    val sign=if(base<140) 1 else -1
    val mask=BooleanArray(src.size){(light(src[it])-base)*sign>28}
    val reach=(h/2).coerceIn(4,48)
    for(i in src.indices) {
        if(!mask[i]) continue
        val x=i%w
        val y=i/w
        var red=0f; var green=0f; var blue=0f; var total=0f
        fun ray(dx:Int,dy:Int) {
            for(d in 1..reach) {
                val xx=x+dx*d; val yy=y+dy*d
                if(xx !in 0 until w || yy !in 0 until h) return
                val j=yy*w+xx
                if(mask[j]) continue
                val weight=1f/(d*d)
                red+=Color.red(src[j])*weight
                green+=Color.green(src[j])*weight
                blue+=Color.blue(src[j])*weight
                total+=weight
                return
            }
        }
        ray(1,0); ray(-1,0); ray(0,1); ray(0,-1)
        if(total>0f) out[i]=Color.rgb((red/total).roundToInt(),(green/total).roundToInt(),(blue/total).roundToInt())
    }
    bitmap.setPixels(out,0,w,r.left,r.top,w,h)
}

// A colored halo on an otherwise dark, even background belongs to the
// lettering. Check the surrounding strip before removing the old glow.
internal fun replaceGlow(bitmap:Bitmap,b:Balloon):Int? {
    if(light(b.paper)>72) return null
    val bounds=Rect().apply { b.lines.forEach { union(it) } }
    val margin=(b.referenceSize*.7f).toInt().coerceIn(5,36)
    bounds.inset(-margin,-margin)
    if(!Rect(0,0,bitmap.width,bitmap.height).contains(bounds)) return null
    val w=bounds.width(); val h=bounds.height()
    val px=IntArray(w*h)
    bitmap.getPixels(px,0,w,bounds.left,bounds.top,w,h)
    val border=(0 until w step max(1,w/80)).flatMap { x -> listOf(px[x],px[w*(h-1)+x]) }
    fun diff(v:Int,u:Int)=maxOf(abs(Color.red(v)-Color.red(u)),abs(Color.green(v)-Color.green(u)),abs(Color.blue(v)-Color.blue(u)))
    if(light(border.first())>55 || border.any { diff(it,border.first())>18 }) return null
    var n=0;var red=0L;var green=0L;var blue=0L
    for(c in px) {
        val r=Color.red(c);val g=Color.green(c);val bl=Color.blue(c)
        if(maxOf(r,g,bl)-minOf(r,g,bl)>50 && light(c)<145) {
            red+=r;green+=g;blue+=bl;n++
        }
    }
    if(n<px.size*.025) return null
    val glow=Color.rgb((red/n).toInt(),(green/n).toInt(),(blue/n).toInt())
    val strength=215f/maxOf(Color.red(glow),Color.green(glow),Color.blue(glow))
    for(x in 0 until w) {
        val top=px[x];val bottom=px[w*(h-1)+x]
        for(y in 1 until h-1) {
            val i=y*w+x
            if(diff(px[i],top)<6) continue
            val t=y.toFloat()/(h-1)
            px[i]=Color.rgb((Color.red(top)*(1-t)+Color.red(bottom)*t).roundToInt(),
                (Color.green(top)*(1-t)+Color.green(bottom)*t).roundToInt(),
                (Color.blue(top)*(1-t)+Color.blue(bottom)*t).roundToInt())
        }
    }
    bitmap.setPixels(px,0,w,bounds.left,bounds.top,w,h)
    return Color.rgb((strength*Color.red(glow)).toInt(),(strength*Color.green(glow)).toInt(),(strength*Color.blue(glow)).toInt())
}

// Infer a horizontal screentone from both sides of the type. On a striped
// panel the matching neighbors, rather than the white halo, are the paper.
internal fun repairTone(bitmap:Bitmap,box:Rect):Boolean {
    val b=Rect(box)
    val margin=(min(box.height(),box.width())/8).coerceIn(2,5)
    b.inset(-margin,-margin)
    if(b.left<7 || b.right>bitmap.width-7 || b.top<0 || b.bottom>bitmap.height || b.height()<9) return false
    val stride=b.width()+14
    val rows=IntArray(stride*b.height())
    bitmap.getPixels(rows,0,stride,b.left-7,b.top,stride,b.height())
    fun shade(x:Int,y:Int)=light(rows[y*stride+x])
    // A solid vertical stroke between text and side samples is a frame,
    // even if the background outside both sides has matching stripes.
    for(x in (0..8)+(stride-9 until stride)) {
        var run=0
        for(y in 0 until b.height()) {
            run=if(shade(x,y)<115) run+1 else 0
            if(run>=max(8,b.height()*2/3)) return false
        }
    }
    val left=IntArray(b.height())
    val right=IntArray(b.height())
    var consistent=0
    var stripes=0
    for(y in left.indices) {
        left[y]=(0..6).map { shade(it,y) }.sorted()[3]
        right[y]=(1..7).map { shade(stride-it,y) }.sorted()[3]
        if(abs(left[y]-right[y])<35) consistent++
        if(y>0 && abs(left[y]-left[y-1])>35 && abs(right[y]-right[y-1])>35 &&
            (left[y]-left[y-1])*(right[y]-right[y-1])>0) stripes++
    }
    if(consistent<left.size*.63 || stripes<max(3,left.size/6)) return false
    for(y in left.indices) {
        if(abs(left[y]-right[y])>55) continue
        for(x in 7 until stride-7) {
            val v=left[y]+(right[y]-left[y])*(x-7)/b.width()
            if(left[y]==right[y] || abs(shade(x,y)-v)>12) rows[y*stride+x]=Color.rgb(v,v,v)
        }
    }
    bitmap.setPixels(rows,7,stride,b.left,b.top,b.width(),b.height())
    return true
}
