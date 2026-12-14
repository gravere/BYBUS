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
    fun update(state:JSONObject) {
        val nextPaused=state.optString("status")=="paused"
        val next=if(CruiseRecovery.unfinished(state)&&state.has("mirrorFloor")&&!state.optBoolean("mirrorProgressStale"))
            (state.optInt("mirrorFloor")+1).takeIf{it in 1..15}?.toString().orEmpty() else ""
        contentDescription=(if(nextPaused)"巡航已暂停" else if(!CruiseRecovery.unfinished(state))"巡航待命"
            else if(CruiseProgress.navigatorWaiting(state))"领航待命" else CruiseProgress.location(state)?:"巡航进行中")+"，点按展开，拖动移动"
        if(next!=label||nextPaused!=paused){label=next;paused=nextPaused;invalidate()}
    }
    override fun onDraw(canvas:Canvas) {
        canvas.save();canvas.translate(width/2f,height/2f);canvas.scale(scale,scale)
        paint.style=Paint.Style.FILL;paint.color=0xF0264F42.toInt()
        canvas.drawRoundRect(-20f,-20f,20f,20f,14f,14f,paint)
        paint.style=Paint.Style.STROKE;paint.strokeWidth=1f;paint.color=0x807FA99A.toInt()
        canvas.drawRoundRect(-19.5f,-19.5f,19.5f,19.5f,14f,14f,paint)
        paint.style=Paint.Style.FILL;paint.color=if(paused)0xFFFFD58A.toInt() else 0xFFF1F6ED.toInt()
        when {
            paused->{canvas.drawRoundRect(-5f,-7f,-1.5f,7f,1f,1f,paint);canvas.drawRoundRect(1.5f,-7f,5f,7f,1f,1f,paint)}
            label.isNotEmpty()->{paint.textSize=17f;paint.typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL);paint.textAlign=Paint.Align.CENTER
                canvas.drawText(label,0f,-(paint.ascent()+paint.descent())/2f,paint)}
            else->{logo.setBounds(-13,-13,13,13);logo.draw(canvas)}
        }
        canvas.restore()
    }
}
