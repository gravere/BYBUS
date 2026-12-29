package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

internal object CruiseTargetFusion {
    data class Choice(val goal:CruiseFusionGoal,val items:List<JSONObject>,val fixed:Boolean,val resultTier:Int=goal.tier)
    private fun rows(a:JSONArray?)=(0 until (a?.length()?:0)).mapNotNull{a!!.optJSONObject(it)}
    private fun ids(a:JSONArray?)=(0 until (a?.length()?:0)).map{a!!.optInt(it)}
    private fun ledger(s:JSONObject):JSONObject {
        val scope="${s.optInt("planStep")}:${s.optInt("completedInStep")}:${s.optString("planRunId")}"
        val old=s.optJSONObject("targetFusion")
        return old?.takeIf{it.optString("scope")==scope}?:JSONObject().put("scope",scope).also{s.put("targetFusion",it)}
    }
    fun reserveAttempt(s:JSONObject,tx:JSONObject):Int? {
        val goal=tx.optInt("fusionGoal")
        if(goal<=0||tx.optBoolean("preparingMaterial"))return null
        val progress=ledger(s)
        progress.put("attempts_$goal",progress.optInt("attempts_$goal")+1)
        return goal
    }
    fun credited(s:JSONObject,tx:JSONObject,shop:JSONObject?) {
        val goal=reserveAttempt(s,tx)?:return
        if(rows(shop?.optJSONArray("inventory")).any{it.optInt("gift")==goal})ledger(s).put("done_$goal",true)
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
            val remaining=strategy.maxFusions-(s.optJSONObject("shopProgress")?.optInt("fused")?:0)
            val chosen=materials(panel,items,strategy,goal,remaining)
            if(chosen!=null)return chosen
        }
        return null
    }
    // A different keyword can change the pool, but cannot raise the material
    // score. Count even disabled ingredients in the upper bound. Never shortcut
    // a fixed recipe or trust a partially populated / recycled list of slots.
    internal fun belowEveryGoal(panel:JSONObject,shop:JSONObject?,items:List<JSONObject>,strategy:MirrorStrategy):Boolean {
        if(strategy.guide!=MirrorGuide.Rabbit||strategy.fusionGoals.isEmpty()||
            shop?.opt("shopMode")!=true||panel.opt("selectedCount")!=0)return false
        val inventory=shop.optJSONArray("inventory")?:return false
        val maximum=panel.opt("maximum") as? Int?:return false
        if(maximum !in 2..5||inventory.length() !in 2..300||items.size !in 2..inventory.length())return false
        val targets=strategy.fusionGoals.map{it.gift}.toSet()
        val recipes=panel.optJSONArray("recipes")?:return false
        for(i in 0 until recipes.length()) {
            val result=recipes.optJSONObject(i)?.opt("result") as? Int?:return false
            if(result<=0||result in targets)return false
        }
        val scores=mutableMapOf<Int,Int>()
        val table=panel.optJSONArray("fusionScores")?:return false
        for(i in 0 until table.length()) {
            val row=table.optJSONObject(i)?:return false
            val tier=row.opt("tier") as? Int?:return false
            val points=row.opt("points") as? Int?:return false
            if(points<0||scores.put(tier,points)!=null)return false
        }
        val tiers=strategy.fusionGoals.map{it.tier}.toSet()
        val minimum=mutableMapOf<Int,Int>()
        val ranges=panel.optJSONArray("fusionTiers")?:return false
        for(i in 0 until ranges.length()) {
            val row=ranges.optJSONObject(i)?:return false
            val tier=row.opt("tier") as? Int?:return false
            if(tier !in tiers)continue
            val low=row.opt("min") as? Int?:return false
            val high=row.opt("max") as? Int?:return false
            if(low<=0||high<low||minimum.put(tier,low)!=null)return false
        }
        if(minimum.keys!=tiers)return false
        val visible=items.map {
            if(it.opt("empty")!=false||it.opt("selected")!=false)return false
            Triple(it.opt("gift"),it.opt("tier"),it.opt("upgrade"))
        }.groupingBy{it}.eachCount().toMutableMap()
        val points=mutableListOf<Int>()
        for(i in 0 until inventory.length()) {
            val row=inventory.optJSONObject(i)?:return false
            val id=row.opt("gift") as? Int?:return false
            val tier=row.opt("tier") as? Int?:return false
            val grade=row.opt("upgrade") as? Int?:return false
            if(row.opt("slot")!=i||id<=0||grade !in 0..10)return false
            val key=Triple(id,tier,grade)
            // GetEgoGifts also includes zero-tier hardships/constraints. MD8
            // omits them from the combine slots. Match every other copy, even
            // when protected, and reject unknown or stale inventory rows.
            val n=visible[key]?:0
            if(n>0)visible[key]=n-1
            if(tier==0&&(row.opt("hardship")==true||row.opt("constraint")==true))continue
            if(n==0)return false
            if(id !in strategy.protectedGifts&&(!strategy.protectUpgraded||grade==0))
                points+=scores[tier]?:return false
        }
        if(visible.values.any{it!=0})return false
        // The best single batch is not an upper bound when promotions are
        // possible. A complete live score table must reach the planner.
        if(points.size>maximum&&ranges.length()>1&&points.sumOf{it.toLong()}>=minimum.values.min())return false
        return points.sortedDescending().take(maximum).sumOf{it.toLong()}<minimum.values.min()
    }

    internal fun materials(panel:JSONObject,items:List<JSONObject>,strategy:MirrorStrategy,goal:CruiseFusionGoal,remaining:Int=strategy.maxFusions):Choice? {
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
        if(strategy.guide==MirrorGuide.Rabbit&&goal.tier==4){
            val table=rows(panel.optJSONArray("fusionTiers"))
            if(table.any{!it.has("tier")||!it.has("min")||!it.has("max")}||
                table.map{it.optInt("tier")}.distinct().size!=table.size||
                scores.size!=panel.optJSONArray("fusionScores")?.length())return null
            val bounds=table.associate{it.getInt("tier") to it.getInt("min")..it.getInt("max")}
            val fixed=recipes.map{ids(it.optJSONArray("ingredients")).sorted()}.toSet()
            val plan=RabbitMaterials.plan(groups,scores,bounds,max,fixed,remaining,strategy.fusionTriplesOnly)?:return null
            return Choice(goal,plan.slots,false,plan.tier)
        }
        var best:List<JSONObject>?=null;var bestScore=Int.MAX_VALUE;var bestPriority=Int.MAX_VALUE
        fun search(tiers:List<Int>,start:Int,count:Int) {
            if(tiers.size==count) {
                val score=tiers.sumOf{scores.getValue(it)}
                if(strategy.fusionTriplesOnly && tiers.size!=3)return
                val priority=(if(tiers.size==3 && tiers.first()<=2)0 else 10)+(strategy.guide?.ingredients(tiers)?:0)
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
        val chosen=best?:return null
        // A 4+3 target roll can use a tier-I filler if the live table still
        // predicts the requested tier. Prefer it without changing fixed recipes
        // or any other pair, consuming protected gifts, or crossing a tier band.
        if(max>=3&&chosen.map{it.optInt("tier")}.sorted()==listOf(3,4)&&scores[1]!=null&&
            ranges.any{bestScore.toLong()+scores.getValue(1) in it.optInt("min").toLong()..it.optInt("max").toLong()}) {
            val filler=groups[1].orEmpty().firstOrNull{candidate->
                val proposed=(chosen+candidate).map{it.optInt("gift")}.sorted()
                recipes.none{ids(it.optJSONArray("ingredients")).sorted()==proposed}
            }
            if(filler!=null)return Choice(goal,chosen+filler,false)
        }
        return Choice(goal,chosen,false)
    }
    fun previewMatches(tx:JSONObject,panel:JSONObject):Boolean {
        if(!tx.has("fusionGoal"))return true
        if(tx.has("expectedResult"))return panel.optBoolean("fixedResult")&&panel.optInt("resultId")==tx.getInt("expectedResult")
        return panel.has("fixedResult")&&!panel.getBoolean("fixedResult")&&panel.optInt("resultTier")==tx.optInt("targetTier")&&
            panel.optString("resultKeyword")==tx.optString("targetKeyword")&&
            tx.getInt("fusionGoal") in ids(panel.optJSONArray("poolIds"))
    }
}
