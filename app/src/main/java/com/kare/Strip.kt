package com.kare

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import kotlin.math.*

enum class ReadingMode(val title: String, val icon: Int, val continuous: Boolean = false) {
    RTL("Sağdan sola", R.drawable.ic_reader_right_to_left),
    LTR("Soldan sağa", R.drawable.ic_reader_left_to_right),
    VERTICAL("Dikey sayfalı", R.drawable.ic_reader_vertical),
    WEBTOON("Webtoon", R.drawable.ic_reader_long_strip, true),
    GAPS("Aralıklı dikey", R.drawable.ic_reader_long_strip_gaps, true)
}

// Zoom, selection and drawing share a single mapping from bitmap pixels to screen coordinates.
class Strip(context: Context, val count: Int, initial: ReadingMode) : View(context) {
    var mode = initial
        private set
    var index = 0
        private set
    var zoom = 1f
        private set
    var selecting = false
        set(value) { field=value; selection=null; invalidate() }
    var image: (Int) -> Bitmap? = { null }
    var onVisible: (Int, IntRange) -> Unit = { _,_ -> }
    var onTap: () -> Unit = {}
    var onHold: (Int, Int, Int) -> Unit = { _,_,_ -> }
    var onRegion: (Int, Rect) -> Unit = { _,_ -> }
    var onEdge: (Int) -> Unit = {}
    var onMove: () -> Unit = {}

    private val eink=context.optionsStore.getBoolean("eink",false)
    private val wide=context.optionsStore.getBoolean("fitWidth",false)
    private val noDouble=context.optionsStore.getBoolean("noDouble",false)
    private val areas = Array(count) { Rect(0,0,1000,1440) }
    private val tops = FloatArray(count+1)
    private val fling = OverScroller(context)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=lime
        style=Paint.Style.STROKE
        strokeWidth=context.dp(2).toFloat()
    }
    private var offsetX=0f
    private var offsetY=0f
    private var drag=0f
    private var animator: ValueAnimator?=null
    private var selection: RectF?=null
    private var selectedIndex=0
    private val origin=PointF()
    private var visible=0..0
    private var pinching=false
    private var moved=false
    private var edgeStart=0f
    private var topStart=false
    private var bottomStart=false
    private val factor get() = if (mode==ReadingMode.RTL) -1 else 1
    private val length get() = if (mode==ReadingMode.VERTICAL) height else width
    private val gap get() = if(mode==ReadingMode.GAPS) context.dp(14) else 0
    private val maxY get() = (tops[count]-gap-height).coerceAtLeast(0f)

    init {
        isClickable=true
        isFocusable=true
        setBackgroundColor(Color.BLACK)
        contentDescription=tr("Okuyucu")
    }

    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        if (w>0 && h>0) {
            // System bars change the available height during a swipe or pinch.
            if (w==oldw && oldh>0) { update(true); return }
            val fraction = if (oldw>0 && mode.continuous)
                (offsetY-tops[index])/(tops[index+1]-tops[index]-gap).coerceAtLeast(1f) else 0f
            resetMotion()
            rebuild()
            offsetY = if(mode.continuous) tops[index]+fraction*pageHeight(index) else 0f
            update(true)
        }
    }

    private fun pageHeight(i:Int) = width*zoom*areas[i].height()/areas[i].width()
    private fun rebuild() {
        for (i in areas.indices) tops[i+1]=tops[i]+pageHeight(i)+gap
    }
    private fun fractionAt(y:Float) = (offsetY+y-tops[index])/pageHeight(index).coerceAtLeast(1f)
    private fun pageAt(y:Float):Int {
        val hit=tops.binarySearch(offsetY+y)
        return (if(hit>=0) hit else -hit-2).coerceIn(areas.indices)
    }

    fun setArea(i:Int,area:Rect) {
        if (area==areas[i] || area.isEmpty) return
        val anchor=fractionAt(0f)
        areas[i].set(area)
        if (width==0) return
        rebuild()
        if (mode.continuous) offsetY=tops[index]+anchor*pageHeight(index)
        update()
    }

    fun changeMode(next:ReadingMode) {
        mode=next
        go(index)
    }

    private fun resetMotion() {
        animator?.cancel()
        fling.forceFinished(true)
        zoom=1f
        drag=0f
        offsetX=0f
        offsetY=0f
    }

    fun go(page:Int) {
        resetMotion()
        index=page.coerceIn(areas.indices)
        rebuild()
        if(mode.continuous) offsetY=tops[index]
        update(true)
    }

    private fun pageScale(i:Int):Float {
        val box=areas[i]
        val fitWidth=width.toFloat()/box.width()
        return (if(mode.continuous || wide) fitWidth else min(fitWidth,height.toFloat()/box.height()))*zoom
    }

    private fun target(i:Int):RectF {
        val scale=pageScale(i)
        val w=areas[i].width()*scale
        val h=areas[i].height()*scale
        val x=(width-w)/2+offsetX
        val y=if(mode.continuous) tops[i]-offsetY else (height-h)/2+offsetY
        val rect=RectF(x,y,x+w,y+h)
        if(!mode.continuous) {
            val shift=(i-index)*length*factor+drag
            if(mode==ReadingMode.VERTICAL) rect.offset(0f,shift) else rect.offset(shift,0f)
        }
        return rect
    }

    private fun update(force:Boolean=false) {
        if(width<=0 || height<=0) return
        val dx=((areas[index].width()*pageScale(index)-width)/2).coerceAtLeast(0f)
        offsetX=offsetX.coerceIn(-dx,dx)
        val old=index
        if(mode.continuous) {
            offsetY=offsetY.coerceIn(0f,maxY)
            index=when {
                offsetY<=0 -> 0
                offsetY>=maxY -> count-1
                else -> pageAt(height*.45f)
            }
        } else {
            val dy=((areas[index].height()*pageScale(index)-height)/2).coerceAtLeast(0f)
            offsetY=offsetY.coerceIn(-dy,dy)
        }
        val range=if(mode.continuous) pageAt(0f)..pageAt(height-1f) else index..index
        if(force || old!=index || visible!=range) {
            visible=range
            onVisible(index,range)
        }
        invalidate()
    }

    override fun onDraw(canvas:Canvas) {
        val range=if(mode.continuous) visible else max(0,index-1)..min(count-1,index+1)
        for(i in range) {
            val bitmap=image(i) ?: continue
            val bounds=target(i)
            if (mode.continuous) {
                bounds.top=round(bounds.top)
                bounds.bottom=round(bounds.bottom)
            }
            val save=canvas.save()
            if(!mode.continuous) {
                val offset=(i-index)*length*factor+drag
                if(mode==ReadingMode.VERTICAL) canvas.clipRect(0f,offset,width.toFloat(),offset+height)
                else canvas.clipRect(offset,0f,offset+width,height.toFloat())
            }
            canvas.drawBitmap(bitmap,areas[i],bounds,paint)
            canvas.restoreToCount(save)
        }
        selection?.let { canvas.drawRect(it,pen) }
    }

    fun step(direction:Int) {
        if(mode.continuous) {
            val end=(offsetY+height*.86f*direction).coerceIn(0f,maxY)
            if(abs(end-offsetY)<1) { onEdge(direction); return }
            if(eink) { offsetY=end;update(true);return }
            fling.startScroll(0,offsetY.roundToInt(),0,(end-offsetY).roundToInt(),245)
            postInvalidateOnAnimation()
        } else if(index+direction in areas.indices) {
            if(zoom>1f) go(index+direction) else slide(direction)
        } else {
            slide(0)
            onEdge(direction)
        }
    }

    private fun slide(step:Int) {
        animator?.cancel()
        if(eink) { go((index+step).coerceIn(areas.indices));return }
        animator=ValueAnimator.ofFloat(drag,-step*length*factor.toFloat()).apply {
            duration=185
            interpolator=DecelerateInterpolator()
            addUpdateListener {
                drag=it.animatedValue as Float
                if(it.animatedFraction>=1f) {
                    index=(index+step).coerceIn(areas.indices)
                    drag=0f
                    update(true)
                } else invalidate()
            }
            start()
        }
    }

    private fun scaleTo(value:Float,x:Float,y:Float) {
        val old=zoom
        zoom=value.coerceIn(1f,5f)
        val ratio=zoom/old
        offsetX=(offsetX+width/2f-x)*ratio+x-width/2f
        if(mode.continuous) {
            val fraction=fractionAt(y)*ratio
            rebuild()
            offsetY=tops[index]+fraction*pageHeight(index)-y
        } else offsetY=(offsetY+height/2f-y)*ratio+y-height/2f
        update()
    }

    fun resetZoom() = scaleTo(1f,width/2f,height/2f)
    private val scale=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d:ScaleGestureDetector):Boolean {
            pinching=true
            drag=0f
            onMove()
            return true
        }
        override fun onScale(d:ScaleGestureDetector):Boolean {
            scaleTo(zoom*d.scaleFactor,d.focusX,d.focusY)
            return true
        }
    }).apply { isQuickScaleEnabled=false }

    override fun performClick():Boolean { super.performClick(); onTap(); return true }

    private val gesture=GestureDetector(context,object:GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e:MotionEvent)=true
        override fun onSingleTapConfirmed(e:MotionEvent):Boolean {
            if(selecting) return false
            val pos=when {
                mode.continuous -> .5f
                mode==ReadingMode.VERTICAL -> e.y/height
                else -> e.x/width
            }
            if (zoom>1f || count==1 || pos in .28f.. .72f) return performClick()
            step(if(pos<.28f) -factor else factor)
            return true
        }
        override fun onDoubleTap(e:MotionEvent):Boolean {
            if(noDouble) return true
            scaleTo(if(zoom>1.02f) 1f else 2.5f,e.x,e.y)
            onMove()
            return true
        }
        override fun onLongPress(e:MotionEvent) {
            if(pinching || selecting) return
            val i=if(mode.continuous) pageAt(e.y) else index
            val dst=target(i)
            if(dst.contains(e.x,e.y)) onHold(i,px(i,e.x),py(i,e.y)) else performClick()
        }
        override fun onScroll(e1:MotionEvent?,e2:MotionEvent,dx:Float,dy:Float):Boolean {
            if(pinching) return true
            if(!moved) { moved=true; onMove() }
            if (mode.continuous || zoom>1f) {
                offsetX-=dx
                offsetY+=if(mode.continuous) dy else -dy
            } else {
                drag-=(if(mode==ReadingMode.VERTICAL) dy else dx)
                drag=drag.coerceIn(-length.toFloat(),length.toFloat())
                if(index-drag.sign.toInt()*factor !in areas.indices) drag*=.55f
            }
            update()
            return true
        }
        override fun onFling(e1:MotionEvent?,e2:MotionEvent,vx:Float,vy:Float):Boolean {
            if(pinching) return false
            if(mode.continuous) {
                if(eink) return false
                fling.fling(0,offsetY.roundToInt(),0,-vy.toInt(),0,0,0,maxY.roundToInt())
                postInvalidateOnAnimation()
            } else if(zoom==1f) {
                val v=if(mode==ReadingMode.VERTICAL) vy else vx
                if(abs(v)>context.dp(450) && abs(drag)>context.dp(10)) step(-v.sign.toInt()*factor)
            }
            return true
        }
    })

    override fun computeScroll() {
        if (fling.computeScrollOffset()) {
            offsetY=fling.currY.toFloat()
            update()
            postInvalidateOnAnimation()
        }
    }

    private fun px(i:Int,x:Float) = (areas[i].left+(x-target(i).left)/pageScale(i)).roundToInt()
        .coerceIn(areas[i].left,areas[i].right)
    private fun py(i:Int,y:Float) = (areas[i].top+(y-target(i).top)/pageScale(i)).roundToInt()
        .coerceIn(areas[i].top,areas[i].bottom)

    override fun onTouchEvent(event:MotionEvent):Boolean {
        if(event.actionMasked==MotionEvent.ACTION_DOWN) {
            fling.forceFinished(true)
            animator?.cancel()
            pinching=false
            moved=false
            edgeStart=event.y
            topStart=offsetY<=1
            bottomStart=offsetY>=maxY-1
        }
        if(selecting) {
            val x=event.x
            val y=event.y
            if(event.actionMasked==MotionEvent.ACTION_DOWN) {
                selectedIndex=if(mode.continuous) pageAt(y) else index
                origin.set(x,y)
            }
            val i=selectedIndex
            val box=RectF(origin.x,origin.y,x,y).apply { sort() }
            selection=if(box.intersect(target(i))) box else null
            if(event.actionMasked==MotionEvent.ACTION_UP) {
                val area=Rect(px(i,box.left),py(i,box.top),px(i,box.right),py(i,box.bottom))
                if(area.width()>5 && area.height()>5) onRegion(i,area)
                selection=null
            }
            if(event.actionMasked==MotionEvent.ACTION_CANCEL) selection=null
            invalidate()
            return true
        }
        scale.onTouchEvent(event)
        gesture.onTouchEvent(event)
        if(event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL) {
            if(mode.continuous && event.actionMasked==MotionEvent.ACTION_UP && moved && !pinching && zoom<=1.01f) {
                val pull=edgeStart-event.y
                if((bottomStart && offsetY>=maxY-1 && pull>context.dp(76)) ||
                    (topStart && offsetY<=1 && pull < -context.dp(76))) {
                    fling.forceFinished(true)
                    onEdge(if(pull>0) 1 else -1)
                }
            }
            if(!mode.continuous && animator?.isRunning!=true && drag!=0f) {
                if(abs(drag)>length*.2f && event.actionMasked==MotionEvent.ACTION_UP)
                    step(-drag.sign.toInt()*factor)
                else slide(0)
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        resetMotion()
        super.onDetachedFromWindow()
    }
}
