package com.example.limbuszhcn

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.PathParser
import com.example.limbuszhcn.ui.theme.CraftEase
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlin.math.*

internal enum class Silk(val label:String) { Spin("流丝旋入"), Double("双缕缠绕"), Comet("游丝轻掠") }

private class Strand(val from:Float,val y:Float,val lag:Float,val tail:Float,val width:Float,
    val strength:Float,val amplitude:Float,val phase:Float,val frequency:Float,val glow:Boolean=false)

private val ribbons=mapOf(
    Silk.Spin to listOf(
        Strand(0.08f,1.2f,0.00f,0.36f,1.90f,0.95f,2.0f,0.0f,2.0f,true),
        Strand(0.28f,-2.6f,0.055f,0.32f,1.25f,0.62f,-3.0f,1.2f,2.2f,false),
        Strand(0.50f,2.8f,0.11f,0.29f,0.95f,0.48f,3.6f,2.5f,2.4f,false),
        Strand(0.74f,-2.8f,0.165f,0.26f,0.76f,0.36f,-2.8f,4.0f,1.8f,false),
        Strand(0.94f,1.4f,0.22f,0.23f,0.60f,0.28f,4.2f,5.1f,2.5f,false)),
    Silk.Double to listOf(
        Strand(0.08f,-3.0f,0.00f,0.34f,1.85f,0.94f,3.6f,0.0f,2.0f,true),
        Strand(0.32f,3.2f,0.055f,0.32f,1.55f,0.82f,-3.8f,pi,2.0f,true),
        Strand(0.62f,-1.8f,0.11f,0.28f,0.95f,0.48f,4.8f,0.8f,2.4f,false),
        Strand(0.92f,2.0f,0.165f,0.26f,0.80f,0.38f,-4.4f,3.6f,2.2f,false)),
    Silk.Comet to listOf(
        Strand(0.10f,0.5f,0.00f,0.38f,1.85f,0.96f,1.5f,0.2f,1.6f,true),
        Strand(0.48f,-2.0f,0.09f,0.30f,0.95f,0.50f,-2.2f,1.8f,1.8f,false),
        Strand(0.90f,2.0f,0.18f,0.24f,0.65f,0.30f,2.6f,3.4f,2.0f,false))
)

private val dots=arrayOf(
    "11110100011000111110100011000111110",
    "10001100010101000100001000010000100",
    "11110100011000111110100011000111110",
    "10001100011000110001100011000101110",
    "01111100001000001110000010000111110")
private val geometric by lazy {
    listOf(
        "M14 14H48A14 14 0 0 1 48 42H51A14 14 0 0 1 51 70H14ZM33 23V33H46A5 5 0 0 0 46 23ZM33 50V61H49A5.5 5.5 0 0 0 49 50Z",
        "M82,14L98,14L114,40L130,14L146,14L122,50L122,70L106,70L106,50Z",
        "M160 14H194A14 14 0 0 1 194 42H197A14 14 0 0 1 197 70H160ZM179 23V33H192A5 5 0 0 0 192 23ZM179 50V61H195A5.5 5.5 0 0 0 195 50Z",
        "M232 14H249V46C249 52 252 55 258 55C264 55 267 52 267 46V14H284V46C284 61 273 71 258 71C243 71 232 61 232 46V14Z",
        "M352 31C352 21 344 14 331 14H322C309 14 301 21 301 31C301 41 309 47 322 48L333 49C338 50 340 52 340 55C340 58 337 60 331 60H305V70H334C347 70 355 63 355 53C355 43 347 37 333 36L322 35C317 34 315 32 315 29C315 26 318 24 323 24H338C341 24 343 26 343 31H352Z"
    ).map { PathParser.createPathFromPathData(it)!!.apply { fillType=Path.FillType.EVEN_ODD } }
}
private val bounce=CubicBezierEasing(.34f,1.56f,.64f,1f)
private fun Float.unit()=coerceIn(0f,1f)
private fun smooth(t:Float)=if(t<.5f)4*t*t*t else 1-4*(1-t).pow(3)
private fun out(t:Float)=1-(1-t.unit()).pow(5)
private fun mix(a:Float,b:Float,t:Float)=a+(b-a)*t
private const val pi=3.1415927f

@Composable internal fun BrandMotion(fx:HomeFx,modifier:Modifier,motion:RailMotion?=null) {
    val night=C.Background.luminance()<.5f
    val mark=if(night)C.Accent.toArgb() else 0xff315a4c.toInt()
    val word=if(night)mark else 0xff254b40.toInt()
    val style=fx.style
    val silk=fx.silk
    if(style==BrandStyle.Still)return
    // Only composite the small header while it hands the artwork back to
    // the navigation rail. Keep the active tab and its hit area stationary.
    val ending=fx.landing?.takeUnless { fx.paperAtRest }
    val layer=if(ending==null)modifier else modifier.graphicsLayer {
        val ink=ending.ink(fx.elapsed)
        alpha=ink
        scaleX=.96f+.04f*ink
        scaleY=.86f+.14f*ink
        translationY=-2f*density*(1f-ink)
    }
    Canvas(layer.drawWithCache {
        val art=IntroArt(style,silk,mark,word,size.width/density,density)
        onDrawBehind {
            val elapsed=ending?.artTime(fx.elapsed) ?: fx.elapsed
            val canvas=drawContext.canvas.nativeCanvas
            if(elapsed<style.duration)art.draw(canvas,center.y,elapsed)
            else if(motion!=null && motion.amount()>0f)
                art.fold(canvas,center.y,motion.amount(),motion.anchor()/density)
        }
    }) {}
}

// All positions are in the reference's 56-unit header. Scale once at the canvas boundary.
private class IntroArt(val style:BrandStyle,val silk:Silk,val mark:Int,val word:Int,width:Float,val density:Float) {
    private val cx=width/2
    private val w=when(style){BrandStyle.Dots->26f*380/98;BrandStyle.Slash->26f*400/88;else->26f*370/86}
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    private val slash=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=word;textAlign=Paint.Align.CENTER;textSize=62f;letterSpacing=5f/62
        typeface=Typeface.create("sans-serif-black",Typeface.NORMAL)
    }
    private val mask=Paint().apply {
        xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        shader=LinearGradient(0f,0f,.36f*w,0f,Color.TRANSPARENT,Color.BLACK,Shader.TileMode.CLAMP)
    }
    private val centers=floatArrayOf(39.5f,114f,185.5f,258f,328f)
    private val angles=floatArrayOf(34f,-2f,30f,21f,18f,16f)
    private val bands=floatArrayOf(0f,31f,33.5f,53.5f,56f,88f)
    private val markPath=PathMeasure(Path().apply {
        moveTo(-7f,3f);lineTo(-7f,-2.2f)
        cubicTo(-7f,-4.84f,-4.84f,-7f,-2.2f,-7f);lineTo(8f,-7f)
    },false)
    private val path=Path()
    private val x=FloatArray(35)
    private val y=FloatArray(35)
    private val backX=FloatArray(35)
    private val backY=FloatArray(35)
    private val taper=FloatArray(35){ (sin(pi*(it/34f).pow(.72f)).coerceAtLeast(0f)).pow(1.08f)*.5f }
    private val stops=floatArrayOf(0f,.28f,.76f,1f)
    private val colors=IntArray(4){i->(mark and 0xffffff) or (intArrayOf(0,87,255,166)[i] shl 24)}
    private fun opacity(value:Float) { ink.alpha=(255*value.unit()).roundToInt() }

    // The active tab becomes a moving hairline. Each typeface resolves its own
    // geometry from it. No layout or second independent transition is involved.
    fun fold(c:Canvas,cy:Float,progress:Float,anchor:Float) {
        if(progress>=1f) {
            draw(c,cy,style.dissolve.toFloat())
            return
        }
        val reveal=RailMotion.ink(progress)
        val flow=RailMotion.travel(progress)
        val from=anchor.coerceIn(-cx*.8f,cx*.8f)
        val band=RailMotion.ramp((progress-.17f)/.22f)*(1f-RailMotion.ramp((progress-.54f)/.32f))
        if(band>.001f) {
            c.save()
            c.translate(0f,cy);c.scale(density,density)
            val left=mix(from-8f,-w*.47f,RailMotion.ramp((progress-if(from>0).13f else .24f)/.38f))
            val right=mix(from+8f,w*.47f,RailMotion.ramp((progress-if(from>0).24f else .13f)/.38f))
            val y=mix(13.5f,9f,flow)-sin(pi*flow)*5.4f
            val d=1.35f*band
            path.reset()
            path.moveTo(cx+left,y)
            path.cubicTo(cx+left*.4f,y-4f*band,cx+right*.55f,y-d,cx+right,y)
            path.cubicTo(cx+right*.46f,y+d,cx+left*.33f,y-1.5f*band,cx+left,y)
            path.close()
            ink.color=mark;opacity(.88f*band);c.drawPath(path,ink)
            c.restore()
        }
        if(reveal>0f) {
            c.save()
            c.translate(density*from*(1f-flow)*.23f,0f)
            draw(c,cy,style.dissolve.toFloat(),progress,from>0)
            c.restore()
        }
    }

    fun draw(c:Canvas,cy:Float,t:Float,rest:Float=1f,reverse:Boolean=false) {
        c.save()
        c.translate(0f,cy)
        c.scale(density,density)
        val elapsed=t-style.dissolve
        if(elapsed<IntroLanding.WORD_WIPE_MS) {
            val wipe=smooth((elapsed/IntroLanding.WORD_WIPE_MS).unit())
            val breath=sin(pi*((elapsed+160)/160).unit())
            c.save()
            c.translate(cx-2.5f*breath-9f*wipe,0f)
            c.scale(1+.018f*breath,1+.018f*breath-.07f*wipe)
            if(wipe>0)c.saveLayer(-w/2,-14f,w/2,14f,null)
            c.save()
            c.translate(-w/2,-13f)
            c.clipRect(0f,0f,w,26f)
            ink.color=word
            when(style) {
                BrandStyle.Dots -> {
                    c.scale(26f/98,26f/98)
                    for(i in 0..4)for(col in 0..4) {
                        val lag=(if(reverse)24-i*5-col else i*5+col)
                        val lift=if(rest==1f)1f else RailMotion.ramp((rest-.36f-lag*.008f)/.39f)
                        if(lift<=0f)continue
                        val u=((t-(i*5+col)*21)/260f).unit()
                        val a=CraftEase.transform((u/.55f).unit())
                        val b=CraftEase.transform(((u-.55f)/.45f).unit())
                        for(row in 0..6) {
                            val on=dots[i][row*5+col]=='1'
                            opacity((if(on).14f+.86f*a else .13f)*lift)
                            val rise=lift+.09f*sin(pi*lift)
                            c.drawCircle(22f+73*i+col*11,mix(80f,16f+row*11,rise),
                                (if(on)4.1f*(.45f+.73f*a-.18f*b) else 1.6f)*(.62f+.38f*lift),ink)
                        }
                    }
                }
                BrandStyle.Slash -> {
                    c.scale(26f/88,26f/88)
                    repeat(3){i->
                        val u=CraftEase.transform(((t-45*i)/540f).unit())
                        c.save()
                        c.clipRect(0f,bands[2*i],400f,bands[2*i+1])
                        val lift=if(rest==1f)1f else RailMotion.ramp((rest-.36f-(2-i)*.055f)/.44f)
                        c.translate(mix(angles[i],angles[i+3],u)+(1f-lift)*(if(i==1)-19f else 16f),0f)
                        c.skew(-.19438f,0f)
                        if(lift<1f) {
                            if(reverse)c.clipRect((1f-lift)*422f,0f,422f,88f)
                            else c.clipRect(0f,0f,lift*422f,88f)
                        }
                        slash.alpha=(u*255*lift).roundToInt()
                        c.drawText("BYBUS",194f,64f,slash)
                        c.restore()
                    }
                }
                BrandStyle.Bounce -> {
                    c.scale(26f/86,26f/86)
                    geometric.forEachIndexed { i,glyph->
                        val u=((t-i*65)/560f).unit()
                        val a=bounce.transform((u/.45f).unit())
                        val b=bounce.transform(((u-.45f)/.30f).unit())
                        val z=bounce.transform(((u-.75f)/.25f).unit())
                        c.save()
                        val lift=if(rest==1f)1f else RailMotion.ramp((rest-.36f-(if(reverse)4-i else i)*.04f)/.47f)
                        if(lift<1f) {
                            c.translate((185f-centers[i])*.2f*(1f-lift),22f*(1f-lift)-8f*sin(pi*lift))
                            c.scale(1f+.07f*sin(pi*lift),.28f+.72f*lift,centers[i],70f)
                        }
                        c.translate(0f,-20+22*a-4*b+2*z)
                        c.scale(.86f+.22f*a-.10f*b+.02f*z,1.15f-.25f*a+.13f*b-.03f*z,centers[i],70f)
                        opacity(a*lift);c.drawPath(glyph,ink)
                        c.restore()
                    }
                }
                else -> Unit
            }
            c.restore()
            if(wipe>0) {
                val edge=w*(-.5f-.36f+1.36f*wipe)
                c.translate(edge,0f)
                c.drawRect(-w,-14f,2*w,14f,mask)
                c.restore()
            }
            c.restore()
        }
        if(elapsed>0)flight(c,(elapsed/(style.duration-style.dissolve)).unit())
        c.restore()
    }

    private fun flight(c:Canvas,t:Float) {
        ink.color=mark
        val head=if(silk==Silk.Comet)1-(1-(t*1.04f).unit()).pow(2.7f) else 1-(1-t).pow(2.25f)
        val fade=1-((t-.72f)/.28f).unit().pow(2)
        val strands=ribbons.getValue(silk)
        for(i in strands.indices.reversed()) {
            val s=strands[i]
            val end=head-s.lag
            if(end<=.02f || fade<=0)continue
            val start=max(0f,end-s.tail*(.55f+.45f*sin(end*pi)))
            val sx=cx+w*(s.from-.5f)
            val dist=max(24f,sx-15f)
            val phase=s.phase+t*2.4f
            for(j in 0..34) {
                val u=mix(start,end,j/34f)
                if(u<=.44f) {
                    val a=u/.44f
                    val b=1-a
                    x[j]=b*b*b*sx+3*b*b*a*(sx-dist*.34f)+3*b*a*a*(15+min(34f,dist*.42f))+15*a*a*a
                    y[j]=b*b*b*s.y+3*b*b*a*(s.y+6.4f)-12.2f*a*a*(3*b+a)+sin(pi*a*s.frequency+phase)*s.amplitude*sin(pi*a)
                } else {
                    val a=(u-.44f)/.56f
                    val theta= -pi/2-2*pi*a
                    val rad=12.2f-3.6f*smooth(a)+sin(pi*a*3+phase)*s.amplitude*.4f*(1-a)
                    x[j]=15+cos(theta)*rad;y[j]=sin(theta)*rad
                }
            }
            path.reset();path.moveTo(x[0],y[0])
            for(j in 0..34) {
                val a=max(0,j-1);val b=min(34,j+1)
                val dx=x[b]-x[a];val dy=y[b]-y[a]
                val k=s.width*taper[j]/hypot(dx,dy).coerceAtLeast(.0001f)
                path.lineTo(x[j]-dy*k,y[j]+dx*k)
                backX[j]=x[j]+dy*k;backY[j]=y[j]-dx*k
            }
            for(j in 34 downTo 0)path.lineTo(backX[j],backY[j])
            path.close()
            val alpha=s.strength*fade*min(1f,end*6.5f)
            ink.shader=LinearGradient(x[0],y[0],x[34],y[34],colors,stops,Shader.TileMode.CLAMP)
            opacity(alpha)
            c.drawPath(path,ink)
            ink.shader=null
            if(s.glow && alpha>.2f){
                opacity(alpha*.92f);c.drawCircle(x[34],y[34],max(.9f,s.width*.58f),ink)
                opacity(alpha*.16f);c.drawCircle(x[34],y[34],s.width*1.45f,ink)
            }
        }
        if(t<.56f)return
        val top=out((t-.56f)/.38f)
        val u=((t-.78f)/.22f).unit()
        val scale=1.25f*if(t>.78f)1+sin(pi*u)*.048f*(1-.3f*u) else .94f+.06f*top
        c.save();c.translate(15f,0f);c.scale(scale,scale)
        ink.style=Paint.Style.STROKE;ink.strokeWidth=4f;ink.color=mark
        repeat(2) { i->
            path.reset()
            val length=if(i==0)top else out((t-.61f)/.36f)
            if(markPath.getSegment(0f,markPath.length*length,path,true))c.drawPath(path,ink)
            c.rotate(180f)
        }
        ink.style=Paint.Style.FILL
        c.restore()
    }
}
