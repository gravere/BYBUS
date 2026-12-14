package com.example.limbuszhcn.automation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.View

/** Only the executing row requests another frame. Standby and finish marks are static. */
internal class CruiseTaskMark(context:Context,private val state:String):View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    override fun onDraw(c:Canvas) {
        val r=minOf(width,height)*.28f;val x=width/2f;val y=height/2f
        paint.strokeWidth=resources.displayMetrics.density*1.8f;paint.strokeCap=Paint.Cap.ROUND
        paint.style=Paint.Style.STROKE;paint.color=if(state=="pending")0xFFA4B0A6.toInt() else 0xFF285744.toInt()
        when(state) {
            "waiting"->{
                c.drawCircle(x,y,r,paint)
                c.drawLine(x,y,x,y-r*.56f,paint)
                c.drawLine(x,y,x+r*.42f,y+r*.24f,paint)
            }
            "ended","finished"->{
                // A finish flag indicates a boundary, not a victory or a reward.
                c.save()
                c.translate(x,y)
                c.scale(r,r)
                paint.strokeWidth=.19f
                c.drawLine(-.8f,-1f,-.8f,1f,paint)
                paint.style=Paint.Style.FILL
                path.reset()
                path.moveTo(-.8f,-.98f)
                path.cubicTo(-.2f,-1.35f,.32f,-.46f,.98f,-.87f)
                path.lineTo(.98f,.23f)
                path.cubicTo(.32f,.64f,-.2f,-.25f,-.8f,.12f)
                path.close()
                c.drawPath(path,paint)
                c.restore()
            }
            "done"->{paint.style=Paint.Style.FILL;paint.alpha=28;c.drawCircle(x,y,r*1.45f,paint);paint.alpha=255;paint.style=Paint.Style.STROKE
                path.reset();path.moveTo(x-r*.65f,y);path.lineTo(x-r*.15f,y+r*.5f);path.lineTo(x+r*.75f,y-r*.5f);c.drawPath(path,paint)}
            "current"->{paint.alpha=45;c.drawCircle(x,y,r,paint);paint.alpha=255
                c.drawArc(x-r,y-r,x+r,y+r,(SystemClock.uptimeMillis()%1800)*.2f,245f,false,paint)
                if(isAttachedToWindow&&isShown&&windowVisibility==VISIBLE)postInvalidateDelayed(33)}
            "paused"->{c.drawLine(x-r*.45f,y-r*.7f,x-r*.45f,y+r*.7f,paint);c.drawLine(x+r*.45f,y-r*.7f,x+r*.45f,y+r*.7f,paint)}
            else->c.drawCircle(x,y,r,paint)
        }
    }
}
