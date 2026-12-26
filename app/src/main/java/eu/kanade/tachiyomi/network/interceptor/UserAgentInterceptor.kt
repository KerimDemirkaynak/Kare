// Adapted from https://github.com/mihonapp/mihon
// Copyright Mihon and Tachiyomi contributors, Apache-2.0
package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Interceptor
import okhttp3.Response

class UserAgentInterceptor(
    private val defaultUserAgentProvider: () -> String,
    private val customUserAgent: () -> String = { "" },
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()

        val custom = customUserAgent()
        return if (custom.isNotBlank() || originalRequest.header("User-Agent").isNullOrEmpty()) {
            val newRequest = originalRequest
                .newBuilder()
                .removeHeader("User-Agent")
                .addHeader("User-Agent", custom.ifBlank(defaultUserAgentProvider))
                .build()
            chain.proceed(newRequest)
        } else {
            chain.proceed(originalRequest)
        }
    }
}
