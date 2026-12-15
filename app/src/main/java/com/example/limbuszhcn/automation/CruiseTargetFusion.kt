package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

internal object CruiseTargetFusion {
    data class Choice(val goal:CruiseFusionGoal,val items:List<JSONObject>,val fixed:Boolean)
    private fun rows(a:JSONArray?)=(0 until (a?.length()?:0)).mapNotNull{a!!.optJSONObject(it)}
    private fun ids(a:JSONArray?)=(0 until (a?.length()?:0)).map{a!!.optInt(it)}
    private fun ledger(s:JSONObject):JSONObject {
        val scope="${s.optInt("planStep")}:${s.optInt("completedInStep")}:${s.optString("planRunId")}"
        val old=s.optJSONObject("targetFusion")
        return old?.takeIf{it.optString("scope")==scope}?:JSONObject().put("scope",scope).also{s.put("targetFusion",it)}
    }
    fun credited(s:JSONObject,tx:JSONObject,shop:JSONObject?) {
        if(!tx.has("fusionGoal"))return
        val goal=tx.getInt("fusionGoal");val progress=ledger(s)
        progress.put("attempts_$goal",progress.optInt("attempts_$goal")+1)
        if(rows(shop?.optJSONArray("inventory")).any{it.optInt("gift")==goal})progress.put("done_$goal",true)
    }
    fun nextGoal(s:JSONObject,items:List<JSONObject>,strategy:MirrorStrategy,excluded:Set<Int> = emptySet()):CruiseFusionGoal? {
        val p=ledger(s)
        strategy.fusionGoals.forEach{goal->if(items.any{it.optInt("gift")==goal.gift&&!it.optBoolean("empty")})p.put("done_${goal.gift}",true)}
        return strategy.fusionGoals.firstOrNull{!p.optBoolean("done_${it.gift}")&&p.optInt("attempts_${it.gift}")<it.attempts&&it.gift !in excluded}
    }
    fun keyword(goal:CruiseFusionGoal)=if(goal.keyword=="None")"Random" else goal.keyword
    fun choose(s:JSONObject,panel:JSONObject,items:List<JSONObject>,strategy:MirrorStrategy,only:CruiseFusionGoal?=null):Choice? {
        val p=ledger(s)
        strategy.fusionGoals.forEach{goal->if(items.any{it.optInt("gift")==goal.gift&&!it.optBoolean("empty")})p.put("done_${goal.gift}",true)}
        for(goal in strategy.fusionGoals) {
            if(only!=null&&goal!=only)continue
            if(p.optBoolean("done_${goal.gift}")||p.optInt("attempts_${goal.gift}")>=goal.attempts)continue
            val chosen=materials(panel,items,strategy,goal)
            if(chosen!=null)return chosen
        }
        return null
    }
    internal fun materials(panel:JSONObject,items:List<JSONObject>,strategy:MirrorStrategy,goal:CruiseFusionGoal):Choice? {
        val max=panel.optInt("maximum")
        if(max !in 2..5||items.size>300)return null
        val eligible=items.filter{it.optBoolean("owned")&&it.optBoolean("allowed")&&!it.optBoolean("empty")&&
            it.optInt("gift")>0&&it.has("noCombine")&&!it.getBoolean("noCombine")&&
            it.has("constraint")&&!it.getBoolean("constraint")&&it.has("hardship")&&!it.getBoolean("hardship")&&
            it.optInt("gift") !in strategy.protectedGifts&&it.has("upgrade")&&(!strategy.protectUpgraded||it.optInt("upgrade")==0)}
        val recipes=rows(panel.optJSONArray("recipes"))
        for(recipe in recipes.filter{it.optInt("result")==goal.gift}) {
            val needed=ids(recipe.optJSONArray("ingredients"));if(needed.size !in 2..max)continue
            val candidates=eligible.toMutableList();val chosen=mutableListOf<JSONObject>()
            for(id in needed){val at=candidates.indexOfFirst{it.optInt("gift")==id};if(at<0)break;chosen+=candidates.removeAt(at)}
            if(chosen.size==needed.size)return Choice(goal,chosen,true)
        }
        // Fixed-only gifts are never treated as random pool targets when ingredients are missing.
        if(recipes.any{it.optInt("result")==goal.gift}||goal.gift !in ids(panel.optJSONArray("poolIds")))return null
        val scores=rows(panel.optJSONArray("fusionScores")).associate{it.optInt("tier") to it.optInt("points",-1)}
        val ranges=rows(panel.optJSONArray("fusionTiers")).filter{it.optInt("tier")==goal.tier&&it.has("min")&&it.has("max")}
        if(scores.isEmpty()||ranges.isEmpty())return null
        val reserves=recipes.filter{r->strategy.fusionGoals.any{it.gift==r.optInt("result")}}
            .flatMap{ids(it.optJSONArray("ingredients"))}.toSet()+strategy.fusionGoals.map{it.gift}+strategy.preferredGifts
        // No more than three ingredients are needed by the current scoring table. Search tier
        // combinations, not O(n^3) inventory permutations, and let the live preview confirm it.
        val groups=eligible.filter{it.optInt("gift") !in reserves&&it.optInt("tier") in scores&&scores.getValue(it.optInt("tier"))>0}
            .groupBy{it.optInt("tier")}.mapValues{(_,v)->v.sortedBy{it.optInt("gift")}}
        var best:List<JSONObject>?=null;var bestScore=Int.MAX_VALUE;var bestPriority=Int.MAX_VALUE
        fun search(tiers:List<Int>,start:Int,count:Int) {
            if(tiers.size==count) {
                val score=tiers.sumOf{scores.getValue(it)}
                val priority=strategy.guide?.ingredients(tiers)?:0
                if(priority>bestPriority||priority==bestPriority&&score>=bestScore||ranges.none{score in it.optInt("min")..it.optInt("max")})return
                val taken=mutableListOf<JSONObject>()
                tiers.groupingBy{it}.eachCount().forEach{(tier,n)->val g=groups[tier].orEmpty();if(g.size<n)return;taken+=g.take(n)}
                val chosenIds=taken.map{it.optInt("gift")}.sorted()
                if(recipes.any{ids(it.optJSONArray("ingredients")).sorted()==chosenIds})return
                best=taken;bestScore=score;bestPriority=priority;return
            }
            for(tier in groups.keys.sorted().filter{it>=start})search(tiers+tier,tier,count)
        }
        for(count in 2..minOf(3,max))search(emptyList(),1,count)
        return best?.let{Choice(goal,it,false)}
    }
    fun previewMatches(tx:JSONObject,panel:JSONObject):Boolean {
        if(!tx.has("fusionGoal"))return true
        if(tx.has("expectedResult"))return panel.optBoolean("fixedResult")&&panel.optInt("resultId")==tx.getInt("expectedResult")
        return panel.has("fixedResult")&&!panel.getBoolean("fixedResult")&&panel.optInt("resultTier")==tx.optInt("targetTier")&&
            panel.optString("resultKeyword")==tx.optString("targetKeyword")&&
            tx.getInt("fusionGoal") in ids(panel.optJSONArray("poolIds"))
    }
}
