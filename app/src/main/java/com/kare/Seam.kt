package com.kare

import android.graphics.*
import kotlin.math.*

// Only keep the pixels of translated cross-file bubbles. Neither page is
// resized in the book or when the reader saves an individual image.
internal data class EdgePatch(val page:Int,val bounds:Rect,val pixels:Bitmap)
internal data class Seam(val band:Bitmap,val cut:Int,val offset:Int,val belowWidth:Int) {
    fun crosses(b:Balloon):Boolean {
        val r=Rect().apply { b.lines.forEach { union(it) } }
        return r.top<cut && r.bottom>cut && r.top>1 && r.bottom<band.height-1
    }
    fun patches(index:Int,translated:Bitmap,list:List<Balloon>):List<EdgePatch> {
        val result=mutableListOf<EdgePatch>()
        for(b in list.filter { it.translation.isNotBlank() && crosses(it) }) {
            val region=Rect(b.area).apply { b.lines.forEach { union(it) }; inset(-4,-4);intersect(0,0,band.width,band.height) }
            for(i in 0..1) {
                val r=Rect(region)
                if(i==0) r.bottom=cut else r.top=cut
                val image=Bitmap.createBitmap(translated,r.left,r.top,r.width(),r.height())
                if(i==0) r.offset(0,offset)
                else {
                    r.offset(0,-cut)
                    val z=belowWidth.toFloat()/band.width
                    r.set((r.left*z).roundToInt(),0,(r.right*z).roundToInt(),(r.bottom*z).roundToInt())
                }
                result+=EdgePatch(index+i,r,image)
            }
        }
        return result
    }
}
internal fun joinEdges(upper:Bitmap,lower:Bitmap):Seam {
    val w=upper.width
    val height=min(520,(w*.45f).roundToInt().coerceAtLeast(1))
    val a=min(upper.height,height)
    val b=min(lower.height,max(1,(height.toFloat()*lower.width/w).roundToInt()))
    val out=Bitmap.createBitmap(w,a+max(1,(b.toFloat()*w/lower.width).roundToInt()),Bitmap.Config.ARGB_8888)
    Canvas(out).apply {
        drawBitmap(upper,Rect(0,upper.height-a,w,upper.height),Rect(0,0,w,a),null)
        drawBitmap(lower,Rect(0,0,lower.width,b),Rect(0,a,w,out.height),Paint(Paint.FILTER_BITMAP_FLAG))
    }
    return Seam(out,a,upper.height-a,lower.width)
}
internal fun edgeHasDetail(image:Bitmap,bottom:Boolean):Boolean {
    val y=if(bottom) image.height-1 else 0
    for(row in 0 until min(image.height,10) step 2) {
        var low=255;var high=0
        for(x in 0 until image.width step max(1,image.width/450)) {
            val v=light(image.getPixel(x,if(bottom) y-row else row))
            low=min(low,v);high=max(high,v)
        }
        if(high-low>65) return true
    }
    return false
}
