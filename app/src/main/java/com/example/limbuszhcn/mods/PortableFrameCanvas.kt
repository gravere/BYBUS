package com.example.limbuszhcn.mods

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ceil

/** Rebase an off-canvas Unity pivot without dropping pixels, clamping its world
 * origin or changing the sign of its renderer transform. This is applied only
 * to the already-unrotated, mesh-masked crop. */
internal data class PortableFrameCanvas private constructor(
    val w:Int, val h:Int, val left:Int, val bottom:Int,
    val width:Double, val height:Double, val x:Double, val y:Double,
    private val sourceW:Int, private val sourceH:Int
) {
    val rebased:Boolean get()=w!=sourceW || h!=sourceH
    val addedBytes:Long get()=(w.toLong()*h-sourceW.toLong()*sourceH)*4L

    fun placement():JSONObject=JSONObject().put("width",width).put("height",height)
        .put("x",x).put("y",y)

    fun pixels(crop:ByteArray):ByteArray {
        require(crop.size==sourceW*sourceH*4)
        if(!rebased)return crop
        val canvas=ByteArray(w*h*4)
        // Unity and the PNG encoder expect RGBA with the bottom row first.
        for(row in 0 until sourceH) {
            val start=row*sourceW*4
            crop.copyInto(canvas,((bottom+row)*w+left)*4,start,start+sourceW*4)
        }
        return canvas
    }

    companion object {
        private const val MAX_EDGE=2048
        private const val MAX_WORLD=96.0 // same as the native placement validation
        const val MARKER="losslessCanvas"

        fun closeToCanvas(v:Float):Boolean=v in -1f..2f
        fun sourcePivot(size:Int,ppu:Float,pivot:Float):Boolean {
            if(!pivot.isFinite() || size !in 1..MAX_EDGE || ppu !in 1f..10000f)return false
            if(closeToCanvas(pivot))return true
            val pixel=pivot.toDouble()*size
            return abs(pixel/ppu)<=MAX_WORLD && abs((size-pixel)/ppu)<=MAX_WORLD &&
                abs(pixel)<=MAX_EDGE && abs(size-pixel)<=MAX_EDGE
        }

        private data class Axis(val size:Int,val before:Int,val world:Double,val anchor:Double)
        private fun axis(size:Int,world:Double,anchor:Double):Axis? {
            if(size !in 1..MAX_EDGE || !anchor.isFinite() || abs(world) !in .01..MAX_WORLD)return null
            if(anchor in -1.0..2.0)return Axis(size,0,world,anchor)
            val origin=anchor*size
            if(abs(origin)>MAX_EDGE || abs(size-origin)>MAX_EDGE)return null
            val before=ceil((-origin).coerceAtLeast(0.0)).toInt()
            val after=ceil((origin-size).coerceAtLeast(0.0)).toInt()
            val next=size+before+after
            if(next !in 1..MAX_EDGE)return null
            val span=world*next/size
            if(abs(span) !in .01..MAX_WORLD)return null
            val pivot=(origin+before)/next
            if(pivot !in 0.0..1.0)return null
            return Axis(next,before,span,pivot)
        }

        /** width/height are signed, already in stock renderer local units.
         * For every crop edge/center t, (t+before-newPivotPx)*unitsPerPixel
         * equals (t-oldPivotPx)*unitsPerPixel. */
        fun fit(w:Int,h:Int,width:Double,height:Double,x:Double,y:Double):PortableFrameCanvas? {
            val a=axis(w,width,x)?:return null
            val b=axis(h,height,y)?:return null
            return PortableFrameCanvas(a.size,b.size,a.before,b.before,a.world,b.world,a.anchor,b.anchor,w,h)
        }
    }
}
