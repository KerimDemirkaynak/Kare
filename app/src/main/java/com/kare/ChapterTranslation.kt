package com.kare

import android.content.Context
import android.graphics.*
import kotlinx.coroutines.*
import java.io.File
import java.util.zip.*

// Process a sliding pair of pages. Only the lower half of a cross-file
// balloon survives the current iteration. Never edit the original CBZ.
internal suspend fun translatedArchive(
    context:Context,original:File,result:File,webtoon:Boolean,
    progress:(Int,Int)->Unit,
    target:String=java.util.Locale.getDefault().toLanguageTag(),
    translate:suspend (Bitmap,(Balloon)->Boolean)->List<Balloon>
):Int {
    val typesetter=Typesetter(context,target)
    var changed=0
    ZipFile(original).use { zip ->
        val pages=zip.entries().asSequence().filter { !it.isDirectory &&
            it.name.substringAfterLast('.').lowercase() in listOf("jpg","jpeg","png","webp","avif","heif","gif","jxl","jp2","jpx")
        }.sortedBy { it.name }.toList()
        require(pages.size in 1..2500)
        fun read(i:Int)=zip.getInputStream(pages[i]).use { decode(it) }
        ZipOutputStream(result.outputStream().buffered()).use { output ->
            output.setLevel(0)
            var next:Bitmap?=null
            var carry=emptyList<EdgePatch>()
            for(i in pages.indices) {
                currentCoroutineContext().ensureActive()
                progress(i,pages.size)
                val page=next ?: read(i)
                next=null
                val patches=carry.toMutableList()
                carry=emptyList()
                if(webtoon && i<pages.lastIndex && edgeHasDetail(page,true)) {
                    val below=read(i+1)
                    next=below
                    val seam=joinEdges(page,below)
                    try {
                        val lines=translate(seam.band,seam::crosses).filter { it.translation.isNotBlank() }
                        if(lines.isNotEmpty()) {
                            val rendered=typesetter.render(seam.band,lines)
                            val parts=seam.patches(i,rendered,lines)
                            patches+=parts.filter { it.page==i }
                            carry=parts.filter { it.page!=i }
                            if(parts.none { it.pixels===rendered }) rendered.recycle()
                        }
                    } finally { seam.band.recycle() }
                }
                val lines=translate(page) { b ->
                    patches.none { part -> b.lines.any { part.bounds.contains(it.centerX(),it.centerY()) } }
                }.filter { it.translation.isNotBlank() }
                if(lines.isEmpty() && patches.isEmpty()) {
                    val entry=pages[i]
                    output.putNextEntry(ZipEntry(entry.name))
                    zip.getInputStream(entry).use { it.copyBounded(output,32*1024*1024) }
                } else {
                    val rendered=typesetter.render(page,lines)
                    val canvas=Canvas(rendered)
                    for(part in patches) {
                        canvas.drawBitmap(part.pixels,null,part.bounds,Paint(Paint.FILTER_BITMAP_FLAG))
                        part.pixels.recycle()
                    }
                    output.putNextEntry(ZipEntry(pages[i].name.substringBeforeLast('.')+".webp"))
                    Format.LOSSLESS.write(rendered,output)
                    rendered.recycle()
                    changed++
                }
                page.recycle()
                output.closeEntry()
                require(result.length()<509L*1024*1024)
                progress(i+1,pages.size)
            }
        }
    }
    currentCoroutineContext().ensureActive()
    check(changed>0)
    ZipFile(result).use { z -> check(z.entries().asSequence().all { it.size in 1L..32L*1024*1024 }) }
    return changed
}

internal suspend fun Context.translateChapterFile(t:Transfer,input:File,out:File,options:Options,progress:(Int,Int)->Unit):Int {
    if(options.provider==0 && !Translate.ready(options)) Translate.prepare(options)
    val joined=seriesReadingMode(t.series.key,options.lang,t.series.key+"/"+t.url)==ReadingMode.WEBTOON
    return translatedArchive(this,input,out,joined,progress,options.target) { bitmap,accept ->
        val balloons=Translate.balloons(this,bitmap,options,options.lang !in listOf("ko","zh")).filter(accept)
        val words=Translate.words(options,balloons.map { it.original })
        balloons.mapIndexed { i,b -> b.copy(translation=checkedText(b.original,words[i])) }
    }
}
