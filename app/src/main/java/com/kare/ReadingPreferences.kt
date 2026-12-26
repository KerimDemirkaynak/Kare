package com.kare

import android.content.Context

internal fun Context.defaultReadingMode(lang:String):ReadingMode =
    ReadingMode.entries.getOrNull(optionsStore.getInt("mode",-1))
        ?: if(lang=="ko") ReadingMode.WEBTOON else ReadingMode.RTL

internal fun Context.seriesReadingMode(key:String,lang:String,legacyChapter:String?=null):ReadingMode {
    val store=getSharedPreferences("reader",0)
    val modeKey="mode."+digest(key)
    val saved=store.getString(modeKey,null) ?: legacyChapter?.let {
        store.getString("mode."+digest(it),null)?.also { value ->
            store.edit().putString(modeKey,value).apply()
        }
    }
    return ReadingMode.entries.firstOrNull { it.name==saved } ?: defaultReadingMode(lang)
}
