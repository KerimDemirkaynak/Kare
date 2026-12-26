package com.kare

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessBaseAPI.PageIteratorLevel.*
import com.googlecode.tesseract.android.TessBaseAPI.PageSegMode.*
import java.io.File

object ExtraOcr {
    const val available=true
    @Synchronized
    private fun model(context:Context):File {
        val root=File(context.noBackupFilesDir,"ocr")
        val dir=File(root,"tessdata").apply { mkdirs() }
        val file=File(dir,"eng.traineddata")
        if(!file.isFile) {
            val temp=File(dir,"model.tmp")
            context.assets.open(file.name).use { src -> temp.outputStream().use { src.copyTo(it) } }
            check(temp.renameTo(file))
        }
        return root
    }

    suspend fun <T> run(context:Context,block:suspend ((Bitmap,Boolean)->List<Fragment>)->T):T {
        val api=TessBaseAPI()
        try {
            check(api.init(model(context).absolutePath,"eng"))
            return block { image,single -> read(api,image,single) }
        } finally { api.recycle() }
    }

    private fun read(api:TessBaseAPI,image:Bitmap,single:Boolean):List<Fragment> {
        api.pageSegMode=if(single) PSM_SINGLE_BLOCK else PSM_SPARSE_TEXT
        api.setImage(if(image.config==Bitmap.Config.ARGB_8888) image else image.copy(Bitmap.Config.ARGB_8888,false))
        if(api.getUTF8Text().isNullOrBlank()) return emptyList()
        val iterator=api.resultIterator ?: return emptyList()
        val fragments=mutableListOf<Fragment>()
        val words=mutableListOf<Fragment>()
        fun flush() {
            fragments+=splitLine(words)
            words.clear()
        }
        try {
            iterator.begin()
            do {
                if(iterator.isAtBeginningOf(RIL_TEXTLINE)) flush()
                val text=iterator.getUTF8Text(RIL_WORD)?.trim().orEmpty()
                if(text.isNotBlank() && iterator.confidence(RIL_WORD)>=(if(single) 20 else 45)) {
                    words+=Fragment(text,iterator.getBoundingRect(RIL_WORD),confidence=iterator.confidence(RIL_WORD)/100f)
                }
            } while(iterator.next(RIL_WORD))
            flush()
        } finally { iterator.delete() }
        return fragments
    }
}
