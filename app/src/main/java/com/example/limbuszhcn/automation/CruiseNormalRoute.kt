package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Ranks complete, visible routes; a partial/ambiguous graph never changes a click. */
internal object CruiseNormalRoute {
    private data class Score(val shop:Int=0,val battles:Int=0,val preferred:Int=0,val risk:Int=0,val rooms:Int=0,val skippedShops:Int=0,val chainRisks:Int=0)
    private val events=setOf("EVENT","MIRROR_SELECT_EVENT")
    private val heavyBattles=setOf("HARD_BATTLE","AB_BATTLE","HARD_AB_BATTLE","EVENT_HARD_BATTLE","EVENT_AB_BATTLE","HIDDEN_BATTLE")
    private val lightBattles=setOf("BATTLE","EVENT_BATTLE")
    private val terminal=setOf("BOSS","STAIRS")
    private val known=events+heavyBattles+lightBattles+terminal+setOf("SAVE","MIRROR_SHOP","STORY")

    private fun int(v:Any?):Int?=when(v) {
        is Int->v
        is Long->v.takeIf{it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()}?.toInt()
        else->null
    }

    // Estimate only the reserve penalty from the current theme. A hard
    // single-front battle still has its own duration and difficulty cost.
    fun pressure(theme:Int,kind:String):Int =
        RabbitThemes.routePressure(theme,kind)?:if(kind in heavyBattles)1 else 0

    /** [candidates] already passed the current visible/interactable/control check and legacy tie order. */
    fun choose(nodes:List<JSONObject>,candidates:List<JSONObject>,route:CruiseRoute,skipShops:Boolean,preferShop:Boolean=false,avoidChains:Boolean=false,theme:Int=0):JSONObject? {
        if(candidates.size<2||nodes.size>160)return null
        val floor=int(candidates.first().opt("nodeFloor"))?.takeIf{it>=0}?:return null
        if(candidates.any{int(it.opt("nodeFloor"))!=floor})return null
        val byId=mutableMapOf<Int,JSONObject>()
        for(node in nodes) {
            if(node.opt("shown")!=true||int(node.opt("nodeFloor"))!=floor)continue
            val id=int(node.opt("node"))?.takeIf{it>=0}?:return null
            if(byId.put(id,node)!=null)return null
        }
        val mode=if(route==CruiseRoute.Shop)CruiseRoute.Short else route
        val shopFirst=!skipShops&&(preferShop||route==CruiseRoute.Shop)
        // In the solo guide a detour through several fights costs more than
        // an extra event saves. Other route modes retain their existing order.
        val preference=compareBy<Score>{if(avoidChains)it.chainRisks else 0}
            .thenByDescending{it.shop}.thenBy{if(avoidChains)it.battles else 0}
            .thenByDescending{it.preferred}
            .thenBy{if(mode==CruiseRoute.Short)it.battles else 0}
            .thenBy{it.risk}.thenBy{it.rooms}.thenBy{it.skippedShops}
        val memo=mutableMapOf<Pair<Int,Boolean>,Score>()
        fun best(id:Int,shopSeen:Boolean):Score? {
            val key=id to shopSeen
            memo[key]?.let{return it}
            val node=byId[id]?:return null
            val kind=node.optString("encounterName")
            if(kind !in known)return null
            val sector=int(node.opt("sector"))?.takeIf{it in 0..159}?:return null
            val edges=node.optJSONArray("routeNext")?:return null
            if(edges.length()>32)return null
            val isShop=kind=="MIRROR_SHOP"&&!skipShops
            val rest=if(edges.length()==0) {
                // A missing connection is not a free shortcut or a completed route.
                if(kind !in terminal)return null
                Score()
            } else {
                val children=mutableSetOf<Int>()
                for(i in 0 until edges.length()) {
                    val child=int(edges.opt(i))?:return null
                    val childSector=int(byId[child]?.opt("sector"))?:return null
                    if(childSector<=sector||!children.add(child))return null
                }
                // If any branch is unknown, its route score could change the decision.
                children.map{best(it,shopSeen||isShop)?:return null}.minWith(preference)
            }
            val preferred=when(mode) {
                CruiseRoute.Events->kind in events
                CruiseRoute.Shop->false
                CruiseRoute.Battle->kind=="BATTLE"
                CruiseRoute.Short->false
            }
            val risk=when(kind) {in heavyBattles->3;in lightBattles->1;else->0}
            return Score(shop=if(shopFirst&&isShop&&!shopSeen)1 else rest.shop,
                battles=rest.battles+if(risk>0)1 else 0,preferred=rest.preferred+if(preferred)1 else 0,
                risk=rest.risk+risk,rooms=rest.rooms+1,
                chainRisks=rest.chainRisks+if(avoidChains)pressure(theme,kind) else 0,
                skippedShops=rest.skippedShops+if(skipShops&&kind=="MIRROR_SHOP")1 else 0).also{memo[key]=it}
        }
        val nextSector=candidates.minOf{int(it.opt("sector"))?:return null}
        val shopped=!skipShops&&byId.values.any {
            it.opt("visited")==true&&it.optString("encounterName")=="MIRROR_SHOP"&&
                int(it.opt("sector"))?.let{sector->sector<nextSector}==true
        }
        val scored=candidates.map {node->
            val id=int(node.opt("node"))?:return null
            if(byId[id]!==node)return null
            node to (best(id,shopped)?:return null)
        }
        return scored.minWith(Comparator {a,b->preference.compare(a.second,b.second)}).first
    }
}
