package com.example.limbuszhcn.automation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** A compact symbol inside a full 48 dp target. */
internal class CruiseOverlayButton(
    context:Context,action:String,description:String,click:()->Unit
):View(context) {
    private val scale=resources.displayMetrics.density
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG)
    private var vector=icon(action)
    private val rect=RectF()
    var action:String=action
        set(value){
            if(field!=value){field=value;vector=icon(value);invalidate()}
        }

    private fun icon(code:String)=OverlayVector(context,code,when(code){
        "stop"->OverlayPaper.Clay
        "pause","play"->OverlayPaper.Paper
        else->OverlayPaper.Ink
    },if(code=="stop")18 else 21)
    init {
        contentDescription=description
        minimumWidth=(48*scale).toInt()
        minimumHeight=minimumWidth
        setOnClickListener{click()}
        OverlayPaper.feedback(this,23,action=="pause"||action=="play")
    }

    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        val cx=width*.5f;val cy=height*.5f
        val rad=(if(action=="pause" || action=="play")19.5f else 18f)*scale
        brush.color=when(action){
            "play","pause"->OverlayPaper.PineLight
            "stop"->OverlayPaper.Rose
            "more"->0xF5F8F9F4.toInt()
            else->0x1515372D
        }
        rect.set(cx-rad,cy-rad,cx+rad,cy+rad)
        canvas.drawOval(rect,brush)
        val half=vector.intrinsicWidth/2
        vector.setBounds(cx.toInt()-half,cy.toInt()-half,cx.toInt()+half,cy.toInt()+half)
        vector.draw(canvas)
    }
}
