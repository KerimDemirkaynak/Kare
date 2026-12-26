package com.kare

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.*
import android.widget.*

const val full = ViewGroup.LayoutParams.MATCH_PARENT
const val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
var ink = Color.rgb(18,19,21)
var panel = Color.rgb(34,36,40)
var muted = Color.rgb(174,177,184)
var lime = Color.rgb(211,252,106)
var white = Color.rgb(247,247,243)
fun Context.dp(n: Int) = (resources.displayMetrics.density*n+.5f).toInt()
fun View.pad(x: Int, y: Int = x) = setPadding(context.dp(x),context.dp(y),context.dp(x),context.dp(y))
fun Context.round(tint: Int, radius: Int = 18) = GradientDrawable().apply {
    cornerRadius = dp(radius).toFloat()
    setColor(tint)
}
fun View.action(tint: Int = panel, radius: Int = 18, run: () -> Unit) {
    background = RippleDrawable(ColorStateList.valueOf(0x33777777),context.round(tint,radius),null)
    isFocusable=true
    setOnFocusChangeListener { _,focused -> if(context.largeScreen) {
        foreground=if(focused) GradientDrawable().apply { cornerRadius=context.dp(radius).toFloat();setStroke(context.dp(3),lime) } else null
    } }
    setOnClickListener { run() }
}
fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
fun <T : View> LinearLayout.put(view: T, width: Int = full, height: Int = wrap, weight: Float = 0f, gap: Int = 0): T {
    val params = LinearLayout.LayoutParams(width,height,weight)
    if (orientation == LinearLayout.VERTICAL) params.topMargin = context.dp(gap) else params.marginStart = context.dp(gap)
    addView(view,params)
    return view
}
private val fonts = mutableMapOf<Int,Typeface>()
fun Context.label(value: String, sp: Int = 16, tint: Int = white, weight: Int = 500) = TextView(this).apply {
    text = ui(value)
    textSize = sp.toFloat()
    typeface = fonts.getOrPut(weight) {
        Typeface.Builder(assets,"figtree.ttf").setFontVariationSettings("'wght' $weight").build()
    }
    setTextColor(tint)
    includeFontPadding = false
}
fun Context.button(value: String, primary: Boolean = false, run: () -> Unit) = Button(this).apply {
    text = ui(value)
    isAllCaps = false
    textSize = 15f
    typeface = label("",weight = 750).typeface
    letterSpacing = 0f
    minWidth = 0
    minimumWidth = 0
    stateListAnimator = null
    setTextColor(if (primary) ink else white)
    action(if (primary) lime else panel, 16, run)
    pad(12,9)
}
fun Context.link(mark: String, title: String, summary: String, run: () -> Unit) = row().apply {
    action(run = run)
    pad(16)
    put(label(mark,24,lime,650).apply { gravity = Gravity.CENTER; background = round(panel,14) },dp(48),dp(48))
    put(column().apply {
        put(label(title,18,white,740))
        put(label(summary,13,muted),gap=4)
    },0,wrap,1f,14)
    put(label("›",26,muted),wrap,gap=8)
}
fun Context.field(hintText: String, initial: String = "") = EditText(this).apply {
    hint = ui(hintText)
    setText(initial)
    setTextColor(white)
    setHintTextColor(muted)
    textSize = 16f
    background = round(panel,12)
    pad(14)
}
fun Context.selector(values: Array<String>, position: Int, selected: (Int) -> Unit) = Spinner(this).apply {
    adapter = ArrayAdapter(context,android.R.layout.simple_spinner_dropdown_item,values.map { ui(it) })
    setSelection(position)
    onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>, view: View?, pos: Int, id: Long) = selected(pos)
        override fun onNothingSelected(parent: AdapterView<*>) {}
    }
}
