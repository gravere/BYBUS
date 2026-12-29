package com.example.limbuszhcn.automation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import org.json.JSONObject

/** A 40 dp visual within a 48 dp drag/tap target. No animated relayout or window replacement. */
internal class CruiseOverlayBadge(context:Context):View(context) {
    private val scale=resources.displayMetrics.density
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val logo=requireNotNull(context.getDrawable(com.example.limbuszhcn.R.drawable.ic_bybus)).mutate()
    private var label=""
    private var paused=false
    private var active=false
    fun update(state:JSONObject) {
        val nextPaused=state.optString("status")=="paused"
        val running=CruiseRecovery.unfinished(state)
        val next=if(CruiseRecovery.unfinished(state)&&state.has("mirrorFloor")&&!state.optBoolean("mirrorProgressStale"))
            (state.optInt("mirrorFloor")+1).takeIf{it in 1..15}?.toString().orEmpty() else ""
        if(contentDescription.isNullOrBlank() || contentDescription.toString().endsWith("点按展开，拖动移动"))contentDescription=(if(nextPaused)"巡航已暂停" else if(!CruiseRecovery.unfinished(state))"巡航待命"
            else if(CruiseProgress.navigatorWaiting(state))"领航待命" else CruiseProgress.location(state)?:"巡航进行中")+"，点按展开，拖动移动"
        if(next!=label||nextPaused!=paused||active!=running){
            label=next;paused=nextPaused;active=running;invalidate()
        }
    }
    private val numberTypeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)
    override fun onDraw(canvas:Canvas) = drawAt(canvas,width/2f,height/2f,1f)

    /** Shared foreground during a ticket resize, independent of the outgoing page's alpha. */
    fun drawAt(canvas:Canvas,x:Float,y:Float,zoom:Float) {
        canvas.save();canvas.translate(x,y);canvas.scale(scale*zoom,scale*zoom)
        paint.style=Paint.Style.FILL;paint.color=0xF0264F42.toInt()
        canvas.drawCircle(0f,0f,20f,paint)
        paint.style=Paint.Style.STROKE;paint.strokeWidth=1f;paint.color=0x807FA99A.toInt()
        canvas.drawCircle(0f,0f,19.5f,paint)
        paint.style=Paint.Style.FILL;paint.color=if(paused)0xFFFFD58A.toInt() else 0xFFF1F6ED.toInt()
        when {
            paused->{canvas.drawRoundRect(-5f,-7f,-1.5f,7f,1f,1f,paint);canvas.drawRoundRect(1.5f,-7f,5f,7f,1f,1f,paint)}
            label.isNotEmpty()->{paint.textSize=17f;paint.typeface=numberTypeface;paint.textAlign=Paint.Align.CENTER
                canvas.drawText(label,0f,-(paint.ascent()+paint.descent())/2f,paint)}
            else->{logo.setBounds(-13,-13,13,13);logo.draw(canvas)}
        }
        paint.style=Paint.Style.FILL;paint.color=OverlayPaper.Paper
        canvas.drawCircle(14f,13f,5.2f,paint)
        paint.color=if(paused)OverlayPaper.Clay else if(active)0xFF43AE7A.toInt() else 0xFFD49D48.toInt()
        canvas.drawCircle(14f,13f,3.4f,paint)
        canvas.restore()
    }
}
