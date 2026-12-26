package com.kare

import android.graphics.Bitmap
import android.os.Build
import java.io.OutputStream

enum class Format(val label: String, val ext: String) {
    LOSSLESS("WebP · Kayıpsız","webp"),
    SMALL("WebP · Küçük dosya","webp"),
    PNG("PNG","png"),
    JPEG("JPEG · %94","jpeg"),
    AVIF("AVIF · %88","avif"),
    JXL("JPEG XL · Kayıpsız","jxl");

    @Suppress("DEPRECATION")
    fun write(bitmap: Bitmap, output: OutputStream) {
        if(this==AVIF || this==JXL) {
            val bytes=try {
                if(this==AVIF) com.radzivon.bartoshyk.avif.coder.Coder().encodeAvif(bitmap,
                    options=com.radzivon.bartoshyk.avif.coder.AvifEncodingOptions(quality=88))
                else com.awxkee.jxlcoder.JxlCoder.encode(bitmap,com.awxkee.jxlcoder.JxlChannelsConfiguration.RGBA,
                    com.awxkee.jxlcoder.JxlCompressionOption.LOSSLESS)
            } catch(e:LinkageError) { error("Kodlayıcı bu cihazda açılamadı. WebP veya PNG seç.") }
            check(bytes.isNotEmpty())
            output.write(bytes)
            return
        }
        val format = when {
            this == JPEG -> Bitmap.CompressFormat.JPEG
            this == PNG -> Bitmap.CompressFormat.PNG
            Build.VERSION.SDK_INT < 30 -> Bitmap.CompressFormat.WEBP
            this == LOSSLESS -> Bitmap.CompressFormat.WEBP_LOSSLESS
            else -> Bitmap.CompressFormat.WEBP_LOSSY
        }
        check(bitmap.compress(format, if (this == SMALL) 88 else if(this==JPEG) 94 else 100, output))
    }

    companion object {
        // Android 8 uses lossy encoding even at quality 100.
        fun available() = entries.filter { it != LOSSLESS || Build.VERSION.SDK_INT >= 28 }
    }
}

// Encode before opening the system picker. The temporary file outlives an
// Activity recreation and is checked before and after the provider write.
internal object PageExport {
    fun stage(context:android.content.Context,image:Bitmap,format:Format):java.io.File {
        val tmp=java.io.File.createTempFile("kare-page-","."+format.ext,context.cacheDir)
        try {
            tmp.outputStream().buffered().use { format.write(image,it) }
            val opts=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
            android.graphics.BitmapFactory.decodeFile(tmp.path,opts)
            val verified=if(format==Format.JXL || format==Format.AVIF) {
                ca.mpreg.imagedecoder.ImageDecoder.open(tmp.inputStream()).use {
                    it.width==image.width && it.height==image.height
                }
            } else opts.outWidth==image.width && opts.outHeight==image.height
            check(tmp.length()>0 && verified) {
                "Görsel kodlanamadı. PNG biçimini dene."
            }
            return tmp
        } catch(e:Exception) { tmp.delete();throw e }
    }

    fun matches(file:java.io.File,stream:java.io.InputStream):Boolean {
        if(file.length()==0L) return false
        return file.inputStream().buffered().use { expected ->
            val block=ByteArray(16384)
            val other=ByteArray(block.size)
            while(true) {
                val n=expected.read(block)
                if(n<0) break
                var got=0
                while(got<n) {
                    val bytes=stream.read(other,got,n-got)
                    if(bytes<=0) return false
                    got+=bytes
                }
                for(i in 0 until n) if(block[i]!=other[i]) return false
            }
            stream.read()==-1
        }
    }

    fun save(resolver:android.content.ContentResolver,uri:android.net.Uri,file:java.io.File) {
        require(file.isFile && file.length()>0L) { "Geçici görsel bulunamadı. Yeniden kaydet." }
        for(mode in listOf("w","wt")) {
            try {
                val stream=resolver.openOutputStream(uri,mode) ?: continue
                stream.buffered().use { out ->
                    file.inputStream().use { input -> check(input.copyTo(out)==file.length()) }
                    out.flush()
                }
                if(resolver.openInputStream(uri)?.use { matches(file,it) }==true) return
            } catch(_:Exception) { /* The provider may not support this mode. */ }
        }
        error("Görsel doğrulanamadı. Cihazdaki başka bir klasöre kaydet.")
    }
}
