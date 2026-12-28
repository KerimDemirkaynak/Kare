package com.kare

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.Spinner
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.serialization.json.Json
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk=[34],qualifiers="tr-rTR-w390dp-h844dp-xxhdpi")
class TranslationLanguageTest {
    private fun tree(view:View):Sequence<View> = sequence {
        yield(view)
        if(view is ViewGroup) for(i in 0 until view.childCount) yieldAll(tree(view.getChildAt(i)))
    }
    private fun idle()=Shadows.shadowOf(Looper.getMainLooper()).idle()

    @Test fun providerTargets() {
        val targets=TranslationLanguages
        assertEquals(TranslateLanguage.getAllLanguages().toSet(),targets.local)
        assertEquals("de",targets.default("de-DE",targets.local))
        assertEquals("en",targets.default("zz-ZZ",targets.local))
        assertEquals("zh-Hant",targets.default("zh-TW",targets.deepL))
        assertEquals("en-US",targets.default("en",targets.deepL))
        assertEquals("pt-BR",targets.default("pt-BR",targets.deepL))
        assertEquals("pt",targets.match("pt-BR",targets.local))
        assertTrue(sameLanguage("en","en-GB"))
        assertFalse(sameLanguage("it","tr"))
        assertTrue("tr" in targets.local)
        assertTrue(targets.chat.containsAll(listOf("fr","tr","ja","uk","hi","ar")))
        val sample="""[{"lang":"en","usable_as_target":false},{"lang":"en-US","usable_as_target":true},{"lang":"tr","usable_as_target":true},{"lang":"es-419","usable_as_target":true}]"""
        assertEquals(setOf("en-US","tr","es-419"),targets.parseDeepL(sample))
    }

    @Test fun allProvidersReceiveTheSelectedLanguage() {
        for(provider in 1..8) {
            val request=translationRequest(Options("en",provider,"test",defaults[provider],target="pt-BR"),listOf("Good morning"))
            val body=JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
            if(provider==8) {
                assertEquals("PT-BR",body.getString("target_lang"))
                assertEquals("EN",body.getString("source_lang"))
            } else {
                val prompt=if(provider==7) body.getString("system") else body.getJSONArray("messages").getJSONObject(0).getString("content")
                assertTrue(prompt,prompt.contains("(pt-BR)") && prompt.contains("(en)"))
                assertFalse(prompt.contains("Turkish"))
            }
        }
    }

    @Test fun settingsPersistAcrossRestartAndUILanguageChanges() {
        val ctrl=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=ctrl.get()
        assertEquals("tr",a.options.target)
        a.settings()
        idle()
        val views=tree(a.window.decorView)
        val selector=views.filterIsInstance<Spinner>().single { it.contentDescription=="Çeviri dili" }
        val provider=views.filterIsInstance<Spinner>().single { it.count==engines.size && it.getItemAtPosition(1)=="OpenAI" }
        assertEquals(TranslateLanguage.getAllLanguages().size+1,selector.count)
        fun choose(tag:String) {
            val label=a.languageName(tag)
            selector.setSelection((1 until selector.count).first { selector.getItemAtPosition(it)==label })
            idle()
        }
        choose("fr")
        provider.setSelection(8)
        idle()
        assertEquals(TranslationLanguages.deepL.size+1,selector.count)
        assertEquals(a.languageName("fr"),selector.selectedItem)
        provider.setSelection(0)
        idle()
        assertEquals(a.languageName("fr"),selector.selectedItem)
        val save=views.filterIsInstance<Button>().first { it.text=="Kaydet" }
        choose("en")
        save.performClick()
        assertEquals("tr",a.options.target)
        choose("de")
        save.performClick()
        assertEquals("de",a.options.target)
        a.optionsStore.edit().putString("locale","fr").apply()
        ctrl.recreate()
        assertEquals("de",ctrl.get().options.target)
        assertEquals("en",ctrl.get().options.lang)
        ctrl.pause().stop().destroy()
    }

    @Test @Config(qualifiers="en-rUS") fun englishDeviceStartsWithEnglishOutput() {
        val a=RuntimeEnvironment.getApplication()
        val config=a.loadTranslationOptions()
        assertEquals("en",config.target)
        assertNotEquals(config.lang,config.target)
    }

    @Test fun oldTurkishChaptersStayAvailableAfterAnotherTranslation() {
        val t=Transfer(Series("test",1,"Name","/series","Demo"),"/ch","Ch",1,
            file="file:///orig.cbz",translatedFile="file:///old-tr.cbz",translatedPages=7)
        val old=Json.decodeFromString<Transfer>(Json.encodeToString(Transfer.serializer(),t))
        val updated=old.withTranslation("de","file:///new-de.cbz",5)
        val saved=Json.decodeFromString<Transfer>(Json.encodeToString(Transfer.serializer(),updated))
        assertEquals(t.file,saved.file)
        assertEquals(t.translatedFile,saved.translations()["tr"]?.uri)
        assertEquals(5,saved.translations()["de"]?.pages)
        assertNull(saved.translations()["it"])
    }
}
