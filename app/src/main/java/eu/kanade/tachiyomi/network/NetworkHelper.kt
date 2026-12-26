package eu.kanade.tachiyomi.network

import android.content.Context
import com.kare.rewrite
import android.webkit.WebSettings
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import eu.kanade.tachiyomi.network.interceptor.UncaughtExceptionInterceptor
import eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor
import okhttp3.OkHttpClient
import okhttp3.Cache
import java.io.File
import java.util.concurrent.TimeUnit

class NetworkHelper(private val context: Context) {
    val cookieJar = AndroidCookieJar()
    private val prefs = context.getSharedPreferences("source_network", Context.MODE_PRIVATE)
    private val deviceAgent by lazy {
        runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull()
            ?.takeIf { it.isNotBlank() && it.all { c -> c.code in 32..126 } }
            ?: "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Mobile Safari/537.36"
    }
    var customAgent: String
        get() = prefs.getString("ua", "").orEmpty()
        set(value) {
            require(value.all { it.code in 32..126 })
            prefs.edit().putString("ua",value).apply()
        }
    var dnsProvider:Int
        get()=prefs.getInt("doh",0)
        set(value) {
            require(value in 0..12)
            prefs.edit().putInt("doh",value).apply()
            client.connectionPool.evictAll()
        }
    private val resolvers=java.util.concurrent.ConcurrentHashMap<Int,okhttp3.Dns>()
    private fun resolver(provider:Int):okhttp3.Dns {
        if(provider==0) return okhttp3.Dns.SYSTEM
        return resolvers.computeIfAbsent(provider) {
            // A separate bootstrap client never forwards source cookies to a resolver.
            val builder=OkHttpClient.Builder()
            when(it) {
                PREF_DOH_CLOUDFLARE -> builder.dohCloudflare()
                PREF_DOH_GOOGLE -> builder.dohGoogle()
                PREF_DOH_ADGUARD -> builder.dohAdGuard()
                PREF_DOH_QUAD9 -> builder.dohQuad9()
                PREF_DOH_ALIDNS -> builder.dohAliDNS()
                PREF_DOH_DNSPOD -> builder.dohDNSPod()
                PREF_DOH_360 -> builder.doh360()
                PREF_DOH_QUAD101 -> builder.dohQuad101()
                PREF_DOH_MULLVAD -> builder.dohMullvad()
                PREF_DOH_CONTROLD -> builder.dohControlD()
                PREF_DOH_NJALLA -> builder.dohNajalla()
                PREF_DOH_SHECAN -> builder.dohShecan()
            }
            builder.build().dns
        }
    }
    val client = OkHttpClient.Builder()
        .proxySelector(com.kare.SourceProxy(context))
        .dns(object:okhttp3.Dns {
            override fun lookup(hostname:String)=resolver(dnsProvider).lookup(hostname)
        })
        .cookieJar(cookieJar)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .connectTimeout(30,TimeUnit.SECONDS)
        .cache(Cache(File(context.cacheDir,"network_cache"),5L*1024*1024))
        // Extensions locate these by simple class name and reorder them on their own builder.
        .addInterceptor(UncaughtExceptionInterceptor { context.rewrite(it) })
        .addInterceptor(UserAgentInterceptor(::defaultUserAgentProvider) { customAgent })
        .addInterceptor(CloudflareInterceptor(context,cookieJar,kotlinx.coroutines.MainScope(),::defaultUserAgentProvider))
        .build()
    val cloudflareClient get() = client
    fun defaultUserAgentProvider() = customAgent.ifEmpty { deviceAgent }
}
