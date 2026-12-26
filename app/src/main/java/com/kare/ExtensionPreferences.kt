package com.kare

import android.os.Bundle
import android.widget.FrameLayout
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.preference.PreferenceFragmentCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.preferenceKey

// A source instance cannot be parceled. If Android recreates the process, return to Sources.
class ExtensionPreferences : FragmentActivity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val source=(application as KareApp).preferencesSource
        if(source !is ConfigurableSource) { finish(); return }
        val root=column().apply {
            setBackgroundColor(ink)
            fitsSystemWindows=true
        }
        root.put(row().apply {
            pad(8)
            put(tool(R.drawable.ic_arrow_back,"Geri") { finish() },dp(48),dp(48))
            put(label(source.name,21,white,700),0,wrap,1f,8)
        })
        val slot=root.put(FrameLayout(this).apply { id=R.id.source_preferences },full,0,1f)
        setContentView(root)
        if(savedInstanceState==null) {
            supportFragmentManager.beginTransaction().replace(slot.id,SourceOptions()).commit()
        }
    }

    override fun onDestroy() {
        if(isFinishing) (application as KareApp).preferencesSource=null
        super.onDestroy()
    }
}

class SourceOptions : PreferenceFragmentCompat() {
    override fun onCreatePreferences(state:Bundle?,rootKey:String?) {
        val source=(requireActivity().application as KareApp).preferencesSource as? ConfigurableSource ?: return
        preferenceManager.sharedPreferencesName=source.preferenceKey()
        val screen=preferenceManager.createPreferenceScreen(preferenceManager.context)
        try {
            source.setupPreferenceScreen(screen)
            preferenceScreen=screen
        } catch(e:Exception) { unsupported() }
        catch(e:LinkageError) { unsupported() }
    }
    private fun unsupported() {
        Toast.makeText(context,tr("Eklentinin ayar ekranı uyumlu değil."),Toast.LENGTH_LONG).show()
        activity?.finish()
    }
}
