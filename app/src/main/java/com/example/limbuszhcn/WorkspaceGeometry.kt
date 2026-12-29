package com.example.limbuszhcn

import kotlin.math.roundToInt

/** Calculated from the host's usable bounds, before any typography scaling.
 * Keep a common content column for every quick page and a separate video surface. */
internal data class WorkspaceGeometry(val width:Float,val margin:Float,val scale:Float) {
    companion object {
        fun forWindow(width:Float,height:Float,fontScale:Float):WorkspaceGeometry {
            val available=width.coerceAtLeast(1f)
            val limit=if(available>=840 && available>height)1080f else 680f
            val gutter=when {
                available<340f -> 10f
                available<400f -> 14f
                available<600f -> 18f
                else -> 22f
            }.coerceAtMost(available/8f)
            // Keep large accessibility fonts intact. Compact handsets share the
            // same design grid as the top rail instead of mixing two dp systems.
            val factor=if(fontScale>1.1f)1f else (available/390f).coerceIn(.92f,1f)
            return WorkspaceGeometry(minOf(available,limit),gutter,factor)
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
            val maxWidth=if(row)minOf((w*.62f).roundToInt(),w-controls-gap) else w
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
    val scaleX=width.toFloat()/streamWidth
    val scaleY=height.toFloat()/streamHeight
    val inputX=streamWidth.toFloat()/width
    val inputY=streamHeight.toFloat()/height
}
