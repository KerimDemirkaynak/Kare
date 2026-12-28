package com.kare

import android.content.Context
import android.graphics.*
import java.util.Locale
import kotlin.math.*

data class Fragment(val text: String, val box: Rect, val vertical: Boolean = false, val confidence:Float=.7f)
data class Balloon(
    val original: String, val lines: List<Rect>, val area: Rect, val paper: Int,
    val widths: IntArray, val translation: String = "", val font: Int = 0,
    val scale: Float = 1f, val manual: Boolean = false, val retry:List<Rect>?=null,
    val referenceSize:Float=lines.map { min(it.width(),it.height()) }.average().toFloat(),
    val caption:Boolean=false, val recognized:List<Rect> = emptyList(), val letterInk:IntArray?=null, val displayCaption:Boolean=false
)

// Recognizers sometimes join the last word in one balloon with the first in its neighbor.
fun splitLine(words: List<Fragment>): List<Fragment> {
    val result = mutableListOf<Fragment>()
    for (word in words) {
        val last = result.lastOrNull()
        if (last == null || word.box.left - last.box.right > .78 * min(last.box.height(),word.box.height())) {
            result.add(word)
        } else {
            result[result.lastIndex] = Fragment(last.text+" "+word.text,Rect(last.box).apply { union(word.box) },confidence=min(last.confidence,word.confidence))
        }
    }
    return result
}

internal fun light(c: Int) = (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10

private fun similar(a: Int, b: Int, tolerance: Int) =
    abs(Color.red(a) - Color.red(b)) <= tolerance &&
    abs(Color.green(a) - Color.green(b)) <= tolerance &&
    abs(Color.blue(a) - Color.blue(b)) <= tolerance

class Detector(bitmap: Bitmap) {
    private val w = bitmap.width
    private val h = bitmap.height
    private val pixels = IntArray(w*h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }

    private fun marginFor(r:Rect)=min(r.width(),r.height())/3

    private fun paper(r: Rect): Int {
        val samples = ArrayList<Int>()
        for (y in r.top until r.bottom step max(1, r.height()/30)) {
            for (x in r.left until r.right step max(1, r.width()/30)) samples.add(pixels[y*w+x])
        }
        // Condensed lettering often occupies more than half the OCR box.
        val offset = max(2,min(r.width(),r.height())/7)
        for (i in 0 until 300) {
            val x = r.left+(r.width()-1)*i/300
            val y = r.top+(r.height()-1)*i/300
            if (r.top>=offset) samples.add(pixels[(r.top-offset)*w+x])
            if (r.bottom+offset<h) samples.add(pixels[(r.bottom+offset)*w+x])
            if (r.left>=offset) samples.add(pixels[y*w+r.left-offset])
            if (r.right+offset<w) samples.add(pixels[y*w+r.right+offset])
        }
        samples.sortBy(::light)
        val midpoint = samples[samples.size / 2]
        return samples[if (light(midpoint) >= 140) samples.size*4/5 else samples.size/5]
    }

    fun manual(r: Rect): Balloon {
        val color = paper(r)
        return Balloon("", listOf(r), r, color, IntArray(r.height()) { r.width() }, manual = true)
    }

    // A bounded four-connected fill avoids crossing thin diagonal outlines.
    fun detect(input: List<Fragment>, rtl: Boolean, findMissing:Boolean=false): List<Balloon> {
        val fragments = input.filter {
            it.text.any(Char::isLetterOrDigit) && it.box.width() >= 4 && it.box.height() >= 4 &&
                Rect(0,0,w,h).contains(it.box)
        }.toMutableList()
        val marks = IntArray(w*h)
        val queue = IntArray(min(w*h, 1200000).coerceAtLeast(1))
        var stamp = 0
        val result = mutableListOf<Balloon>()
        while (fragments.isNotEmpty()) {
            val first = fragments.removeAt(0)
            val r = first.box
            val color = paper(r)
            if (light(color) in 49..184) continue
            val tolerance = if (light(color) > 215 || light(color) < 40) 35 else 25
            stamp++
            var end = 0
            var cursor = 0
            var leak = false
            fun push(i: Int) {
                if (marks[i] == stamp || !similar(pixels[i], color, tolerance)) return
                if (end >= queue.size) { leak = true; return }
                marks[i] = stamp
                queue[end++] = i
            }
            // Sample along all four edges, since a letter may cover the center.
            for (x in r.left until r.right) { push(w*r.top+x); push(w*(r.bottom-1)+x) }
            for (y in r.top until r.bottom) { push(y*w+r.left); push(y*w+r.right-1) }
            val outer = Rect(r)
            while (cursor < end && !leak) {
                val i = queue[cursor++]
                val x = i % w
                val y = i / w
                if (x == 0 || x == w-1 || y == 0 || y == h-1) continue
                outer.union(x,y,x+1,y+1)
                push(i-1); push(i+1); push(i-w); push(i+w)
            }
            if (leak || end < outer.width()*outer.height()*.25f) continue
            val connected = mutableListOf(first)
            fun belongs(b: Rect): Boolean {
                if (!outer.contains(b)) return false
                // A fixed sampling stride can land on every stem of a condensed font.
                // Stop once enough connected paper has been found inside the line.
                val required=max(8,b.width()*b.height()/20)
                var hits=0
                for(y in b.top until b.bottom)
                    for(x in b.left until b.right)
                        if(marks[y*w+x]==stamp && ++hits>=required) return true
                return false
            }
            fragments.filterTo(connected) { belongs(it.box) }
            if (!belongs(r)) continue
            if (outer.width() > w*.91 || outer.height() > h*.93) continue
            fragments.removeAll(connected.toSet())
            // A single contour can contain several distinct speakers. Join nearby aligned lines only.
            val groups = mutableListOf<MutableList<Fragment>>()
            for (line in connected.sortedBy { it.box.top }) {
                val b = line.box
                val near = groups.filter { cluster -> cluster.any {
                    val a = it.box
                    val xGap = max(a.left,b.left)-min(a.right,b.right)
                    val yGap = max(a.top,b.top)-min(a.bottom,b.bottom)
                    if (line.vertical) xGap <= max(a.width(),b.width()) && yGap < 0
                    else yGap <= max(a.height(),b.height()) &&
                        xGap < 0 && abs(a.centerX()-b.centerX()) < max(a.width(),b.width())*.57f
                } }
                if (near.isEmpty()) groups.add(mutableListOf(line))
                else near.first().add(line)
            }
            val islands=enclosedInk(outer,w,marks,stamp,queue)
            for (group in groups) {
                val textBox = Rect(group.first().box)
                for (part in group) textBox.union(part.box)
                if (group.any { !belongs(it.box) }) continue

                val vertical = group.count { it.vertical } * 2 > group.size
                group.sortWith(if (vertical) compareByDescending<Fragment> { it.box.centerX() }.thenBy { it.box.top }
                    else compareBy<Fragment> { it.box.centerY() }.thenBy { it.box.left })
                val text = group.joinToString(if (vertical) "" else " ") { it.text.trim() }.replace(Regex("(?<=\\p{L})- (?=\\p{L})"),"")
                if (text.count(Char::isLetter) < 3 && text.none { it.code > 0x300 && it.isLetter() } &&
                    text.uppercase().trim('.', '!', '?') !in setOf("NO","GO","OK","OH","AH")) continue
                if (textBox.width() < 8 || textBox.height() < 8 || outer.width()*outer.height() < textBox.width()*textBox.height()*1.18) continue
                val boxes = group.map { it.box }
                val body = Rect(outer)
                for (other in groups) {
                    if (other === group) continue
                    val neighbor = Rect()
                    other.forEach { neighbor.union(it.box) }
                    when {
                        neighbor.right <= textBox.left -> body.left=max(body.left,(neighbor.right+textBox.left)/2)
                        neighbor.left >= textBox.right -> body.right=min(body.right,(neighbor.left+textBox.right)/2)
                        neighbor.bottom <= textBox.top -> body.top=max(body.top,(neighbor.bottom+textBox.top)/2)
                        neighbor.top >= textBox.bottom -> body.bottom=min(body.bottom,(neighbor.top+textBox.bottom)/2)
                        neighbor.centerX() < textBox.centerX() ->
                            body.left=max(body.left,(neighbor.right+textBox.left)/2)
                        else -> body.right=min(body.right,(neighbor.left+textBox.right)/2)
                    }
                }
                val glyphs=if(vertical) emptyList() else textIslands(islands,body,boxes)
                val retry=glyphs.takeIf { it.isNotEmpty() && (missingInk(it,boxes) ||
                    text.length<=4 && boxes.any { line -> line.height()>line.width()*.65 }) }
                val inkBox=Rect()
                glyphs.forEach { inkBox.union(it) }
                if(!inkBox.isEmpty) {
                    textBox.set(inkBox)
                    if(retry==null) boxes.forEach { textBox.union(it) }
                }
                if (groups.size==1 && (outer.width() > textBox.width()*5 || outer.height() > textBox.height()*9)) continue
                val eraseBoxes=if(glyphs.isEmpty()) boxes else listOf(inkBox)+boxes.filterNot {
                    Rect(inkBox).apply { inset(-marginFor(it),-marginFor(it)) }.contains(it)
                }
                // Prevent long tails from dragging the baseline away from the original lettering.
                val dx = min(textBox.left-body.left, body.right-textBox.right).coerceAtLeast(0)
                val dy = min(textBox.top-body.top, body.bottom-textBox.bottom).coerceAtLeast(0)
                body.intersect(textBox.left-dx-10, textBox.top-dy-10, textBox.right+dx+10, textBox.bottom+dy+10)
                val cx = body.centerX()
                val margin = max(2,min(body.height(),body.width())/18)
                if (body.height() <= margin*2 || body.width() <= margin*2) continue
                body.inset(margin,margin)
                val spans = IntArray(body.height()) { row ->
                    val y = row+body.top
                    fun inside(x: Int) = marks[y*w+x] == stamp || eraseBoxes.any { it.contains(x,y) }
                    var d = 0
                    while (d < body.width()/2 && inside(cx-d) && inside(cx+d)) d++
                    max(0,2*d-margin)
                }
                if (spans[spans.size/2] < 10) continue
                val emphasis = text.endsWith('!') || boxes.map { min(it.width(),it.height()) }.average() > w*.055
                result += Balloon(text, eraseBoxes, body, color, spans, retry=retry,recognized=boxes,
                    referenceSize=boxes.map { min(it.width(),it.height()) }.average().toFloat(),font = when {
                    boxes.map { it.height() }.average() > w*.029 && text.length >= 12 && boxes.size > 4 -> 2
                    emphasis -> 1
                    else -> 0
                })
            }
        }
        result+=captions(pixels,w,h,input,result)
        if(findMissing) result+=isolatedBalloons(pixels,w,h,marks,queue,result)
        if(findMissing && input.none { it.vertical }) {
            val outlined=outlinedText(pixels,w,h,marks,queue,input)
            val posters=displayCaptions(pixels,w,h,input)
            for(block in outlined+posters) {
                // Padding around a title can extend into the next balloon.
                // Never let a one-word mask replace a multi-line reading.
                fun covers(line:Rect)=block.lines.any {
                    it.contains(line.centerX(),line.centerY()) || line.contains(it.centerX(),it.centerY())
                }
                val hits=result.filter { b -> b.recognized.ifEmpty { b.lines }.any(::covers) }
                if(!block.displayCaption && hits.any { !it.caption && it.retry==null && it.recognized.size>=2 &&
                    it.area.height()>block.area.height()*1.6f }) continue
                if(hits.any { b -> b.original.isNotBlank() && b.recognized.ifEmpty { b.lines }.any { !covers(it) } }) continue
                result.removeAll(hits.toSet())
                result+=block
            }
        }
        // Within one panel row respect the chapter's reading direction.
        val ordered = mutableListOf<Balloon>()
        val rest = result.sortedBy { it.area.top }.toMutableList()
        while (rest.isNotEmpty()) {
            val anchor = rest.first().area
            val row = rest.filter { it.area.top <= anchor.centerY() }
            ordered += row.sortedBy { (if (rtl) -1 else 1) * it.area.centerX() }
            rest.removeAll(row.toSet())
        }
        return ordered
    }
}

val fontNames = listOf("El yazısı", "Vurgu", "Dar")
class Typesetter(context: Context, target:String=Locale.getDefault().toLanguageTag()) {
    private val locale=Locale.forLanguageTag(target)
    private val faces = listOf("patrickhand", "comicrelief", "barlowcondensed").map {
        Typeface.createFromAsset(context.assets, "$it.ttf")
    }

    fun render(source: Bitmap, balloons: List<Balloon>): Bitmap {
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val pending = mutableListOf<() -> Unit>()
        for (b in balloons) {
            if (b.translation.isBlank()) continue
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                typeface = faces[b.font]
                textLocale = locale
                textAlign = Paint.Align.CENTER
                color = if (light(b.paper) >= 140) Color.rgb(23,22,26) else Color.WHITE
            }
            val text = b.translation.trim().uppercase(locale)
            val outlined=b.letterInk!=null || b.displayCaption
            if(outlined) {
                p.textSkewX=-.19f
                p.textScaleX=.89f
                p.isFakeBoldText=true
            }
            var layout = fit(p,b,text) ?: continue
            if(outlined && p.textSize<b.referenceSize*1.13f) {
                p.textScaleX=.78f
                layout=fit(p,b,text) ?: continue
                if(p.textSize<b.referenceSize*.89f && b.scale==1f) continue
            }
            // Erase only the recognized lines, retaining the balloon outline and tail.
            val glow=if(b.caption && !outlined) replaceGlow(output,b) else null
            var striped=outlined
            if(outlined) restoreLettering(output,b)
            else if(glow==null) for (line in b.lines) {
                if(b.caption && !b.manual && repairTone(output,line)) { striped=true;continue }
                if(b.caption && light(b.paper)<245) clearCaption(output,line,b.paper) else erase(output,line,b.paper,b.manual)
            }
            if(b.caption) p.setShadowLayer(max(1f,p.textSize*(if(glow!=null) .29f else .08f)),0f,0f,glow ?: b.paper)
            if(striped) {
                p.clearShadowLayer()
                p.color=Color.BLACK
                if(!outlined) p.textSkewX=-.12f
            }
            val stroke=if(striped) Paint(p).apply {
                style=Paint.Style.STROKE
                color=Color.WHITE
                strokeJoin=Paint.Join.ROUND
                strokeWidth=max(2f,textSize*.17f)
            } else null
            pending += {
                layout.forEachIndexed { i, line ->
                    val y = b.area.exactCenterY() + (i-(layout.size-1)/2f)*lineHeight(p) - (p.ascent()+p.descent())/2
                    if(stroke!=null) canvas.drawText(line,b.area.exactCenterX(),y,stroke)
                    canvas.drawText(line, b.area.exactCenterX(), y, p)
                }
            }
        }
        pending.forEach { it() }
        return output
    }

    // Replace high-contrast glyphs with the nearest paper tones, leaving paper texture intact.
    private fun erase(bitmap: Bitmap, box: Rect, paper: Int, manual: Boolean) {
        val r = Rect(box)
        val pad = if (manual) 0 else (min(r.width(),r.height())/13).coerceIn(2,5)
        r.inset(-pad,-pad)
        if (!r.intersect(0,0,bitmap.width,bitmap.height)) return
        val width = r.width()
        val px = IntArray(width*r.height())
        bitmap.getPixels(px,0,width,r.left,r.top,width,r.height())
        // Follow ink entering from outside the selection. Outlines continue outside it,
        // whereas clipped antialiasing around a glyph usually ends within a few pixels.
        val keep = outlineMask(bitmap, r, paper)
        val dark = light(paper) < 140
        fun isInk(c: Int) = if (dark) light(c)>light(paper)+6 else light(c)<light(paper)-6
        for (y in 0 until r.height()) {
            var x = 0
            while (x < width) {
                if (keep[y*width+x] || !isInk(px[y*width+x])) { x++; continue }
                val first = x
                while (x < width && !keep[y*width+x] && isInk(px[y*width+x])) x++

                fun sample(i: Int) = if (i in 0 until width && similar(px[y*width+i],paper,4))
                    px[y*width+i] else paper
                val left = sample(first-2)
                val right = sample(x+1)
                for (u in first until x) {
                    if (light(paper)>=250) {
                        px[y*width+u] = paper
                        continue
                    }
                    val t = (u-first+1).toFloat()/(x-first+1)
                    px[y*width+u] = Color.rgb(
                        (Color.red(left)*(1-t)+Color.red(right)*t).roundToInt(),
                        (Color.green(left)*(1-t)+Color.green(right)*t).roundToInt(),
                        (Color.blue(left)*(1-t)+Color.blue(right)*t).roundToInt())
                }
            }
        }
        bitmap.setPixels(px,0,width,r.left,r.top,width,r.height())
    }

    private fun outlineMask(image: Bitmap, r: Rect, paper: Int): BooleanArray {
        val border = Rect(r).apply {
            inset(-5,-5)
            intersect(0,0,image.width,image.height)
        }
        val w = border.width()
        val h = border.height()
        val dark = light(paper) < 140
        val values = IntArray(w*h)
        image.getPixels(values,0,w,border.left,border.top,w,h)
        val seen = BooleanArray(w*h)
        val queue = IntArray(w*h)
        var end = 0
        fun visit(i: Int) {
            if (seen[i]) return
            val delta = light(values[i])-light(paper)
            if (if (dark) delta < 70 else delta > -70) return
            seen[i]=true
            queue[end++]=i
        }
        for (x in 0 until w) { visit(x); visit((h-1)*w+x) }
        for (y in 0 until h) { visit(y*w); visit(y*w+w-1) }
        var cursor=0
        while (cursor<end) {
            val i=queue[cursor++]
            val x=i%w
            if (x>0) visit(i-1)
            if (x<w-1) visit(i+1)
            if (i>=w) visit(i-w)
            if (i+w<values.size) visit(i+w)
        }
        val dx=r.left-border.left
        val dy=r.top-border.top
        return BooleanArray(r.width()*r.height()) {
            val i=(dy+it/r.width())*w+dx+it%r.width()
            seen[i] || (i>0 && seen[i-1]) || (i+1<seen.size && seen[i+1]) ||
                (i>=w && seen[i-w]) || (i+w<seen.size && seen[i+w])
        }
    }

    private fun lineHeight(p: Paint) = (p.descent()-p.ascent())*(if(p.isFakeBoldText) .82f else .92f)

    // Search the largest feasible size and minimize uneven whitespace across the actual row widths.
    private fun fit(p: Paint, b: Balloon, text: String): List<String>? {
        // Keep the original separators so CJK and Thai lines can wrap without inserted spaces.
        val breaks=java.text.BreakIterator.getLineInstance(locale).apply { setText(text) }
        val parts=mutableListOf<String>()
        var start=breaks.first()
        while(true) {
            val end=breaks.next()
            if(end==java.text.BreakIterator.DONE) break
            parts.add(text.substring(start,end))
            start=end
        }
        val words=parts.map { it.trimEnd() }
        if (words.size > 180) return null
        fun layout(size: Float): List<String>? {
            p.textSize = size
            val step = lineHeight(p)
            val spaces = parts.map { p.measureText(it.substring(it.trimEnd().length)) }
            val measures = words.map { p.measureText(it) }
            val maxLines = min(words.size, (b.area.height()/step).toInt())
            for (n in 1..maxLines) {
                val costs = Array(n+1) { FloatArray(words.size+1) { Float.MAX_VALUE } }
                val previous = Array(n+1) { IntArray(words.size+1) }
                costs[0][0] = 0f
                for (row in 0 until n) {
                    val start = (b.area.height()-n*step)/2 + row*step
                    val top = (start+.08f*step).toInt()
                    val bottom = (start+.92f*step).toInt().coerceAtMost(b.widths.lastIndex)
                    var width = b.area.width()
                    for (y in top..bottom) width = min(width, b.widths[y])
                    width = (width*.95f).toInt()
                    for (a in row until words.size) {
                        if (costs[row][a] == Float.MAX_VALUE) continue
                        var used = 0f
                        for (j in a until words.size) {
                            used += measures[j] + if (j == a) 0f else spaces[j-1]
                            if (used > width) break
                            val cost = costs[row][a] + (width-used)*(width-used)
                            if (cost < costs[row+1][j+1]) {
                                costs[row+1][j+1] = cost
                                previous[row+1][j+1] = a
                            }
                        }
                    }
                }
                if (costs[n].last() < Float.MAX_VALUE) {
                    var index = words.size
                    return (n downTo 1).map { row ->
                        val from = previous[row][index]
                        parts.subList(from,index).joinToString("").trimEnd().also { index = from }
                    }.reversed()
                }
            }
            return null
        }
        val originalSize = b.referenceSize
        var high = min(b.area.height().toFloat(), originalSize*1.55f)
        var low = 3f
        repeat(9) {
            val mid = (high+low)/2
            if (layout(mid) == null) high = mid else low = mid
        }
        return layout(min(low,low*b.scale))
    }
}
