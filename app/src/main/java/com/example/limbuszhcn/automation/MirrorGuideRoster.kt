package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Builds a proposal only. Actual import, duplicate resolution and task load use the normal UI. */
internal object MirrorGuideRoster {
    private fun supportIds(inventory:JSONObject?):Map<Int,Int> {
        val scores=inventory?.optJSONArray("personalityPoints")?:return emptyMap()
        if(scores.length()>2048)return emptyMap()
        val ids=mutableMapOf<Int,Int>()
        val repeated=mutableSetOf<Int>()
        for (i in 0 until scores.length()){
            val row=scores.optJSONObject(i)?:continue
            val id=row.optInt("id")
            val score=row.optInt("startBonus",-1)
            if(score<0||CruiseSinners.index(id)==null||id%100==0)continue
            if(ids.put(id,score)!=null)repeated.add(id)
        }
        return ids-repeated
    }

    fun proposal(guide:MirrorGuide,inventory:JSONObject?,observePacks:Boolean=guide==MirrorGuide.Rabbit):AalcImportResult {
        val rabbit=guide==MirrorGuide.Rabbit
        val owned=CruiseInventory.portraits(inventory).owned
        val scores=supportIds(inventory)
        val standby=(1..12).map{n->
            val base=(100+n)*100+1
            val id=when {
                !rabbit->base
                n==2->10212
                else->owned.orEmpty().filter{it/100==100+n && it in scores}
                    .sortedWith(compareByDescending<Int>{scores[it]}.thenBy{it}).firstOrNull()?:base
            }
            val egos=listOf((200+n)*100+1,0,0,if(id==10212)20211 else 0,0)
            FormationMember(n,id,0,egos)
        }
        val order=if(rabbit)listOf(2)+(1..12).filter{it!=2} else listOf(1,2,3,4,5,6,8,11,12,7,9,10)
        val roster=Formation("guide",standby.map{it.copy(order=order.indexOf(it.sinner)+1)})
        val code=FormationCode.write(roster)
        check((FormationCode.read(code) as? FormationRead.Known)?.formation?.members==roster.members)
        val settings=guide.task(CruiseStarlight.cost(inventory,2)?:0,observePacks)
        val source=JSONObject().put("use_team_code",true).put("team_code",code)
        val team=CruiseTeams.writeOptions(CruiseSinners.set(source,order.map{it-1}),settings)
            .put("_bybus_plan",settings.json()).put("_bybus_policy","winrate")
        CruiseTeamLabels.set(team,guide.title+if(rabbit)" · 兔浮与空洞" else " · 普通三层")
        return AalcImportResult(AalcImportKind.Team,team,emptyList(),1)
    }
}
