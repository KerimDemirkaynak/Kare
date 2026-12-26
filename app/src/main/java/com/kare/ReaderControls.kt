package com.kare

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*

fun Context.tool(symbol:Int, description:String, onClick:()->Unit) = ImageButton(this).apply {
    setImageResource(symbol)
    contentDescription=ui(description)
    setColorFilter(white)
    tooltipText=ui(description)
    action(Color.TRANSPARENT,28,onClick)
    pad(10)
}

class ReaderSheet(private val host:FrameLayout) {
    private val a=host.context
    private val cover=FrameLayout(a)
    private lateinit var content:LinearLayout
    val open get()=cover.parent!=null

    fun dismiss() {
        host.removeView(cover)
        cover.removeAllViews()
    }

    fun show(title:String, fill:ReaderSheet.()->Unit) {
        dismiss()
        cover.setBackgroundColor(0x79000000)
        cover.setOnClickListener { dismiss() }
        content=a.column().apply {
            pad(16,12)
            isClickable=true
        }
        val scroll=ScrollView(a).apply {
            val radius=a.dp(28).toFloat()
            background=GradientDrawable().apply {
                setColor(panel)
                cornerRadii=floatArrayOf(radius,radius,radius,radius,0f,0f,0f,0f)
            }
            clipToOutline=true
            addView(content)
        }
        val panelWidth=minOf(a.dp(560),host.width.takeIf { it>0 } ?: a.resources.displayMetrics.widthPixels)
        cover.addView(scroll,FrameLayout.LayoutParams(panelWidth,wrap,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        host.addView(cover,full,full)
        content.put(View(a).apply { background=a.round(0xff696b6f.toInt(),4) },a.dp(36),a.dp(4))
            .also { (it.layoutParams as LinearLayout.LayoutParams).gravity=Gravity.CENTER_HORIZONTAL }
        content.put(a.label(title,22,white,720).apply { pad(14,14) },gap=4)
        fill()
    }

    fun option(symbol:Int,title:String,detail:String?=null,checked:Boolean=false,action:()->Unit) {
        val color=if(checked) lime else white
        content.put(a.row().apply {
            action(if(checked) (lime and 0xffffff) or 0x21000000 else Color.TRANSPARENT,16) {
                dismiss()
                action()
            }
            pad(14,13)
            minimumHeight=a.dp(55)
            put(ImageView(a).apply { setImageResource(symbol); setColorFilter(color) },a.dp(25),a.dp(25))
            put(a.column().apply {
                put(a.label(title,17,color,if(checked) 700 else 550))
                if(detail!=null) put(a.label(detail,13,muted),gap=3)
            },0,wrap,1f,16)
            if(checked) put(ImageView(a).apply { setImageResource(R.drawable.ic_check); setColorFilter(lime) },a.dp(22),a.dp(22))
        },gap=2)
    }
}

// The crop is a source rectangle only. Export and OCR always use the entire bitmap.
fun marginBounds(image:Bitmap):Rect {
    val w=image.width
    val h=image.height
    val row=IntArray(w)
    val bounds=Rect(0,0,w,h)
    fun blank(color:Int): Boolean {
        val r=Color.red(color)
        val g=Color.green(color)
        val b=Color.blue(color)
        return minOf(r,g,b)>245 || maxOf(r,g,b)<10
    }
    fun empty(width:Int):Boolean {
        val white=Color.green(row[0])>128
        for (i in 0 until width) {
            if(!blank(row[i]) || (Color.green(row[i])>128)!=white) return false
        }
        return true
    }
    fun horizontal(y:Int):Boolean {
        image.getPixels(row,0,w,0,y,w,1)
        return empty(w)
    }
    while(bounds.top<h/5 && horizontal(bounds.top)) bounds.top++
    while(bounds.bottom>h*4/5 && horizontal(bounds.bottom-1)) bounds.bottom--
    val col=IntArray(h)
    fun vertical(x:Int):Boolean {
        image.getPixels(col,0,1,x,bounds.top,1,bounds.height())
        val white=Color.green(col[0])>128
        return (0 until bounds.height()).all { blank(col[it]) && (Color.green(col[it])>128)==white }
    }
    while(bounds.left<w/5 && vertical(bounds.left)) bounds.left++
    while(bounds.right>w*4/5 && vertical(bounds.right-1)) bounds.right--
    return bounds
}
