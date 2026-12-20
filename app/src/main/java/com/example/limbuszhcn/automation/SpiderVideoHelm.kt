package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Opt-in reproduction of the MD8 normal-mode Ryoshu recipe, not the general Spider rule. */
internal object SpiderVideoHelm {
    private const val RYOSHU=10415
    private const val PHANTOM_STEP=1041504
    private const val REND_REMNANT=1041507
    private const val CHICKEN=1101
    private const val PAPA_STAGE=2061826
    private const val PAPA_UNIT=8128
    // MD8 b509 theme 1101, mapGenOption.battlePool. Do not include risky
    // nodes, focused nodes, identical bosses in other packs, or new content.
    private val chickenOrdinary=2061801..2061815
    private val spiders=setOf(10115,10215,10314,10614,10716,10814,10916,11015,11115)

    enum class Phase(val label:String) {
        Sacrifice("残像步 · 天杀预备"), MultislotP("良秀多槽 · 胜率选招"),
        SoloP("良秀单人 · 胜率选招"), DashboardTwo("地狱鸡 · 双三技能"),
        DashboardOne("地狱鸡 · 单三技能"), Papa("地狱鸡 · 集火鸡爸")
    }

    data class Turn(val phase:Phase,val moves:List<SmartPlanner.Pick>,val proof:JSONObject?,
        val livingSpiders:Int,val observedDead:Int?,val cutSeen:Boolean,val actualSlots:Int)

    private fun ids(a:JSONArray?,limit:Int):List<Int>? {
        if(a==null||a.length()>limit)return null
        return List(a.length()){i->a.optInt(i)}.takeIf{list->list.all{it>0}}
    }

    private fun cards(row:JSONObject):List<JSONObject>? {
        val raw=row.optJSONArray("hand")?:return null
        val cards=SmartPlanner.rows(raw)
        if(raw.length()!=2||cards.size!=2||cards.map{it.optInt("id")}.distinct().size!=2||
            cards.any{it.optInt("id")==0||it.optInt("skill")/100!=RYOSHU||it.optInt("tier") !in 1..3})return null
        val picked=row.optInt("picked")
        if(!row.optBoolean("selectedDefense")&&picked!=0&&cards.none{it.optInt("id")==picked}) {
            val skill=com.lody.virtual.client.automation.LimbusSmartInput.pickedOrdinarySkill(row)
            if(cards.count{it.optInt("skill")==skill}!=1)return null
        }
        return cards
    }

    // A multi-slot unit can reuse the same portrait on the Dashboard. Only
    // use a separately located playable hand card to recover visual order.
    fun visualOrder(f:CruiseFrame,rows:List<JSONObject>):List<JSONObject>? {
        val controls=f.controls.filter{it.role=="battle_smart_skill"||it.role=="battle_ego_slot"}
            .groupBy{it.id}
        val active=rows.filterNot{it.optBoolean("unableToAct")}
        val located=active.map{row->
            val visible=SmartPlanner.rows(row.optJSONArray("hand")).mapNotNull{
                controls[it.optInt("id")]?.singleOrNull()?.x
            }
            val x=visible.firstOrNull()?:return null
            if(visible.any{kotlin.math.abs(it-x)>12.0})return null
            x to row
        }
        if(located.isEmpty()||located.map{it.first}.distinct().size!=located.size)return null
        return located.sortedBy{it.first}.map{it.second}+rows.filter{it.optBoolean("unableToAct")}
    }

    private fun phantom(row:JSONObject):Boolean {
        if(row.optBoolean("selectedDefense"))return row.optInt("selectedDefenseSkill")==PHANTOM_STEP&&row.optBoolean("evade")
        val card=row.optJSONObject("guardCard")?:return false
        return card.optString("kind")=="EVADE"&&card.optInt("skill")==PHANTOM_STEP
    }

    private fun selectedCard(row:JSONObject,cards:List<JSONObject>):JSONObject? {
        val picked=row.optInt("picked")
        if(picked==0||row.optBoolean("selectedDefense"))return null
        return cards.singleOrNull{it.optInt("id")==picked} ?:cards.singleOrNull{
            it.optInt("skill")==com.lody.virtual.client.automation.LimbusSmartInput.pickedOrdinarySkill(row)
        }
    }

    private fun attack(row:JSONObject,card:JSONObject,phase:Phase,target:Int=0)=SmartPlanner.Pick(
        row.getInt("action"),RYOSHU,card.getInt("skill"),target=target,control=card.getInt("id"),source=phase.label)
    private fun guard(row:JSONObject,phase:Phase)=SmartPlanner.Pick(
        row.getInt("action"),RYOSHU,guard=true,requireGuard=true,source=phase.label)

    private fun cardFor(row:JSONObject,cards:List<JSONObject>,accept:(JSONObject)->Boolean):JSONObject? {
        val possible=cards.filter{!CruiseSmartClash.forbidden(it)&&accept(it)}
        return selectedCard(row,possible)?:possible.maxByOrNull{it.optInt("tier")}
    }

    fun initialProof(b:JSONObject,ordered:List<JSONObject>?,rule:SmartRule?,held:Set<Int>):Turn? {
        if(rule==null||!rule.enabled||!rule.spiderVideo||rule.move!=SmartMove.Adaptive||
            !b.optBoolean("active")||!b.optBoolean("turnKnown")||!b.optBoolean("tactics")||
            !b.optBoolean("defenseComplete")||b.optBoolean("guardDrawing")||
            b.opt("spiderEncounterKnown")!=true||b.opt("focused") !is Boolean||
            !rule.venue.accepts(b)||b.optString("stageType")!="MIRROR_DUNGEON")return null
        val run=b.optJSONObject("spiderRun")?:return null
        val floor=run.optInt("floor",-1)
        val stage=run.optInt("stage")
        val theme=run.optInt("theme")
        val round=b.optInt("round")
        if(run.optInt("dungeon")!=8||run.opt("hard")!=false||floor !in 0..4||
            stage<=0||theme<=0||b.optInt("controllerId")==0||round !in rule.from..rule.to||
            (round-rule.from)%rule.every!=0)return null
        val focused=b.getBoolean("focused")
        if(rule.encounter!=CruiseEgoEncounter.Any&&focused!=(rule.encounter==CruiseEgoEncounter.Focused))return null
        val raw=SmartPlanner.rows(b.optJSONArray("defenseSlots"))
        val all=ordered?:raw
        if(raw.size!=all.size||all.size!=b.optInt("slotCount")||all.isEmpty()||
            all.any{it.optInt("action")==0||it.optInt("unit")==0}||
            all.distinctBy{it.optInt("action")}.size!=all.size)return null
        if(held.isNotEmpty())return null // An explicit E.G.O order is not the video.
        val deck=ids(b.optJSONArray("spiderDeck"),12)?.toSet()?:return null
        if(RYOSHU !in deck||deck.count{it in spiders}<6)return null
        val live=SmartPlanner.rows(b.optJSONArray("spiderAlive"))
        if(live.size!=b.optJSONArray("spiderAlive")?.length()||live.size !in 1..24||
            live.any{it.optInt("hp")<=0||it.optInt("identity")<=0||it.optInt("unit")==0}||
            live.distinctBy{it.optInt("unit")}.size!=live.size)return null
        val own=live.singleOrNull{it.optInt("identity")==RYOSHU}?:return null
        val ownUnit=own.getInt("unit")
        val other=live.filter{it.optInt("unit")!=ownUnit}
        val aliveSpiders=other.filter{ally->
            ally.optInt("identity") in spiders&&ally.optInt("identity") in deck&&
                (b.opt("spiderAliveExact")==true || all.any{
                    it.optInt("unit")==ally.optInt("unit")&&it.optInt("identity")==ally.optInt("identity")
                })
        }
        val dead=ids(b.optJSONArray("spiderDead"),64)?.distinct()?.count{it in spiders&&it in deck}
        val cut=b.opt("spiderCutSeen")==true
        val ownSlots=all.filter{it.optInt("identity")==RYOSHU&&it.optInt("unit")==ownUnit}
        if(ownSlots.isEmpty()||all.any{row->
                (row.optBoolean("playable")||row.optBoolean("selectedDefense"))&&live.none{
                    it.optInt("unit")==row.optInt("unit")&&it.optInt("identity")==row.optInt("identity")
                }})return null

        fun result(phase:Phase,picks:List<SmartPlanner.Pick>,bossActor:Int=0):Turn {
            val proof=if(picks.isEmpty())null else JSONObject().put("phase",phase.name)
                .put("run",JSONObject(run.toString())).put("controller",b.getInt("controllerId"))
                .put("round",round).put("focused",focused).put("size",all.size)
                .put("bossActor",bossActor).put("bossUnit",if(bossActor==0)0 else PAPA_UNIT)
                .put("steps",JSONArray(picks.map{move->
                    val row=all.single{it.optInt("action")==move.action}
                    val tier=if(move.guard)0 else SmartPlanner.rows(row.optJSONArray("hand"))
                        .single{it.optInt("id")==move.control&&it.optInt("skill")==move.skill}.getInt("tier")
                    JSONObject().put("action",move.action).put("unit",ownUnit).put("identity",RYOSHU)
                        .put("skill",if(move.guard)PHANTOM_STEP else move.skill).put("tier",tier)
                        .put("guard",move.guard).put("target",move.target)
                }))
            return Turn(phase,picks,proof,aliveSpiders.size,dead,cut,ownSlots.size)
        }

        // Count real bodies and actual available slots. A missing portrait does not
        // establish a death, and floor number does not establish completion.
        if(aliveSpiders.isNotEmpty()) {
            if(!focused&&ordered==null)return null
            val eligible=ownSlots.filterIndexed{i,row ->
                (row.optBoolean("playable")||row.optBoolean("selectedDefense"))&&phantom(row)&&
                    SmartPlanner.matches(rule,row,b,i+1,false,all)&&
                    row.optJSONArray("effects")?.let{effects->
                        rule.threshold==0||SmartPlanner.rows(effects).any{
                            it.optString("key")=="SojiRyoshuEntangle"&&it.optInt("stack")>=rule.threshold
                        }
                    }!=false && (rule.threshold==0||row.has("effects"))
            }
            val chosen=eligible.filter{it.optBoolean("selectedDefense")}
            val hasExtra=ownSlots.any{row->SmartPlanner.rows(row.optJSONArray("effects")).any{
                it.optString("key")=="SojiRyoshuEntangle"&&it.optInt("stack")>=1
            }}
            val remaining=(minOf(rule.limit,2,if(hasExtra)(aliveSpiders.size+1)/2 else aliveSpiders.size)-
                chosen.size).coerceAtLeast(0)
            val next=eligible.asSequence().filterNot{it.optBoolean("selectedDefense")}
                .mapNotNull{row->cards(row)?.let{row to it}}
                .sortedWith(compareBy<Pair<JSONObject,List<JSONObject>>>{
                    it.second.any{c->c.optInt("skill")==REND_REMNANT}
                }.thenBy{it.second.maxOf{c->c.getInt("tier")}})
                .take(remaining).map{it.first}.toList()
            val selected=(chosen+next).map{it.getInt("action")}.toSet()
            if(selected.isEmpty())return null
            return result(Phase.Sacrifice,all.filter{it.optInt("action") in selected}.map{guard(it,Phase.Sacrifice)})
        }
        if(other.isNotEmpty()||ownSlots.size!=all.size)return null
        val solo=result(if(ownSlots.size>=2)Phase.MultislotP else Phase.SoloP,emptyList())
        if(floor!=1||theme!=CHICKEN||ownSlots.size<2||ownSlots.any{!it.optBoolean("playable")})return solo
        val hand=ownSlots.associateWith{cards(it)?:return solo}

        if(stage==PAPA_STAGE&&focused) {
            val targets=SmartPlanner.rows(b.optJSONArray("defenseTargets"))
            val papa=targets.filter{it.optInt("enemyUnit")==PAPA_UNIT&&it.optInt("hp")>0&&
                it.optInt("enemyActor")!=0&&it.optInt("action")!=0&&it.optInt("control")!=0}
            if(papa.isEmpty()||papa.map{it.getInt("enemyActor")}.distinct().size!=1||
                papa.any{row->targets.count{it.optInt("action")==row.optInt("action")}!=1})return solo
            val moves=hand.map{(row,available)->
                // Keep a correct original boss slot; never choose a different body or alter the card tier.
                val card=selectedCard(row,available)?.takeUnless(CruiseSmartClash::forbidden)?:return solo
                val target=papa.singleOrNull{it.optInt("action")==row.optInt("targetAction")}?:papa.first()
                attack(row,card,Phase.Papa,target.getInt("action"))
            }
            return result(Phase.Papa,moves,papa.first().getInt("enemyActor"))
        }
        if(focused||stage !in chickenOrdinary||ordered==null)return solo
        val third=hand.mapNotNull{(row,available)->cardFor(row,available){it.getInt("tier")==3}?.let{row to it}}
        if(third.isEmpty())return solo
        if(third.size>=2) {
            val chosen=third.sortedWith(compareByDescending<Pair<JSONObject,JSONObject>>{
                it.second.getInt("skill")==REND_REMNANT
            }.thenByDescending{it.second.getInt("id")==it.first.optInt("picked")}).take(2).toMap()
            if(ownSlots.any{it !in chosen&&!phantom(it)})return solo
            return result(Phase.DashboardTwo,ownSlots.map{row->
                chosen[row]?.let{attack(row,it,Phase.DashboardTwo)}?:guard(row,Phase.DashboardTwo)
            })
        }
        val (thirdRow,thirdCard)=third.single()
        return result(Phase.DashboardOne,ownSlots.map{row->
            val card=if(row===thirdRow)thirdCard else cardFor(row,hand.getValue(row)){it.getInt("tier") in 1..2}?:return solo
            attack(row,card,Phase.DashboardOne)
        })
    }
}
