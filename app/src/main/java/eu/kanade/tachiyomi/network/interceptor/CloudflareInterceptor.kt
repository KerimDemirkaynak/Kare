package eu.kanade.tachiyomi.network.interceptor

import android.content.Context
import eu.kanade.tachiyomi.network.AndroidCookieJar
import kotlinx.coroutines.CoroutineScope
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/** Keep challenges out of manga parsers. The user completes them in the visible
 * source WebView, which shares this client's cookie jar and user agent. */
class CloudflareInterceptor(
    context:Context,
    private val cookieManager:AndroidCookieJar,
    scope:CoroutineScope,
    agent:()->String
):WebViewInterceptor(context,scope,agent) {
    override fun shouldIntercept(response:Response)=
        response.header("cf-mitigated").equals("challenge",ignoreCase=true)
    override fun intercept(chain:Interceptor.Chain,request:Request,response:Response):Response {
        val host=response.request.url.host
        response.close()
        throw IOException(host+" · "+com.kare.tr("Bu site doğrulama istiyor. WebView’ı açıp doğrulamayı tamamla ve Tamam’a dokun."))
    }
}
