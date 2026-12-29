package com.example.limbuszhcn.automation

internal enum class FloatPage { Bar,Menu,Progress,Tasks,Review,Mods,Display,More,Stop }

internal data class FloatLayout(val width:Int,val height:Int,val vertical:Boolean=false,val tight:Boolean=false,val stacked:Boolean=false) {
    companion object {
        /** In logical dp, after cutouts, navigation and edge padding. */
        fun fit(w:Int,h:Int,edge:String,page:FloatPage,folded:Boolean,active:Boolean,
                solo:Boolean,offer:Boolean,largeText:Boolean):FloatLayout {
            val width=w.coerceAtLeast(1)
            val height=h.coerceAtLeast(1)
            if(folded&&!offer)return FloatLayout(minOf(48,width),minOf(48,height))
            if(page!=FloatPage.Bar || offer) {
                val target=when {
                    offer -> 224
                    page==FloatPage.Menu -> if(largeText||width<300||active)328 else 258
                    page==FloatPage.More -> 234
                    page==FloatPage.Stop -> 188
                    page==FloatPage.Progress -> 312
                    else -> if(minOf(width,height)>=540)474 else 372
                }
                return FloatLayout(minOf(width,if(minOf(width,height)>=540)376 else 338),
                    minOf(target,height),false,width<300||largeText)
            }
            val need=if(!active)210 else if(solo)308 else 296
            val tall=(!CruiseOverlayPlacement.horizontal(edge,width,height) || width<need) && height>=need
            if(tall)return FloatLayout(minOf(width,68),need,true,largeText)
            if(width<need && height>=112)return FloatLayout(width,112,tight=true,stacked=true)
            val ideal=if(!active)278 else if(solo)378 else 366
            val tight=width<ideal || largeText
            return FloatLayout(minOf(width,ideal),minOf(height,if(largeText)64 else 56),false,tight)
        }
    }
}
