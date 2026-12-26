package com.kare

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Base64
import eu.kanade.tachiyomi.network.awaitSuccess
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

// Optional PaddleOCR 3.x basic serving API. It is isolated from both the
// extension client and the translation provider, including credentials.
internal object Paddle {
    private val client=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(70,TimeUnit.SECONDS).build()
    fun valid(url:String)=url.toHttpUrlOrNull()?.let {
        it.isHttps && it.username.isBlank() && it.password.isBlank() && it.query==null && it.fragment==null
    }==true
    suspend fun read(bitmap:Bitmap,options:Options):List<Fragment> {
        require(valid(options.paddle))
        val binary=ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG,96,binary))
        val payload=JSONObject().put("file",Base64.encodeToString(binary.toByteArray(),Base64.NO_WRAP))
            .put("fileType",1).put("useDocOrientationClassify",false).put("useDocUnwarping",false)
            .put("visualize",false)
        val request=Request.Builder().url(options.paddle)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
        if(options.paddleToken.isNotBlank()) request.header("Authorization","token "+options.paddleToken)
        return client.newCall(request.build()).awaitSuccess().use {
            val bytes=ByteArrayOutputStream()
            it.body.byteStream().copyBounded(bytes,8*1024*1024)
            parse(JSONObject(bytes.toString("UTF-8")),bitmap.width,bitmap.height)
        }
    }
    fun parse(data:JSONObject,width:Int,height:Int):List<Fragment> {
        val page=data.getJSONObject("result").getJSONArray("ocrResults").getJSONObject(0).getJSONObject("prunedResult")
        val texts=page.getJSONArray("rec_texts")
        val polys=page.getJSONArray("rec_polys")
        val scores=page.optJSONArray("rec_scores")
        return (0 until minOf(2000,texts.length())).mapNotNull { i ->
            val p=polys.getJSONArray(i)
            val rect=Rect(width,height,0,0)
            for(j in 0 until p.length()) {
                val point=p.getJSONArray(j)
                val x=point.getInt(0);val y=point.getInt(1)
                rect.left=minOf(rect.left,x);rect.right=maxOf(rect.right,x)
                rect.top=minOf(rect.top,y);rect.bottom=maxOf(rect.bottom,y)
            }
            val confidence=scores?.optDouble(i,.7)?.toFloat() ?: .7f
            if(!rect.intersect(0,0,width,height) || confidence<.35f) null
            else Fragment(texts.getString(i).take(600),rect,confidence=confidence)
        }
    }
}
