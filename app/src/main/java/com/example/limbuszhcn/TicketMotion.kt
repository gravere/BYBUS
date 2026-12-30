package com.example.limbuszhcn

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import com.example.limbuszhcn.ui.theme.CraftEase
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import kotlin.math.sin

private fun Float.ease():Float {
    val t=coerceIn(0f,1f)
    return t*t*(3-2*t)
}

// Split at the actual perforation. Measuring the stub keeps the cut aligned at large font scales.
private val depart=CubicBezierEasing(.32f,.035f,.59f,1f)
internal fun Modifier.ticketMotion(fx:HomeFx,game:HomeGame?,split:Boolean,bg:Color,tabs:()->Int,stub:()->Int)=drawWithCache {
    val seam=if(split)size.width-tabs()-stub()-8.dp.toPx() else size.height-stub()-8.dp.toPx()
    val first=Path()
    val last=Path()
    val reveal=Path()
    val bleed=12.dp.toPx()
    fun half(path:Path,edge:Float) {
        fun point(u:Float,v:Float) { if(split)path.lineTo(v,u) else path.lineTo(u,v) }
        val limit=(if(split)size.height else size.width)+bleed
        if(split)path.moveTo(edge,-bleed) else path.moveTo(-bleed,edge)
        var u=-bleed
        var tooth=1.dp.toPx()
        while(u<limit) {
            point(u,seam+tooth)
            tooth= -tooth
            u+=3.dp.toPx()
        }
        point(u,seam);point(u,edge);path.close()
    }
    half(first,-bleed)
    half(last,(if(split)size.width else size.height)+bleed)
    onDrawWithContent {
        val feed=fx.progress()
        val ending=fx.landing
        val t=game?.motionProgress()?:0f
        when {
            split && feed<1f -> {
                val end=size.width*(ending?.edge(fx.elapsed,1f) ?: PassModel.paperFeed(feed))
                clipRect(right=end) {translate(left=-12.dp.toPx()*(1-feed)){this@onDrawWithContent.drawContent()}}
            }
            feed<1f -> {
                // The pass and wordmark share one clock. The hanging ends only
                // enter after the perforation has fed through the slot.
                val bodyHeight=(size.height-tabs()).coerceAtLeast(0f)
                // One moving edge goes through the perforation, then pulls the
                // strips down. Keep the original reveal if already part-way out.
                val edge=if(ending!=null && ending.feedTabsTogether && size.height>bodyHeight)
                    size.height*ending.edge(fx.elapsed,bodyHeight/size.height) else null
                val bottom=edge?.coerceAtMost(bodyHeight) ?: bodyHeight*PassModel.paperFeed(feed)
                val shift=when {
                    feed<.36f -> -16+7*feed/.36f
                    feed<.64f -> -9+6*(feed-.36f)/.28f
                    else -> -3+3*((feed-.64f)/.26f).coerceIn(0f,1f)
                }.dp.toPx()
                reveal.reset()
                reveal.addRoundRect(RoundRect(Rect(0f,0f,size.width,bottom),CornerRadius(28.dp.toPx())))
                clipPath(reveal) {
                    translate(top=shift){this@onDrawWithContent.drawContent()}
                    if(feed<.1f)drawRect(bg,alpha=.45f*(1-10*feed))
                }
                val end=if(edge==null)((feed-.90f)/.10f).ease()
                    else ((edge-bodyHeight)/(size.height-bodyHeight)).coerceIn(0f,1f)
                if(end>0f) {
                    clipRect(top=bodyHeight) {
                        translate(top= -(size.height-bodyHeight)*(1-end)) {this@onDrawWithContent.drawContent()}
                    }
                }
            }
            t>=PassModel.paperEnd -> Unit
            // Prepare both paths as soon as the game surface is attached. At
            // rest the two pieces still share precisely the same perforation.
            t>0f || game!=null -> {
                val travel=depart.transform(PassModel.seamProgress(t))
                val breath=sin(3.1415927f*travel)
                val distance=(if(split)size.width else size.height)*.81f*travel
                val dx=if(split)distance else 0f
                val dy=if(split)0f else distance
                fun piece(shape:Path,direction:Float) {
                    translate(direction*dx,direction*dy) {
                        rotate(direction*.85f*breath,if(split)Offset(seam,center.y) else Offset(center.x,seam)) {
                            clipPath(shape){this@onDrawWithContent.drawContent()}
                        }
                    }
                }
                piece(first,-1f)
                piece(last,1f)
            }
            else -> drawContent()
        }
    }
}

// A single moving feather reveals the actual TextureView, without duplicating frames.
@Composable internal fun AssembleWindow(game:HomeGame,modifier:Modifier) {
    Canvas(modifier.drawWithCache {
        val shade=Color(0xff172a23)
        val feather=Brush.verticalGradient(listOf(shade.copy(alpha=0f),shade),
            startY=0f,endY=.48f*size.height)
        onDrawBehind {
            val progress=game.motionProgress()
            if(progress<.68f) {
                val edge=CraftEase.transform(PassModel.range(progress,.08f,.68f))
                translate(top=(1.48f*edge-.48f)*size.height) {
                    drawRect(feather,size=androidx.compose.ui.geometry.Size(size.width,1.48f*size.height))
                }
            }
        }
    }) {}
}
