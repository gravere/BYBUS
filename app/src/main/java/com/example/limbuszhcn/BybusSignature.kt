package com.example.limbuszhcn

import android.animation.ValueAnimator
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.*
import androidx.core.graphics.PathParser
import com.example.limbuszhcn.ui.theme.CraftEase
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.flow.first
import kotlin.math.sin

/** Original lettering drawn on a 356 × 92 grid. Both Bs share a master.
 * The tail of the Y and the ticket's registration star are part of the mark. */
private object TicketLetters {
    private fun outline(d:String)=requireNotNull(PathParser.createPathFromPathData(d))
        .apply {fillType=Path.FillType.EVEN_ODD}
    private val bowl=outline("M1 3 H34 C51 3 60 9 60 20 C60 29 52 35 42 36 C55 37 64 43 64 53 C64 66 52 73 34 73 H0 L1 70 L9 67 L9 9 L0 6 Z M24 8 V34 H30 C39 34 44 29 44 20 C44 12 39 8 31 8 Z M24 39 V67 Q27 68 33 68 C43 68 48 63 48 54 C48 43 42 39 31 39 Z")
    private val fork=outline("M0 3 H32 V6 L26 8 L43 36 L58 10 L51 6 V3 H73 V6 L65 9 L46 42 V62 Q46 76 61 79 C90 85 130 73 180 84 L179 86 C138 81 104 93 56 88 Q29 86 29 66 V44 L7 8 L0 6 Z")
    private val arch=outline("M0 3 H33 V6 L25 8 V46 C25 60 31 66 43 66 C57 66 63 57 63 44 V11 L54 6 V3 H77 V6 L69 11 V44 C69 64 59 75 38 75 C19 75 8 65 8 46 V8 L0 6 Z")
    private val curve=outline("M52 1 L52 23 H49 C45 12 39 6 29 6 C21 6 16 10 16 16 C16 22 21 25 34 30 C51 37 57 43 57 54 C57 67 46 75 28 75 C16 75 12 71 8 71 L3 75 H1 V50 H4 C10 65 17 70 29 70 C38 70 43 65 43 59 C43 52 38 49 24 43 C9 37 3 31 3 21 C3 9 13 1 29 1 C38 1 44 5 46 5 L50 1 Z")
    val star=outline("M0 -13 Q1 -2 12 0 Q1 2 0 13 Q-1 2 -12 0 Q-1 -2 0 -13Z")
    val forms=arrayOf(bowl,fork,bowl,arch,curve)
    val left=floatArrayOf(0f,58f,126f,190f,263f)
}

@Composable internal fun BybusSignature(modifier:Modifier,still:Boolean=false,waitForTicket:Boolean=false,
    reverse:Boolean=false,onReplay:()->Unit={}) {
    val light=!reverse && C.Background.luminance()>.5f
    val ink=if(light)0xff163c34.toInt() else 0xfff4ebd5.toInt()
    val edge=if(light)0xff326253.toInt() else 0xfffffbec.toInt()
    val foil=if(light)0xffb97832.toInt() else 0xffedbb6c.toInt()
    val glint=if(light)0xffedbe76.toInt() else 0xfffffeef.toInt()
    val intro=LocalHomeFx.current
    val motion=remember{Animatable(if(still)1f else 0f)}
    val source=remember{MutableInteractionSource()}
    val pressed by source.collectIsPressedAsState()
    val scale=animateFloatAsState(if(pressed).967f else 1f,
        spring(dampingRatio=.78f,stiffness=630f),label="字标按压")
    var replay by remember{mutableIntStateOf(0)}
    val skipped=waitForTicket && replay==0 && intro?.introSkipped==true
    LaunchedEffect(replay,still,skipped) {
        if(still || !ValueAnimator.areAnimatorsEnabled())motion.snapTo(1f)
        else if(skipped) {
            // Do not start a delayed shine after a skip. An already active
            // signature finishes without jumping back to an unlit first frame.
            if(motion.value<=0f)motion.snapTo(1f)
            else motion.animateTo(1f,tween(minOf(150,((1f-motion.value)*1140).toInt().coerceAtLeast(1)),easing=CraftEase))
        } else {
            if(replay==0&&waitForTicket&&intro!=null)snapshotFlow {intro.progress()}.first{it>=.76f}
            motion.snapTo(0f)
            motion.animateTo(1f,tween(1140,easing=LinearEasing))
        }
    }
    Canvas(modifier.semantics{contentDescription="BYBUS"}.clickable(
        interactionSource=source,indication=null,enabled=!still,
        onClickLabel="重播字标动效",role=Role.Button){replay++;onReplay()}
        .graphicsLayer{scaleX=scale.value;scaleY=scale.value}.drawWithCache {
            val master=TicketLetters
            val ratio=minOf(size.width/356f,size.height/92f)
            val pen=Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
            val paper=LinearGradient(0f,0f,0f,85f,edge,ink,Shader.TileMode.CLAMP)
            val reflection=LinearGradient(0f,0f,85f,23f,intArrayOf(ink,edge,foil,glint,foil,edge,ink),
                floatArrayOf(0f,.25f,.425f,.51f,.555f,.76f,1f),Shader.TileMode.CLAMP)
            val shift=Matrix()
            onDrawBehind {
                val t=motion.value
                val canvas=drawContext.canvas.nativeCanvas
                canvas.save()
                canvas.translate(9.5f*ratio,(size.height-92f*ratio)*.5f+1f*ratio)
                canvas.scale(ratio,ratio)
                canvas.skew(-.12278f,0f)
                val sweep=((t-.19f)/.68f).coerceIn(0f,1f)
                for(i in master.forms.indices) {
                    val progress=CraftEase.transform(((t-i*.043f)/.38f).coerceIn(0f,1f))
                    val x=master.left[i]
                    val rest=t<=0f||t>=1f
                    canvas.save()
                    canvas.translate(x,if(rest)0f else (1-progress)*3.9f)
                    if(!rest) {
                        canvas.scale(1f,.89f+progress*.11f,30f,74f)
                        pen.alpha=(205f+50f*progress).toInt()
                    }else pen.alpha=255
                    if(sweep>0f&&sweep<1f) {
                        shift.setTranslate(-112f+436f*sweep-x,0f)
                        reflection.setLocalMatrix(shift)
                        pen.shader=reflection
                    }else pen.shader=paper
                    canvas.drawPath(master.forms[i],pen)
                    canvas.restore()
                }
                val starTime=((t-.63f)/.37f).coerceIn(0f,1f)
                val pulse=sin(starTime*3.1415927f)
                canvas.translate(334f,15f)
                canvas.rotate(180f*CraftEase.transform(starTime))
                canvas.scale(1f+.23f*pulse,1f+.23f*pulse)
                pen.shader=null
                pen.color=foil
                canvas.drawPath(master.star,pen)
                canvas.restore()
            }
        }){}
}
