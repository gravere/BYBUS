package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusHelmCapture
import com.lody.virtual.client.automation.LimbusSpiderProof
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SpiderVideoHelmTest {
    private val base=standardRules.single{it.family==SmartFamily.Spider}
    private val rule=base.copy(spiderVideo=true)
    private fun clone(x:JSONObject)=JSONObject(x.toString())
    private fun card(id:Int,tier:Int)=JSONObject().put("id",id).put("tier",tier).put("skill",when(tier) {
        1->1041501
        2->1041502
        else->1041507
    })
    private fun row(action:Int,first:Int,second:Int,identity:Int=10415,unit:Int=71)=JSONObject()
        .put("action",action).put("identity",identity).put("unit",unit).put("playable",true)
        .put("hp",100).put("selectedDefense",false).put("picked",action*10+1)
        .put("guardCard",JSONObject().put("kind","EVADE").put("skill",1041504))
        .put("hand",JSONArray(listOf(card(action*10+1,first),card(action*10+2,second))))
    private fun alive(identity:Int,unit:Int)=JSONObject().put("identity",identity).put("unit",unit).put("hp",100)
    private fun rows(b:JSONObject)=SmartPlanner.rows(b.optJSONArray("defenseSlots"))
    private fun board(vararg slots:JSONObject,floor:Int=1,stage:Int=2061801,focused:Boolean=false):JSONObject {
        val live=slots.map{alive(it.getInt("identity"),it.getInt("unit"))}.distinctBy{it.getInt("unit")}
        return JSONObject().put("active",true).put("focused",focused).put("turnKnown",true).put("tactics",true)
            .put("defenseComplete",true).put("endEnabled",true).put("selectedAll",true).put("spiderEncounterKnown",true)
            .put("controllerId",57).put("round",1).put("stageType","MIRROR_DUNGEON")
            .put("spiderRun",JSONObject().put("dungeon",8).put("floor",floor).put("stage",stage)
                .put("theme",1101).put("hard",false))
            .put("spiderDeck",JSONArray(listOf(10415,10115,10215,10614,10814,11015,11115,10916)))
            .put("spiderAlive",JSONArray(live)).put("spiderAliveExact",true)
            .put("slotCount",slots.size).put("defenseSlots",JSONArray(slots.toList()))
    }
    private fun plan(b:JSONObject,chosen:SmartRule=rule,knownOrder:Boolean=true)=
        SpiderVideoHelm.initialProof(b,if(knownOrder)rows(b) else null,chosen,emptySet())

    private fun target(action:Int,identity:Int,actor:Int)=JSONObject()
        .put("action",action).put("enemyUnit",identity).put("enemyActor",actor)
        .put("hp",100).put("control",2*action)
    private fun applyMoves(b:JSONObject,t:SpiderVideoHelm.Turn) {
        val slots=rows(b)
        for(move in t.moves) {
            val row=slots.single{it.getInt("action")==move.action}
            if(move.guard)row.put("selectedDefense",true).put("evade",true).put("selectedDefenseSkill",1041504)
            else row.put("picked",move.control).put("selectedDefense",false)
            if(move.target!=0)row.put("targetAction",move.target)
        }
    }

    @Test fun videoOptionIsOffInEveryUnchangedDefaultAndRoundTrips() {
        assertFalse(base.spiderVideo)
        val old=SmartPolicy(true,listOf(base))
        assertFalse(LimbusHelmCapture.spiderVideo(old.json()))
        val chosen=SmartPolicy(true,listOf(rule))
        assertEquals(chosen,SmartPolicy.parse(chosen.json()))
        assertEquals(chosen,SmartRuleShare.preview(SmartRuleShare.export(chosen),old))
        assertTrue(LimbusHelmCapture.spiderVideo(chosen.json()))
        assertEquals(128, LimbusHelmCapture.flags(null,chosen.json()) and 128)
        assertEquals(0, LimbusHelmCapture.flags(null,old.json()) and 128)
        assertEquals(0, LimbusHelmCapture.flags(null,chosen.copy(enabled=false).json()) and 128)
        assertEquals(0, LimbusHelmCapture.flags(null,chosen.copy(rules=listOf(rule.copy(enabled=false))).json()) and 128)
        assertEquals(0, LimbusHelmCapture.flags(null,chosen.copy(guardTurns=2).json()) and 128)
        val frozen=CruiseBattleOptions(smart=chosen,helmMode=HelmMode.Local)
            .inherit(SmartPolicy(true,emptyList())).freeze()
        assertEquals(chosen,CruiseBattleOptions.parse(frozen.json()).smart)
    }

    @Test fun zeroStacksStartsRealPhantomStepAndDoesNotChooseGeneratedCutAsAPlayableCard() {
        val b=board(row(1,3,2),row(2,1,2,10115,72),floor=0,stage=100001)
        val picked=plan(b)!!
        assertEquals(SpiderVideoHelm.Phase.Sacrifice,picked.phase)
        assertEquals(1,picked.livingSpiders)
        assertFalse(picked.cutSeen)
        assertEquals(1,picked.moves.single().action)
        assertTrue(picked.moves.single().requireGuard)
        assertFalse(LimbusSpiderProof.matches(b,picked.proof))
        applyMoves(b,picked)
        assertTrue(LimbusSpiderProof.matches(b,picked.proof))
        rows(b).first().put("selectedDefenseSkill",1041505) // not a selectable guard
        assertFalse(LimbusSpiderProof.matches(b,picked.proof))
    }

    @Test fun doesNotTreatLostPortraitOrMissingRosterAsProof() {
        val b=board(row(1,1,2),row(2,1,2),floor=0)
        b.put("spiderAlive",JSONArray(listOf(alive(10415,71),alive(10115,72))))
        val pending=plan(b)!!
        assertEquals(SpiderVideoHelm.Phase.Sacrifice,pending.phase)
        // The less precise fallback must corroborate deployment by live action identity.
        b.remove("spiderAliveExact")
        assertNull(plan(b))
        b.remove("spiderAlive")
        assertNull(plan(b))
        val short=board(row(1,1,2),row(2,1,2))
        short.put("spiderDeck",JSONArray(listOf(10415,10115,10614,10916)))
        assertNull(plan(short))
    }

    @Test fun takesActualMultislotPurePAfterExitAndDoesNotInferKilledCount() {
        val b=board(row(2,1,2),row(3,3,1),floor=0)
        assertEquals(SpiderVideoHelm.Phase.MultislotP,plan(b)!!.phase)
        assertTrue(plan(b)!!.moves.isEmpty())
        assertNull(plan(b)!!.observedDead)
        b.put("spiderDead",JSONArray(listOf(10115,10215,10614,8761)))
            .put("spiderCutSeen",true)
        assertEquals(3,plan(b)!!.observedDead)
        assertTrue(plan(b)!!.cutSeen)
        val single=board(row(1,3,1),floor=0)
        assertEquals(SpiderVideoHelm.Phase.SoloP,plan(single)!!.phase)
        val revived=clone(b)
        revived.put("spiderAlive",JSONArray(listOf(alive(10415,71),alive(11115,73))))
        assertEquals(SpiderVideoHelm.Phase.Sacrifice,plan(revived)!!.phase)
    }

    @Test fun actualSlotsAndSilhouetteMustReferToSameUnit() {
        val b=board(row(1,1,3),row(2,1,2,10415,72))
        assertNull(plan(b))
        val c=board(row(1,1,3),row(2,1,2))
        c.put("slotCount",3)
        assertNull(plan(c))
        val d=board(row(1,1,3),row(1,1,2))
        assertNull(plan(d))
    }

    @Test fun choosesTwoS3ByAvailabilityNotTheFirstTwoActionSlots() {
        val b=board(row(31,1,2),row(4,1,2),row(87,2,3),row(10,3,3))
        val p=plan(b)!!
        assertEquals(SpiderVideoHelm.Phase.DashboardTwo,p.phase)
        assertEquals(setOf(87,10),p.moves.filterNot{it.guard}.map{it.action}.toSet())
        assertEquals(setOf(31,4),p.moves.filter{it.guard}.map{it.action}.toSet())
        applyMoves(b,p)
        assertTrue(LimbusSpiderProof.matches(b,p.proof))
        rows(b)[0].put("selectedDefense",false)
        assertFalse(LimbusSpiderProof.matches(b,p.proof))
    }

    @Test fun theLiveQueueUsesHandCoordinatesWhenThreeSlotsReuseOnePortrait() {
        val b=board(row(31,1,2),row(4,3,2),row(87,1,3))
        val all=rows(b)
        all.forEach{it.put("portrait",31)}
        val controls=all.flatMapIndexed{i,row->
            SmartPlanner.rows(row.optJSONArray("hand")).mapIndexed{j,card->
                CruiseControl(card.getInt("id"),"Battle/card",emptyList(),(350-i*70).toDouble(),(200+j*70).toDouble(),
                    role="battle_smart_skill")
            }
        }+CruiseControl(31,"Battle/portrait",emptyList(),80.0,400.0,role="battle_defense_portrait")
        val raw=JSONObject().put("battle",b).put("capturedElapsed",3000)
        val f=CruiseFrame(12,5,3000,1600,720,controls,"battle",raw)
        assertEquals(listOf(87,4,31),SpiderVideoHelm.visualOrder(f,all)?.map{it.optInt("action")})
        val s=JSONObject().put("battleOptions",CruiseBattleOptions(smart=SmartPolicy(true,listOf(rule))).json())
        SmartBattle.next(s,f,3000)
        val queued=s.getJSONObject("smartHand")
        assertEquals("DashboardTwo",queued.getJSONObject("spiderProof").getString("phase"))
        assertEquals(2,queued.getInt("orders"))
        assertFalse(SmartBattle.canSubmit(s,b))
        val plan=plan(b)!!
        applyMoves(b,plan)
        assertTrue(LimbusSpiderProof.matches(b,queued.optJSONObject("spiderProof")))
    }

    @Test fun onlyOneS3UsesS1S2ForTheOtherSlotsAndFencesChangedRound() {
        val b=board(row(11,1,2),row(20,2,3),row(7,2,1))
        val p=plan(b)!!
        assertEquals(SpiderVideoHelm.Phase.DashboardOne,p.phase)
        assertEquals(20,p.moves.single{it.skill==1041507}.action)
        assertTrue(p.moves.none{it.guard})
        applyMoves(b,p)
        assertTrue(LimbusSpiderProof.matches(b,p.proof))
        b.put("round",2)
        assertFalse(LimbusSpiderProof.matches(b,p.proof))
    }

    @Test fun aMissingFullHandOrWrongDefenseRefusesDashboardRecipe() {
        val missing=board(row(1,1,2),row(2,3,2),row(3,1,3))
        rows(missing)[0].getJSONArray("hand").remove(1)
        assertEquals(SpiderVideoHelm.Phase.MultislotP,plan(missing)!!.phase)
        val wrong=board(row(1,1,2),row(2,3,2),row(3,1,3))
        rows(wrong)[0].getJSONObject("guardCard").put("skill",1041505)
        assertEquals(SpiderVideoHelm.Phase.MultislotP,plan(wrong)!!.phase)
        val withoutS3=board(row(1,1,2),row(2,1,2))
        assertEquals(SpiderVideoHelm.Phase.MultislotP,plan(withoutS3)!!.phase)
    }

    @Test fun exceptionalRecipeOnlyRunsOnRealNormalChickenEncounter() {
        val b=board(row(1,3,2),row(2,1,2),row(3,1,3))
        for(field in listOf("spiderEncounterKnown","spiderRun","stageType","focused")) {
            val missing=clone(b)
            missing.remove(field)
            assertNull(plan(missing))
        }
        for((field,value) in listOf("floor" to 2,"stage" to 2061821,"theme" to 1102)) {
            val c=clone(b)
            c.getJSONObject("spiderRun").put(field,value)
            assertEquals(SpiderVideoHelm.Phase.MultislotP,plan(c)!!.phase)
        }
        for((field,value) in listOf("hard" to true,"dungeon" to 9)) {
            val c=clone(b)
            c.getJSONObject("spiderRun").put(field,value)
            assertNull(plan(c))
        }
        assertEquals(SpiderVideoHelm.Phase.MultislotP,plan(b,knownOrder=false)!!.phase)
        assertEquals(SpiderVideoHelm.Phase.MultislotP,plan(clone(b).put("focused",true))!!.phase)
    }

    @Test fun requiresStageAndExactPapaInstanceBeforeEverySkillIsAimed() {
        val b=board(row(22,2,3).put("targetAction",113),row(4,3,1).put("targetAction",115),
            row(31,1,2).put("targetAction",116),stage=2061826,focused=true)
        b.put("defenseTargets",JSONArray(listOf(target(113,8124,998),target(115,8128,413),target(116,8128,413))))
        val p=plan(b)!!
        assertEquals(SpiderVideoHelm.Phase.Papa,p.phase)
        assertEquals(listOf(115,115,116),p.moves.map{it.target})
        assertFalse(LimbusSpiderProof.matches(b,p.proof))
        applyMoves(b,p)
        assertTrue(LimbusSpiderProof.matches(b,p.proof))
        b.getJSONArray("defenseTargets").getJSONObject(1).put("enemyActor",997)
        assertFalse(LimbusSpiderProof.matches(b,p.proof))
        assertEquals(SpiderVideoHelm.Phase.MultislotP,plan(b)!!.phase)
    }

    @Test fun noWrongBossInputIfFocusedEvidenceOrBossIdMissingOrReusedOnAnotherStage() {
        val b=board(row(1,1,3),row(2,2,3),stage=2061826,focused=true)
        b.put("defenseTargets",JSONArray(listOf(target(83,8127,17))))
        assertEquals(SpiderVideoHelm.Phase.MultislotP,plan(b)!!.phase)
        b.put("defenseTargets",JSONArray(listOf(target(83,8128,17))))
        b.getJSONObject("spiderRun").put("stage",2063331)
        assertEquals(SpiderVideoHelm.Phase.MultislotP,plan(b)!!.phase)
        b.getJSONObject("spiderRun").put("stage",2061826)
        assertEquals(SpiderVideoHelm.Phase.Papa,plan(b)!!.phase)
        b.put("focused",false)
        assertEquals(SpiderVideoHelm.Phase.MultislotP,plan(b)!!.phase)
    }

    @Test fun floorPresetActuallyLoadsVideoObservationForTheFirstTwoFloorsOnly() {
        val enabled=SmartPolicy(true,emptyList(),
            floors=mapOf(1 to SmartPolicy(true,listOf(rule)),2 to SmartPolicy(true,listOf(rule))))
        val s=JSONObject().put("battleOptions",CruiseBattleOptions(smart=enabled,helmMode=HelmMode.Local).freeze().json())
        fun chosen()=s.getJSONObject("battleOptions").getJSONObject("smart")
        val floor1=board(row(1,3,2),row(2,1,2,10115,72),floor=0).put("guardFloorIndex",0)
        val floor2=board(row(1,3,2),row(2,1,2)).put("guardFloorIndex",1)
        val floor3=board(row(1,3,2),row(2,1,2),floor=2).put("guardFloorIndex",2)
        assertTrue(HelmFloor.select(s,floor1))
        assertEquals(128,LimbusHelmCapture.flags(s,chosen()) and 128)
        assertTrue(HelmFloor.select(s,floor2))
        assertEquals(128,LimbusHelmCapture.flags(s,chosen()) and 128)
        assertTrue(HelmFloor.select(s,floor3))
        assertEquals(0,LimbusHelmCapture.flags(s,chosen()) and 128)
    }

    @Test fun acceptsWrappedSelectedSkillOnlyFromActualSameAction() {
        val b=board(row(1,3,1),row(2,3,2),row(3,2,1))
        val p=plan(b)!!
        applyMoves(b,p)
        val selected=rows(b).first()
        selected.put("picked",70001).put("linkedOrdinarySkill",1041507)
        assertTrue(LimbusSpiderProof.matches(b,p.proof))
        selected.put("linkedOrdinarySkill",1041502)
        assertFalse(LimbusSpiderProof.matches(b,p.proof))
        selected.remove("linkedOrdinarySkill")
        assertFalse(LimbusSpiderProof.matches(b,p.proof))
        selected.put("linkedOrdinarySkill",1041507).put("unit",9000)
        assertFalse(LimbusSpiderProof.matches(b,p.proof))
    }

    @Test fun confirmedResizeCannotRetainAStaleS3CountOrGuardDuty() {
        val old=board(row(1,3,1),row(2,3,2),row(3,2,1))
        val oldPlan=plan(old)!!
        assertEquals(SpiderVideoHelm.Phase.DashboardTwo,oldPlan.phase)
        applyMoves(old,oldPlan)
        val first=clone(rows(old)[0]).put("equipped",false)
        val last=clone(rows(old)[2]).put("equipped",true).put("defense",80301)
        val now=board(first,last)
        val newPlan=plan(now)!!
        assertEquals(SpiderVideoHelm.Phase.DashboardOne,newPlan.phase)
        val previous=JSONObject().put("spiderProof",oldPlan.proof)
            .put("slotTopology","3:1/71/10415/A;2/71/10415/A;3/71/10415/A;")
            .put("moves",JSONArray().put(JSONObject().put("action",3).put("identity",10415)
                .put("guard",true).put("requireGuard",true)))
        val wanted=newPlan.moves.single{it.action==3}
        val fresh=JSONObject().put("spiderProof",newPlan.proof)
            .put("moves",JSONArray().put(JSONObject().put("action",3).put("identity",10415)
                .put("skill",wanted.skill).put("control",wanted.control).put("ordered",true)))
        BattleSlotTopology.rebuild(fresh,CruiseFrame(3,3,4000,1600,720,emptyList(),"battle",JSONObject()),
            now,rows(now),JSONObject().put("previous",previous),"winrate",4000)
        val moves=SmartPlanner.rows(fresh.optJSONArray("moves"))
        assertTrue(moves.none{it.optBoolean("guard")||it.optInt("action")==2})
        assertTrue(moves.any{it.optInt("action")==3&&it.optInt("skill")==wanted.skill})
    }

    @Test fun zeroOrTwoExtraStocksUseObservedRoundLimitsNotFixedIndices() {
        val b=board(row(7,3,2),row(8,2,1),row(9,1,2),
            row(11,1,2,10115,72),row(12,1,2,10215,73),floor=0)
        val first=plan(b)!!
        assertEquals(setOf(8,9),first.moves.map{it.action}.toSet())
        rows(b).take(3).forEach{it.put("effects",JSONArray(listOf(
            JSONObject().put("key","SojiRyoshuEntangle").put("stack",1))))}
        assertEquals(1,plan(b)!!.moves.size)
        val unsafe=clone(b)
        rows(unsafe).take(3).forEach{it.getJSONObject("guardCard").put("skill",1041505)}
        assertNull(plan(unsafe))
        assertNull(plan(b,base))
    }
}
