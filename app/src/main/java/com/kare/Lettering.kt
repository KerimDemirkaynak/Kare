package com.kare

import android.graphics.*
import kotlinx.coroutines.CancellationException
import kotlin.math.*

// A white keyline separates the ink from the drawing, even across a panel
// gutter. Recover the letters independently of the background flood fill.
private data class Glyph(val box:Rect,val ink:IntArray)
private fun boundsOf(rects:List<Rect>)=Rect().apply { rects.forEach { union(it) } }

internal fun outlinedText(px:IntArray,w:Int,h:Int,marks:IntArray,queue:IntArray,
                          input:List<Fragment>):List<Balloon> {
    marks.fill(0)
    val minH=max(7,w/130)
    val maxH=min(170,w/10)
    if(maxH<=minH) return emptyList()
    val glyphs=mutableListOf<Glyph>()
    val dots=mutableListOf<Glyph>()
    for(start in px.indices) {
        if(marks[start]!=0 || light(px[start])>120) continue
        var end=1;var head=0
        queue[0]=start
        marks[start]=1
        var left=w;var right=0;var top=h;var bottom=0
        var bright=0;var edge=0
        fun visit(j:Int) {
            if(light(px[j])>135) {
                edge++
                if(light(px[j])>200) bright++
            } else if(marks[j]==0 && end<queue.size) {
                marks[j]=1
                queue[end++]=j
            }
        }
        while(head<end) {
            val i=queue[head++]
            val x=i%w;val y=i/w
            left=min(x,left);right=max(x,right);top=min(y,top);bottom=max(y,bottom)
            if(x>0) visit(i-1)
            if(x<w-1) visit(i+1)
            if(y>0) visit(i-w)
            if(y<h-1) visit(i+w)
        }
        val height=bottom-top+1;val width=right-left+1
        if(end<4 || height>maxH || width>maxH*3 || height<2 || width<2 ||
            left<1 || top<1 || right>=w-1 || bottom>=h-1 || bright<edge*.48) continue
        if(height<minH || width<height*.08) {
            if(dots.size<4000 && width<=height*1.8 && width<maxH/2) dots+=Glyph(Rect(left,top,right+1,bottom+1),queue.copyOf(end))
            continue
        }
        if(width>height*3.6 || end<height*width*.125 || end>height*width*.88) continue
        if(glyphs.size>=6000) return emptyList()
        glyphs+=Glyph(Rect(left,top,right+1,bottom+1),queue.copyOf(end))
    }
    // Reassemble words by their baselines, including lines missed by both engines.
    val lines=mutableListOf<MutableList<Glyph>>()
    for(g in glyphs.sortedBy { it.box.left }) {
        val b=g.box
        val neighbor=lines.lastOrNull {
            val a=it.last().box
            val em=max(a.height(),b.height())
            abs(a.centerY()-b.centerY())<em*.32 && min(a.height(),b.height())>em*.54 &&
                b.left-a.right<em*.86 && abs(it.first().box.centerY()-b.centerY())<em*.52
        }
        if(neighbor==null) lines.add(mutableListOf(g)) else neighbor.add(g)
    }
    val blocks=mutableListOf<MutableList<Pair<Rect,List<Glyph>>>>()
    for(line in lines.filter { it.size>=2 || it.first().box.width()>it.first().box.height()*1.5 }
        .map { boundsOf(it.map(Glyph::box)) to it }.sortedBy { it.first.centerY() }) {
        val b=line.first
        val block=blocks.lastOrNull {
            val a=it.last().first
            val em=max(a.height(),b.height())
            min(a.height(),b.height())>em*.55 && (b.top-a.bottom).toDouble() in (-em*.28)..(em*.82) &&
                abs(b.centerX()-a.centerX())<max(a.width(),b.width())*.42 &&
                max(a.left,b.left)<min(a.right,b.right)
        }
        if(block==null) blocks.add(mutableListOf(line)) else block.add(line)
    }
    val output=mutableListOf<Balloon>()
    for(block in blocks) {
        val core=block.flatMap { it.second }
        if(core.size<5 || block.size>18) continue
        val boxes=block.map { it.first }
        val area=boundsOf(boxes)
        val em=boxes.map { it.height() }.sorted()[boxes.size/2]
        if(area.width()>w*.72 || area.width()<em*1.6) continue
        // A balloon on flat white paper should follow its own shape. For an
        // outline demand ink/texture immediately beyond several line endings.
        var busy=0;var probes=0
        for(b in boxes) for(d in 1..4) {
            for(x in listOf(b.left-d*em/6,b.right+d*em/6)) {
                if(x !in 0 until w) continue
                for(y in b.top until b.bottom step max(1,em/9)) {
                    val color=px[y*w+x]
                    probes++
                    if(light(color)<205 && abs(Color.red(color)-Color.blue(color))<38) busy++
                }
            }
        }
        if(probes==0 || busy<probes*.205) continue
        val nearby=input.filter { f -> !f.vertical && boxes.any { r ->
            r.contains(f.box.centerX(),f.box.centerY()) || f.box.contains(r.centerX(),r.centerY())
        } }.sortedWith(compareBy<Fragment> { it.box.centerY()/(em/2) }.thenBy { it.box.left })
        if(nearby.isEmpty() && (block.size<3 || core.size<10)) continue
        // Reject components if the proposed erase region only covers a fragment
        // of a wider OCR line. Such a region must never overwrite just one word.
        if(nearby.any { it.box.left<area.left-em || it.box.right>area.right+em }) continue
        val punctuation=(dots+glyphs.filter { it.box.height()<em*.5 }).filter { dot ->
            val r=dot.box
            dot.ink.size>=em*em*.018 && r.height()<=em*.58 && r.width()<=em*.56 && boxes.any {
                r.centerX() in it.left-2*em..it.right+2*em && r.centerY() in it.top-1..it.bottom+1
            }
        }
        val all=core+punctuation
        val ink=IntArray(all.sumOf { it.ink.size })
        var cursor=0
        for(g in all) {
            g.ink.copyInto(ink,cursor)
            cursor+=g.ink.size
            area.union(g.box)
        }
        area.inset(-(em*.48f).roundToInt(),-(em*.25f).roundToInt())
        area.intersect(0,0,w,h)
        if(output.any { Rect.intersects(it.area,area) }) continue
        output+=Balloon(nearby.joinToString(" ") { it.text },boxes,area,Color.WHITE,IntArray(area.height()){area.width()},
            font=1,referenceSize=em.toFloat(),recognized=nearby.map { it.box },caption=true,letterInk=ink)
        if(output.size>=16) break
    }
    return output
}

private fun coverage(b:Balloon,boxes:List<Rect>,w:Int):Float {
    val ink=b.letterInk!!
    val margin=max(1,(b.referenceSize*.09).roundToInt())
    val regions=boxes.map { Rect(it).apply { inset(-margin,-margin) } }
    return ink.count { i -> regions.any { it.contains(i%w,i/w) } } / ink.size.toFloat()
}

internal suspend fun rereadLettering(source:Bitmap,b:Balloon,scan:suspend (Bitmap)->List<Fragment>):Balloon? {
    val w=source.width
    val area=b.area
    val ink=b.letterInk!!
    val mask=IntArray(area.width()*area.height()) { Color.WHITE }
    for(i in ink) mask[(i/w-area.top)*area.width()+i%w-area.left]=Color.BLACK
    val raw=Bitmap.createBitmap(mask,area.width(),area.height(),Bitmap.Config.ARGB_8888)
    val scale=min(48f/b.referenceSize,1100f/max(area.width(),area.height()))
    val crop=Bitmap.createBitmap((area.width()*scale).roundToInt()+48,(area.height()*scale).roundToInt()+48,Bitmap.Config.ARGB_8888)
    crop.eraseColor(Color.WHITE)
    val canvas=Canvas(crop)
    canvas.translate(24f,24f)
    canvas.scale(scale,scale)
    canvas.drawBitmap(raw,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG))
    val retry=try { scan(crop) }
        catch(e:CancellationException) { throw e }
        catch(_:Exception) { emptyList() }
        finally { raw.recycle();crop.recycle() }
    val ordered=retry.sortedWith(compareBy<Fragment> { it.box.centerY()/(scale*b.referenceSize*.55f).roundToInt().coerceAtLeast(1) }.thenBy { it.box.left })
    val boxes=ordered.map { f ->
        fun pos(n:Int)=((n-24)/scale).roundToInt()
        Rect(pos(f.box.left)+area.left,pos(f.box.top)+area.top,pos(f.box.right)+area.left,pos(f.box.bottom)+area.top)
    }
    fun candidate(text:String,regions:List<Rect>):Pair<String,Float>? {
        val letters=text.count(Char::isLetter)
        if(letters<3 || letters<text.length*.52 || text.count(Char::isDigit)>letters/4) return null
        val score=coverage(b,regions,w)
        if(score<.91f || b.lines.any { line -> regions.none { it.centerY() in line.top..line.bottom } }) return null
        return text.replace(Regex("(?<=\\p{L})- (?=\\p{L})"),"") to score
    }
    val original=candidate(b.original,b.recognized)
    val clean=candidate(ordered.joinToString(" ") { it.text.trim() },boxes)
    val text=when {
        original!=null && original.second>=.98f && b.recognized.size==b.lines.size &&
            original.first.count(Char::isLetter)>(clean?.first?.count(Char::isLetter) ?: 0) -> original.first
        clean==null -> original?.first
        original==null -> clean.first
        clean.second>=original.second-.03f && clean.first.length>=original.first.length*.84 -> clean.first
        else -> original.first
    } ?: return null
    return b.copy(original=text)
}

// Extend a thin mask over the original border. Match the same scanline on
// both sides so alternating screentone rows do not wash out into a white patch.
internal fun restoreLettering(output:Bitmap,b:Balloon) {
    if(b.displayCaption) return restoreDisplayCaption(output,b)
    if(repairTone(output,b.area)) return
    val pad=(b.referenceSize*.19f).roundToInt().coerceIn(2,10)
    val r=Rect(b.area).apply { inset(-pad-6,-pad-6);intersect(0,0,output.width,output.height) }
    val w=r.width();val h=r.height()
    val src=IntArray(w*h)
    output.getPixels(src,0,w,r.left,r.top,w,h)
    val masked=BooleanArray(w*h)
    for(i in b.letterInk!!) masked[(i/output.width-r.top)*w+i%output.width-r.left]=true
    // Separable dilation stays linear even at print resolution.
    val tmp=BooleanArray(w*h)
    for(y in 0 until h) {
        var count=0
        for(x in -pad until w) {
            if(x+pad<w && masked[y*w+x+pad]) count++
            if(x>pad && masked[y*w+x-pad-1]) count--
            if(x>=0) tmp[y*w+x]=count>0
        }
    }
    for(x in 0 until w) {
        var count=0
        for(y in -pad until h) {
            if(y+pad<h && tmp[(y+pad)*w+x]) count++
            if(y>pad && tmp[(y-pad-1)*w+x]) count--
            if(y>=0) masked[y*w+x]=count>0
        }
    }
    val out=src.copyOf()
    for(y in 0 until h) {
        var x=0
        while(x<w) {
            if(!masked[y*w+x]) { x++;continue }
            val start=x
            while(x<w && masked[y*w+x]) x++
            fun sample(from:Int,dx:Int):Int? {
                val row=(0..4).map { from+dx*it }.filter { it in 0 until w && !masked[y*w+it] }
                    .map { src[y*w+it] }.sortedBy(::light)
                return row.getOrNull(row.size/2)
            }
            val a=sample(start-1,-1)
            val z=sample(x,1)
            val left=a ?: z ?: continue
            val right=z ?: left
            val split=if(abs(light(left)-light(right))>70) {
                // Continue a black panel boundary visible above and below.
                fun edge(row:Int):Int? {
                    var v=start
                    while(v<x && (light(src[row*w+v])<45)==(light(left)<45)) v++
                    return v.takeIf { it in start+1 until x }
                }
                val above=edge(0);val below=edge(h-1)
                if(above!=null && below!=null && abs(above-below)<pad*2) (above+below)/2 else null
            } else null
            for(col in start until x) {
                val t=if(split!=null) (if(col<split) 0f else 1f) else (col-start+1f)/(x-start+1f)
                fun mix(l:Int,r:Int)=(l+(r-l)*t).roundToInt()
                out[y*w+col]=Color.rgb(mix(Color.red(left),Color.red(right)),mix(Color.green(left),Color.green(right)),
                    mix(Color.blue(left),Color.blue(right)))
            }
        }
    }
    output.setPixels(out,0,w,r.left,r.top,w,h)
}

// Large outlined captions often get split by the white halos around each
// word. Use the original baselines and keep only dark runs bounded by white.
internal fun displayCaptions(px:IntArray,w:Int,h:Int,fragments:List<Fragment>):List<Balloon> {
    val lines=fragments.filter { f ->
        !f.vertical && f.confidence>=.95f && f.text.count(Char::isLetter)>=2 &&
            f.box.height() in max(40,w/12)..min(260,w/4) && f.box.width()>=f.box.height() &&
            Rect(0,0,w,h).contains(f.box)
    }.sortedBy { it.box.top }
    val stacks=mutableListOf<MutableList<Fragment>>()
    for(f in lines) {
        val b=f.box
        val near=stacks.lastOrNull {
            val a=it.last().box
            val em=max(a.height(),b.height())
            min(a.height(),b.height())>=em*.6 && b.top-a.bottom in -em/5..em/2 &&
                abs(b.centerX()-a.centerX())<em*.6
        }
        if(near==null) stacks.add(mutableListOf(f)) else near.add(f)
    }
    return stacks.filter { it.size in 3..12 }.mapNotNull { stack ->
        val boxes=stack.map { it.box }
        val area=boundsOf(boxes)
        if(area.width()*area.height()>1200000) return@mapNotNull null
        var ink=0
        for(r in boxes) {
            val start=ink
            var textured=0
            for(y in r.top until r.bottom) {
                val row=w*y
                if(light(px[row+r.left])<150 && light(px[row+r.right-1])<150) textured++
                var x=r.left
                while(x<r.right) {
                    if(light(px[row+x])>=140) { x++;continue }
                    val left=x
                    while(x<r.right && light(px[row+x])<140) x++
                    if(left<=r.left+1 || x>=r.right-1 || x-left>r.height()*.75) continue
                    if(light(px[row+left-2])>190 && light(px[row+x+1])>190)
                        ink+=x-left
                }
            }
            if(textured<r.height()/3 || ink-start<r.width()*r.height()*.095) return@mapNotNull null
        }
        val em=boxes.map { it.height() }.average().toFloat()*.64f
        Balloon(stack.joinToString(" ") { it.text },boxes,area,Color.WHITE,IntArray(area.height()){area.width()},
            font=1,referenceSize=em,caption=true,recognized=boxes,displayCaption=true)
    }
}

// On large titles the white keyline can be thicker than a character stem.
// Mask the keyline itself, then interpolate vertically to preserve gradients
// and shafts of light. Avoid pulling a bright object across a whole row.
private fun restoreDisplayCaption(image:Bitmap,b:Balloon) {
    val region=Rect(b.area).apply {
        inset(-12,-12)
        intersect(0,0,image.width,image.height)
    }
    val w=region.width()
    val h=region.height()
    val original=IntArray(w*h)
    image.getPixels(original,0,w,region.left,region.top,w,h)
    val mask=BooleanArray(w*h)
    for(line in b.lines) {
        val left=line.left-region.left
        val right=line.right-region.left
        val top=line.top-region.top
        val bottom=line.bottom-region.top
        for(y in top until bottom) {
            val offset=y*w
            var first=right
            var last=left
            var hits=0
            for(x in left until right) if(light(original[offset+x])>210) {
                first=min(first,x)
                last=max(last,x)
                hits++
            }
            if(hits<max(4,line.width()/30)) continue
            for(row in max(0,y-3)..min(h-1,y+3))
                mask.fill(true,row*w+max(0,first-3),row*w+min(w,last+4))
        }
    }
    val out=original.copyOf()
    fun sample(x:Int,y:Int,dy:Int):Int? {
        val values=(0..4).map { y+it*dy }.filter { it in 0 until h && !mask[it*w+x] }
            .map { original[it*w+x] }.sortedBy(::light)
        return values.getOrNull(values.size/2)
    }
    for(x in 0 until w) {
        var y=0
        while(y<h) {
            if(!mask[y*w+x]) { y++;continue }
            val top=y
            while(y<h && mask[y*w+x]) y++
            val a=sample(x,top-1,-1)
            val z=sample(x,y,1)
            val start=a ?: z ?: continue
            val end=z ?: start
            for(row in top until y) {
                val f=(row-top+1f)/(y-top+1)
                fun blend(l:Int,r:Int)=(l+(r-l)*f).roundToInt()
                out[row*w+x]=Color.rgb(blend(Color.red(start),Color.red(end)),
                    blend(Color.green(start),Color.green(end)),blend(Color.blue(start),Color.blue(end)))
            }
        }
    }
    // Diffuse the reconstructed colors in both directions. Keep the boundary
    // fixed and sample the local grain instead of leaving a smooth rectangle.
    val grain=IntArray(4096)
    var samples=0
    for(i in 1 until original.lastIndex step max(1,original.size/16000)) {
        if(mask[i] || mask[i-1] || mask[i+1] || i%w !in 1 until w-1) continue
        val delta=light(original[i])-(light(original[i-1])+light(original[i+1]))/2
        if(abs(delta)<=26) grain[samples++]=delta
        if(samples==grain.size) break
    }
    val radius=(b.referenceSize*.19f).roundToInt().coerceIn(3,16)
    for(step in intArrayOf(radius,radius,max(2,radius/2),2)) {
        for(i in out.indices) if(mask[i]) {
            val x=i%w
            val y=i/w
            var red=0;var green=0;var blue=0;var n=0
            for(dy in -1..1) for(dx in -1..1) {
                val yy=(y+dy*step).coerceIn(0,h-1)
                val xx=(x+dx*step).coerceIn(0,w-1)
                val color=out[yy*w+xx]
                if(abs(light(color)-light(out[i]))>85) continue
                red+=Color.red(color);green+=Color.green(color);blue+=Color.blue(color);n++
            }
            original[i]=Color.rgb(red/n,green/n,blue/n)
        }
        original.copyInto(out)
    }
    if(samples>0) {
        val random=kotlin.random.Random(region.left*31+region.top)
        for(i in out.indices) if(mask[i]) {
            val d=grain[random.nextInt(samples)]
            val c=out[i]
            original[i]=Color.rgb((Color.red(c)+d).coerceIn(0,255),
                (Color.green(c)+d).coerceIn(0,255),(Color.blue(c)+d).coerceIn(0,255))
        }
    }
    image.setPixels(original,0,w,region.left,region.top,w,h)
}
