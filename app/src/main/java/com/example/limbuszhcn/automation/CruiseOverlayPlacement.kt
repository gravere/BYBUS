package com.example.limbuszhcn.automation

internal object CruiseOverlayPlacement {
    // Collapse points into the dock; expand points back into the screen.
    fun arrow(edge:String,collapsed:Boolean):String {
        val direction=when(edge){"left"->"left";"top"->"up";"bottom"->"down";else->"right"}
        return if(!collapsed)direction else when(direction){"left"->"right";"right"->"left";"up"->"down";else->"up"}
    }
    fun horizontal(edge:String,width:Int,height:Int)=when(edge) {
        "top","bottom"->true
        "left","right"->false
        else->width>height
    }
    fun edge(x:Int,y:Int,width:Int,height:Int,screenWidth:Int,screenHeight:Int,threshold:Int):String {
        val distances=listOf("top" to y,"bottom" to screenHeight-y-height,
            "left" to x,"right" to screenWidth-x-width)
        return distances.minByOrNull{it.second.coerceAtLeast(0)}
            ?.takeIf{it.second<=threshold}?.first?:"auto"
    }
}
