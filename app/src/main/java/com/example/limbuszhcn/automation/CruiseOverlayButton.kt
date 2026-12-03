package com.example.limbuszhcn.automation

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View

/** Vector controls with full 48 dp targets; no font-dependent symbol glyphs. */
internal class CruiseOverlayButton(context:Context,action:String,description:String,click:()->Unit):View(context) {
    var action:String=action
        set(value){if(field!=value){field=value;invalidate()}}
    private val scale=context.resources.displayMetrics.density
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    init {
        contentDescription=description
        isClickable=true;isFocusable=true
        minimumWidth=(48*scale).toInt();minimumHeight=(48*scale).toInt()
        foreground=RippleDrawable(ColorStateList.valueOf(0x22506459),null,
            GradientDrawable().apply {setColor(-1);cornerRadius=16*scale})
        setOnClickListener{click()}
    }
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        canvas.save();canvas.translate(width/2f,height/2f);canvas.scale(scale,scale)
        paint.style=Paint.Style.FILL
        paint.color=when(action){"stop"->0xFFF7E7E2.toInt();"pause","play"->0xFFE0EBE3.toInt();else->0xFFECEFE9.toInt()}
        canvas.drawRoundRect(-20f,-20f,20f,20f,14f,14f,paint)
        paint.color=if(action=="stop")0xFFA1493A.toInt() else 0xFF285744.toInt()
        paint.strokeWidth=1.8f;paint.strokeCap=Paint.Cap.ROUND;paint.strokeJoin=Paint.Join.ROUND
        when(action) {
            "pause"->{canvas.drawRoundRect(-6f,-7f,-2f,7f,1.2f,1.2f,paint);canvas.drawRoundRect(2f,-7f,6f,7f,1.2f,1.2f,paint)}
            "play"->{path.reset();path.moveTo(-4f,-7f);path.lineTo(7f,0f);path.lineTo(-4f,7f);path.close();canvas.drawPath(path,paint)}
            "stop"->canvas.drawRoundRect(-6f,-6f,6f,6f,2f,2f,paint)
            else->{paint.style=Paint.Style.STROKE
                canvas.rotate(when(action){"left"->180f;"up"->270f;"down"->90f;else->0f})
                path.reset();path.moveTo(-5f,-5f);path.lineTo(0f,0f);path.lineTo(-5f,5f)
                path.moveTo(1f,-5f);path.lineTo(6f,0f);path.lineTo(1f,5f);canvas.drawPath(path,paint)}
        }
        canvas.restore()
    }
}
