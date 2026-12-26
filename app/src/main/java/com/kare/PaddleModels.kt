package com.kare

import android.content.Context
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.*
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

internal enum class Model(val id:String,val repo:String,val bytes:Long,val hash:String) {
    DET("det","PP-OCRv6_small_det",9880512,"d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e"),
    EN("en","en_PP-OCRv5_mobile_rec",7848423,"b5f833dfc5d0eb71da397b4efa06ebeee9b431b690a47d6af40d77d8eabc557f"),
    V6("v6","PP-OCRv6_small_rec",21159378,"5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634");
    val url get()="https://huggingface.co/PaddlePaddle/${repo}_onnx/resolve/main/inference.onnx"
    fun file(c:Context)=File(c.noBackupFilesDir,"ocr/$id-${hash.take(12)}.onnx")
    fun exists(c:Context)=file(c).length()==bytes
    fun checked(c:Context):File {
        val f=file(c)
        require(exists(c) && f.inputStream().use { transfer(it,null) }) { "Model eksik veya bozuk. Ayarlar’dan yeniden indir." }
        return f
    }
    private fun transfer(input:InputStream,out:OutputStream?,progress:(Long)->Unit={}):Boolean {
        val sha=MessageDigest.getInstance("SHA-256")
        var size=0L
        val buffer=ByteArray(65536)
        while(true) {
            val n=input.read(buffer)
            if(n<0) break
            size+=n
            if(size>bytes) return false
            sha.update(buffer,0,n)
            out?.write(buffer,0,n)
            progress(size)
        }
        return size==bytes && sha.digest().joinToString("") { "%02x".format(it) }==hash
    }
    fun install(c:Context,input:InputStream,progress:(Long)->Unit={}) {
        val target=file(c)
        target.parentFile!!.mkdirs()
        val tmp=File.createTempFile(id+"-", ".part",target.parentFile)
        try {
            check(tmp.outputStream().use { transfer(input,it,progress) }) { "Model dosyası doğrulanamadı. Uyumlu paketi seç." }
            check(tmp.renameTo(target)) { "Model kaydedilemedi." }
        } finally { tmp.delete() }
    }
}

internal fun detectorPair(ocr:Int)=when(ocr) {
    3,5 -> listOf(Model.DET,Model.EN)
    4,6 -> listOf(Model.DET,Model.V6)
    7 -> listOf(Model.DET,Model.EN,Model.V6)
    else -> emptyList()
}

internal object PaddleModels {
    private val client by lazy { OkHttpClient.Builder().followSslRedirects(false).callTimeout(5,TimeUnit.MINUTES).build() }
    val lock=Mutex()
    suspend fun download(c:Context,ocr:Int,progress:(Int)->Unit)=lock.withLock {
        val files=detectorPair(ocr)
        val total=files.sumOf { it.bytes }
        var done=0L
        val job=currentCoroutineContext()
        for(m in files) {
            job.ensureActive()
            if(!m.exists(c) || runCatching { m.checked(c) }.isFailure) {
                client.newCall(Request.Builder().url(m.url).build()).awaitSuccess().use { response ->
                    m.install(c,response.body.byteStream()) {
                        job.ensureActive()
                        progress(((done+it)*100/total).toInt())
                    }
                }
            }
            done+=m.bytes
        }
    }
    suspend fun unpack(c:Context,stream:InputStream)=lock.withLock {
        val job=currentCoroutineContext()
        ZipInputStream(stream.buffered()).use { zip ->
            val found=mutableSetOf<Model>()
            val entries=mutableSetOf<String>()
            while(true) {
                val entry=zip.nextEntry ?: break
                check(entries.add(entry.name) && entries.size<=5) { "Geçersiz model paketi." }
                if(entry.name=="LICENSE.txt" || entry.name=="NOTICE.txt") {
                    zip.copyBounded(ByteArrayOutputStream(),65536)
                    continue
                }
                val model=Model.entries.singleOrNull { entry.name==it.id+".onnx" } ?: error("Kare model paketi seç.")
                check(found.add(model))
                model.install(c,zip) { job.ensureActive() }
            }
            check(Model.DET in found && found.size>=2) { "Eksik model paketi." }
        }
    }
}
