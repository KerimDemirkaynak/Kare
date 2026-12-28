package com.kare

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.text.format.DateUtils
import android.view.View
import android.widget.*
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

private object Strings {
    var data=JSONObject()
    var fallback=JSONObject()
    var active="tr"
    var names=emptyList<String>()
}
internal fun tr(text:String):String {
    if(Strings.active=="tr") return text
    return Strings.data.opt(text) as? String ?: Strings.fallback.optString(text,text)
}
internal fun Context.ui(text:String)=tr(text)

internal fun extensionCount(count:Int):String {
    val locale=Locale.forLanguageTag(Strings.active)
    val noun=if(count==1 && locale.language in setOf("en","de","es","it","fr","pt")) {
        val single=tr("Eklenti")
        if(locale.language=="de") single else single.lowercase(locale)
    } else tr("eklenti")
    return "$count $noun"
}

internal fun Context.loadLanguage() {
    fun load(name:String)=assets.open(name).bufferedReader().use { it.readText() }
    if(Strings.names.isEmpty()) {
        val names=org.json.JSONArray(load("locales.json"))
        Strings.names=List(names.length()) { names.getString(it) }
    }
    val device=resources.configuration.locales[0]
    val code=optionsStore.getString("locale","").orEmpty()
    val deviceLanguage=when(device.language) { "in" -> "id"; "iw" -> "he"; else -> device.language }
    val language=listOf(code,device.toLanguageTag(),deviceLanguage+"-"+device.country,deviceLanguage,
        if(deviceLanguage=="zh") {
            if(device.script=="Hant" || device.country in listOf("TW","HK","MO")) "zh-TW" else "zh-CN"
        } else Strings.names.firstOrNull { it.startsWith(deviceLanguage+"-") } ?: "en",
        "en").first { it in Strings.names }
    if(language!=Strings.active) {
        if(language!="tr" && Strings.fallback.length()==0) Strings.fallback=JSONObject(load("ui/en.json"))
        Strings.data=when(language) {
            "tr" -> JSONObject()
            "en" -> Strings.fallback
            else -> JSONObject(load("ui/$language.json"))
        }
        Strings.active=language
    }
}
internal fun Context.setPalette() {
    loadLanguage()
    val theme=optionsStore.getInt("theme",0)
    val light=theme==1 || (theme==3 && resources.configuration.uiMode and 48==16)
    ink=when { light -> 0xfff8faf4.toInt();theme==2 -> Color.BLACK;else -> Color.rgb(18,19,21) }
    panel=when { light -> 0xffe5ebdf.toInt();theme==2 -> 0xff131313.toInt();else -> Color.rgb(34,36,40) }
    lime=if(light) 0xff38680a.toInt() else Color.rgb(211,252,106)
    white=if(light) 0xff151b14.toInt() else Color.rgb(247,247,243)
    muted=if(light) 0xff4c554c.toInt() else Color.rgb(174,177,184)
    if(light) setTheme(android.R.style.Theme_Material_Light_NoActionBar)
}
internal val Context.largeScreen get()=when(optionsStore.getInt("layout",0)) {
    1 -> false
    2,3 -> true
    else -> resources.configuration.smallestScreenWidthDp>=600 || resources.configuration.uiMode and 15==Configuration.UI_MODE_TYPE_TELEVISION
}
internal fun Context.languageName(tag:String):String {
    if(tag=="all") return ui("Tüm diller")
    val loc=Locale.forLanguageTag(tag.replace('_','-'))
    val l=Locale.forLanguageTag(Strings.active)
    return loc.getDisplayName(l).replaceFirstChar { it.titlecase(l) }.ifBlank { tag }
}
internal fun Context.dateLabel(time:Long,includeTime:Boolean=false,relative:Boolean=true):String {
    if(relative && optionsStore.getBoolean("relative",true) && System.currentTimeMillis()-time in 0L until 7*86400000L)
        return DateUtils.getRelativeTimeSpanString(time,System.currentTimeMillis(),60000).toString()
    val date=listOf("dd.MM.yyyy","yyyy-MM-dd","dd MMM yyyy","MM/dd/yyyy")[optionsStore.getInt("date",0)]
    val clock=if(!includeTime) "" else if(optionsStore.getInt("time",0)==0) " HH:mm" else " hh:mm a"
    return SimpleDateFormat(date+clock,Locale.forLanguageTag(Strings.active)).format(Date(time))
}
internal fun MainActivity.appearance(b:LinearLayout) {
    fun choose(title:String,key:String,entries:List<String>,refresh:Boolean=false) {
        b.put(label(title,16,lime,700),gap=16)
        b.put(selector(entries.toTypedArray(),optionsStore.getInt(key,0)) {
            if(it!=optionsStore.getInt(key,0)) {
                optionsStore.edit().putInt(key,it).apply()
                if(refresh) recreate()
            }
        },height=dp(50))
    }
    val langs=listOf("")+Strings.names.sortedBy { languageName(it) }
    b.put(label("Uygulama dili",16,lime,700),gap=16)
    b.put(selector(langs.map { if(it.isEmpty()) ui("Sistem ayarı") else languageName(it) }.toTypedArray(),
        langs.indexOf(optionsStore.getString("locale","")).coerceAtLeast(0)) {
        if(langs[it]!=optionsStore.getString("locale","")) {
            optionsStore.edit().putString("locale",langs[it]).apply()
            recreate()
        }
    },height=dp(50))
    choose("Tema","theme",listOf("Koyu",if(Strings.active=="tr") "Açık" else "Açık tema","AMOLED","Sistem ayarı"),true)
    choose("Ekran düzeni","layout",listOf("Otomatik","Telefon","Tablet","TV"),true)
    choose("Tarih biçimi","date",listOf("31.12.2026","2026-12-31","31 Ara 2026","12/31/2026"))
    choose("Saat biçimi","time",listOf("24 saat","12 saat"))
    b.put(Switch(this).apply {
        text=tr("Göreceli zaman");setTextColor(white)
        isChecked=optionsStore.getBoolean("relative",true)
        setOnCheckedChangeListener { _,v->optionsStore.edit().putBoolean("relative",v).apply() }
    },height=dp(54))
    switchRow(b,"Hareketi azalt","İndirme çubuğunun yumuşak ilerlemesini kapatır.","reduceMotion")
}

internal fun displayLocale():Locale=Locale.forLanguageTag(Strings.active)
