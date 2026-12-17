package com.example.limbuszhcn.automation

import org.json.JSONObject

internal object CruiseTeamChoices {
    fun skipShop(team:JSONObject,floor:Int):Boolean {
        if(floor !in 0..14)return false
        val value=team.optJSONArray("ignore_shop")?.opt(floor)
        return value==true || value is Number && value.toInt()==1
    }
    fun skippedShops(team:JSONObject)=(1..15).filterTo(mutableSetOf()){skipShop(team,it-1)}
    private val rewards=listOf(
        listOf("STARLIGHT_MIN_MAX","EGOGIFT","COST","COST_EGOGIFT","EGOSTOCK"),
        listOf("STARLIGHT_MIN_MAX","COST","EGOGIFT","COST_EGOGIFT","EGOSTOCK"),
        listOf("COST","EGOGIFT","COST_EGOGIFT","EGOSTOCK","STARLIGHT_MIN_MAX"),
        listOf("EGOGIFT","COST","COST_EGOGIFT","EGOSTOCK","STARLIGHT_MIN_MAX"))
    fun rewardRank(kind:String,preference:Int):Int {
        require(preference in rewards.indices)
        val normalized=if(kind=="COST_EGOGIFT_START_CATEGORY")"COST_EGOGIFT" else kind
        return rewards[preference].indexOf(normalized).takeIf{it>=0}?:99
    }
    // A type-B card gives both funds and a chance of a starting-category
    // gift. Prefer it to cash alone while building the next batch, after
    // the first shop has had a chance to enhance the belt. A type-C gift
    // is guaranteed and stays first. Never reinterpret unknown reward IDs.
    fun guideRank(kind:String,preference:Int,guide:MirrorGuide?,floor:Int):Int {
        val base=rewardRank(kind,preference)
        if(guide!=MirrorGuide.Rabbit||preference!=3||floor !in 2..4)return base
        return when(kind) {
            "COST_EGOGIFT_START_CATEGORY","COST_EGOGIFT" -> 1
            "COST" -> 2
            else -> base
        }
    }
    // Keep an awakening fallback early. Before the Knight, budget two stable
    // casts at 3/6/3 each. The game checks the actual cost again on each turn.
    // Array order is fixed by MirrorSinStock, independent of the save's list order.
    private val earlyHollow=intArrayOf(5,10,5)
    private val knightHollow=intArrayOf(6,12,6)
    internal data class Supply(val index:Int,val kinds:Int,val gain:Int,val stock:List<Int>)

    fun hollowSupply(panel:JSONObject,guide:MirrorGuide?,floor:Int,preference:Int):Supply? {
        if(guide!=MirrorGuide.Rabbit||floor !in 1..4||preference!=3||panel.optInt("selectedCount",-1)!=0)return null
        val types=panel.optJSONArray("rewardTypes")?:return null
        val offers=panel.optJSONArray("leastStockOffers")?:return null
        val values=panel.optJSONArray("rewardStock")?:return null
        if(values.length()!=7||types.length() !in 1..12||types.length()!=offers.length())return null
        val stock=List(7){(values.opt(it) as? Int)?.takeIf{v->v in -9999..9999}?:return null}
        val reserve=if(floor>=3)knightHollow else earlyHollow
        val short=reserve.indices.filter{stock[it]<reserve[it]}
        val lowest=short.minOfOrNull{stock[it]}?:return null
        // Give every tie to an unrelated sin. Promote only a card that still
        // covers a needed color even in this worst case.
        val competitors=stock.indices.count{it !in short&&stock[it]<=lowest}
        return (0 until types.length()).mapNotNull { i ->
            if(types.optString(i)!="EGOSTOCK")return@mapNotNull null
            val offer=offers.optJSONObject(i)?:return@mapNotNull null
            val kinds=offer.opt("kinds") as? Int?:return@mapNotNull null
            val gain=offer.opt("gain") as? Int?:return@mapNotNull null
            if(kinds !in 1..7||gain !in 1..999||kinds<=competitors)return@mapNotNull null
            Supply(i,kinds,gain,stock)
        }.maxByOrNull{minOf(short.size,it.kinds-competitors)*it.gain}
    }
    val openingOrders=listOf(listOf(0,1,2),listOf(0,2,1),listOf(1,0,2),listOf(1,2,0),listOf(2,0,1),listOf(2,1,0))
    fun openingCandidates(team:JSONObject,items:List<JSONObject>):List<JSONObject> {
        if(!team.optBoolean("opening_items"))return items
        val priority=openingOrders.getOrNull(team.optInt("opening_items_select"))?:error("开局饰品顺序无效")
        return items.sortedBy{priority.indexOf(it.optInt("index",-1)).takeIf{it>=0}?:99}
    }
    fun opening(s:JSONObject,f:CruiseFrame,panel:JSONObject,strategy:MirrorStrategy,now:Long):CruiseBattle.Action? {
        // This is the category-based opening, not SelectEgoGiftPanel.
        // Do not select the next card through a foreground keyword explanation.
        CruiseMirrorScenes.startingGiftKeywordClose(f)?.let {
            return CruisePlanRunner.send(s,f,it,"关闭开局饰品关键词说明",now,"plan_notice")
                ?.also{s.remove("openingCategoryScroll")}
        }
        if(!CruiseStarlight.beforeRound(s,f,strategy,now))return null
        if(strategy.skipGiftObservation||strategy.observedGifts.isNotEmpty()) {
            if(!panel.has("observationEnabled"))return CruisePlanRunner.waitOrPause(s,now,"等待饰品观测开关")
            val enabled=!strategy.skipGiftObservation
            if(panel.getBoolean("observationEnabled")!=enabled)return CruisePlanRunner.send(s,f,
                CruisePlanRunner.button(f,panel,"observationToggle"),if(enabled)"启用指定饰品观测" else "关闭饰品观测",now)
        }
        val team=s.optJSONObject("teamSnapshot")?:JSONObject()
        val wanted=strategy.picks.firstCategory(panel)?:if(team.optBoolean("opening_items"))MirrorSystem.entries.firstOrNull{it.aalc==team.optInt("opening_items_system")}
            else strategy.system
        val keyword=wanted?.keyword?.takeIf{it.isNotEmpty()}
        if(keyword!=null && panel.optString("keyword")!=keyword) {
            return CruiseOpeningCategory.select(s,f,panel,keyword,wanted.title,now)
        }
        s.remove("openingCategoryScroll")
        if(!panel.has("keyword"))return CruisePlanRunner.stop(s,"请先选择开局饰品体系")
        val items=panel.optJSONArray("gifts")?.let{a->(0 until a.length()).mapNotNull(a::optJSONObject)}.orEmpty()
        val modelMaximum=panel.optInt("maximum",-1)
        val displayMaximum=panel.optInt("displayMaximum",-1).takeIf{it in 1..12}
        val maximum=if(modelMaximum in 1..12)minOf(modelMaximum,displayMaximum?:modelMaximum) else displayMaximum?:-1
        if(maximum !in 1..12 || items.size<maximum || items.any{!it.has("selected")})return CruisePlanRunner.waitOrPause(s,now,"等待开局饰品就绪")
        if(panel.has("selectedCount")&&panel.optInt("selectedCount",-1)!=items.count{it.optBoolean("selected")})
            return CruisePlanRunner.waitOrPause(s,now,"等待开局饰品选择同步")
        if(!team.optBoolean("opening_items")&&strategy.preferredGifts.isNotEmpty()&&items.any{it.optInt("gift",-1)<=0})
            return CruisePlanRunner.waitOrPause(s,now,"等待开局饰品编号核对")
        val candidates=openingCandidates(team,items)
        val ordered=if(team.optBoolean("opening_items"))candidates else
            candidates.sortedByDescending{it.optInt("gift") in strategy.preferredGifts}
        val wantedItems=ordered.take(maximum).map{it.optInt("index")}.toSet()
        val signature="${panel.optInt("instance")}:${panel.optString("keyword")}:$maximum:$wantedItems:"+
            items.joinToString{"${it.optInt("index")}:${it.optBoolean("selected")}"}
        if(s.optString("openingSelection")!=signature){s.put("openingSelection",signature);s.remove("planNavigation")}
        val change=items.firstOrNull{it.optBoolean("selected")&&it.optInt("index") !in wantedItems}
            ?:ordered.firstOrNull{!it.optBoolean("selected")&&it.optInt("index") in wantedItems}
        // _descObject is the inline text on each gift row, not a modal. Its presence
        // must never block selection. Actual EgoGiftPopup overlays are closed by
        // CruiseMirrorScenes before this reconciler is called; inputs still raycast.
        s.put("openingCheck",JSONObject().put("maximum",maximum).put("modelMaximum",modelMaximum)
            .put("selected",items.count{it.optBoolean("selected")}).put("wanted",wantedItems.size)
            .put("action",if(change!=null)"select" else "confirm"))
        if(change!=null)return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,change,"select"),"选择开局饰品",now)
        return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,panel,"confirm"),"确认开局饰品",now)
    }
}
