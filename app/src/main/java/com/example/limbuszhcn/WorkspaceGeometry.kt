package com.example.limbuszhcn

import kotlin.math.roundToInt

/** Calculated from the host's usable bounds, before any typography scaling.
 * Keep a common content column for every quick page and a separate video surface. */
internal data class WorkspaceGeometry(val width:Float,val margin:Float,val scale:Float,
    val panelScale:Float=1f, val ticketScale:Float=1f) {
    companion object {
        fun forWindow(width:Float,height:Float,fontScale:Float):WorkspaceGeometry {
            val available=width.coerceAtLeast(1f)
            val broad=available>=840f && available>height && height>=520f
            val limit=when {
                broad -> 1320f
                available>=840 && available>height -> 1080f
                else -> 680f
            }
            val gutter=when {
                available<340f -> 10f
                available<400f -> 14f
                available<600f -> 18f
                else -> 22f
            }.coerceAtMost(available/8f)
            // Keep large accessibility fonts intact. Compact handsets share the
            // same design grid as the top rail instead of mixing two dp systems.
            val factor=if(fontScale>1.1f)1f else (available/390f).coerceIn(.92f,1f)
            // Only enlarge the paper and app chrome. The TextureView, safe insets,
            // and gesture coordinates stay in the host's physical pixel space.
            val span=minOf(available,limit)
            val panel=if(broad && fontScale<=1.15f)
                minOf((span-2*gutter)/954f,height/638f).coerceIn(1f,1.16f) else 1f
            val ticket=if(broad)
                minOf((span-64)/835f,height/472f).coerceIn(1f,if(fontScale>1.2f)1.16f else 1.38f) else 1f
            return WorkspaceGeometry(span,gutter,factor,panel,ticket)
        }
    }
}

internal data class PlayerFit(val sideBySide:Boolean,val width:Int,val height:Int,val gutter:Int) {
    companion object {
        fun measure(availableWidth:Int,availableHeight:Int,density:Float,fontScale:Float,bufferWidth:Int,bufferHeight:Int):PlayerFit {
            require(bufferWidth>0 && bufferHeight>0 && density>0)
            val w=availableWidth.coerceAtLeast(1)
            val h=availableHeight.coerceAtLeast(1)
            val scale=fontScale.coerceIn(1f,1.6f)
            val ratio=bufferWidth.toDouble()/bufferHeight
            val controls=(density*(278f+86f*(scale-1))).roundToInt()
            val gap=(density*16).roundToInt()
            val tools=(density*(66f+12f*(scale-1))).roundToInt()
            val row=w>h && w>=density*560 && w-controls-gap>=density*224
            // Wide, tall windows can keep a complete tool rail without limiting
            // game content to the phone's 62% split.
            val broad=row && w>=density*900 && h>=density*480
            val rail=maxOf((density*(342+108*(scale-1))).roundToInt(),(w*.29f).roundToInt())
            val maxWidth=when {
                broad -> w-rail-gap
                row -> minOf((w*.62f).roundToInt(),w-controls-gap)
                else -> w
            }
            // Keep a usable scroll viewport under the always-visible action bar.
            val lower=if(row)0 else minOf((density*(158f+38f*(scale-1))).roundToInt(),
                ((h-tools)*.53f).roundToInt().coerceAtLeast(0))
            val maxHeight=(h-tools-lower).coerceAtLeast(1)
            val width=minOf(maxWidth,(maxHeight*ratio).roundToInt()).coerceAtLeast(1)
            val height=(width/ratio).roundToInt().coerceIn(1,maxHeight)
            return PlayerFit(row,width,height,if(row)gap else 0)
        }
    }
}

/** The producer is measured in stream pixels even if Android recreates its
 * buffer queue. The parent is the fitted UI box and owns touch coordinates. */
internal data class VideoProjection(val streamWidth:Int,val streamHeight:Int,val width:Int,val height:Int) {
    init { require(streamWidth>0 && streamHeight>0 && width>0 && height>0) }
    // During rotation and reattachment the host box and producer can disagree
    // for several layouts. Fit the whole frame and invert exactly the same transform.
    val scale=minOf(width.toFloat()/streamWidth,height.toFloat()/streamHeight)
    val left=(width-streamWidth*scale)*.5f
    val top=(height-streamHeight*scale)*.5f
    fun contains(x:Float,y:Float)=x>=left && y>=top && x<width-left && y<height-top
    fun streamX(x:Float)=(x-left)/scale
    fun streamY(y:Float)=(y-top)/scale
}
