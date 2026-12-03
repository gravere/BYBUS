package com.example.limbuszhcn.automation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.View

/** One small animated mark per task, with no animator retained after the window is removed. */
internal class CruiseTaskMark(context:Context,var state:String):View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    override fun onDraw(c:Canvas) {
        val r=minOf(width,height)*.28f;val x=width/2f;val y=height/2f
        paint.strokeWidth=resources.displayMetrics.density*1.8f;paint.strokeCap=Paint.Cap.ROUND
        paint.style=Paint.Style.STROKE;paint.color=if(state=="pending")0xFFA4B0A6.toInt() else 0xFF285744.toInt()
        when(state) {
            "done"->{paint.style=Paint.Style.FILL;paint.alpha=28;c.drawCircle(x,y,r*1.45f,paint);paint.alpha=255;paint.style=Paint.Style.STROKE
                path.reset();path.moveTo(x-r*.65f,y);path.lineTo(x-r*.15f,y+r*.5f);path.lineTo(x+r*.75f,y-r*.5f);c.drawPath(path,paint)}
            "current"->{paint.alpha=45;c.drawCircle(x,y,r,paint);paint.alpha=255
                c.drawArc(x-r,y-r,x+r,y+r,(SystemClock.uptimeMillis()%1800)*.2f,245f,false,paint)
                if(isAttachedToWindow&&windowVisibility==VISIBLE)postInvalidateDelayed(33)}
            "paused"->{c.drawLine(x-r*.45f,y-r*.7f,x-r*.45f,y+r*.7f,paint);c.drawLine(x+r*.45f,y-r*.7f,x+r*.45f,y+r*.7f,paint)}
            else->c.drawCircle(x,y,r,paint)
        }
    }
}
