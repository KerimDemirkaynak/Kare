package com.kare

import android.graphics.*
import kotlin.math.*

// Extract islands of ink completely surrounded by the connected paper. An outline,
// a tail or a panel divider has a path out of the contour and is never a glyph.
internal fun enclosedInk(outer:Rect,stride:Int,marks:IntArray,stamp:Int,queue:IntArray):List<Rect> {
    val w=outer.width()
    val h=outer.height()
    if(w*h>queue.size) return emptyList()
    val seen=BooleanArray(w*h)
    var end=0
    fun visit(i:Int) {
        if(seen[i]) return
        seen[i]=true
        if(marks[(outer.top+i/w)*stride+outer.left+i%w]!=stamp) queue[end++]=i
    }
    fun expand() {
        var start=0
        while(start<end) {
            val i=queue[start++]
            if(i%w!=0) visit(i-1)
            if(i%w!=w-1) visit(i+1)
            if(i>=w) visit(i-w)
            if(i+w<seen.size) visit(i+w)
        }
    }
    for(x in 0 until w) { visit(x); visit(w*(h-1)+x) }
    for(y in 0 until h) { visit(y*w); visit(y*w+w-1) }
    expand()
    val ink=mutableListOf<Rect>()
    for(i in seen.indices) {
        if(seen[i]) continue
        end=0
        visit(i)
        if(end==0) continue
        expand()
        if(end<5) continue
        val r=Rect()
        for(j in 0 until end) {
            val x=outer.left+queue[j]%w
            val y=outer.top+queue[j]/w
            r.union(x,y,x+1,y+1)
        }
        if(r.height()>=2 && r.width()>=2) ink+=r
    }
    return ink
}

// Recover lettering clipped by the recognizer and look for missing words.
// A broad OCR line must not bring a second speech bubble into the crop.
internal fun textIslands(ink:List<Rect>,body:Rect,lines:List<Rect>):List<Rect> {
    val em=lines.map { min(it.height(),it.width()) }.sorted()[lines.size/2].coerceAtLeast(6)
    val pool=ink.filter { glyph ->
        (body.contains(glyph.centerX(),glyph.centerY()) || lines.any { it.contains(glyph.centerX(),glyph.centerY()) }) &&
        glyph.height()<=em*5 && glyph.width()<=em*12 &&
        (glyph.height()>=em*.12 || glyph.width()>=em*.15) }.toMutableList()
    if(pool.size>550) return emptyList()
    val included=mutableListOf<Rect>()
    val frontier=ArrayDeque(lines)
    while(frontier.isNotEmpty()) {
        val last=frontier.removeFirst()
        val iter=pool.iterator()
        while(iter.hasNext()) {
            val next=iter.next()
            val dx=max(next.left,last.left)-min(next.right,last.right)
            val dy=max(next.top,last.top)-min(next.bottom,last.bottom)
            if(dx<em*.66 && dy<em*.68 && min(dx,dy)<em*.22) {
                iter.remove()
                included+=next
                frontier.add(next)
            }
        }
    }
    return included
}

internal fun missingInk(ink:List<Rect>,lines:List<Rect>):Boolean {
    val outside=ink.filter { glyph -> lines.none { it.contains(glyph.centerX(),glyph.centerY()) } }
    val size=lines.map { min(it.width(),it.height()) }.average()
    return outside.sumOf { it.width()*it.height() }>size*size*.35
}

// The second pass sees only the candidate's black-on-white lettering, at a
// useful scale and with a quiet margin. The source page is never modified.
suspend fun recoverLines(source:Bitmap,first:List<Balloon>,scan:suspend (Bitmap)->List<Fragment>):List<Balloon> {
    var remaining=18
    return first.mapNotNull { b ->
        if(b.displayCaption) return@mapNotNull b
        if(b.letterInk!=null) return@mapNotNull rereadLettering(source,b,scan)
        val ink=b.retry ?: return@mapNotNull b
        fun fallback():Balloon? {
            // Keep a good first read only if it accounts for nearly all ink.
            val covered=ink.filter { g -> b.recognized.any { it.contains(g.centerX(),g.centerY()) } }
            val area=ink.sumOf { it.width()*it.height() }
            if(b.original.count(Char::isLetter)<3 || covered.sumOf { it.width()*it.height() }<area*.85) return null
            return b.copy(retry=null)
        }
        if(remaining--<=0) return@mapNotNull fallback()
        val bounds=Rect().apply { ink.forEach { union(it) } }
        val scale=min(3f,1000f/max(bounds.width(),bounds.height()))
        val bitmap=Bitmap.createBitmap(ceil(bounds.width()*scale).toInt()+32,
            ceil(bounds.height()*scale).toInt()+32,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        val canvas=Canvas(bitmap)
        val paint=Paint(Paint.FILTER_BITMAP_FLAG)
        if(Color.green(b.paper)<128) paint.colorFilter=ColorMatrixColorFilter(floatArrayOf(
            -1f,0f,0f,0f,255f,0f,-1f,0f,0f,255f,0f,0f,-1f,0f,255f,0f,0f,0f,1f,0f))
        canvas.translate(16f,16f)
        canvas.scale(scale,scale)
        canvas.translate(-bounds.left.toFloat(),-bounds.top.toFloat())
        for(glyph in ink) canvas.drawBitmap(source,glyph,glyph,paint)
        val result=try { scan(bitmap) }
            catch(e:kotlinx.coroutines.CancellationException) { throw e }
            catch(_:Exception) { return@mapNotNull fallback() }
            finally { bitmap.recycle() }
        val text=result.joinToString(" ") { it.text.trim() }.replace(Regex("(?<=\\p{L})- (?=\\p{L})"),"")
        val covered=ink.filter { glyph ->
            val x=((glyph.exactCenterX()-bounds.left)*scale+16).toInt()
            val y=((glyph.exactCenterY()-bounds.top)*scale+16).toInt()
            result.any { it.box.contains(x,y) }
        }.sumOf { it.width()*it.height() }
        // Prefer retaining the original over erasing an unread section of dialogue.
        if(covered < ink.sumOf { it.width()*it.height() }*.87 || text.count(Char::isLetter)<2) fallback()
        else b.copy(original=text,retry=null)
    }
}

// A page OCR pass can report no text at all in small white bubbles on black
// panels. Only ask OCR to inspect compact, centered groups inside closed paper.
internal fun isolatedBalloons(pixels:IntArray,w:Int,h:Int,marks:IntArray,queue:IntArray,
                             known:List<Balloon>):List<Balloon> {
    marks.fill(0)
    val extra=mutableListOf<Balloon>()
    var stamp=0
    var end=0
    fun visit(i:Int) {
        if(marks[i]!=0 || end>=queue.size) return
        val c=pixels[i]
        if(Color.red(c)<220 || Color.green(c)<220 || Color.blue(c)<220) return
        marks[i]=stamp
        queue[end++]=i
    }
    for(i in pixels.indices) {
        if(marks[i]!=0 || Color.green(pixels[i])<220) continue
        stamp++
        end=0
        visit(i)
        var cursor=0
        val outer=Rect()
        while(cursor<end) {
            val k=queue[cursor++]
            val x=k%w
            val y=k/w
            outer.union(x,y,x+1,y+1)
            if(x>0) visit(k-1)
            if(x+1<w) visit(k+1)
            if(y>0) visit(k-w)
            if(y+1<h) visit(k+w)
        }
        if(end<1300 || end==queue.size) continue
        val width=outer.width()
        val height=outer.height()
        if(width<36 || height<36 || end<width*height*.26) continue
        if(width>w*.34 || height>w*.43 || outer.left==0 || outer.top==0 || outer.right==w || outer.bottom==h) {
            val ink=enclosedInk(outer,w,marks,stamp,queue)
            extra+=unclaimedGroups(ink,known+extra,w,h).take(8-extra.size)
            if(extra.size>=8) break
            continue
        }
        if(known.any { Rect.intersects(it.area,outer) }) continue
        val letters=enclosedInk(outer,w,marks,stamp,queue).filter { it.height()>=4 && it.width()>=3 }
        if(letters.size !in 3..60) continue
        val text=Rect().apply { letters.forEach { union(it) } }
        if(text.width()<width*.22 || text.height()<height*.08 || text.width()>width*.86 || text.height()>height*.81) continue
        if(abs(text.centerX()-outer.centerX())>width*.1 || abs(text.centerY()-outer.centerY())>height*.15) continue
        if(letters.sumOf { it.width()*it.height() }<text.width()*text.height()*.24) continue
        val body=Rect(outer)
        val margin=max(3,min(width,height)/12)
        body.inset(margin,margin)
        if(!body.contains(text)) continue
        val spans=IntArray(body.height()) { row ->
            val y=body.top+row
            fun inside(x:Int)=marks[y*w+x]==stamp || text.contains(x,y)
            var d=0
            while(d<body.width()/2 && inside(body.centerX()-d) && inside(body.centerX()+d)) d++
            max(0,2*d-margin)
        }
        if(spans[body.height()/2]<text.width()*.6) continue
        extra+=Balloon("",listOf(text),body,Color.WHITE,spans,retry=letters,
            referenceSize=letters.map { it.height() }.sorted()[letters.size/2].toFloat())
        if(extra.size>=8) break
    }
    return extra
}

// A joined pair may span the page, touch a margin or contain a long tail.
// Locate independent runs of glyphs rather than requiring a compact oval.
internal fun unclaimedGroups(islands:List<Rect>,known:List<Balloon>,w:Int,h:Int):List<Balloon> {
    val pool=islands.filter {
        it.height() in max(5,w/130)..max(22,w/8) && it.width() in 2..max(28,w/4)
    }
    if(pool.size !in 4..550) return emptyList()
    val rows=mutableListOf<MutableList<Rect>>()
    for(r in pool.sortedBy { it.left }) {
        val row=rows.lastOrNull { row ->
            val a=row.last()
            val em=max(r.height(),a.height())
            abs(r.centerY()-a.centerY())<=em*.38 && r.left-a.right<em*1.15 &&
                min(r.height(),a.height())>=em*.4
        }
        if(row!=null) row.add(r) else rows.add(mutableListOf(r))
    }
    val groups=mutableListOf<MutableList<Rect>>()
    fun bounds(items:List<Rect>)=Rect().apply { items.forEach { union(it) } }
    for(row in rows.filter { it.size>=2 }.sortedBy { it.first().top }) {
        val r=bounds(row)
        val group=groups.lastOrNull {
            val a=bounds(it)
            val em=r.height()
            r.top-a.bottom in (-em/3)..em && r.left<a.right && r.right>a.left &&
                abs(r.centerX()-a.centerX())<max(r.width(),a.width())*.38
        }
        if(group==null) groups.add(row) else group.addAll(row)
    }
    return groups.mapNotNull { g ->
        val b=bounds(g)
        if(g.size<4 || g.sumOf { it.width()*it.height() }<b.width()*b.height()*.15) return@mapNotNull null
        if(known.any { it.lines.any { line -> Rect.intersects(b,line) } || it.area.contains(b.centerX(),b.centerY()) }) return@mapNotNull null
        val size=g.map { it.height() }.sorted()[g.size/2]
        val area=Rect(b).apply { inset(-size/2,-size/3);intersect(0,0,w,h) }
        val letters=islands.filter { b.contains(it.centerX(),it.centerY()) && it.height()<size*3 && it.width()<b.width() }
        if(letters.size<4) return@mapNotNull null
        Balloon("",listOf(b),area,Color.WHITE,IntArray(area.height()){area.width()},
            retry=letters,referenceSize=size.toFloat())
    }
}
