package com.example.limbuszhcn.automation

/** Separate permissions from the actions actually enabled in the overall strategy. */
internal enum class ShopAction(val title:String) {
    Buy("购买"), Refresh("刷新"), Fuse("合成"), Enhance("强化"),
    Heal("恢复"), Sell("出售"), Exchange("换技能");

    fun enabled(s:MirrorStrategy):Boolean=when(this) {
        Buy->s.buy&&s.maxPurchases>0
        Refresh->s.shop.refreshLimit>0||s.system!=MirrorSystem.Any&&s.shop.keywordRefreshLimit>0
        Fuse->s.fusionGoals.isNotEmpty()||s.fusion!=FusionPolicy.Off&&s.maxFusions>0
        Enhance->s.shop.enhance&&s.shop.maxEnhancements>0&&
            (!s.shop.onlySelectedEnhancements||s.shop.enhancements.isNotEmpty())
        Heal->s.shop.heal
        Sell->s.shop.sellSpare&&s.shop.maxSales>0
        Exchange->s.shop.skillExchange!=SkillExchange.Off&&s.shop.maxExchanges>0&&s.shop.skillPersonalities?.isEmpty()!=true
    }

    companion object {
        // v15 stored four switches. Keep its exact encoding whenever representable;
        // only a split group needs the extended v16 mask.
        private const val EXTENDED=128
        fun valid(mask:Int)=mask in 0..MirrorPicks.ALL || mask in EXTENDED..255
        fun decode(mask:Int):Set<ShopAction> {
            require(valid(mask))
            return entries.filterTo(linkedSetOf()) { action->
                val bit=if(mask>=EXTENDED)1 shl action.ordinal else when(action){
                    Buy,Refresh->MirrorPicks.BUY
                    Fuse->MirrorPicks.FUSE
                    Enhance->MirrorPicks.ENHANCE
                    Heal,Sell,Exchange->MirrorPicks.OTHER
                }
                mask and bit!=0
            }
        }
        fun encode(actions:Set<ShopAction>):Int {
            if((Buy in actions)==(Refresh in actions)&&(Heal in actions)==(Sell in actions)&&
                (Sell in actions)==(Exchange in actions)) {
                return (if(Buy in actions)MirrorPicks.BUY else 0) or
                    (if(Fuse in actions)MirrorPicks.FUSE else 0) or
                    (if(Enhance in actions)MirrorPicks.ENHANCE else 0) or
                    (if(Heal in actions)MirrorPicks.OTHER else 0)
            }
            return actions.fold(EXTENDED){mask,a->mask or (1 shl a.ordinal)}
        }
    }
}

internal data class FloorShopPreview(val source:String,val summary:String,val allowed:Set<ShopAction>)

internal fun MirrorPicks.preview(strategy:MirrorStrategy,floor:Int,teamSkip:Boolean):FloorShopPreview {
    val source=when {
        teamSkip->"队伍跳过"
        floor !in shops->"跟随"
        mask(floor)==0->"跳过"
        else->"自定义"
    }
    val effective=restrict(strategy,floor-1,teamSkip)
    val summary=when {
        teamSkip||mask(floor)==0->"跳过商店"
        else->ShopAction.entries.filter{it.enabled(effective)}.joinToString(" · "){it.title}.ifEmpty{"暂无可执行操作"}
    }
    return FloorShopPreview(source,summary,ShopAction.decode(mask(floor)))
}
