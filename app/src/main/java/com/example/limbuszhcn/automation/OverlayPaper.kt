package com.example.limbuszhcn.automation

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.PowerManager
import android.util.TypedValue
import android.view.*
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView

/** Local to the game overlay. Colour is independent of the game's colour space. */
internal object OverlayPaper {
    val Pine=0xFF163F35.toInt()
    val PineLight=0xFF23594A.toInt()
    val Moss=0xFF306B57.toInt()
    val Ink=0xFF183C32.toInt()
    val Soft=0xFF536A60.toInt()
    val Paper=0xFFFBF9F1.toInt()
    val Tile=0xFFEEF1E9.toInt()
    val Mint=0xFFDDEBE1.toInt()
    val Gold=0xFFFFD395.toInt()
    val Brass=0xFFA16620.toInt()
    val Clay=0xFFA13C2C.toInt()
    val Coral=0xFFFFB7A5.toInt()
    val Rose=0xFFFCE6DE.toInt()
    val Line=0x240B392E
    val ease=PathInterpolator(.22f,1f,.36f,1f)
    val exit=PathInterpolator(.4f,0f,1f,1f)

    fun motion(c:Context)=ValueAnimator.areAnimatorsEnabled() &&
        c.getSystemService(PowerManager::class.java)?.isPowerSaveMode!=true

    fun fill(c:Context, color:Int, radius:Int=14, outline:Int=0):GradientDrawable {
        val scale=c.resources.displayMetrics.density
        return GradientDrawable().apply {
            cornerRadius=radius*scale
            setColor(color)
            if(outline!=0)setStroke((scale*.7f).toInt().coerceAtLeast(1),outline)
        }
    }

    fun feedback(view:View, radius:Int=15, dark:Boolean=false) {
        view.foreground=RippleDrawable(ColorStateList.valueOf(if(dark)0x34FFFFFF else 0x21154838),null,
            fill(view.context,Color.WHITE,radius))
        view.isFocusable=true
        if(motion(view.context)) {
            val pressed=intArrayOf(android.R.attr.state_pressed,android.R.attr.state_enabled)
            view.stateListAnimator=android.animation.StateListAnimator().apply {
                fun scale(target:Float,durationMs:Long)=android.animation.ObjectAnimator.ofPropertyValuesHolder(view,
                    android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X,target),
                    android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y,target)).apply{
                    duration=durationMs
                    interpolator=ease
                }
                addState(pressed,scale(.955f,80L))
                addState(intArrayOf(),scale(1f,160L))
            }
        }
    }

    fun word(c:Context,value:String,size:Float=14f,color:Int=Ink,bold:Boolean=false)=TextView(c).apply {
        text=value
        setTextColor(color)
        textSize=size
        includeFontPadding=false
        gravity=Gravity.CENTER_VERTICAL
        fontFeatureSettings="tnum"
        if(bold)typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    }

    fun action(c:Context,title:String,fill:Int=Tile,ink:Int=Ink,enabled:Boolean=true,
               glyph:String?=null,click:()->Unit):TextView=OverlayAction(c,glyph,ink).apply {
        val d=resources.displayMetrics.density
        text=title;setTextColor(ink);includeFontPadding=false
        typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        gravity=Gravity.CENTER
        minHeight=(48*d).toInt()
        val vertical=title.contains('\n')
        if(vertical){
            maxLines=2
            ellipsize=android.text.TextUtils.TruncateAt.END
        }else{
            setSingleLine(true)
            val marquee=motion(c)
            ellipsize=if(marquee)android.text.TextUtils.TruncateAt.MARQUEE else android.text.TextUtils.TruncateAt.END
            marqueeRepeatLimit=-1
            isSelected=marquee
        }
        setPadding((9*d).toInt(),(4*d).toInt(),(9*d).toInt(),(4*d).toInt())
        setAutoSizeTextTypeUniformWithConfiguration(12,14,1,TypedValue.COMPLEX_UNIT_SP)
        background=OverlayPaper.fill(c,fill,15)
        isEnabled=enabled
        if(!enabled)alpha=.48f
        feedback(this,15,ink==Paper)
        setOnClickListener{ if(isEnabled)click() }
    }
}

/** Centre the glyph and the text as one group; compound drawables on a
 * full-width TextView stay at the outside edge independently of the text. */
private class OverlayAction(context:Context, private val symbol:String?, ink:Int):TextView(context) {
    private val icon=symbol?.let{OverlayVector(context,it,ink,18)}
    private val gap=resources.displayMetrics.density*5.5f
    override fun onDraw(canvas:Canvas){
        val image=icon
        val line=layout
        if(image==null || line==null || line.lineCount!=1 || line.getEllipsisCount(0)>0){
            super.onDraw(canvas);return
        }
        val value=text
        val span=paint.measureText(value,0,value.length)
        val side=image.intrinsicWidth
        val total=span+gap+side
        if(total+2*gap>width || value.isEmpty()){super.onDraw(canvas);return}
        // A single-line centred TextView can have a virtual layout much wider
        // than its viewport. Draw BOTH parts in the viewport coordinate system.
        val save=canvas.save()
        canvas.translate(scrollX.toFloat(),scrollY.toFloat())
        val left=(width-total)*.5f
        val top=(height-side)*.5f
        val start=canvas.save()
        canvas.translate(left,top)
        image.setBounds(0,0,side,side)
        image.draw(canvas)
        canvas.restoreToCount(start)
        val before=paint.color
        val align=paint.textAlign
        paint.color=currentTextColor
        paint.textAlign=Paint.Align.LEFT
        canvas.drawText(value,0,value.length,left+side+gap,(height-paint.ascent()-paint.descent())*.5f,paint)
        paint.color=before;paint.textAlign=align
        canvas.restoreToCount(save)
    }
}

/** Use the same paper gradient at the viewport boundary. The final row
 * becomes fully opaque as the user reaches it. No blur or bitmap capture. */
internal class OverlayScroll(context:Context):android.widget.ScrollView(context) {
    private val fade=Paint(Paint.ANTI_ALIAS_FLAG)
    private val d=resources.displayMetrics.density
    private val range=17*d
    private val hint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=0x80446956.toInt();strokeWidth=d*1.9f;strokeCap=Paint.Cap.ROUND}
    private val brush=LinearGradient(0f,0f,0f,range,0x00F1F5EC,0xFFF1F5EC.toInt(),Shader.TileMode.CLAMP)
    init{overScrollMode=OVER_SCROLL_IF_CONTENT_SCROLLS;isVerticalScrollBarEnabled=false}
    override fun dispatchDraw(canvas:Canvas) {
        super.dispatchDraw(canvas)
        val extent=height.toFloat()
        val total=(getChildAt(0)?.height?:0).toFloat()
        if(total<=extent || extent<range)return
        val saved=canvas.save()
        canvas.translate(0f,scrollY.toFloat())
        if(canScrollVertically(1)){
            val s=canvas.save()
            canvas.translate(0f,extent-range)
            fade.shader=brush
            fade.alpha=(255f*((total-extent-scrollY)/range).coerceIn(0f,1f)).toInt()
            canvas.drawRect(0f,0f,width.toFloat(),range,fade)
            canvas.restoreToCount(s)
        }
        val thumb=(extent*extent/total).coerceAtLeast(18*d).coerceAtMost(extent)
        val start=(extent-thumb)*(scrollY/(total-extent)).coerceIn(0f,1f)
        canvas.drawLine(width-d,start+d,width-d,start+thumb-d,hint)
        canvas.restoreToCount(saved)
    }
}

/** Vectors share a 24-unit grid. No dependence on CJK glyph availability. */
internal class OverlayVector(
    c:Context,private val shape:String,private val ink:Int,dp:Int=21
):Drawable(){
    private val pixels=(dp*c.resources.displayMetrics.density+.5f).toInt()
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        color=ink;strokeWidth=1.85f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
    }
    private val line=Path()
    private val badge=if(shape=="mark")c.getDrawable(com.example.limbuszhcn.R.drawable.ic_bybus)?.mutate() else null
    override fun getIntrinsicWidth()=pixels
    override fun getIntrinsicHeight()=pixels
    override fun setAlpha(alpha:Int){pen.alpha=alpha;invalidateSelf()}
    override fun setColorFilter(filter:ColorFilter?){pen.colorFilter=filter;invalidateSelf()}
    @Deprecated("Drawable contract") override fun getOpacity()=PixelFormat.TRANSLUCENT

    override fun draw(c:Canvas) {
        c.save()
        c.translate(bounds.left.toFloat(),bounds.top.toFloat())
        c.scale(bounds.width()/24f,bounds.height()/24f)
        fun segment(x:Float,y:Float,x2:Float,y2:Float)=c.drawLine(x,y,x2,y2,pen)
        fun dot(x:Float,y:Float,r:Float=1.45f){pen.style=Paint.Style.FILL;c.drawCircle(x,y,r,pen);pen.style=Paint.Style.STROKE}
        fun rect(x:Float,y:Float,x2:Float,y2:Float,r:Float=2f)=c.drawRoundRect(x,y,x2,y2,r,r,pen)
        pen.style=Paint.Style.STROKE
        line.reset()
        when(shape) {
            "mark" -> badge?.apply{setBounds(0,0,24,24);setTint(ink);draw(c)}
            "go","play" -> {
                pen.style=Paint.Style.FILL
                line.moveTo(6f,4.4f);line.quadTo(6f,2.6f,7.8f,3.5f)
                line.lineTo(20f,10.8f);line.quadTo(22f,12f,20f,13.3f)
                line.lineTo(7.8f,20.5f);line.quadTo(6f,21.5f,6f,19.6f)
                line.close();c.drawPath(line,pen)
            }
            "pause"->{pen.style=Paint.Style.FILL;rect(5f,4f,10f,20f,1.6f);rect(14f,4f,19f,20f,1.6f)}
            "stop"->{pen.style=Paint.Style.FILL;rect(4.5f,4.5f,19.5f,19.5f,3f)}
            "helm"->{
                c.drawCircle(12f,12f,9f,pen)
                line.moveTo(16.6f,7.35f);line.lineTo(13.8f,13.8f);line.lineTo(7.4f,16.65f)
                line.lineTo(10.2f,10.2f);line.close();c.drawPath(line,pen)
                segment(11f,11f,13f,13f)
            }
            "book"->{
                line.moveTo(12f,6f)
                line.quadTo(7f,3f,2.5f,5f);line.lineTo(2.5f,18f);line.quadTo(7f,16.5f,12f,20f)
                line.quadTo(17f,16.5f,21.5f,18f);line.lineTo(21.5f,5f);line.quadTo(17f,3f,12f,6f)
                line.lineTo(12f,20f)
                c.drawPath(line,pen)
            }
            "tasks"->{
                for(y in listOf(6f,12f,18f)){segment(10f,y,21f,y);segment(3f,y,4.7f,y+1.5f);segment(4.7f,y+1.5f,7.1f,y-1.5f)}
            }
            "mods"->{
                line.moveTo(2.5f,8f);line.lineTo(12f,3f);line.lineTo(21.5f,8f)
                line.lineTo(12f,13f);line.close();c.drawPath(line,pen)
                for(y in listOf(12.2f,16.35f)){segment(3f,y,12f,y+4.8f);segment(12f,y+4.8f,21f,y)}
            }
            "screen"->{
                rect(2.3f,4f,21.7f,17.2f,3f);segment(12f,17.3f,12f,20.25f);segment(8f,20.4f,16f,20.4f)
                segment(6.5f,9f,9f,9f);segment(15f,12f,17.5f,12f);dot(11f,9f,1.6f);dot(13f,12f,1.6f)
            }
            "home"->{
                rect(3f,3.5f,21f,20.5f,3f);rect(11f,11.5f,18f,17.5f,1.2f)
                segment(6.5f,7f,10f,10.3f);segment(6.5f,10.3f,10f,10.3f);segment(10f,7f,10f,10.3f)
            }
            "moon"->{
                line.moveTo(12.5f,3f);line.cubicTo(1f,3f,-.5f,19.5f,11.6f,21f)
                line.cubicTo(17f,21.5f,20.4f,17f,21f,13.5f);line.cubicTo(13f,16f,8.5f,9f,12.5f,3f)
                line.close();c.drawPath(line,pen);segment(18f,3f,18f,8f);segment(15.5f,5.5f,20.5f,5.5f)
            }
            "progress"->{rect(3f,3f,21f,21f,4f);segment(8f,16f,8f,13f);segment(12f,16f,12f,8f);segment(16f,16f,16f,11f)}
            "shrink"->{rect(2f,4.5f,22f,19.5f,3f);pen.style=Paint.Style.FILL;rect(13f,11f,19f,16.5f,1.3f)}
            "power"->{segment(12f,2f,12f,12f);c.drawArc(3.5f,4f,20.5f,21f,-55f,290f,false,pen)}
            "close"->{segment(6f,6f,18f,18f);segment(18f,6f,6f,18f)}
            "hide"->{segment(4f,12f,20f,12f)}
            "more"->{dot(5f,12f,1.8f);dot(12f,12f,1.8f);dot(19f,12f,1.8f)}
            "check"->{segment(4f,12f,10f,18f);segment(10f,18f,21f,6f)}
            "edit"->{segment(5f,18f,12f,18f);segment(14f,18f,20f,18f);dot(12f,18f,2.5f)
                segment(5f,6f,20f,6f);dot(8f,6f,2.5f);segment(5f,12f,20f,12f);dot(16f,12f,2.5f)}
            "grip"->{for(x in listOf(9f,15f))for(y in listOf(6f,12f,18f))dot(x,y,1.55f)}
            else->{
                c.rotate(when(shape){"left"->180f;"down"->90f;"up"->270f;else->0f},12f,12f)
                line.moveTo(9f,5.8f);line.lineTo(15.3f,12f);line.lineTo(9f,18.2f);c.drawPath(line,pen)
            }
        }
        c.restore()
    }
}
