package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Only the game-owned preview can authorize a configured, bounded opening cost. */
internal object CruiseStartBuffs {
    val names=linkedMapOf(100 to "起始之星",101 to "层积星云",102 to "星际旅行",103 to "倾落的流星雨",
        104 to "双星商店",105 to "卫星商店",106 to "星云的宠爱",107 to "星芒的引导",108 to "偶然的彗星",109 to "全面的可能性")
    fun present(f:CruiseFrame)=CruisePlanRunner.data(f,"MirrorDungeonStartBuffCardUIPanel").isNotEmpty()
    fun next(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy,now:Long):CruiseBattle.Action? {
        val panel=CruisePlanRunner.data(f,"MirrorDungeonStartBuffCardUIPanel").singleOrNull()
            ?:return CruisePlanRunner.waitOrPause(s,now,"等待开局恩惠就绪")
        // Leave manual selections and the game's spending confirmation untouched.
        // Once the user finishes this panel, the normal mirror flow can resume.
        if(strategy.manualStartBuffs)return CruisePlanRunner.stop(s,"请手动完成开局恩惠，再继续巡航")
        s.put("startBuffObservation",JSONObject().put("pid",f.pid).put("generation",f.generation).apply {
            listOf("instance","points","spent","charged","starlightCost","purchasable","quotePoints","quoteSpent","quoteStarlightCost","convertRemainingPoints","convertToggle")
                .forEach{if(panel.has(it))put(it,panel.get(it))}
        })
        val budget=strategy.startStarlightBudget
        val advanced=strategy.startBuffLevels.isNotEmpty()||budget>0
        val submitted=s.optJSONObject("startBuffConfirm")
        val confirm=CruisePlanRunner.button(f,panel,"purchaseConfirm")
        // The game clears its quote before the outgoing panel finishes animating.
        // A sent confirmation is not permission to choose or submit those cards again.
        if(submitted!=null&&(submitted.optString("phase")=="sent"||confirm==null))
            return CruisePlanRunner.waitOrPause(s,now,"等待开局恩惠确认")
        if(panel.optBoolean("chargeModalVisible"))
            return CruisePlanRunner.stop(s,"请在游戏内检查并处理星芒补差提示，再继续巡航")
        val charged=panel.optBoolean("charged")
        if(charged&&budget==0) {
            if(confirm!=null)return CruisePlanRunner.stop(s,"开局恩惠需要额外星芒，请先取消确认")
            val toggle=CruisePlanRunner.button(f,panel,"chargeToggle")
                ?:return CruisePlanRunner.stop(s,"开局恩惠需要额外星芒，未确认")
            return CruisePlanRunner.send(s,f,toggle,"关闭额外星芒消耗",now)
        }
        val required=listOf("points","spent","charged","starlightCost")
        if(required.any{!panel.has(it)})
            return CruisePlanRunner.waitOrPause(s,now,"等待开局恩惠点数")
        val points=panel.optInt("points",-1);val spent=panel.optInt("spent",-1)
        if(points !in 0..10000||spent !in 0..(if(advanced)100000 else points))
            return CruisePlanRunner.waitOrPause(s,now,"等待开局恩惠点数")
        // The game's quote reports spent - free points, which is negative while
        // free points remain. Only positive values request extra starlight.
        val displayedCost=panel.optInt("starlightCost",Int.MIN_VALUE)
        if(displayedCost !in -points..100000||displayedCost>0&&!charged&&budget==0)
            return CruisePlanRunner.stop(s,"开局恩惠报价未就绪或需要额外星芒，未确认")
        val owned=panel.optInt("ownedStarlight",-1)
        fun allowCharge():CruiseBattle.Action? {
            if(budget<=0||owned<=0)return CruisePlanRunner.stop(s,"编队免费点不足，且没有可用的库存星芒补差额度")
            val toggle=CruisePlanRunner.button(f,panel,"chargeToggle")
                ?:return CruisePlanRunner.stop(s,"找不到游戏的星芒补差开关，未确认")
            return CruisePlanRunner.send(s,f,toggle,"开启星芒补差预览",now,"plan_start_buffs_charge")
        }
        val cards=CruisePlanRunner.data(f,"MirrorDungeonStartBuffCardUI")
        if(cards.isEmpty()||cards.size>30||cards.any{!it.has("selected")||it.optInt("instance")==0}||
            cards.map{it.optInt("instance")}.distinct().size!=cards.size)
            return CruisePlanRunner.waitOrPause(s,now,"等待开局恩惠选项")
        val byKey=cards.groupBy{it.optString("key")}
        val wantedCards=strategy.startBuffs.map { id ->
            byKey["mirror_dungeon_5_buffs_title_$id"]?.singleOrNull()
                ?:return CruisePlanRunner.stop(s,"当前恩惠目录已变化，请调整开局选择")
        }
        val evidence=s.getJSONObject("startBuffObservation")
        evidence.put("configuredCount",wantedCards.size).put("selectedCount",cards.count{it.optBoolean("selected")})
        val costs=wantedCards.map{it.optInt("cost",-1)}
        if(costs.any{it<0}) {
            evidence.put("decision","awaitingCost")
            return CruisePlanRunner.waitOrPause(s,now,"等待已配置恩惠的点数")
        }
        val total=costs.sumOf(Int::toLong)
        evidence.put("configuredCost",total)
        // Configured cards are an exact request, not a list to silently truncate.
        // Legacy profiles keep the exact-selection free-points guard.
        if(!advanced&&total>points) {
            evidence.put("decision","insufficientFreePoints")
            return CruisePlanRunner.stop(s,
                "配置的 ${wantedCards.size} 项开局恩惠需 $total 点，编队仅有 $points 点，还差 ${total-points} 点。请调整编队或手动选择。")
        }
        val wanted=wantedCards.mapTo(HashSet()){it.getInt("instance")}
        val signature=cards.joinToString{ "${it.optInt("instance")}:${it.optBoolean("selected")}:${it.optInt("cost",-1)}" }
        if(s.optString("startBuffSelection")!=signature){s.put("startBuffSelection",signature);s.remove("planNavigation")}
        val change=cards.firstOrNull{it.getBoolean("selected")&&it.optInt("instance") !in wanted}
            ?:wantedCards.firstOrNull{!it.getBoolean("selected")}
        if(change!=null) {
            evidence.put("decision","adjustingSelection")
            if(confirm!=null)return CruisePlanRunner.stop(s,"开局恩惠选择发生变化，请先取消确认")
            val select=CruisePlanRunner.button(f,change,"select")
            if(select==null&&advanced&&!charged&&budget>0&&!change.optBoolean("selected"))return allowCharge()
            return CruisePlanRunner.send(s,f,select,"选择开局恩惠",now)
        }
        val levels=if(advanced)strategy.startBuffs.zip(wantedCards).map { (id,card)->
            Triple(id,card,strategy.startBuffLevels[id]?:1)
        } else emptyList()
        for((id,card,target) in levels) {
            val current=card.optInt("level",-1)
            if(current !in 1..3)
                return CruisePlanRunner.waitOrPause(s,now,"等待读取开局恩惠等级")
            if(current==target)continue
            if(confirm!=null)return CruisePlanRunner.stop(s,"开局恩惠等级变化，请先取消确认")
            val upgrade=CruisePlanRunner.button(f,card,"level$target")
            if(upgrade==null&&target>current&&!charged&&budget>0&&card.optInt("level$target")!=0)return allowCharge()
            if(upgrade==null)return CruisePlanRunner.stop(s,"无法安全选择 " + names.getValue(id) + " 的目标等级，未确认")
            evidence.put("decision","adjustingLevel")
            return CruisePlanRunner.send(s,f,upgrade,"调整开局恩惠等级",now)
        }
        val expectedExtra=maxOf(0L,total-points)
        if(expectedExtra>0&&!charged&&confirm==null&&expectedExtra<=budget&&expectedExtra<=owned)
            return allowCharge()
        if(expectedExtra>budget||expectedExtra>0&&(!charged||owned<expectedExtra)) {
            evidence.put("decision","starlightLimit")
            return CruisePlanRunner.stop(s,"开局恩惠所需的额外星芒超出授权额度或可用库存，未确认")
        }
        if(spent.toLong()!=total||!panel.optBoolean("purchasable")) {
            evidence.put("decision","awaitingGameQuote")
            return CruisePlanRunner.waitOrPause(s,now,"核对开局恩惠点数")
        }
        if(advanced&&maxOf(0,displayedCost).toLong()!=expectedExtra)
            return CruisePlanRunner.waitOrPause(s,now,"核对实际星芒补差报价")
        val selection=if(advanced)levels.joinToString(","){(id,_,level)->"$id:$level"} else ""
        evidence.put("decision","exactSelection").put("expectedExtra",expectedExtra).put("budget",budget)
        if(confirm!=null) {
            if(!panel.has("convertRemainingPoints"))return CruisePlanRunner.waitOrPause(s,now,"核对星光兑换设置")
            if(panel.getBoolean("convertRemainingPoints")!=strategy.convertRemainingPoints)
                return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,panel,"convertToggle"),
                    if(strategy.convertRemainingPoints)"开启星光兑换经费" else "关闭星光兑换经费",now,"plan_start_buffs_toggle")
            if(listOf("quoteStarlightCost","quotePoints","quoteSpent").any{!panel.has(it)})
                return CruisePlanRunner.waitOrPause(s,now,"等待开局恩惠确认信息")
            val quote=panel.getInt("quoteStarlightCost")
            if(quote !in -points..100000||maxOf(0,quote).toLong()!=expectedExtra||
                panel.optInt("quotePoints",-1)!=points||panel.optInt("quoteSpent",-1)!=spent||
                expectedExtra>0&&submitted==null||
                submitted!=null&&(submitted.optInt("points",-1)!=points||submitted.optInt("spent",-1)!=spent||
                    advanced&&(submitted.optInt("pid")!=f.pid||submitted.optLong("extra",0)!=expectedExtra||
                        submitted.optString("selection")!=selection)))
                return CruisePlanRunner.stop(s,"开局恩惠确认信息变化，未继续")
            return CruisePlanRunner.send(s,f,confirm,"确认开局恩惠",now,"plan_start_buffs_confirm")?.also {
                s.put("startBuffConfirm",JSONObject().put("phase","sent").put("pid",f.pid)
                    .put("at",now).put("points",points).put("spent",spent)
                    .put("extra",expectedExtra).put("selection",selection)
                    .put("convertRemainingPoints",strategy.convertRemainingPoints).apply {
                        if(expectedExtra>0&&CruiseStarlight.fresh(f))
                            CruiseStarlight.balance(f.raw.optJSONObject("inventory"))?.takeIf{it==owned}
                                ?.let{put("starBefore",it)}
                    })
            }
        }
        return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,panel,"confirm"),"完成开局恩惠选择",now,"plan_start_buffs_review")?.also {
            s.put("startBuffConfirm",JSONObject().put("phase","review").put("pid",f.pid)
                .put("at",now).put("points",points).put("spent",spent)
                .put("extra",expectedExtra).put("selection",selection))
        }
    }
}
