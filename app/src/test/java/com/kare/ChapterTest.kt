package com.kare

import android.graphics.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChapterTest {
    @Test fun chapter() {
        val dir = File("../fixtures/pages")
        org.junit.Assume.assumeTrue(dir.isDirectory)
        val set = Typesetter(RuntimeEnvironment.getApplication())
        for (n in listOf(14,9) + (1..18).filter { it!=9 && it!=14 }) {
            val image = BitmapFactory.decodeFile(File(dir,"page$n.png").path)
            val fragments = File(dir,"page$n.tsv").readLines().drop(1)
                .map { it.split('\t') }.filter { it.size==12 && it[0]=="5" && it[10].toDouble()>=45 }
                .groupBy { it.take(5) }.values.flatMap { words ->
                    splitLine(words.map { word ->
                        val (x,y,w,h)=word.subList(6,10).map(String::toInt)
                        Fragment(word.last(),Rect(x,y,x+w,y+h))
                    })
                }
            val initial = Detector(image).detect(fragments,true,(n==9 || n==14) && File(dir,"retry").exists())
            var attempt=0
            val detected=if(n!=9 && n!=14 || !File(dir,"retry").exists()) initial else kotlinx.coroutines.runBlocking {
                recoverLines(image,initial) { crop ->
                    val file=File(dir,"retry$n-${attempt++}.png")
                    file.outputStream().use { Format.PNG.write(crop,it) }
                    val process=ProcessBuilder("tesseract",file.absolutePath,"stdout","--psm","6","tsv")
                        .redirectErrorStream(true).start()
                    val tsv=process.inputStream.bufferedReader().readLines()
                    check(process.waitFor()==0)
                    tsv.drop(1).map { it.split('\t') }.filter { it.size==12 && it[0]=="5" && it[10].toDouble()>=20 }
                        .groupBy { it.take(5) }.values.flatMap { words ->
                            splitLine(words.map { word ->
                                val (x,y,w,h)=word.subList(6,10).map(String::toInt)
                                Fragment(word.last(),Rect(x,y,x+w,y+h))
                            })
                        }
                }
            }
            if(n==9 || n==14) {
                File(dir,"first$n.txt").writeText(initial.joinToString("\n") { "${it.area} ${it.original} ${it.retry?.size}" })
                val file=File(dir,"words$n.txt")
                val pairs=if(file.exists()) file.readLines().map { it.split('|') } else emptyList()
                val test=set.render(image,detected.map { bubble ->
                    val matched=pairs.firstOrNull { bubble.original.contains(it.first(),true) }
                    bubble.copy(translation=matched?.last() ?: bubble.original)
                })
                File(dir,"reset$n.png").outputStream().use { Format.PNG.write(test,it) }
            }
            val rows = detected.mapIndexed { i,b -> "$i ${b.area} " + b.original }
            File(dir,"scan$n.txt").writeText(rows.joinToString("\n"))
            if (n==14 || n==9) {
                val canvasImage = image.copy(Bitmap.Config.ARGB_8888,true)
                val c=Canvas(canvasImage)
                val border = Paint().apply { style=Paint.Style.STROKE; strokeWidth=4f; color=Color.RED }
                for (b in detected) {
                    c.drawRect(b.area,border)
                    for (box in b.lines) c.drawRect(box,Paint().apply { color=0x6600ddff })
                }
                File(dir,"auto$n.png").outputStream().use { Format.PNG.write(canvasImage,it) }
                val manual = File(dir,"manual$n.txt")
                if (manual.exists()) {
                    val detector=Detector(image)
                    val bubbles=manual.readLines().map { line ->
                        val (box,font,value)=line.split('|')
                        val (x,y,r,b)=box.split(' ').map { it.toInt()*2 }
                        detector.manual(Rect(x,y,r,b)).copy(translation=value,font=font.substringBefore(",").toInt(),scale=font.substringAfter(",","1").toFloat())
                    }
                    val page=set.render(image,bubbles)
                    File(dir,"result$n.webp").outputStream().use { Format.LOSSLESS.write(page,it) }
                    File(dir,"result$n.png").outputStream().use { Format.PNG.write(page,it) }
                }
            }
        }
    }
}
