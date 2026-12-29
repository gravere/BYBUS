package com.example.limbuszhcn.automation

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.view.OneShotPreDrawListener
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import kotlin.math.min

/**
 * One bounded window, including during a transition. Old content is retained
 * only for the short crossfade. WindowManager sees the two endpoints, never
 * a continuous stream of remeasurements from the animation.
 */
internal class OverlayTicket(context:Context):FrameLayout(context) {
    private val d=resources.displayMetrics.density
    private val paper=Paint(Paint.ANTI_ALIAS_FLAG)
    private val border=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE}
    private val dash=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=0x55466356
        style=Paint.Style.STROKE
        strokeWidth=d*.8f
        pathEffect=DashPathEffect(floatArrayOf(d*2.3f,d*3.2f),0f)
    }
    private val bounds=RectF()
    private val edge=Path()
    private var radius=0f
    private var pinned=false
    private var divider=0f
    private var progress=0f
    private var folded=false
    private val wash=LinearGradient(0f,0f,0f,1f,0xFFFFFDF6.toInt(),0xFFEDF3EA.toInt(),Shader.TileMode.CLAMP)
    private val matrix=Matrix()
    private val opening=android.view.animation.PathInterpolator(.21f,.78f,.24f,1f)
    private val closing=android.view.animation.PathInterpolator(.42f,0f,.18f,1f)
    private var pending:OneShotPreDrawListener?=null
    private var emblem:CruiseOverlayBadge?=null
    private val mark=PointF()
    private var zoom=1f
    private var opacity=1f
    private var seam=1f
    private var lastFolded=false
    private var swallowGesture=false
    private var listener:ValueAnimator?=null
    private var serial=0
    var paperOpacity=.92f
        set(value){if(value!=field){field=value;invalidate()}}
    val moving get()=pending!=null||listener!=null

    fun visibleRect(x:Int,y:Int)=Rect().also{bounds.roundOut(it);it.offset(x,y)}
    private fun badge(v:View?):CruiseOverlayBadge? {
        if(v is CruiseOverlayBadge)return v
        if(v is ViewGroup)for(i in 0 until v.childCount)badge(v.getChildAt(i))?.let{return it}
        return null
    }
    private fun centerOf(item:CruiseOverlayBadge,inside:View):PointF {
        var v:View=item
        val at=PointF(item.width*.5f,item.height*.5f)
        while(v!==inside) {
            val parent=v.parent as? View?:break
            at.offset((v.left-parent.scrollX).toFloat(),(v.top-parent.scrollY).toFloat())
            v=parent
        }
        return at
    }
    fun foldedTarget(x:Int,y:Int,w:Int,h:Int):Rect? {
        val current=getChildAt(childCount-1)?:return null
        val marker=badge(current)?:return null
        if(!marker.isLaidOut||moving)return null
        val c=centerOf(marker,current)
        val l=(x+c.x-w*.5f).toInt()
        val t=(y+c.y-h*.5f).toInt()
        return Rect(l,t,l+w,t+h)
    }

    init{
        setWillNotDraw(false)
        clipChildren=true
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        outlineProvider=object:ViewOutlineProvider(){
            override fun getOutline(view:View,outline:Outline) {
                outline.setRoundRect(bounds.left.toInt(),bounds.top.toInt(),bounds.right.toInt(),bounds.bottom.toInt(),radius)
                outline.alpha=if(folded)0f else .2f
            }
        }
    }
    fun position(left:Float,top:Float,right:Float,bottom:Float){
        bounds.set(left,top,right,bottom)
        val tight=((76*d-bounds.height())/(20*d)).coerceIn(0f,1f)
        radius=min((23f+5f*tight)*d,min(bounds.width(),bounds.height())*.5f)
        edge.reset()
        edge.addRoundRect(bounds,radius,radius,Path.Direction.CW)
        if(!folded && divider>0 && bounds.width()>110*d && bounds.height()<=66*d) {
            edge.addCircle(bounds.left+divider,bounds.top,2.8f*d*seam,Path.Direction.CCW)
            edge.addCircle(bounds.left+divider,bounds.bottom,2.8f*d*seam,Path.Direction.CCW)
            edge.fillType=Path.FillType.EVEN_ODD
        }
        invalidateOutline();invalidate()
    }
    fun cleanup(){
        serial++
        pending?.removeListener();pending=null
        listener?.cancel();listener=null
        emblem=null;swallowGesture=false
        removeAllViews()
    }
    fun setProgress(fraction:Float) {
        val n=fraction.coerceIn(0f,1f)
        if(progress!=n){progress=n;invalidate()}
    }
    fun replace(content:View,w:Int,h:Int,old:Rect?,target:Rect,collapsed:Boolean,showTear:Boolean,
                run:Boolean,animate:Boolean,settle:()->Unit) {
        // Keep the drawn position when a state change or rotation interrupts
        // a transition. Only the current serial may shrink the actual window.
        val interrupted=moving
        val current=++serial
        val shown=if(interrupted&&emblem!=null)PointF(mark.x-bounds.left,mark.y-bounds.top)else null
        val oldOpacity=if(folded)0f else opacity
        val oldSeam=if(divider>0f)seam else 0f
        val wasFolded=lastFolded
        lastFolded=collapsed
        pending?.removeListener();pending=null
        listener?.cancel();listener=null
        val last=(0 until childCount).map{getChildAt(it)}.maxByOrNull{it.alpha}
        for(i in childCount-1 downTo 0)if(getChildAt(i)!==last)removeViewAt(i)
        val earlier=badge(last)
        val next=badge(content)
        val motion=animate && last!=null && old!=null && isAttachedToWindow && OverlayPaper.motion(context)
        val shared=motion && earlier!=null && next!=null
        val from=old?:target
        val shrinking=from.width().toLong()*from.height()>w.toLong()*h
        val fold=collapsed!=wasFolded
        val first=if(shared)shown?:centerOf(earlier!!,last!!)else null
        folded=collapsed && !motion
        pinned=run
        emblem=null
        divider=if(showTear||oldSeam>0f)54*d else 0f
        addView(content,LayoutParams(w,h))
        fun done(){
            if(current!=serial)return
            if(last!=null && last.parent===this)removeView(last)
            folded=collapsed
            opacity=if(collapsed)0f else 1f
            divider=if(showTear)54*d else 0f
            seam=if(showTear)1f else 0f
            next?.alpha=1f
            emblem=null
            content.alpha=1f;content.translationX=0f;content.translationY=0f
            content.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            position(0f,0f,w.toFloat(),h.toFloat())
            listener=null
            settle()
        }
        if(!motion){done();return}
        val x=target.left.toFloat();val y=target.top.toFloat()
        val a=from.left.toFloat();val b=from.top.toFloat()
        val outgoing=requireNotNull(last)
        val initial=if(interrupted)outgoing.alpha else 1f
        outgoing.translationX=a;outgoing.translationY=b
        outgoing.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        content.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        content.alpha=0f;content.translationX=x;content.translationY=y
        if(shared) {
            earlier!!.alpha=0f;next!!.alpha=0f
            emblem=next
            mark.set(a+first!!.x,b+first.y)
            if(!interrupted)zoom=1f
        }
        opacity=oldOpacity;seam=oldSeam
        position(a,b,from.right.toFloat(),from.bottom.toFloat())
        // Start the clock after WindowManager has sized the union and every
        // child has been laid out. Layout work never consumes the reveal.
        pending=OneShotPreDrawListener.add(this) {
            if(current!=serial)return@add
            pending=null
            val end=if(shared)centerOf(next!!,content)else null
            val startZoom=zoom
            fun blend(a:Float,b:Float,f:Float)=a+(b-a)*f
            val durationMs=when {
                fold&&shrinking->254L
                fold->336L
                shrinking->230L
                else->298L
            }
            val animation=ValueAnimator.ofFloat(0f,1f).apply {
                duration=durationMs
                interpolator=android.view.animation.LinearInterpolator()
                addUpdateListener { anim->
                    if(current!=serial)return@addUpdateListener
                    val t=anim.animatedFraction
                    val q=if(shrinking)closing.getInterpolation(t) else opening.getInterpolation(t)
                    val leave=1f-OverlayPaper.ease.getInterpolation((t/.42f).coerceIn(0f,1f))
                    val enter=OverlayPaper.ease.getInterpolation(((t-.20f)/.80f).coerceIn(0f,1f))
                    val dx=blend(a,x,q);val dy=blend(b,y,q)
                    val width=blend(from.width().toFloat(),w.toFloat(),q)
                    val height=blend(from.height().toFloat(),h.toFloat(),q)
                    opacity=blend(oldOpacity,if(collapsed)0f else 1f,
                        if(collapsed)OverlayPaper.ease.getInterpolation(((t-.56f)/.44f).coerceIn(0f,1f))
                        else (q*2f).coerceAtMost(1f))
                    seam=blend(oldSeam,if(showTear)1f else 0f,q)
                    position(dx,dy,dx+width,dy+height)
                    outgoing.alpha=leave*initial
                    outgoing.translationX=a+(dx-a)*.34f
                    outgoing.translationY=b+(dy-b)*.34f-(if(shrinking)4f else 1f)*d*q
                    content.alpha=enter
                    content.translationX=x+(dx-x)*.34f
                    content.translationY=y+(dy-y)*.38f+(if(shrinking)-3f else 7f)*d*(1-enter)
                    if(first!=null&&end!=null) {
                        mark.set(dx+blend(first.x,end.x,q),dy+blend(first.y,end.y,q))
                        zoom=blend(startZoom,1f,q)-.055f*4f*q*(1f-q)
                    }
                }
                addListener(object:android.animation.AnimatorListenerAdapter(){
                    override fun onAnimationEnd(animation:android.animation.Animator){done()}
                })
            }
            listener=animation
            animation.start()
        }
    }

    // A DOWN in a moving window can never become a click after it settles.
    override fun dispatchTouchEvent(event:MotionEvent):Boolean {
        if(event.actionMasked==MotionEvent.ACTION_DOWN)swallowGesture=moving
        if(swallowGesture||moving){
            if(event.actionMasked==MotionEvent.ACTION_UP||event.actionMasked==MotionEvent.ACTION_CANCEL)swallowGesture=false
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    override fun draw(canvas:Canvas){
        if(folded){super.draw(canvas);return}
        val save=canvas.save()
        canvas.clipPath(edge)
        matrix.setScale(1f,bounds.height().coerceAtLeast(1f))
        matrix.postTranslate(0f,bounds.top)
        wash.setLocalMatrix(matrix)
        paper.shader=wash
        paper.alpha=(paperOpacity*opacity*255).toInt().coerceIn(0,255)
        canvas.drawRect(bounds,paper)
        dash.alpha=(85*seam*opacity).toInt()
        if(divider>0 && bounds.height()<=66*d && bounds.width()>110*d)
            canvas.drawLine(bounds.left+divider,bounds.top+6*d,bounds.left+divider,bounds.bottom-6*d,dash)
        super.draw(canvas)
        if(progress>0 && pinned && bounds.height()<=70*d && bounds.width()>130*d){
            border.color=0xE72B775B.toInt();border.strokeWidth=2.2f*d
            border.strokeCap=Paint.Cap.ROUND
            val left=bounds.left+radius
            canvas.drawLine(left,bounds.bottom-2*d,left+(bounds.width()-radius*2)*progress,bounds.bottom-2*d,border)
        }
        border.color=if(pinned)0xA1BB975B.toInt() else 0x5D887042
        border.alpha=(border.alpha*opacity).toInt()
        border.strokeWidth=1.4f*d
        canvas.drawPath(edge,border)
        canvas.restoreToCount(save)
        emblem?.drawAt(canvas,mark.x,mark.y,zoom)
    }
}
