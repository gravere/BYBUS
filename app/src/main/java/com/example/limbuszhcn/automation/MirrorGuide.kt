package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Guide-specific behavior applies only to the current mirror step, never to the saved team. */
internal enum class MirrorGuide(val title:String) {
    Rabbit("兔子洞"), Thrill("破裂快感");

    fun strategy(observation:Int=0):MirrorStrategy {
        require(observation>=0)
        val rabbit=this==Rabbit
        val targets=if(rabbit)listOf(9070,9126,9065,9131) else listOf(9060)
        val boost=if(rabbit)listOf(9145,9070,9065,9126,9131) else listOf(9047,9060)
        // The two observed gifts don't guarantee Gloom and Envy for the Knight.
        // Bottle / Keyring / Lighter fund repeat casts, not spare fusion material.
        val priority=if(rabbit)boost+listOf(9037,9833,9021) else boost
        val core=if(rabbit)priority+listOf(9068,9705) else boost
        return MirrorStrategy(
            guide=this, guideBattle=battle(), rabbitReserve=rabbit,
            // F1 buys fodder and upgrades the belt. F2-4 need the whole workbench
            // (including restocking). Keep a last chance for missing cores on F5.
            picks=if(rabbit)MirrorPicks(
                shops=mapOf(1 to (MirrorPicks.BUY or MirrorPicks.ENHANCE)),
                gifts=listOf(MirrorSystem.Pierce,MirrorSystem.Poise,MirrorSystem.Sinking),
                common=listOf(1108,1316,1315,1321,1102,1009,1007))
            else MirrorPicks(gifts=listOf(MirrorSystem.Rupture),
                common=listOf(1004,1102,1206,1306,1309,1312,1321)),
            system=if(rabbit) MirrorSystem.Pierce else MirrorSystem.Rupture,
            route=CruiseRoute.Events, preferShop=true, buy=true, reserve=0,
            spendLimit=10000, maxPurchases=if(rabbit)6 else 3,
            maxFusions=if(rabbit)12 else 3, fusion=FusionPolicy.Off,
            protectedGifts=core.toSet(), preferredGifts=core.toSet(), purchasePriority=priority,
            fusionGoals=targets.map{gift->
                CruiseFusionGoal(gift,4,when(gift){
                    9070,9131->MirrorSystem.Poise
                    9126,9065->MirrorSystem.Sinking
                    else->MirrorSystem.Rupture
                }.keyword,4)
            },
            shop=CruiseShopOptions(enhance=true,maxEnhancements=boost.size*2,
                enhancements=boost.map{CruiseGiftEnhancement(it,2)}, onlySelectedEnhancements=true,
                heal=rabbit,sellSpare=rabbit,maxSales=6,
                refreshLimit=if(rabbit)3 else 1,freeRefreshOnly=!rabbit),
            startBuffs=if(rabbit)listOf(100,102) else listOf(100,103,109),
            // Convert the team's remaining free allowance. Never buy more points.
            convertRemainingPoints=rabbit, spendStartStarlight=false,
            skipGiftObservation=!rabbit||observation==0, observedGifts=if(rabbit&&observation>0)listOf(9068,9705) else emptyList(),
            observationBudget=if(rabbit)observation else 0, themeRefreshLimit=if(rabbit)3 else 1,
            // MD8. Check the whole encounter pool, including hardAbBattlePool.
            // Leave the Knight for the next floor, avoid the Spiral and long reserve waves.
            floorThemes=if(rabbit)mapOf(
                "normal:1" to listOf(1003,1001,1006),
                "normal:2" to listOf(1101,1004,1003),
                "normal:3" to listOf(1306,1309,1312),
                "normal:4" to listOf(1119,1017,1313),
                "hard:5" to listOf(1109,1112,1111))
                else mapOf("normal:1" to listOf(1001,1003,1006,1009),"normal:2" to listOf(1101)))
    }

    fun battle()=when(this){
        Rabbit -> CruiseBattleOptions(accelerateEgo=true,egoRules=listOf(
            CruiseEgoRule(10212,20211,toTurn=9,maxUses=3,mode=CruiseEgoMode.StableOverclock,soloUnstable=true,
                ignoreSanityThreshold=true,shortage=CruiseEgoShortage.SafeAwakening)))
        Thrill -> CruiseBattleOptions(smart=SmartPolicy(enabled=true,rules=emptyList(),guardTurns=-1,guardGift=9060))
    }

    fun task(observation:Int,observePacks:Boolean=false):CruisePlanSettings= CruisePlanSettings(mirror=true,hard=false,
        hardFromFloor=if(this==Rabbit)5 else 0,endFloor=if(this==Rabbit)5 else 3,
        strategy=strategy(observation).let { plan->
            if(this==Rabbit&&observePacks)plan.copy(picks=plan.picks.copy(
                packBudget=PACK_TOTAL,packPerFloor=PACK_PER_FLOOR)) else plan
        },saveRewards=true,mirrorRuns=1,weeklyBonus=0)

    fun warning(members:List<FormationMember>):String? {
        if(members.isEmpty())return "请同步队伍后核对出战人格"
        if(this==Rabbit){
            val actor=members.singleOrNull{it.identity==10212} ?: return "本队缺少兔浮，请选用包含兔浮的队伍"
            if(20211 !in actor.egos)return "请先为兔浮装备空洞"
            if(actor.egos.drop(1).any{it!=0&&it!=20211})return "除初始 E.G.O 外请只装备空洞，避免随机侵蚀选中其他技能"
        }
        return null
    }

    fun line(order:List<Int>,visible:List<Int>,limit:Int):List<Int> {
        val ready=visible.distinct()
        if(this==Rabbit)return listOf(10212).filter{it in ready}.take(limit)
        // Put base identities with non-counter guards first. Keep the user's relative
        // order within a group and do not silently replace identities in their deck.
        return (order+ready).distinct().filter{it in ready}.sortedBy {
            when(it){10701,10901,11001->2;else->if(it%100==1)0 else 1}
        }.take(limit)
    }

    fun deployment(order:List<Int>,visible:List<Int>,limit:Int,formation:JSONObject,reserve:Boolean):List<Int> {
        val normal=line(order,visible,limit)
        if(this!=Rabbit||!reserve||normal.isEmpty())return normal
        val stage=formation.optInt("stage",-1)
        val chain=(formation.opt("eliteBattle")==true&&!RabbitThemes.singleFrontElite(stage))||
            (formation.opt("ordinaryNode")==true&&RabbitThemes.ordinaryChain(stage))
        if(!chain||
            formation.opt("hasBoss")!=false||formation.optInt("activeMaximum") !in 2 until limit||
            limit !in 3..12||formation.opt("battle")!=true||formation.opt("mirrorFormation")!=true||
            formation.opt("showDeck")!=false)return normal
        return (normal+order+visible).distinct().filter{it in visible}.take(limit)
    }

    fun wantsTier(tier:Int)=if(this==Thrill)tier in 2..3 else tier==3
    fun ingredients(tiers:List<Int>):Int {
        val sorted=tiers.sortedDescending()
        return when(sorted){
            listOf(3,3,2)->0
            if(this==Rabbit)listOf(4,3,1) else listOf(4,2,2)->1
            else->2
        }
    }
    companion object {
        const val PACK_PER_FLOOR=20
        const val PACK_TOTAL=5*PACK_PER_FLOOR
        fun active(s:JSONObject)=entries.firstOrNull{it.name==s.optString("mirrorGuide")}
        fun update(s:JSONObject,now:Long) {
            val index=s.optInt("planStep")
            val step=s.optJSONObject("plan")?.optJSONArray("steps")?.optJSONObject(index)
            if(s.optInt("guideStep",-1)==index && s.has("mirrorGuide"))return
            val raw=step?.takeIf{it.optString("job")=="Mirror"}?.optJSONObject("options")?.optJSONObject("strategy")
            if(!s.has("mirrorGuide")&&raw?.has("guide")!=true)return
            if(s.has("pending")||s.has("egoIntent")||s.has(CruiseBattleReceipt.KEY))return
            SmartBattle.finished(s)
            s.remove("helmBase");s.remove("helmFloor");s.remove("floorReadAt");s.remove("smartNext")
            if(s.has("mirrorGuide")){
                s.put("battleOptions",s.remove("beforeGuideBattle"))
                s.put("teamSnapshot",s.remove("beforeGuideTeam"))
                if(s.has("beforeGuidePolicy"))s.put("policy",s.remove("beforeGuidePolicy"))
                s.remove("guideStep");s.remove("mirrorGuide")
            }
            if(raw?.has("guide")!=true)return
            val strategy=MirrorStrategy.parse(raw)
            val guide=strategy.guide?:return
            val team=s.optJSONObject("teamSnapshot")?:JSONObject()
            val local=JSONObject(team.toString()).put("opening_items",false)
                .put("reward_cards",true).put("reward_cards_select",3)
            // The team’s explicit per-floor shop skips also apply in guided runs.
            s.put("beforeGuideBattle",s.optJSONObject("battleOptions")?:JSONObject())
                .put("beforeGuidePolicy",s.optString("policy","winrate")).put("policy","winrate")
                .put("beforeGuideTeam",team).put("teamSnapshot",local)
                .put("mirrorGuide",guide.name).put("guideStep",index)
                .put("battleOptions",(strategy.guideBattle?:guide.battle()).freeze().json())
                .put("guideStartedAt",now)
        }
    }
}
