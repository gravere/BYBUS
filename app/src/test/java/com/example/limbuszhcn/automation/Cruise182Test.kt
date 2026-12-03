package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class Cruise182Test {
    private fun code()=FormationCode.write(Formation("bitset-553",(1..12).map {
        FormationMember(it,10000+it*100+1,if(it<=6)it else 0,List(5){0})
    }))
    private fun frame(vararg models:JSONObject)=CruiseFrame(7,3,3000,1200,800,
        listOf(CruiseControl(2,"Energy/Confirm",emptyList(),100.0,100.0)),"page",JSONObject().put("models",JSONArray(models.toList())))
    private fun stage(n:Int,id:Int=n)=JSONObject().put("type","MainUI.ExpDungeonItem")
        .put("stage",id).put("numberText","%02d".format(n)).put("unlocked",true).put("count",1)
    private fun panel()=JSONObject().put("type","MainUI.ChargeEnkephalinByLunacyPanel")
        .put("purchasedToday",0).put("lunacy",200).put("energyBefore",10).put("energyAfter",144)
        .put("price",26).put("priceText","26").put("dailyLimit",10).put("confirm",2)
    private fun resources(energy:Int,lunacy:Int)=JSONObject().put("type","Cruise.UserResources").put("energy",energy).put("lunacy",lunacy)
    private fun refillStep()=CruisePlanSettings(refill=true).plan().steps.first()

    @Test fun savedTeamsSurviveExpiredSnapshotsAndNewStoreInstances() {
        val dir=Files.createTempDirectory("cruise-teams").toFile()
        try {
            val row=JSONArray().put(JSONObject().put("id",2).put("code",code()).put("name","流血 · 呼吸"))
            AutomationStore(dir).write("formations.json",JSONObject().put("schema",1).put("capturedAt",1).put("formations",row))
            AutomationStore(dir).write("snapshot.json",JSONObject().put("schema",1).put("capturedMs",1).put("status","game_not_foreground"))
            val restored=AutomationStore(dir)
            assertEquals("流血 · 呼吸",restored.savedGameTeams()!!.getJSONObject(0).getString("name"))
            restored.syncGameTeams(restored.savedGameTeams()!!)
            assertEquals("流血 · 呼吸",restored.profiles().single().name)
            row.getJSONObject(0).put("name","烧伤")
            restored.syncGameTeams(row)
            assertEquals("烧伤",restored.profiles().single().name)
            val p=restored.profiles().single()
            assertThrows(IllegalArgumentException::class.java){restored.update(p.id,"我的队伍",p.configuration,CruisePlanSettings())}
            row.getJSONObject(0).put("name","沉沦");restored.syncGameTeams(row)
            assertEquals("沉沦",restored.profiles().single().name)
        } finally {dir.deleteRecursively()}
    }
    @Test fun manualStageUsesDisplayedNumberNotVisibleListIndexOrLargestId() {
        val f=frame(stage(8,14),stage(9,15),stage(10,16))
        assertEquals(15,CruiseDaily.selected(f,true,9)!!.getInt("stage"))
        assertNull(CruiseDaily.selected(f,true,1))
        val unidentified=stage(8,14).apply{remove("numberText")}
        assertNull(CruiseDaily.selected(frame(unidentified),true,1))
        assertEquals(5,CruisePlanSettings(daily=true,expStage=5,expContinuous=true).plan().steps.first().options.getInt("stageNumber"))
    }
    @Test fun continuousBatchUsesGameLimitsAndDoesNotExceedRemainingWork() {
        val c=JSONObject().put("minCount",1).put("maxCount",6)
        assertEquals(6,CruiseDaily.batch(10,true,c,JSONObject()))
        assertEquals(4,CruiseDaily.batch(4,true,c,JSONObject()))
        assertEquals(1,CruiseDaily.batch(10,false,c,JSONObject()))
        assertNull(CruiseDaily.batch(10,true,null,JSONObject()))
        c.put("minCount",3)
        assertNull(CruiseDaily.batch(2,true,c,JSONObject()))
    }
    @Test fun changedCountersCanClickTheSamePlusButtonAgainButUnchangedOnesCannot() {
        val stage=stage(1).put("counter",44).put("count",1)
        val counter=JSONObject().put("type","MainUI.ContMineCounterUI").put("instance",44)
            .put("openState",true).put("count",1).put("minCount",1).put("maxCount",6).put("increase",2)
        val f=frame(stage,counter);val s=JSONObject()
        assertNotNull(CruiseDaily.setCount(s,f,stage,3,1000))
        assertNull(CruiseDaily.setCount(s,f,stage,3,2000))
        stage.put("count",2);counter.put("count",2)
        assertNotNull(CruiseDaily.setCount(s,f,stage,3,3000))
    }
    @Test fun batchModulePriceMustMatchBothCountAndUnitCost() {
        val form=JSONObject().put("stage",16).put("cost",60).put("usesModules",false).put("dailyKind","exp")
        val s=stage(10,16).put("cost",9).put("unitCost",3).put("usesModules",true).put("count",3)
        assertTrue(CruisePlanRunner.dailyCostMatches(form,frame(s),16,9,true,3))
        assertFalse(CruisePlanRunner.dailyCostMatches(form,frame(s),16,9,true,2))
        s.put("cost",6)
        assertFalse(CruisePlanRunner.dailyCostMatches(form,frame(s),16,9,true,3))
    }
    @Test fun refillSettlesWhenTheGameClosesItsPurchasePanel() {
        val s=JSONObject().put("status","running")
        assertNotNull(CruiseEnergy.refill(s,frame(panel(),resources(10,200)),refillStep(),1000))
        assertNull(CruiseEnergy.refill(s,frame(resources(144,174)),refillStep(),4000))
        assertEquals(1,s.getInt("refillsUsed"));assertEquals(26,s.getInt("lunacyUsed"))
        assertEquals(1,s.getInt("planStep"));assertFalse(s.has("planTransaction"))
    }
    @Test fun partialGlobalResourcesDoNotHideValidValuesInThePurchasePanel() {
        val s=JSONObject().put("status","running")
        val partial=JSONObject().put("type","Cruise.UserResources").put("modules",10)
        assertNotNull(CruiseEnergy.refill(s,frame(panel(),partial),refillStep(),1000))
        val paid=panel().put("energyBefore",144).put("lunacy",174).put("purchasedToday",1)
        assertNull(CruiseEnergy.refill(s,frame(paid,partial),refillStep(),4000))
        assertEquals(1,s.getInt("refillsUsed"));assertEquals(26,s.getInt("lunacyUsed"))
    }
    @Test fun energyChangeWithoutAnActualLunacyChargeDoesNotClaimSuccessOrRetry() {
        val s=JSONObject().put("status","running")
        CruiseEnergy.refill(s,frame(panel(),resources(10,200)),refillStep(),1000)
        assertNull(CruiseEnergy.refill(s,frame(panel(),resources(144,200)),refillStep(),5000))
        assertEquals(0,s.optInt("refillsUsed"));assertTrue(s.has("planTransaction"))
        assertNull(CruiseEnergy.refill(s,frame(panel(),resources(144,200)),refillStep(),122_000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun priceMismatchAndInsufficientBudgetNeverCreateATransaction() {
        for(p in listOf(panel().put("price",52),panel().put("price",52).put("priceText","52"))) {
            val s=JSONObject()
            assertNull(CruiseEnergy.refill(s,frame(p,resources(10,200)),refillStep(),1000))
            CruiseEnergy.refill(s,frame(p,resources(10,200)),refillStep(),5000)
            assertFalse(s.has("planTransaction"));assertEquals("paused",s.getString("status"))
        }
    }
    @Test fun reorderedGameSlotsUseTheirActualFormationId() {
        val s=JSONObject().put("teamSnapshot",JSONObject().put("team_number",3))
        val slot=JSONObject().put("type","MainUI.FormationUIDeckToggle").put("index",0).put("formationId",2).put("selected",true)
        assertTrue(CruiseTeamApply.matches(s,frame(slot)))
        slot.put("formationId",0)
        assertFalse(CruiseTeamApply.matches(s,frame(slot)))
    }
    @Test fun switchingTeamsWaitsForFreshModelsBeforeImporting() {
        val s=JSONObject().put("teamSnapshot",JSONObject().put("_gameFormationId",2).put("team_code",code()))
        val slot=JSONObject().put("type","MainUI.FormationUIDeckToggle").put("formationId",2)
            .put("selected",false).put("select",2)
        val f=frame(slot).copy(elapsed=1000);val m=JSONObject().put("instance",9).put("deckCode",2)
        assertNotNull(CruiseTeamApply.next(s,f,m,1000))
        slot.put("selected",true)
        assertNull(CruiseTeamApply.next(s,f,m,1500))
        assertNotEquals("paused",s.optString("status"))
        assertNotNull(CruiseTeamApply.next(s,f.copy(generation=4,elapsed=3000),m,3000))
    }
    @Test fun unchangedTeamSelectionIsNotClickedAgainOrImportedIntoAnotherSlot() {
        val s=JSONObject().put("teamSnapshot",JSONObject().put("_gameFormationId",2).put("team_code",code()))
        val slot=JSONObject().put("type","MainUI.FormationUIDeckToggle").put("formationId",2)
            .put("selected",false).put("select",2)
        val f=frame(slot).copy(elapsed=1000);val m=JSONObject().put("instance",9).put("deckCode",2)
        assertNotNull(CruiseTeamApply.next(s,f,m,1000))
        assertNull(CruiseTeamApply.next(s,f.copy(generation=4,elapsed=3000),m,3000))
        assertFalse(s.has("verifiedGameSlot"))
        assertNull(CruiseTeamApply.next(s,f.copy(generation=5,elapsed=122_000),m,122_000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun aContinuousRunDropdownIsClosedOnlyOnceBeforeEntering() {
        val item=stage(1).put("counter",44).put("enter",3).put("count",3)
            .put("usesModules",true).put("unitCost",3).put("cost",9)
        val counter=JSONObject().put("type","MainUI.ContMineCounterUI").put("instance",44)
            .put("openState",true).put("count",3).put("minCount",1).put("maxCount",3).put("toggle",2)
        val f=frame(item,counter).copy(controls=listOf(CruiseControl(2,"Daily/Counter/Arrow",emptyList(),100.0,100.0,"daily_counter_toggle"),
            CruiseControl(3,"Daily/Enter",emptyList(),200.0,200.0)))
        val s=JSONObject().put("status","running").put("plan",CruisePlanSettings(daily=true,exp=3,thread=0,expContinuous=true).plan().json())
            .put("jobScene","page").put("jobSceneSince",1000).put("jobGeneration",1)
        assertEquals(2,CruisePlanRunner.next(s,f,3000)?.control?.id)
        assertNull(CruisePlanRunner.next(s,f.copy(generation=4),5000))
        counter.put("openState",false)
        assertEquals(3,CruisePlanRunner.next(s,f.copy(generation=5),6000)?.control?.id)
        assertEquals(3,s.getInt("selectedBatch"))
    }
}
