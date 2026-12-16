package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MirrorPicksTest {
    @Test fun perFloorRestrictsEveryActionAndDoesNotMutateBase(){
        val rules=MirrorPicks(shops=MirrorPicks.staged)
        val plan=MirrorGuide.Rabbit.strategy().copy(fusion=FusionPolicy.System)
        for(i in 0..1) {
            val actual=rules.restrict(plan,i,false)
            assertTrue(actual.buy);assertEquals(FusionPolicy.Off,actual.fusion)
            assertTrue(actual.fusionGoals.isEmpty());assertFalse(actual.shop.enhance);assertFalse(actual.shop.heal)
        }
        for(i in 2..3){
            val actual=rules.restrict(plan,i,false)
            assertFalse(actual.buy);assertEquals(0,actual.shop.refreshLimit)
            assertTrue(actual.fusionGoals.isNotEmpty());assertTrue(actual.shop.enhance)
        }
        assertEquals(plan,rules.restrict(plan,4,false))
        assertTrue(CruiseTeamChoices.skipShop(JSONObject().put("ignore_shop",JSONArray(listOf(0,0,0,0,1))),4))
        val skip=rules.restrict(plan,4,true)
        assertFalse(skip.buy);assertFalse(skip.shop.heal);assertTrue(skip.fusionGoals.isEmpty())
        assertFalse(rules.restrict(plan.copy(buy=false),0,false).buy)
        assertFalse(rules.restrict(plan,-1,false).buy)
    }
    @Test fun orderedGiftsAndCompoundHardships(){
        val p=MirrorPicks(opening=listOf(MirrorSystem.Rupture,MirrorSystem.Poise),gifts=listOf(MirrorSystem.Poise,MirrorSystem.Tremor),hardships=listOf(Hardship.Power,Hardship.Hp))
        val a=JSONObject().put("enemyBuff",992016).put("keyword","Poise")
        val b=JSONObject().put("enemyBuff",992036).put("keyword","Vibration")
        val c=JSONObject().put("enemyBuff",992034).put("keyword","Breath")
        assertTrue(Hardship.Hp.matches(992036));assertFalse(Hardship.Hp.matches(992034))
        assertTrue(Hardship.Power.matches(992036));assertTrue(Hardship.Coin.matches(992043))
        val strategy=MirrorStrategy(picks=p)
        assertEquals(b,listOf(c,a,b).minWith(CruiseEnemyBuffRisk.rewardOrder(strategy)))
        assertEquals(a,listOf(c,a,b).minWith(CruiseEnemyBuffRisk.rewardOrder(strategy.copy(picks=p.copy(hardships=p.hardships.reversed())))))
        assertEquals(a,listOf(b,a).minWith(CruiseEnemyBuffRisk.giftOrder(strategy)))
        assertEquals(MirrorSystem.Poise,p.firstCategory(JSONObject().put("categories",JSONArray().put(JSONObject().put("keyword","Breath")))))
    }
    @Test fun configurationCarriesRulesWhileThemeOnlyImportNeverGrantsSpending(){
        val p=MirrorPicks(shops=MirrorPicks.staged,opening=listOf(MirrorSystem.Poise),gifts=listOf(MirrorSystem.Slash),
            hardships=listOf(Hardship.Coin,Hardship.Defense),common=listOf(1113,1109),packBudget=100,restartLimit=2)
        val plan=MirrorStrategy(picks=p)
        assertEquals(plan,MirrorStrategy.parse(plan.json()))
        val exported=JSONObject(CruiseThemeExport.build("a",plan,false).text)
        assertFalse(exported.toString().contains("packBudget"))
        val result=MirrorThemeImport.apply(MirrorStrategy(),exported)
        assertEquals(p.common,result.picks.common)
        assertEquals(0,result.picks.packBudget);assertEquals(0,result.picks.restartLimit)
        assertEquals(MirrorPicks(),MirrorStrategy.parse(JSONObject()).picks)
        assertThrows(IllegalArgumentException::class.java){p.copy(shops=mapOf(16 to 2))}
        assertThrows(IllegalArgumentException::class.java){p.copy(restartLimit=11)}
        assertThrows(IllegalArgumentException::class.java){p.copy(common=listOf(1,1))}
    }
    private fun control(n:Int,role:String="")=CruiseControl(n,"Theme/Item$n",emptyList(),200.0,300.0,role)
    private fun card(id:Int,theme:Int)=JSONObject().put("type","MirrorDungeonSelectThemeItemUI").put("normal",true)
        .put("theme",theme).put("select",id).put("changePack",4).put("cardHeight",110)
    private fun frame(g:Long=1,stars:Int=200,detect:Boolean=false,extra:JSONObject?=null,target:Int=10):CruiseFrame {
        val panel=JSONObject().put("type","MirrorDungeonSelectThemeUIPanel").put("instance",45).put("detecting",detect)
            .put("detect",3).put("refresh",5).put("refreshCount","1/1")
        val models=JSONArray().put(panel).put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("floor",0))
            .put(card(1,target)).put(card(2,20)).put(JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("totalStarlight",stars))
        if(extra!=null)models.put(extra)
        return CruiseFrame(17,g,3000+g*100,1200,800,(1..9).map{control(it,if(it<3)"mirror_theme" else "")},"theme",JSONObject().put("models",models))
    }
    private fun next(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy)=CruiseThemes.next(s,f,
        CruisePlanRunner.data(f,"MirrorDungeonSelectThemeItemUI"),strategy,false,f.elapsed)
    @Test fun freeThenCommonThenObserveThenStableDraw(){
        val p=MirrorStrategy(themeRefreshLimit=1,floorThemes=mapOf("normal:1" to listOf(30)),
            picks=MirrorPicks(common=listOf(20,10),packBudget=200))
        assertEquals(5,next(JSONObject(),frame(),p)?.control?.id)
        val done=p.copy(themeRefreshLimit=0)
        assertEquals(2,next(JSONObject(),frame(),done)?.control?.id)
        assertEquals(1,next(JSONObject(),frame(target=30),done)?.control?.id)
        val none=done.copy(picks=done.picks.copy(common=listOf(40,50)))
        assertEquals(3,next(JSONObject(),frame(),none)?.control?.id)
        val s=JSONObject()
        val id=next(s,frame(stars=0),none)?.control?.id
        assertTrue(id in 1..2);assertEquals(id!!*10,s.getJSONObject("packDraw").getInt("theme"))
        assertNull(next(s,frame(2,stars=0),none))
        assertEquals(id*10,s.getJSONObject("themeDecision").getInt("selected"))
        assertFalse(s.has(CruisePackObservation.KEY))
    }
    @Test fun confirmationUsesExactLivePriceAndSingleReceipt(){
        val p=MirrorStrategy(floorThemes=mapOf("normal:1" to listOf(30)),picks=MirrorPicks(common=listOf(40),packBudget=80))
        fun list(cost:Int)=JSONObject().put("type",CruisePackObservation.LIST).put("change",true)
            .put("before","200").put("after",(200-cost).toString()).put("cancel",9).put("review",7)
            .put("offers",JSONArray().put(JSONObject().put("theme",40).put("available",true)).put(
                JSONObject().put("theme",30).put("available",true).put("chosen",true))).put("selected",30)
        fun begin():JSONObject {
            val s=JSONObject()
            assertEquals(3,next(s,frame(),p)?.control?.id)
            assertEquals(4,next(s,frame(2,detect=true),p)?.control?.id)
            return s
        }
        val low=begin()
        assertEquals(9,next(low,frame(3,detect=true,extra=list(81)),p)?.control?.id)
        val s=begin()
        assertNull(next(s,frame(3,detect=true,extra=list(80)),p))
        assertEquals(7,next(s,frame(4,detect=true,extra=list(80)),p)?.control?.id)
        val review=JSONObject().put("type",CruisePackObservation.REVIEW).put("before","200").put("after","120").put("confirm",8).put("cancel",9)
        val drift=JSONObject(s.toString())
        assertEquals(9,next(drift,frame(5,stars=199,detect=true,extra=review),p)?.control?.id)
        assertEquals(8,next(s,frame(5,detect=true,extra=review),p)?.control?.id)
        assertNull(next(s,frame(6,detect=true,extra=review),p))
        assertNull(next(s,frame(7,stars=120,target=30),p));assertEquals(80,s.optInt("packSpent"))
        assertNull(next(s,frame(8,stars=120,target=30),p));assertFalse(s.has(CruisePackObservation.KEY))
        assertEquals(1,next(s,frame(9,stars=120,target=30),p)?.control?.id)
    }
    @Test fun failedRunRestartsOnlyAfterUnclaimedReceipt(){
        val plan=MirrorGuide.Rabbit.task(160).copy(strategy=MirrorGuide.Rabbit.strategy(160).copy(picks=MirrorPicks(restartLimit=1)))
        val s=JSONObject().put("plan",plan.plan().json()).put("planStep",0).put("battleRetries",1)
            .put("mirrorFloor",4).put("packSpent",80).put("existingMirrorChecked",true)
        val defeat=JSONObject().put("type","AskAfterDefeatBattlePopup").put("selection","None").put("exit",1).put("confirm",2)
        val prefix="[Script]BattleUIRoot/[Canvas]BattleFrontUI/AskAfterDefeatBattlePopup(Clone)/"
        fun fail(at:Long)=CruiseFrame(7,at,at,1200,800,(1..2).map{CruiseControl(it,prefix+"b$it",emptyList(),75.0,50.0)},
            "defeat",JSONObject().put("models",JSONArray().put(defeat)).put("battle",JSONObject().put("active",true).put("controllerId",31)))
        assertNull(CruiseDefeat.next(s,fail(1000),1000))
        assertEquals(1,CruiseDefeat.next(s,fail(2200),2200)?.control?.id)
        defeat.put("selection","Exit")
        assertEquals(2,CruiseDefeat.next(s,fail(3400),3400)?.control?.id)
        assertTrue(CruiseExistingMirror.pending(s))
        val saved=JSONObject().put("type","Cruise.MirrorSave").put("running",false)
        val resources=JSONObject().put("type","Cruise.UserResources").put("modules",127)
        val result=fail(4000).copy(controls=emptyList(),scene="entrance",raw=JSONObject().put("models",JSONArray().put(saved).put(resources)))
        s.put("existingMirrorTx",JSONObject().put("mode","Discard").put("pid",7).put("phase","discardSent").put("modulesBefore",127))
        val bad=JSONObject(s.toString())
        resources.put("modules",126)
        assertNull(CruiseExistingMirror.next(bad,result,4000));assertEquals("paused",bad.getString("status"))
        resources.put("modules",127)
        assertNull(CruiseExistingMirror.next(s,result,4000));assertFalse(CruiseExistingMirror.pending(s))
        assertEquals(1,s.optInt("failedRestarts"));assertEquals(0,s.optInt("packSpent"));assertEquals(0,s.optInt("completedInStep"))
        assertEquals(160,MirrorStrategy.parse(plan.plan().steps.first().options.getJSONObject("strategy")).observationBudget)
        s.put("battleRetries",1).put("mirrorFloor",0)
        assertNull(CruiseDefeat.next(s,fail(7000),7000));assertEquals("paused",s.getString("status"))
    }
}
