package com.kare

import android.content.Context
import android.widget.*
import com.google.mlkit.nl.translate.TranslateLanguage
import java.util.Locale
import org.json.JSONArray

// The app locale only localizes language names. The system locale determines the initial output.
internal fun languageTag(value:String):String {
    val tag=Locale.forLanguageTag(value.replace('_','-')).toLanguageTag()
    return when(tag.substringBefore('-')) {
        "iw" -> "he"+tag.drop(2)
        "in" -> "id"+tag.drop(2)
        "ji" -> "yi"+tag.drop(2)
        else -> tag
    }
}

internal fun sameLanguage(a:String,b:String)=languageTag(a).substringBefore('-')==languageTag(b).substringBefore('-')

internal object TranslationLanguages {
    val local by lazy { TranslateLanguage.getAllLanguages().toSet() }
    // A starter list for offline configuration. DeepL can refresh it from its authenticated API.
    val deepL="ar bg cs da de el en-GB en-US es et fi fr hu id it ja ko lt lv nb nl pl pt-BR pt-PT ro ru sk sl sv tr uk zh-Hans zh-Hant".split(" ").toSet()
    // Chat endpoints have no standard language discovery API. Actual coverage depends on the model.
    val chat by lazy {
        (Locale.getISOLanguages().asList()+Locale.getAvailableLocales().map { it.language }+
            local+deepL+listOf("zh","pt","en","yue","ckb","kmr","sdh","ceb","sah"))
            .map(::languageTag).filter { it!="und" }.toSet()
    }

    fun match(tag:String,available:Set<String>):String? {
        val code=languageTag(tag)
        val lang=code.substringBefore('-')
        val locale=Locale.forLanguageTag(code)
        val variant=when(lang) {
            "zh" -> if(locale.script=="Hant" || locale.country in setOf("TW","HK","MO")) "zh-Hant" else "zh-Hans"
            "en" -> if(locale.country in setOf("GB","AU","IE","NZ")) "en-GB" else "en-US"
            "pt" -> if(locale.country=="BR") "pt-BR" else "pt-PT"
            "no" -> "nb"
            "nb","nn" -> "no"
            "fil" -> "tl"
            "tl" -> "fil"
            else -> lang
        }
        return listOf(code,variant,lang).firstOrNull { it in available }
            ?: available.firstOrNull { it.substringBefore('-')==lang }
    }

    fun default(device:String,available:Set<String>):String =
        match(device,available) ?: match("en",available) ?: available.first()

    fun parseDeepL(data:String):Set<String> {
        val items=JSONArray(data)
        return buildSet {
            for(i in 0 until items.length()) {
                val row=items.getJSONObject(i)
                if(!row.optBoolean("usable_as_target")) continue
                val tag=languageTag(row.getString("lang"))
                if(tag.matches(Regex("[a-z]{2,3}(-[A-Za-z0-9]{2,8})*")) && tag!="und") add(tag)
            }
        }.also { require("tr" in it && "en-US" in it) }
    }
}

internal val Context.deviceTag get()=resources.configuration.locales[0].toLanguageTag()

internal fun Context.loadTranslationOptions():Options {
    val prefs=getSharedPreferences("kare",0)
    val local=TranslationLanguages.local
    val saved=prefs.getString("translationLanguage","").orEmpty()
    val target=TranslationLanguages.match(saved,local) ?: TranslationLanguages.default(deviceTag,local)
    var source=prefs.getString("language",null)?.takeIf { it in languages } ?: "en"
    var ocr=prefs.getInt("ocr",0).takeIf { it in ocrChoices() } ?: 0
    if(sameLanguage(source,target)) {
        source=if(target=="en") "ja" else "en"
        if(source!="en" && ocr in listOf(1,2,3,5,7)) ocr=0
    }
    return Options(source,ocr=ocr,target=target)
}

internal class TargetPicker(private val activity:MainActivity,private val prefs:android.content.SharedPreferences) {
    val view=Spinner(activity).apply { contentDescription=tr("Çeviri dili") }
    private var codes=listOf<String>()
    private var preferred=prefs.getString("translationLanguage","").orEmpty()
    private var previous=""
    private var deepL=prefs.getStringSet("deeplTargets",null)?.toSet()?.takeIf { it.isNotEmpty() } ?: TranslationLanguages.deepL
    private var family=-1
    private val names=mutableMapOf<String,String>()
    val selection get()=codes.getOrNull(view.selectedItemPosition) ?: previous
    val target get()=selection.ifEmpty { system }
    private var system=""

    fun update(provider:Int,refreshed:Set<String>?=null) {
        val group=when(provider) { 0,8 -> provider; else -> 1 }
        if(family==group && refreshed==null) return
        if(refreshed!=null) {
            deepL=refreshed
            prefs.edit().putStringSet("deeplTargets",deepL).apply()
        }
        if(family!=-1 && selection!=previous) preferred=selection
        family=group
        val available=when(group) {
            0 -> TranslationLanguages.local
            8 -> deepL
            else -> TranslationLanguages.chat
        }
        system=TranslationLanguages.default(activity.deviceTag,available)
        previous=TranslationLanguages.match(preferred,available).orEmpty()
        fun name(tag:String)=names.getOrPut(tag) { activity.languageName(tag) }
        val collator=java.text.Collator.getInstance(displayLocale())
        codes=listOf("")+available.sortedWith(compareBy(collator) { name(it) })
        val labels=codes.map { if(it.isEmpty()) tr("Sistem ayarı")+" · "+name(system) else name(it) }
        view.adapter=ArrayAdapter(activity,android.R.layout.simple_spinner_dropdown_item,labels)
        view.setSelection(codes.indexOf(previous))
    }
}
