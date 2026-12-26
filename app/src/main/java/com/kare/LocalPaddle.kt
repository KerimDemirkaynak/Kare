package com.kare

import ai.onnxruntime.*
import android.content.Context
import android.graphics.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

// Hold one detector/recognizer pair while scrolling. Serialize model changes
// with inference so the native sessions cannot be closed mid-page.
internal object LocalPaddle {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
    private var release:Job?=null
    private var active:PageOcr?=null
    private fun close() { active?.close();active=null }
    suspend fun clear(c:Context,model:Model)=PaddleModels.lock.withLock {
        close()
        model.file(c).delete()
        if(!Model.EN.exists(c) && !Model.V6.exists(c)) Model.DET.file(c).delete()
    }
    suspend fun read(c:Context,engine:Int,image:Bitmap,single:Boolean):List<Fragment> = withContext(Dispatchers.Default) {
        PaddleModels.lock.withLock {
            release?.cancel()
            try {
                if(active?.engine!=engine) close()
                val ocr=active ?: PageOcr(c.applicationContext,engine).also { active=it }
                ocr.read(image,single)
            } finally {
                release=scope.launch { delay(45000);PaddleModels.lock.withLock { close() } }
            }
        }
    }
}

private class PageOcr(private val c:Context,val engine:Int):AutoCloseable {
    private val env=OrtEnvironment.getEnvironment()
    private val model=detectorPair(engine).last()
    private fun alphabet(m:Model)=listOf("")+c.assets.open("paddle/${m.id}.dict").bufferedReader().use { it.readLines() }+" "
    private val chars=alphabet(model)
    private val english=if(engine==7) alphabet(Model.EN) else emptyList()
    private fun session(m:Model)=OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(2)
        options.setInterOpNumThreads(1)
        options.setCPUArenaAllocator(false)
        options.setMemoryPatternOptimization(false)
        options.setSessionLogLevel(OrtLoggingLevel.ORT_LOGGING_LEVEL_ERROR)
        env.createSession(m.checked(c).absolutePath,options)
    }
    private val det=session(Model.DET)
    private val rec=try { session(model) } catch(t:Throwable) { det.close();throw t }
    private val second=try { if(engine==7) session(Model.EN) else null }
        catch(t:Throwable) { rec.close();det.close();throw t }
    override fun close() { second?.close();rec.close();det.close() }

    // Paddle preprocessing is BGR, NCHW. Recognition uses zero padding after
    // normalization. Never stretch a narrow title to fill the padded width.
    private fun infer(session:OrtSession,image:Bitmap,roi:Rect,width:Int,h:Int,padded:Int=width):FloatArray {
        val resized=Bitmap.createBitmap(width,h,Bitmap.Config.ARGB_8888)
        Canvas(resized).drawBitmap(image,roi,Rect(0,0,width,h),Paint(Paint.FILTER_BITMAP_FLAG))
        val pixels=IntArray(width*h)
        resized.getPixels(pixels,0,width,0,0,width,h)
        resized.recycle()
        val data=ByteBuffer.allocateDirect(3*h*padded*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val mean=floatArrayOf(.485f,.456f,.406f)
        val std=floatArrayOf(.229f,.224f,.225f)
        for(channel in 0..2) {
            val shift=channel*8
            val add=if(session===det) mean[channel] else .5f
            val div=if(session===det) std[channel] else .5f
            for(y in 0 until h) {
                for(x in 0 until width) data.put((((pixels[y*width+x] ushr shift) and 255)/255f-add)/div)
                repeat(padded-width) { data.put(0f) }
            }
        }
        data.rewind()
        val dims=longArrayOf(1,3,h.toLong(),padded.toLong())
        return OnnxTensor.createTensor(env,data,dims).use { tensor ->
            session.run(mapOf("x" to tensor)).use { result ->
                val out=result[0] as OnnxTensor
                if(session!==det) require(out.info.shape.last()==(if(session===rec) chars else english).size.toLong())
                val buffer=out.floatBuffer
                FloatArray(buffer.remaining()).also { buffer.get(it) }
            }
        }
    }

    private fun decodeLine(image:Bitmap,r:Rect,reader:OrtSession,chars:List<String>):Fragment? {
        val width=(48f*r.width()/r.height()).roundToInt().coerceIn(8,800)
        val pred=infer(reader,image,r,width,48,max(320,((width+7)/8)*8))
        val text=StringBuilder()
        var previous=-1
        var score=0f
        var count=0
        for(offset in pred.indices step chars.size) {
            var best=0
            for(k in 1 until chars.size) if(pred[offset+k]>pred[offset+best]) best=k
            if(best!=0 && best!=previous) {
                text.append(chars[best]);score+=pred[offset+best];count++
            }
            previous=best
        }
        val value=text.toString().trim()
        if(count==0 || value.isEmpty() || score/count<.44f) return null
        return Fragment(restoreGaps(image,r,value),r,confidence=score/count)
    }

    // One detection pass. Only ambiguous crops pay for a second CTC read.
    private fun recognize(image:Bitmap,r:Rect):Fragment? {
        val base=decodeLine(image,r,rec,chars)
        val alternative=second ?: return base
        if(base!=null && base.confidence>=.975f && base.text.all { it.code<256 && !it.isDigit() }) return base
        val other=decodeLine(image,r,alternative,english)
        return chooseEnglish(base,other)
    }

    suspend fun read(image:Bitmap,single:Boolean):List<Fragment> {
        val w=image.width
        val h=image.height
        val results=mutableListOf<Fragment>()
        val stride=max(512,min(1800,w*2))
        val overlap=stride/6
        var top=0
        while(top<h) {
            currentCoroutineContext().ensureActive()
            val height=min(h-top,stride)
            val scale=min(if(single) 1.6f else 1.15f,1280f/max(w,height))
            fun side(n:Int)=max(1,(n*scale/32).roundToInt())*32
            val dw=side(w);val dh=side(height)
            val probs=infer(det,image,Rect(0,top,w,top+height),dw,dh)
            val rects=detectLines(probs,dw,dh,w,height)
            for(r in rects) {
                currentCoroutineContext().ensureActive()
                if(top>0 && r.centerY()<overlap/2 || top+height<h && r.centerY()>=height-overlap/2) continue
                r.offset(0,top)
                val line=recognize(image,r)
                if(second!=null && (line==null || line.confidence<.90f) && r.height()>=32) {
                    val rows=splitInkRows(image,r)
                    if(rows.size>=2) {
                        val parts=rows.mapNotNull { recognize(image,it) }
                        if(parts.size==rows.size && parts.all { it.confidence>=.84f } &&
                            parts.sumOf { it.text.count(Char::isLetterOrDigit) } >= (line?.text?.count(Char::isLetterOrDigit) ?: 0)) {
                            results.addAll(parts)
                            continue
                        }
                    }
                }
                if(line!=null) results+=line
            }
            if(top+height>=h) break
            top+=height-overlap
        }
        if(single && results.isEmpty() && w>=h) recognize(image,Rect(0,0,w,h))?.let { results+=it }
        return results.sortedWith(compareBy<Fragment> { it.box.centerY() }.thenBy { it.box.left })
    }
}

// Recover shrunken DB regions by 8-connectivity, rejection of weak clusters
// and expansion proportional to area / perimeter. Return page coordinates.
internal fun detectLines(prob:FloatArray,w:Int,h:Int,originalW:Int,originalH:Int):List<Rect> {
    require(prob.size==w*h)
    val queue=IntArray(prob.size)
    val regions=mutableListOf<Rect>()
    for(i in prob.indices) {
        if(prob[i]<.2f) continue
        var left=w;var top=h;var right=0;var bottom=0
        var count=1;var j=0
        var sum=prob[i]
        queue[0]=i;prob[i]=0f
        while(j<count) {
            val p=queue[j++]
            val x=p%w;val y=p/w
            left=min(left,x);right=max(right,x);top=min(top,y);bottom=max(bottom,y)
            for(b in max(0,y-1)..min(h-1,y+1)) for(a in max(0,x-1)..min(w-1,x+1)) {
                val neighbor=b*w+a
                if(prob[neighbor]>=.2f) {
                    sum+=prob[neighbor];prob[neighbor]=0f
                    queue[count++]=neighbor
                }
            }
        }
        val rw=right-left+1;val rh=bottom-top+1
        if(count<10 || rw<3 || rh<3 || sum/count<.45f || count<rw*rh*.22f) continue
        val pad=1.4f*rw*rh/(2*(rw+rh))
        val r=Rect(floor((left-pad)*originalW/w).toInt(),floor((top-pad)*originalH/h).toInt(),
            ceil((right+1+pad)*originalW/w).toInt(),ceil((bottom+1+pad)*originalH/h).toInt())
        if(r.intersect(0,0,originalW,originalH) && r.width()>=5 && r.height()>=5) regions+=r
        if(regions.size>=150) break
    }
    return regions
}

// Two adjacent bubbles can be picked up again as one region during recovery.
// Match both geometry and letter pairs, since the merged read interleaves rows.
internal fun pruneOverlaps(input:List<Balloon>):List<Balloon> {
    if(input.size<2) return input
    // Compare ink, not the larger fitted text areas of touching balloons.
    val bounds=input.map { b -> Rect().apply { b.lines.forEach { union(it) } } }
    val texts=input.map { it.original.uppercase().filter(Char::isLetterOrDigit) }
    val kept=mutableListOf<Int>()
    fun quality(i:Int):Int {
        val s=input[i].original
        return if(s.count(Char::isLetter)>s.length/2)
            s.count(Char::isLetter)-s.count(Char::isDigit)*3-s.split(' ').count { it.length==1 && it !in listOf("A","I") }*2
        else texts[i].length
    }
    for(i in input.indices) {
        val a=bounds[i]
        val duplicate=kept.indexOfFirst { j ->
            val b=bounds[j]
            val shared=Rect(a)
            if(!shared.intersect(b)) return@indexOfFirst false
            val ratio=shared.width().toDouble()*shared.height()/max(a.width()*a.height(),b.width()*b.height())
            if(ratio<.63) return@indexOfFirst false
            val short=if(texts[i].length<texts[j].length) texts[i] else texts[j]
            val long=if(short==texts[i]) texts[j] else texts[i]
            short.isNotBlank() && (short==long || ratio>.85 ||
                short.length>=4 && short.windowed(2).count { it in long }>=(short.length-1)*.8)
        }
        if(duplicate<0) kept+=i
        else if(quality(i)>quality(kept[duplicate])) kept[duplicate]=i
    }
    val groups=kept.map { input[it] }
    if(groups.size<3) return groups
    data class Region(val box:Rect,val length:Int,val pairs:Set<String>)
    val regions=groups.map { b ->
        val text=b.original.uppercase().filter(Char::isLetterOrDigit)
        Region(Rect(b.area).apply { b.lines.forEach { union(it) } },text.length,text.windowed(2).toSet())
    }
    return groups.filterIndexed { i,_ ->
        val whole=regions[i]
        if(whole.length<10) return@filterIndexed true
        val parts=regions.filter { part ->
            part.length in 4 until whole.length-3 &&
                whole.box.contains(part.box.centerX(),part.box.centerY()) &&
                part.pairs.count { it in whole.pairs } >= part.pairs.size*.68
        }
        parts.none { a -> parts.any { b ->
            a!==b && !a.box.contains(b.box.centerX(),b.box.centerY()) &&
                !b.box.contains(a.box.centerX(),a.box.centerY()) &&
                (a.length+b.length).toDouble()/whole.length in .78..1.22
        } }
    }
}

// For isolated Latin lettering with one vertical ink run per glyph, a wide
// gap is stronger evidence of a word boundary than a missing CTC space.
internal fun restoreGaps(image:Bitmap,r:Rect,text:String):String {
    val s=text.replace(" ","")
    if(s.length !in 4..60 || s.any { it !in 'A'..'Z' && it !in "!?.,'’-" } ||
        r.width()>1800 || r.height()>250 || r.width()<r.height()) return text
    val row=IntArray(r.width())
    val ink=IntArray(row.size)
    var dark=0
    for(y in r.top until r.bottom) {
        image.getPixels(row,0,row.size,r.left,y,row.size,1)
        for(x in row.indices) if(light(row[x])<128) { ink[x]++;dark++ }
    }
    if(dark>r.width()*r.height()*.4) return text
    val gaps=mutableListOf<Int>()
    var prev=-1
    for(x in ink.indices) if(ink[x]>0) {
        if(prev>=0 && x>prev+1) gaps+=x-prev-1
        prev=x
    }
    if(gaps.size!=s.length-1) return text
    val median=gaps.sorted()[gaps.size/2]
    val threshold=maxOf(median*2.3,r.height()*.15,3.0)
    var i=0
    return buildString {
        for((j,ch) in text.withIndex()) {
            if(ch!=' ') {
                if(i>0 && gaps[i-1]>=threshold && text[j-1].isLetter() && ch.isLetter()) append(' ')
                i++
            }
            append(ch)
        }
    }
}

// Prefer the multilingual reading on ties. Digits are valid in scores and dates.
internal fun chooseEnglish(primary:Fragment?,english:Fragment?):Fragment? {
    if(english==null) return primary
    if(primary==null) return english.takeIf { it.confidence>=.78f }
    val a=primary.text.filter(Char::isLetterOrDigit)
    val b=english.text.filter(Char::isLetterOrDigit)
    if(a.equals(b,true) || b.isEmpty()) return primary
    if(a.any { it.code>255 } && b.all { it.code<128 } && english.confidence>=.9f) return english
    if(a.length>=2 && a.all(Char::isDigit) && b.all(Char::isLetter) && a.length==b.length &&
        english.confidence>=.96f && english.confidence>primary.confidence &&
        primary.confidence<.97f &&
        primary.text.any { it in ".!?" }) return english
    if(english.confidence>=.88f && english.confidence>primary.confidence+.065f && b.length>=a.length*.78) return english
    return primary
}

// Split stacked horizontal lines only across a real white gap. Ignore clipped
// strokes from the preceding line and retain a small recognition margin.
internal fun splitInkRows(image:Bitmap,r:Rect):List<Rect> {
    val w=r.width()
    val h=r.height()
    if(w<16 || h>512 || w>1500 || w<h*.72) return emptyList()
    val pixels=IntArray(w*h)
    image.getPixels(pixels,0,w,r.left,r.top,w,h)
    if(pixels.count { light(it)>218 }<pixels.size*.56) return emptyList()
    val rows=mutableListOf<Rect>()
    var part=Rect()
    for(y in 0..h) {
        var x0=w
        var x1=0
        if(y<h) for(x in 0 until w) if(light(pixels[y*w+x])<130) {
            x0=min(x0,x)
            x1=max(x1,x+1)
        }
        if(x1>x0) part.union(x0,y,x1,y+1)
        else if(!part.isEmpty) {
            if(part.height()>=max(8,h/6) && part.width()>=part.height()*.85) rows+=part
            part=Rect()
        }
    }
    if(rows.size !in 2..4 || rows.minOf { it.height() }<rows.maxOf { it.height() }*.6) return emptyList()
    rows.forEach {
        val pad=max(2,it.height()/5)
        it.inset(-pad,-pad)
        it.offset(r.left,r.top)
        it.intersect(r)
    }
    return rows
}
