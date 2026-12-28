package com.kare

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.tasks.await
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

val languages = linkedMapOf("en" to "İngilizce", "ja" to "Japonca", "ko" to "Korece", "zh" to "Çince",
    "es" to "İspanyolca", "fr" to "Fransızca", "de" to "Almanca", "pt" to "Portekizce", "it" to "İtalyanca")
val engines = arrayOf("Google · ML Kit", "OpenAI", "Gemini","DeepSeek","xAI · Grok","OpenRouter","NVIDIA","Claude","DeepL")
data class Options(val lang: String, val provider: Int = 0, val key: String = "", val model: String = "", val ocr:Int=0, val paddle:String="",val paddleToken:String="", val target:String=TranslationLanguages.default(java.util.Locale.getDefault().toLanguageTag(),TranslationLanguages.local))

object Translate {
    private val http = OkHttpClient.Builder().followRedirects(false).callTimeout(70, TimeUnit.SECONDS).build()

    private suspend fun <T> session(context:android.content.Context,options:Options,
                                    work:suspend (suspend (Bitmap,Boolean)->List<Fragment>)->T):T {
        val ml:suspend (Bitmap,Boolean)->List<Fragment> = { bitmap,_ -> mlRead(bitmap,options.lang) }
        if(options.ocr in 3..7) {
            require(options.paddle.isBlank()) { "Yerel OCR ile sunucu aynı anda kullanılamaz." }
            return work { bitmap,single ->
                if(options.ocr in 5..6) together({ ml(bitmap,single) },{ LocalPaddle.read(context,options.ocr,bitmap,single) })
                else LocalPaddle.read(context,options.ocr,bitmap,single)
            }
        }
        if(options.ocr==0 || options.lang!="en") return work(ml)
        var started=false
        try {
            return ExtraOcr.run(context) { tess ->
                started=true
                work { bitmap,single ->
                    if(options.ocr==1) tess(bitmap,single)
                    else together({ ml(bitmap,single) },{ tess(bitmap,single) })
                }
            }
        } catch(e:kotlinx.coroutines.CancellationException) { throw e }
        catch(e:Exception) { if(started || options.ocr!=2) throw e }
        catch(e:LinkageError) { if(started || options.ocr!=2) throw e }
        return work(ml)
    }

    suspend fun read(context:android.content.Context,image:Bitmap,options:Options):List<Fragment> =
        session(context,options) { scan -> scan(image,true) }

    private val webAddress=Regex("""(?i)(?:https?://)?(?:[a-z0-9-]+\.)+(?:io|net|org|com|co|me|xyz|to|app|tr)/?""")

    suspend fun balloons(context:android.content.Context,image:Bitmap,options:Options,rtl:Boolean):List<Balloon> =
        session(context,options) { scan ->
            val fragments=if(options.paddle.isBlank()) readCaptions(image) { scan(it,false) }
                else together({readCaptions(image) { scan(it,false) }},{ Paddle.read(image,options) })
            val initial=Detector(image).detect(fragments,rtl,true)
            val groups=recoverLines(image,initial) { scan(it,true) }
            val unique=pruneOverlaps(groups)
            if(options.ocr in 3..7) unique.filterNot { b ->
                val t=b.original.trim()
                webAddress.matches(t) || (options.lang=="en" && t.length==2 &&
                    t.all { it in 'A'..'Z' } && t.none { it in "AEIOUY" } && t !in setOf("SH","HM","MM","PS"))
            } else unique
        }

    private suspend fun mlRead(image: Bitmap, lang: String): List<Fragment> {
        val reader = when (lang) {
            "ja" -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
            "ko" -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
            "zh" -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            else -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        }
        return try {
            val fragments = mutableListOf<Fragment>()
            // Overlap strips so the recognizer never sees a whole long webtoon scaled down.
            var start = 0
            while (start < image.height) {
                val height = minOf(2100, image.height-start)
                val crop = Bitmap.createBitmap(image, 0, start, image.width, height)
                val result = reader.process(InputImage.fromBitmap(crop,0)).await()
                for (block in result.textBlocks) for (line in block.lines) {
                    val box = Rect(line.boundingBox ?: continue)
                    if (start > 0 && box.centerY() < 150) continue
                    if (start+height < image.height && box.centerY() >= height-150) continue
                    box.offset(0,start)
                    val eastAsian = lang in listOf("ja","zh","ko")
                    val words = line.elements.mapNotNull { element ->
                        val bounds = Rect(element.boundingBox ?: return@mapNotNull null)
                        bounds.offset(0,start)
                        Fragment(element.text,bounds,confidence=element.confidence.takeIf { it>0f } ?: .7f)
                    }
                    if (eastAsian || words.isEmpty()) {
                        fragments += Fragment(line.text,box,eastAsian && box.height() > 1.3*box.width())
                    } else fragments += splitLine(words)
                }
                if (start + height == image.height) break
                start += height-300
            }
            fragments
        } finally { reader.close() }
    }

    private fun models(options:Options)=listOf(options.lang,options.target).distinct().filterNot { it=="en" }.map {
        com.google.mlkit.nl.translate.TranslateRemoteModel.Builder(it).build()
    }
    private val remote get()=com.google.mlkit.common.model.RemoteModelManager.getInstance()
    suspend fun ready(options:Options)=models(options).all { remote.isModelDownloaded(it).await() }
    suspend fun prepare(options:Options) {
        for(model in models(options)) if(!remote.isModelDownloaded(model).await())
            remote.download(model,DownloadConditions.Builder().build()).await()
    }
    suspend fun words(options: Options, lines: List<String>): List<String> {
        if (lines.isEmpty()) return emptyList()
        require(!sameLanguage(options.lang,options.target))
        if (options.provider != 0) return lines.chunked(20).flatMap { ai(options,it) }
        val translator = Translation.getClient(TranslatorOptions.Builder()
            .setSourceLanguage(options.lang).setTargetLanguage(options.target).build())
        return try {
            translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            lines.map { text ->
                val input=if(options.lang=="en") sentenceForTranslation(text) else text
                val result=translator.translate(input).await()
                if(options.lang=="en" && input!=text && checkedText(text,result).isBlank())
                    translator.translate(text).await()
                else result
            }
        } finally { translator.close() }
    }

    internal suspend fun deepLTargets(key:String,plan:String):Set<String> {
        val request=Request.Builder().url(deepLBase(plan)+"/v3/languages?resource=translate_text&include=beta")
            .header("Authorization","DeepL-Auth-Key $key").build()
        return http.newCall(request).awaitSuccess().use { TranslationLanguages.parseDeepL(it.body.string()) }
    }

    private suspend fun ai(o: Options, lines: List<String>): List<String> {
        val request=translationRequest(o,lines)
        return http.newCall(request).awaitSuccess().use {
            translations(o.provider,lines.size,JSONObject(it.body.string()))
        }
    }
}

// English speech in all caps is often interpreted as acronyms. Preserve
// contractions, sentence boundaries and single labels (e.g. a player's name).
internal fun sentenceForTranslation(source:String):String {
    if(source.any(Char::isLowerCase) || source.count { it==' ' }<2) return source
    val clean=source.replace('’','\'').replace(Regex("(?i)\\b([a-z]+)\\s*'\\s*(s|re|d|m|ll|ve|t)\\b"),"$1'$2")
        .lowercase().replace(Regex("\\bi\\b"),"I")
    var initial=true
    return buildString {
        for(ch in clean) {
            append(if(initial) ch.uppercaseChar() else ch)
            if(ch.isLetter()) initial=false
            if(ch in ".!?") initial=true
        }
    }
}

private val englishTokens=Regex("[a-z]+")
private val functionWords=setOf("the","his","her","our","their","they","and","you","your","with","for","that","when","this","from","was","were","would","could","have","has","didn","but","off","through","out","she","into")
private fun untranslatedRun(source:String,result:String):Boolean {
    fun words(value:String)=englishTokens.findAll(value.lowercase()).map { it.value }.toList()
    val before=words(source)
    if(before.size<3) return false
    val after=words(result)
    return after.zipWithNext().any { pair ->
        (pair.first in functionWords || pair.second in functionWords) && pair in before.zipWithNext()
    }
}

// Preserve artwork for unchanged proper names and obvious OCR/translation corruption.
internal fun checkedText(original:String,translated:String):String {
    val result=translated.trim()
    fun letters(s:String)=s.filter { it.isLetterOrDigit() }.lowercase()
    if(letters(original)==letters(result) || untranslatedRun(original,result)) return ""
    if(original.none { it.isDigit() } && result.count { it.isDigit() }>=3 &&
        result.any { it.isLetter() } && Regex("[a-zA-Z][0-9]|[0-9][a-zA-Z]").containsMatchIn(result)) return ""
    return result
}
