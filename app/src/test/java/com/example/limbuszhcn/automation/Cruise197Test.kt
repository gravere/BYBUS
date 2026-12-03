package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise197Test {
    private val settings=CruisePlanSettings(mirror=true,hard=true,constraints=0,mirrorRuns=2,saveRewards=false,weeklyBonus=0,maxModules=10)
    private val step=settings.plan().steps.single()
    private fun state()=JSONObject().put("status","running").put("plan",settings.plan().json())
    private fun summary(page:Int)=JSONObject().put("type",CruiseMirrorSummary.TYPE).put("instance",42)
        .put("page",page).put("lastPage",5).put("nextAvailable",page<5).put("next",2).put("confirm",3)
    private fun frame(vararg models:JSONObject)=CruiseFrame(7,3,3000,1200,800,(2..3).map{
        CruiseControl(it,"[Canvas]MirrorDungeonPanels/MirrorDungeonFinishedPanel/Button$it",emptyList(),100.0,100.0)
    },"summary",JSONObject().put("models",JSONArray(models.toList())))
    @Test fun finalSummaryConfirmsEvenAfterGameHasClearedItsSave() {
        val s=state()
        val f=frame(summary(5),JSONObject().put("type","Cruise.MirrorSave").put("running",false).put("cleared",false))
        assertEquals(3,CruiseMirror.next(s,f,step,3000)?.control?.id)
        assertFalse(s.has("mirrorRewardTx"));assertEquals(0,s.optInt("completedInStep"))
        assertNull(CruiseMirror.next(s,f,step,4000))
    }
    @Test fun summaryAdvancesWithThePageEvenWhenControlAndSceneStayTheSame() {
        val s=state()
        assertEquals(2,CruiseMirrorSummary.next(s,frame(summary(3)),step,3000)?.control?.id)
        assertNull(CruiseMirrorSummary.next(s,frame(summary(3)),step,3500))
        assertEquals(2,CruiseMirrorSummary.next(s,frame(summary(4)).copy(generation=4),step,4000)?.control?.id)
        assertEquals(3,CruiseMirrorSummary.next(s,frame(summary(5)).copy(generation=5),step,5000)?.control?.id)
    }
    @Test fun unknownSummaryDoesNotGuessOrSpend() {
        for(p in listOf(summary(5).apply{remove("lastPage")},summary(5).put("nextAvailable",true))) {
            val s=state();assertNull(CruiseMirrorSummary.next(s,frame(p),step,3000))
            assertEquals(0,s.optInt("completedInStep"));assertFalse(s.has("mirrorRewardTx"))
        }
        val s=state();val f=frame(summary(5))
        assertNull(CruiseMirrorSummary.next(s,f.copy(controls=f.controls.map{it.copy(path="Unrelated/Button")}),step,3000))
    }
    @Test fun existingFinishedRunIsNotMistakenForNoRunWhenSaveHasReset() {
        val s=state()
        s.getJSONObject("plan").getJSONArray("steps").getJSONObject(0)
            .getJSONObject("options").put("existingMirror",ExistingMirrorAction.Discard.name)
        val f=frame(summary(5),JSONObject().put("type","Cruise.MirrorSave").put("running",false).put("hard",false))
        assertEquals(3,CruiseExistingMirror.next(s,f,3000)?.control?.id)
        assertFalse(s.optBoolean("existingMirrorChecked"))
        assertFalse(s.has("mirrorRewardTx"))
    }
    @Test fun secondRoundKeepsLedgerButDiscardsFirstRoundSceneState() {
        val s=state().put("modulesUsed",5).put("weeklyBonusesUsed",0)
        val keys=listOf("mirrorSummaryPage","mirrorClearedFloor","themeSelection","themeDecision","shopVisit","shopProgress","constraintSelection","formationSelection","verifiedGameSlot")
        keys.forEach{s.put(it,1)}
        CruisePlanRunner.finishStep(s,step)
        assertEquals(0,s.optInt("planStep"));assertEquals(1,s.getInt("completedInStep"))
        assertEquals(5,s.getInt("modulesUsed"));assertEquals(0,s.getInt("weeklyBonusesUsed"))
        keys.forEach{assertFalse(it,s.has(it))}
    }
    @Test fun transientNameFailureCannotReplaceAValidSameFormationName() {
        val parts=JSONArray().put(JSONObject().put("k",4).put("v",28))
        val old=AutomationProfile("one","破裂",AalcImportKind.Team,1,JSONObject().put("_gameNameParts",parts),emptyList())
        val row=JSONObject().put("id",1).put("nameParts",parts)
        for(name in listOf("未知","Unknown","未知·未知","未知 · 未知","")) {
            row.put("name",name)
            assertEquals("破裂",FormationNames.resolve(row,old))
            assertEquals("编队 2",FormationNames.resolve(row,null))
        }
        assertEquals("燃烧",FormationNames.resolve(row.put("name","燃烧"),old))
        assertEquals("破裂",FormationNames.resolve(row.put("namesReady",false),old))
    }
}
