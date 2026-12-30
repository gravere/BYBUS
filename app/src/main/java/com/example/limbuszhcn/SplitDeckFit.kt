package com.example.limbuszhcn

/** All measurements are in dp. The actual stream remains in game pixels. */
internal data class SplitDeckFit(
    val width:Float, val height:Float, val edge:Float, val gutter:Float, val gap:Float,
    val left:Float, val right:Float, val screen:Float, val row:Float, val compact:Boolean
) {
    companion object {
        fun measure(w:Float,h:Float,font:Float,sourceW:Int,sourceH:Int,extent:Float=2f):SplitDeckFit {
            val width=w.coerceAtLeast(1f)
            val height=h.coerceAtLeast(1f)
            val edge=minOf(if(height>=520)16f else if(height<340)6f else 8f,width/18f,height/24f)
            val gutter=minOf(if(width>=920)16f else if(width<680)8f else 12f,width/12f)
            val gap=minOf(edge,10f)
            val span=width-edge*2-gutter
            val available=height-2*edge
            val ratio=sourceW.coerceAtLeast(1).toFloat()/sourceH.coerceAtLeast(1)
            val minSide=minOf(span*.46f,if(font>1.15f)312f else 286f)
            val minVideo=minOf(318f,span*.54f)
            val tablet=height>=520f && width>=900f
            val rail=if(tablet)(span*.30f).coerceIn(if(font>1.15f)380f else 344f,464f) else 436f
            val idealWidth=minOf(span-minSide,maxOf(span*.576f,span-rail))
            val idealDock=if(height<335)116f else if(height<460)130f else 144f
            val fromHeight=(available-idealDock-gap)*ratio
            // Resizing changes the two panels, never the producer or render quality.
            val largest=minOf(idealWidth,maxOf(minVideo,fromHeight)).coerceAtLeast(1f)
            val smallest=maxOf(largest*.78f,minOf(324f,largest))
            val left=smallest+(largest-smallest)*(extent.coerceIn(0f,2f)*.5f)
            val right=(span-left).coerceAtLeast(1f)
            val screen=minOf(left/ratio,(available-gap-114).coerceAtLeast(available*.44f))
            val row=((available-screen-gap-18)/2).coerceIn(48f,if(tablet)84f else 62f)
            return SplitDeckFit(width,height,edge,gutter,gap,left,right,screen,row,
                font>1.24f || left<315f || row<49f && font>1.06f)
        }
    }
}
