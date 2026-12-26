// Adapted from https://github.com/mihonapp/mihon
// Copyright Mihon and Tachiyomi contributors, Apache-2.0
package eu.kanade.tachiyomi.network.interceptor

import android.content.Context
import android.webkit.WebView
import android.webkit.WebSettings
import kotlinx.coroutines.CoroutineScope
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

abstract class WebViewInterceptor(
    private val context:Context,
    private val scope:CoroutineScope,
    private val defaultUserAgentProvider:()->String
):Interceptor {
    abstract fun shouldIntercept(response:Response):Boolean
    abstract fun intercept(chain:Interceptor.Chain,request:Request,response:Response):Response
    override fun intercept(chain:Interceptor.Chain):Response {
        val request=chain.request()
        val response=chain.proceed(request)
        return if(shouldIntercept(response)) intercept(chain,request,response) else response
    }

    protected fun prepareWebView():Boolean = WebView.getCurrentWebViewPackage()!=null
    fun CountDownLatch.awaitFor30Seconds() { await(30,TimeUnit.SECONDS) }
    fun createWebView(request:Request):WebView =
        create(context,request.header("User-Agent")?.takeIf { it.isNotBlank() } ?: defaultUserAgentProvider())

    companion object {
        @android.annotation.SuppressLint("SetJavaScriptEnabled")
        fun create(context:Context,agent:String)=WebView(context).apply {
            settings.javaScriptEnabled=true
            settings.domStorageEnabled=true
            settings.allowContentAccess=false
            settings.allowFileAccess=false
            settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.userAgentString=agent
            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
        }
    }
}
