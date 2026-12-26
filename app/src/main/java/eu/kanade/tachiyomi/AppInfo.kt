// Adapted from https://github.com/mihonapp/mihon
// Copyright Mihon contributors, Apache-2.0
package eu.kanade.tachiyomi

import android.content.Context
import com.kare.BuildConfig
import eu.kanade.tachiyomi.source.model.SManga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

@Suppress("UNUSED")
object AppInfo {
    fun getVersionCode(): Int = BuildConfig.VERSION_CODE
    fun getVersionName(): String = BuildConfig.VERSION_NAME
    fun getSupportedImageMimeTypes(): List<String> = listOf(
        "image/avif","image/gif","image/heif","image/jpeg","image/jxl","image/png","image/webp","image/jp2","image/jpx"
    )
    fun getMaxContentRating(): SManga.ContentRating {
        val prefs=Injekt.get<Context>().getSharedPreferences("source_network",Context.MODE_PRIVATE)
        return SManga.ContentRating.entries.getOrNull(prefs.getInt("rating",3)) ?: SManga.ContentRating.Adults
    }
}
