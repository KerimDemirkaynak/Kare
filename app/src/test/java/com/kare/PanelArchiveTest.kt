package com.kare

import android.graphics.*
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Optional private integration fixtures. Nothing from these archives goes into the APK.
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="tr-rTR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PanelArchiveTest {
    private val dir=File("../fixtures/panels")
    private val app get()=RuntimeEnvironment.getApplication()
    private fun install() {
        assumeTrue(dir.exists() && File("../fixtures/models/v6.onnx").isFile)
        Model.entries.forEach { model ->
            File("../fixtures/models/${model.id}.onnx").inputStream().use { model.install(app,it) }
        }
    }
    private fun scan(key:String,index:Int,engine:Int) {
        val tag="$key-$index-$engine"
        val file=File(dir,"$tag.json")
        
        val t=System.currentTimeMillis()
        val record=JSONObject().put("key",key).put("page",index).put("engine",engine)
        ZipFile(File(dir,"$key.cbz")).use { zip ->
            val pages=zip.entries().asSequence().filter { it.name.substringAfterLast('.').lowercase() in listOf("jpg","png","jpeg","webp") }.sortedBy { it.name }.toList()
            val page=pages[index-1]
            val image=decode(zip.getInputStream(page))
            record.put("name",page.name).put("w",image.width).put("h",image.height)
            val list=runBlocking { Translate.balloons(app,image,Options("en",ocr=engine),key!="hero") }
            fun groups(lines:List<Balloon>)=JSONArray().apply {
                for(b in lines) put(JSONObject().put("text",b.original).put("box",b.area.flattenToString())
                    .put("ink",Rect().apply { b.lines.forEach { union(it) } }.flattenToString())
                    .put("type",if(b.letterInk!=null || b.displayCaption) "outline" else if(b.caption) "caption" else "bubble"))
            }
            record.put("groups",groups(list))
            val copy=File(dir,"copy.json")
            if(copy.isFile) JSONObject(copy.readText()).optJSONObject(tag)?.let { export(tag,image,list,it) }
            if(key=="hero" && index<pages.size) {
                record.put("detail",edgeHasDetail(image,true))
                val below=decode(zip.getInputStream(pages[index]))
                val seam=joinEdges(image,below)
                val crossed=runBlocking { Translate.balloons(app,seam.band,Options("en",ocr=engine),false) }.filter(seam::crosses)
                record.put("seam",groups(crossed))
                seam.band.recycle()
                below.recycle()
            }
            image.recycle()
        }
        record.put("ms",System.currentTimeMillis()-t)
        file.writeText(record.toString())
    }
    @Test fun scanArchives() {
        install()
        val queue=File(dir,"queue.txt")
        assumeTrue(queue.isFile)
        val errors=mutableListOf<String>()
        var i=0
        while(true) {
            val line=queue.readLines().getOrNull(i++) ?: break
            val (book,page,model)=line.split(" ")
            try { scan(book,page.toInt(),model.toInt()) } catch(e:Exception) {
                errors.add(line)
                File(dir,"errors.txt").appendText(line+" "+e.stackTraceToString()+"\n")
            }
            if(i%5==0) System.gc()
        }
        assertTrue(errors.toString(),errors.isEmpty())
    }

    // Fixed local copy lets us check lettering and export independently of the translator.
    @Test fun joinedBalloon() {
        val strip=File(dir,"hero.cbz")
        assumeTrue(strip.isFile && File(dir,"copy.json").isFile)
        install()
        val original=ZipFile(strip).use { decode(it.getInputStream(it.getEntry("007.jpg"))) }
        val cut=438
        val input=File(dir,"split.cbz")
        val output=File(dir,"split-tr.cbz")
        ZipOutputStream(input.outputStream()).use { zip ->
            for((i,range) in listOf(0 until cut,cut until 830).withIndex()) {
                val part=Bitmap.createBitmap(original,0,range.first,original.width,range.count())
                zip.putNextEntry(ZipEntry("$i.png"))
                Format.PNG.write(part,zip)
                zip.closeEntry()
                part.recycle()
            }
        }
        val log=File(dir,"split.txt")
        log.writeText("")
        val expected=JSONObject(File(dir,"copy.json").readText()).getJSONObject("hero-7-7").keys().asSequence().maxBy { it.length }
        val copy=JSONObject(File(dir,"copy.json").readText()).getJSONObject("hero-7-7").getString(expected)
        val changed=runBlocking {
            translatedArchive(app,input,output,true,{_,_->}) { image,filter ->
                val hits=Translate.balloons(app,image,Options("en",ocr=7),true).filter(filter)
                log.appendText("${image.height} "+hits.joinToString(" | ") { it.original }+"\n")
                hits.filter { it.original==expected }.map { it.copy(translation=checkedText(it.original,copy)) }
            }
        }
        assertEquals(2,changed)
        ZipFile(output).use { zip ->
            for(i in 0..1) {
                val bytes=zip.getInputStream(zip.getEntry("$i.webp")).readBytes()
                val saved=BitmapFactory.decodeByteArray(bytes,0,bytes.size)
                val source=Bitmap.createBitmap(original,0,if(i==0) 0 else cut,original.width,if(i==0) cut else 830-cut)
                assertEquals(source.height,saved.height)
                assertEquals(source.width,saved.width)
                assertFalse(saved.sameAs(source))
                source.recycle()
                saved.recycle()
            }
        }
        original.recycle()
    }

    private fun export(tag:String,image:Bitmap,balloons:List<Balloon>,data:JSONObject) {
        val rendered=Typesetter(app).render(image,balloons.map { b ->
            b.copy(translation=checkedText(b.original,data.optString(b.original,"")))
        })
        val dest=File(dir,"$tag-tr.webp")
        dest.outputStream().use { Format.LOSSLESS.write(rendered,it) }
        assertTrue(dest.length()>0)
        val saved=BitmapFactory.decodeFile(dest.path)
        assertEquals(image.width,saved.width)
        assertEquals(image.height,saved.height)
        assertFalse(tag,image.sameAs(saved))
        saved.recycle()
        rendered.recycle()
    }
}
