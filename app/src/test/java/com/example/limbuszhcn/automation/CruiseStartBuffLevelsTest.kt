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
    private val paid=upgraded.copy(spendStartStarlight=true)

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

    @Test fun issue111ExactThirtyPointDifferenceOpensTheGamePreviewWithoutAChargeToggle() {
        val s=state()
        val p=panel(points=60,spent=90,owned=4175).apply { remove("chargeToggle") }
        val cards=listOf(card(1,10),card(1,20).put("instance",12).put("key","mirror_dungeon_5_buffs_title_102"),
            card(1,60).put("instance",13).put("key","mirror_dungeon_5_buffs_title_109"))
        val f=frame(p,cards.first())
        cards.drop(1).forEach { f.raw.getJSONArray("models").put(it) }
        val rule=MirrorStrategy(startBuffs=listOf(100,102,109),spendStartStarlight=true)
        assertEquals("plan_start_buffs_review",CruiseStartBuffs.next(s,f,rule,3000)?.purpose)
        val saved=s.getJSONObject("startBuffConfirm")
        assertEquals("review",saved.getString("phase"))
        assertEquals(30,saved.getInt("extra"))
        val request=JSONObject().put("purpose","plan_start_buffs_review").put("control",2).put("paidOpeningGrace",saved)
        assertTrue(LimbusOpeningGraceInput.matches(request,f.raw))
        saved.remove("directReview")
        assertFalse(LimbusOpeningGraceInput.matches(request,f.raw))
        saved.put("directReview",true)
        p.put("chargeToggle",6)
        assertFalse(LimbusOpeningGraceInput.matches(request,f.raw))
        p.remove("chargeToggle")
        p.put("ownedStarlight",29)
        assertFalse(LimbusOpeningGraceInput.matches(request,f.raw))
        p.put("ownedStarlight",4175)
        p.put("spent",89)
        assertFalse(LimbusOpeningGraceInput.matches(request,f.raw))
        p.put("spent",90)
        quote(p.put("charged",true))
        assertFalse(LimbusOpeningGraceInput.matches(request,f.raw)) // a modal already owns the page
        assertEquals("plan_start_buffs_confirm",CruiseStartBuffs.next(s,f,rule,5000)?.purpose)
        val confirm=JSONObject().put("purpose","plan_start_buffs_confirm").put("control",5)
            .put("paidOpeningGrace",s.getJSONObject("startBuffConfirm"))
        assertTrue(LimbusOpeningGraceInput.matches(confirm,f.raw))
        p.put("charged",false)
        assertFalse(LimbusOpeningGraceInput.matches(confirm,f.raw))
    }

    @Test fun chargeFallbackNeverGuessesAnUnverifiedPreviewOrAutoApprovesAPreexistingModal() {
        for (mode in listOf("wrongAmount","shortBalance","missingFinish","disabled","existingModal")) {
            val s=state()
            val c=card(3,110)
            val p=panel(spent=110).apply { remove("chargeToggle") }
            when(mode) {
                "wrongAmount" -> p.put("starlightCost",11)
                "shortBalance" -> p.put("ownedStarlight",9)
                "missingFinish" -> p.remove("confirm")
                "existingModal" -> quote(p.put("charged",true))
            }
            assertNull(mode,CruiseStartBuffs.next(s,frame(p,c),if(mode=="disabled")upgraded else paid,3000))
            assertFalse(mode,s.has("startBuffConfirm"))
        }
    }

    @Test fun unknownOrMismatchedCostAndUnsolicitedPaidModalAreNotConfirmed() {
        for(mode in listOf("changedQuote","unknownBalance","disabled","differentPid","noReview","chargeNotice")) {
            val s=state()
            val c=card(3,110)
            val p=panel(spent=110,charged=true)
            if(mode!="noReview")assertEquals("plan_start_buffs_review",CruiseStartBuffs.next(s,frame(p,c),paid,3000)?.purpose)
            quote(p,if(mode=="changedQuote")11 else 10)
            if(mode=="unknownBalance")p.remove("ownedStarlight")
            if(mode=="chargeNotice")p.put("chargeModalVisible",true)
            val strategy=when(mode){
                "disabled"->paid.copy(spendStartStarlight=false)
                else->paid
            }
            assertNull(mode,CruiseStartBuffs.next(s,frame(p,c,if(mode=="differentPid")8 else 7),strategy,4000))
            assertEquals(mode,"paused",s.getString("status"))
        }
    }

    @Test fun freeModeCannotSpendAndConfigurationRoundTrips() {
        assertEquals(upgraded,MirrorStrategy.parse(upgraded.json()))
        assertEquals(paid,MirrorStrategy.parse(paid.json()))
        assertFalse(MirrorStrategy.parse(JSONObject().put("startBuffs",JSONArray().put(100))).spendStartStarlight)
        assertFalse(paid.copy(spendStartStarlight=false).spendStartStarlight)
        assertFalse(paid.toggleStartBuff(100).startBuffLevels.containsKey(100))
        val s=state()
        assertNull(CruiseStartBuffs.next(s,frame(panel(spent=100),card(3,110)),paid.copy(spendStartStarlight=false),3000))
        assertEquals("paused",s.getString("status"))
    }

    @Test fun spendingModeAuthorizesTheExactDifferenceNotAFlatSpend() {
        val strategy=upgraded.copy(spendStartStarlight=true)
        val s=state()
        val c=card(3,100150)
        val p=panel(spent=100,owned=120000)
        assertEquals(strategy,MirrorStrategy.parse(strategy.json()))
        assertEquals("plan_start_buffs_charge",CruiseStartBuffs.next(s,frame(p,c),strategy,3000)?.purpose)
        p.put("charged",true).put("spent",100150).put("starlightCost",100050)
        assertEquals("plan_start_buffs_review",CruiseStartBuffs.next(s,frame(p,c),strategy,4000)?.purpose)
        assertEquals("plan_start_buffs_confirm",CruiseStartBuffs.next(s,frame(quote(p),c),strategy,5000)?.purpose)
        assertEquals(100050,s.getJSONObject("startBuffConfirm").getInt("extra"))
        val request=JSONObject().put("purpose","plan_start_buffs_confirm").put("control",5)
            .put("paidOpeningGrace",s.getJSONObject("startBuffConfirm"))
        assertTrue(LimbusOpeningGraceInput.matches(request,frame(p,c).raw))
        p.put("ownedStarlight",100049)
        assertFalse(LimbusOpeningGraceInput.matches(request,frame(p,c).raw))
    }

    @Test fun legacyBudgetDoesNotSilentlyAuthorizeUncappedSpending() {
        assertFalse(MirrorStrategy.parse(JSONObject().put("spendStartStarlight",true)).spendStartStarlight)
        val old=JSONObject().put("spendStartStarlight",true).put("startStarlightLimit",25)
        assertFalse(MirrorStrategy.parse(old).spendStartStarlight)
        assertFalse(paid.json().has("startStarlightLimit"))
        assertTrue(MirrorStrategy.parse(paid.json()).spendStartStarlight)
    }

    @Test fun freeWarningUsesLiveAllowanceAndOnlyAnExactCurrentLevelCost() {
        val p=panel(points=65,spent=65,owned=900)
        val c=card(3,85)
        val frame=frame(p,c)
        val warning=CruiseStartBuffs.startupWarning(frame,upgraded)
        assertNotNull(warning)
        val s=state()
        assertNull(CruiseStartBuffs.next(s,frame,upgraded,3000))
        assertEquals(warning,s.getString("label"))
        assertEquals("paused",s.getString("status"))
        assertNull(CruiseStartBuffs.startupWarning(frame,paid))
        assertNull(CruiseStartBuffs.startupWarning(null,upgraded))
        c.put("level",1)
        assertNull(CruiseStartBuffs.startupWarning(frame,upgraded))
        c.put("level",3).put("cost",65)
        assertNull(CruiseStartBuffs.startupWarning(frame,upgraded))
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
