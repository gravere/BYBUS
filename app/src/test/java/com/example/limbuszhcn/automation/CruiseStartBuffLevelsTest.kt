package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusOpeningGraceInput
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseStartBuffLevelsTest {
    private fun state()=JSONObject().put("status","running")
    private fun card(level:Int=1,cost:Int=10)=JSONObject().put("type","MirrorDungeonStartBuffCardUI")
        .put("instance",11).put("key","mirror_dungeon_5_buffs_title_100").put("select",1)
        .put("selected",true).put("cost",cost).put("level",level).put("level2",3).put("level3",4)
    private fun panel(points:Int=100,spent:Int=10,charged:Boolean=false,owned:Int=500)=JSONObject()
        .put("type","MirrorDungeonStartBuffCardUIPanel").put("instance",21).put("points",points)
        .put("spent",spent).put("starlightCost",spent-points).put("charged",charged).put("purchasable",true)
        .put("ownedStarlight",owned).put("confirm",2).put("chargeToggle",6)
    private fun quote(p:JSONObject,charge:Int=p.getInt("starlightCost"))=p
        .put("purchaseConfirm",5).put("convertRemainingPoints",false)
        .put("quotePoints",p.getInt("points")).put("quoteSpent",p.getInt("spent"))
        .put("quoteStarlightCost",charge)
    private fun frame(p:JSONObject,c:JSONObject,pid:Int=7)=CruiseFrame(
        pid,4,3000,1200,800,(1..6).map{CruiseControl(it,"UI/Button$it",emptyList(),101.0,101.0)},
        "opening",JSONObject().put("models",JSONArray().put(p).put(c)))
    private val upgraded=MirrorStrategy(startBuffs=listOf(100),startBuffLevels=mapOf(100 to 3))
    private val paid=upgraded.copy(spendStartStarlight=true,startStarlightLimit=30)

    @Test fun selectingEnhancementUsesItsOwnedControlAndReadsLevelBeforeConfirming() {
        val s=state()
        val p=panel()
        val c=card()
        assertEquals(4,CruiseStartBuffs.next(s,frame(p,c),upgraded,3000)?.control?.id)
        assertFalse(s.has("startBuffConfirm"))
        c.put("level",3).put("cost",30);p.put("spent",30).put("starlightCost",-70)
        assertEquals("plan_start_buffs_review",CruiseStartBuffs.next(s,frame(p,c),upgraded,4000)?.purpose)
        assertEquals("plan_start_buffs_confirm",CruiseStartBuffs.next(s,frame(quote(p),c),upgraded,5000)?.purpose)
        assertNull(CruiseStartBuffs.next(s,frame(p,c),upgraded,6000))
    }

    @Test fun explicitlyAuthorizedTopUpChecksLiveBalancePreviewAndExactModal() {
        val s=state()
        val c=card(3,110)
        val p=panel(spent=100)
        assertEquals("plan_start_buffs_charge",CruiseStartBuffs.next(s,frame(p,c),paid,3000)?.purpose)
        assertFalse(s.has("startBuffConfirm"))
        p.put("charged",true).put("spent",110).put("starlightCost",10)
        assertEquals("plan_start_buffs_review",CruiseStartBuffs.next(s,frame(p,c),paid,4000)?.purpose)
        assertEquals("plan_start_buffs_confirm",CruiseStartBuffs.next(s,frame(quote(p),c),paid,5000)?.purpose)
        assertEquals(10,s.getJSONObject("startBuffConfirm").getInt("extra"))
        assertEquals("100:3",s.getJSONObject("startBuffConfirm").getString("selection"))
    }

    @Test fun unknownOrMismatchedCostAndUnsolicitedPaidModalAreNotConfirmed() {
        for(mode in listOf("changedQuote","unknownBalance","lowerLimit","disabled","differentPid","noReview","chargeNotice")) {
            val s=state()
            val c=card(3,110)
            val p=panel(spent=110,charged=true)
            if(mode!="noReview")assertEquals("plan_start_buffs_review",CruiseStartBuffs.next(s,frame(p,c),paid,3000)?.purpose)
            quote(p,if(mode=="changedQuote")11 else 10)
            if(mode=="unknownBalance")p.remove("ownedStarlight")
            if(mode=="chargeNotice")p.put("chargeModalVisible",true)
            val strategy=when(mode){
                "lowerLimit"->paid.copy(startStarlightLimit=9)
                "disabled"->paid.copy(spendStartStarlight=false)
                else->paid
            }
            assertNull(mode,CruiseStartBuffs.next(s,frame(p,c,if(mode=="differentPid")8 else 7),strategy,4000))
            assertEquals(mode,"paused",s.getString("status"))
        }
    }

    @Test fun legacyAndExplicitZeroBudgetsCannotSpendAndConfigurationRoundTrips() {
        assertEquals(upgraded,MirrorStrategy.parse(upgraded.json()))
        assertEquals(paid,MirrorStrategy.parse(paid.json()))
        assertEquals(0,MirrorStrategy.parse(JSONObject().put("startBuffs",JSONArray().put(100))).startStarlightBudget)
        assertEquals(0,paid.copy(spendStartStarlight=false).startStarlightBudget)
        assertFalse(paid.toggleStartBuff(100).startBuffLevels.containsKey(100))
        val s=state()
        assertNull(CruiseStartBuffs.next(s,frame(panel(spent=100),card(3,110)),paid.copy(startStarlightLimit=0),3000))
        assertEquals("paused",s.getString("status"))
    }

    @Test fun advancedOpeningSettingsRoundTripInBybusButNotInAalc() {
        val profile=AutomationProfile("test","test",AalcImportKind.Team,0,CruiseTestTeams.imported().data,emptyList())
        val plan=CruisePlanSettings(mirror=true,strategy=paid)
        val file=CruiseConfigExport.build(profile,plan,"winrate",false)
        assertEquals(9,JSONObject(file.text).getInt("version"))
        val restored=AalcImport(JSONObject()).read(CruiseShareCode.encode(file.text).toByteArray(),AalcImportKind.TeamCode)
        assertEquals(paid,CruisePlanSettings.parse(restored.data.getJSONObject("_bybus_plan")).strategy)
        val aalc=CruiseConfigExport.build(profile,plan,"winrate",true)
        assertTrue(aalc.text.contains("opening_bonus: false"))
        assertTrue(aalc.warnings.any{it.contains("BYBUS")})
    }

    @Test fun guestRechecksQuoteOnTheActualInputFrame() {
        val p=panel(spent=110,charged=true)
        val c=card(3,110)
        val evidence=JSONObject().put("extra",10).put("spent",110).put("points",100).put("selection","100:3")
        val request=JSONObject().put("paidOpeningGrace",evidence).put("purpose","plan_start_buffs_review").put("control",2)
        assertTrue(LimbusOpeningGraceInput.matches(request,frame(p,c).raw))
        request.put("purpose","plan_start_buffs_confirm").put("control",5)
        evidence.put("convertRemainingPoints",false)
        quote(p)
        assertTrue(LimbusOpeningGraceInput.matches(request,frame(p,c).raw))
        p.put("quoteStarlightCost",11)
        assertFalse(LimbusOpeningGraceInput.matches(request,frame(p,c).raw))
        p.put("quoteStarlightCost",10).put("convertRemainingPoints",true)
        assertFalse(LimbusOpeningGraceInput.matches(request,frame(p,c).raw))
        p.put("convertRemainingPoints",false);c.put("level",2)
        assertFalse(LimbusOpeningGraceInput.matches(request,frame(p,c).raw))
        c.put("level",3);p.put("ownedStarlight",9)
        assertFalse(LimbusOpeningGraceInput.matches(request,frame(p,c).raw))
    }

    @Test fun missingLevelOrTargetNeverFallsBackToOtherButton() {
        val p=panel()
        val c=card()
        c.remove("level3")
        val s=state()
        assertNull(CruiseStartBuffs.next(s,frame(p,c),upgraded,3000))
        assertFalse(s.has("startBuffConfirm"))
        assertEquals("paused",s.getString("status"))
    }
}
