package com.kare

import android.app.AlertDialog
import android.widget.CheckBox
import android.widget.ScrollView
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import androidx.core.widget.doAfterTextChanged

fun MainActivity.sourceFilters(filters:FilterList,submit:(FilterList?)->Unit) {
    if(filters.isEmpty()) { toast("Bu kaynak arama filtresi sunmuyor."); return }
    val body=column().apply { pad(20,12) }
    fun add(item:Filter<*>) {
        fun heading() {
            if(item.name.isNotBlank()) body.put(label(item.name,16,lime,710),gap=14)
        }
        when(item) {
            is Filter.Separator -> body.put(android.view.View(this).apply { setBackgroundColor(panel) },full,dp(2),gap=12)
            is Filter.Header -> heading()
            is Filter.Text -> {
                heading()
                body.put(field(item.name,item.state).apply {
                    doAfterTextChanged { item.state=it.toString() }
                },gap=6)
            }
            is Filter.CheckBox -> body.put(CheckBox(this).apply {
                text=item.name
                isChecked=item.state
                setOnCheckedChangeListener { _,value -> item.state=value }
            },height=dp(48))
            is Filter.Select<*> -> {
                heading()
                if(item.values.isNotEmpty()) body.put(selector(item.values.map { it.toString() }.toTypedArray(),
                    item.state.coerceIn(item.values.indices)) { item.state=it },height=dp(48))
            }
            is Filter.TriState -> {
                heading()
                body.put(selector(arrayOf("Fark etmez","Dahil et","Hariç tut"),item.state.coerceIn(0,2)) {
                    item.state=it
                },height=dp(48))
            }
            is Filter.Group<*> -> {
                heading()
                item.state.filterIsInstance<Filter<*>>().forEach { add(it) }
            }
            is Filter.Sort -> {
                heading()
                val values=listOf("Varsayılan")+item.values.flatMap { listOf("$it ↑","$it ↓") }
                val selected=item.state?.let { it.index*2+if(it.ascending) 1 else 2 } ?: 0
                body.put(selector(values.toTypedArray(),selected.coerceIn(values.indices)) { pos ->
                    item.state=if(pos==0) null else Filter.Sort.Selection((pos-1)/2,pos%2==1)
                },height=dp(48))
            }
        }
    }
    filters.forEach(::add)
    AlertDialog.Builder(this).setTitle(tr("Kaynak filtreleri"))
        .setView(ScrollView(this).apply { addView(body) })
        .setPositiveButton(tr("Uygula")) { _,_ -> submit(filters) }
        .setNeutralButton(tr("Sıfırla")) { _,_ -> submit(null) }
        .setNegativeButton(tr("Vazgeç"),null).show()
}
