package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseEgoTest {
    @Test fun unchangedGeometryWithFreshCaptureCanConfirmFocusedTarget() {
        val s=state();CruiseBattle.next(s,frame(),1000)
        s.getJSONObject("egoIntent").put("phase","chaining").put("chainSent",12)
        val f=frame().copy(elapsed=2000,controls=frame().controls+CruiseControl(22,"Enemy/Slot",emptyList(),500.0,150.0,"battle_defense_target"))
        val b=f.raw.getJSONObject("battle");b.put("selectedAll",false)
        b.put("defenseTargets",JSONArray().put(JSONObject().put("action",40).put("control",22)))
        b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0).getJSONArray("candidates").getJSONObject(0)
            .put("equippedKnown",true).put("equipped",true).put("equippedMode","Awakening").put("equippedSlot",12)
        assertEquals("battle_ego_target",CruiseBattle.next(s,f,2000)?.purpose)
    }
    @Test fun closedEgoPopupRetriesOnlyTwiceAndRequiresFreshObservation() {
        val s=state();CruiseBattle.next(s,frame(),1000)
        assertNull(CruiseBattle.next(s,frame(),2500))
        assertEquals("battle_ego_open",CruiseBattle.next(s,frame().copy(elapsed=2500),2500)?.purpose)
        assertEquals("battle_ego_open",CruiseBattle.next(s,frame().copy(elapsed=4000),4000)?.purpose)
        assertNull(CruiseBattle.next(s,frame().copy(elapsed=5500),5500))
        assertNull(CruiseBattle.next(s,frame().copy(elapsed=12501),12501))
        assertEquals("paused",s.optString("status"))
        assertEquals(2,s.getJSONObject("egoIntent").optInt("openRetries"))
    }
    @Test fun repeatedlyRejectedChainInputDoesNotRetryForever() {
        val s=state();CruiseBattle.next(s,frame(),1000)
        s.getJSONObject("egoIntent").put("phase","chaining")
        s.put("pending",JSONObject().put("purpose","battle_ego_slot"))
        repeat(6){CruiseEgo.receipt(s,JSONObject().put("attempted",false).put("delivered",false).put("reason","occluded"))}
        assertNull(CruiseBattle.next(s,frame(2),2000))
        assertEquals("paused",s.optString("status"))
        assertTrue(s.optString("label").contains("受阻"))
        s.put("status","running")
        CruiseEgo.resumed(s,3000,2)
        CruiseBattle.next(s,frame(3),3200)
        assertEquals("running",s.optString("status"))
        assertEquals(0,s.getJSONObject("egoIntent").optInt("rejectedInputs"))
    }
    @Test fun ordinaryBattleRejoinsSavedSkillsAfterEquippingEgoWithoutRerunningAutoSelect() {
        val s=state();val initial=frame()
        fun chain(control:Int,selected:Int=control,skill:Int=1010101,action:Int=30)=JSONObject().put("action",action)
            .put("selectedControl",selected).put("choices",JSONArray().put(JSONObject().put("control",control).put("skill",skill)))
        initial.raw.getJSONObject("battle").getJSONObject("ego").put("focused",false)
            .put("chain",JSONArray().put(chain(12)).put(chain(20,skill=1020101,action=31)))
        assertEquals("battle_ego_open",CruiseBattle.next(s,initial,1000)?.purpose)
        CruiseBattle.next(s,frame(2,true),2000)
        s.getJSONObject("egoIntent").put("phase","confirming")
        val live=frame(3).copy(controls=frame().controls+listOf(13,20).map{CruiseControl(it,"BattleUI/$it",emptyList(),100.0,100.0,"battle_ego_slot")})
        val battle=live.raw.getJSONObject("battle");val ego=battle.getJSONObject("ego")
        battle.put("selectedAll",true)
        ego.put("focused",false).put("chain",JSONArray().put(chain(13,12,2010711)).put(chain(20,skill=1020101,action=31)))
        val slot=ego.getJSONArray("slots").getJSONObject(0)
        slot.getJSONArray("candidates").getJSONObject(0).put("equippedKnown",true).put("equipped",true)
            .put("equippedMode","Awakening").put("equippedSlot",13).put("equippedSkill",2010711)
        assertEquals(13,CruiseBattle.next(s,live,2500)?.control?.id)
        assertNull(CruiseBattle.next(s,live.copy(generation=4),2800)) // Delivered input is not replayed.
        slot.put("selected",20107);battle.put("selectedAll",false)
        ego.getJSONArray("chain").getJSONObject(0).put("selectedControl",13)
        ego.getJSONArray("chain").getJSONObject(1).put("selectedControl",0)
        assertEquals(20,CruiseBattle.next(s,live.copy(generation=5),3000)?.control?.id)
        val request=JSONObject().put("purpose","battle_ego_slot").put("control",20).put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,live.raw,request))
        ego.getJSONArray("chain").getJSONObject(1).getJSONArray("choices").getJSONObject(0).put("skill",1020102)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,live.raw,request)) // Same pooled view, different skill.
        ego.getJSONArray("chain").getJSONObject(1).getJSONArray("choices").getJSONObject(0).put("skill",1020101)
        ego.getJSONArray("chain").getJSONObject(1).put("selectedControl",20);battle.put("selectedAll",true)
        assertNull(CruiseBattle.next(s,live.copy(generation=6),3500))
        assertEquals("start",CruiseBattle.next(s,live.copy(generation=7),4000)?.purpose)
    }
    @Test fun unavailableEgoRestoresOrdinaryChainBeforeAllowingStart() {
        val s=state();val initial=frame()
        val row=JSONObject().put("action",30).put("selectedControl",12).put("choices",JSONArray()
            .put(JSONObject().put("control",12).put("skill",1010101)))
        initial.raw.getJSONObject("battle").getJSONObject("ego").put("focused",false).put("chain",JSONArray().put(row))
        CruiseBattle.next(s,initial,1000)
        s.getJSONObject("egoIntent").put("phase","restoring").put("restoreSent",true)
        val live=frame(2,ok=false).copy(controls=listOf(CruiseControl(12,"BattleUI/12",emptyList(),100.0,100.0,"battle_ego_slot")))
        val b=live.raw.getJSONObject("battle");b.put("selectedAll",false)
        b.getJSONObject("ego").put("focused",false).put("chain",JSONArray().put(JSONObject(row.toString()).put("selectedControl",0)))
        assertEquals("battle_ego_slot",CruiseBattle.next(s,live,2000)?.purpose)
        assertTrue(s.has("egoIntent"));assertEquals("restoring",s.getJSONObject("egoIntent").getString("phase"))
        val request=JSONObject().put("purpose","battle_ego_slot").put("control",12).put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,live.raw,request))
        assertNull(CruiseBattle.next(s,live.copy(generation=3),2300))
        b.put("selectedAll",true)
        b.getJSONObject("ego").getJSONArray("chain").getJSONObject(0).put("selectedControl",12)
        CruiseBattle.next(s,live.copy(generation=4),2700)
        assertFalse(s.has("egoIntent"));assertEquals("skipped",s.getJSONObject("egoLedger").getJSONObject("done").getString("0"))
    }
    @Test fun unassignedPreviewSkillTypeUsesExplicitModeNotSelectionHighlight() {
        val s=state();CruiseBattle.next(s,frame(),1000);CruiseBattle.next(s,frame(2,true),2000)
        val preview=frame(3,true)
        val choice=preview.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("choices").getJSONObject(0)
        choice.put("equipReady",true).put("mode","Unknown").put("previewOverclock",false)
        assertEquals("battle_ego_confirm",CruiseBattle.next(s,preview,2500)?.purpose)
        val request=JSONObject().put("purpose","battle_ego_confirm").put("control",11).put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,request))
        choice.put("previewOverclock",true)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,request))
        choice.remove("previewOverclock")
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,request))
    }
    @Test fun previewNeedsOneConfirmedSecondTapAndDoesNotRepeatWhileClosing() {
        val s=state();CruiseBattle.next(s,frame(),1000);CruiseBattle.next(s,frame(2,true),2000)
        val preview=frame(3,true)
        val choice=preview.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("choices").getJSONObject(0)
        choice.put("equipReady",true).put("mode","Awakening")
        assertEquals("battle_ego_confirm",CruiseBattle.next(s,preview,2500)?.purpose)
        val request=JSONObject().put("purpose","battle_ego_confirm").put("control",11)
            .put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,request))
        assertNull(CruiseBattle.next(s,preview.copy(generation=4),3000))
        choice.put("mode","StableOverclock")
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,request))
        assertNull(CruiseBattle.next(s,frame(5,false,20107),3500))
        assertEquals("start",CruiseBattle.next(s,frame(6,false,20107),4000)?.purpose)
    }
    @Test fun openingSelectorMayHideOperationLayerWithoutLosingThePendingChoice() {
        val s=state().put("phaseSince",0)
        assertEquals("battle_ego_open",CruiseBattle.next(s,frame(),1000)?.purpose)
        val hidden=frame(2).copy(controls=emptyList(),raw=JSONObject().put("battle",JSONObject().put("active",false)))
        assertNull(CruiseBattle.next(s,hidden,7200))
        assertEquals("running",s.getString("status"));assertTrue(s.has("egoIntent"))
        val popup=frame(3,true).copy(controls=frame(3,true).controls.filter{it.role=="battle_ego_choice"})
        assertEquals("battle_ego_select",CruiseBattle.next(s,popup,7500)?.purpose)
        assertNull(CruiseBattle.next(s,hidden.copy(generation=4),16000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun openingSelectorWaitsForCardsAndKnownCostsInsteadOfRestoring() {
        val s=state();CruiseBattle.next(s,frame(),1000)
        val empty=frame(2,true)
        empty.raw.getJSONObject("battle").getJSONObject("ego").put("choices",JSONArray())
        assertNull(CruiseBattle.next(s,empty,2000))
        assertEquals("opening",s.getJSONObject("egoIntent").getString("phase"))
        val unknown=frame(3,true)
        unknown.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("choices").getJSONObject(0)
            .getJSONObject("awakening").put("known",false)
        assertNull(CruiseBattle.next(s,unknown,2500))
        assertNull(CruiseBattle.next(s,frame(4,true).copy(controls=emptyList()),3000))
        assertEquals("opening",s.getJSONObject("egoIntent").getString("phase"))
        assertEquals("battle_ego_select",CruiseBattle.next(s,frame(5,true),3500)?.purpose)
        val stalled=state();CruiseBattle.next(stalled,frame(),1000)
        CruiseBattle.next(stalled,empty,10000)
        assertEquals("paused",stalled.getString("status"))
    }
    @Test fun animationIsRoutedWhileTheOperationBarIsHiddenAndDoesNotResetUsage() {
        val s=state().put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1)),AutomationBudget()).json())
        s.put("battleOptions",CruiseBattleOptions(accelerateEgo=true).json()).put("egoLedger",JSONObject().put("round",1))
        val f=frame().copy(controls=listOf(CruiseControl(77,"EGO/View",emptyList(),300.0,300.0,"battle_ego_hold")))
        f.raw.getJSONObject("battle").put("active",false).put("egoAnimation",77)
        assertEquals("battle_ego_speed",CruisePlanRunner.next(s,f,2000)?.purpose)
        assertTrue(s.has("egoLedger"))
    }
    @Test fun observedMapResetsPerBattleLimitsEvenWhenTheControllerIsReused() {
        val s=state().put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Battle,1)),AutomationBudget()).json())
        CruiseEgo.next(s,frame(),1000)
        s.getJSONObject("egoLedger").getJSONObject("uses").put("0",1)
        val map=frame(2).copy(controls=emptyList(),scene="map",raw=JSONObject()
            .put("models",JSONArray().put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager"))))
        CruisePlanRunner.next(s,map,2000)
        assertFalse(s.has("egoLedger"));assertFalse(s.has("egoIntent"))
        assertEquals("battle_ego_open",CruiseEgo.next(s,frame(3),3000).action?.purpose)
    }
    @Test fun guestRejectsChangedRoundOrResourceBeforeTouch() {
        val s=state();val f=frame();CruiseBattle.next(s,f,1000)
        val request=JSONObject().put("purpose","battle_ego_open").put("control",10).put("holdMs",600)
            .put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,f.raw,request))
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,frame(round=2).raw,request))
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,frame(ok=false).raw,request))
        request.put("holdMs",1100)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,f.raw,request))
    }
    @Test fun equippedEgoWithoutConfirmedTargetCannotStartRound() {
        val s=state();CruiseBattle.next(s,frame(),1000);CruiseBattle.next(s,frame(2,true),2000)
        val f=frame(3,false,20107);f.raw.getJSONObject("battle").put("selectedAll",false).put("endEnabled",false)
        assertNull(CruiseBattle.next(s,f,3000));assertTrue(s.has("egoIntent"))
    }
    @Test fun rejectedSelectionRetainsPopupOwnershipAndRechecksResources() {
        val s=state();CruiseBattle.next(s,frame(),1000);CruiseBattle.next(s,frame(2,true),2000)
        s.put("pending",JSONObject().put("purpose","battle_ego_select"))
        assertTrue(CruiseEgo.receipt(s,JSONObject().put("attempted",false).put("delivered",false)))
        assertEquals("battle_ego_restore",CruiseBattle.next(s,frame(3,true,ok=false),3000)?.purpose)
        assertEquals("running",s.optString("status"))
    }
    private val rule=CruiseEgoRule(10101,20107,themes=setOf(101),toTurn=3)
    private fun candidate(ok:Boolean=true)=JSONObject().put("id",20107)
        .put("awakening",JSONObject().put("known",true).put("available",ok).put("sanityAfter",25).put("friendlyFire",false))
    private fun state(r:CruiseEgoRule=rule)=JSONObject().put("status","running").put("battlePhase","selecting")
        .put("battleOptions",CruiseBattleOptions(egoRules=listOf(r)).json())
    private fun frame(g:Long=1,open:Boolean=false,selected:Int=0,round:Int=1,ok:Boolean=true,theme:Int=101,defense:Boolean=false):CruiseFrame {
        val slot=JSONObject().put("action",30).put("identity",10101).put("portrait",10).put("holdMs",600)
            .put("restore",12).put("selected",selected).put("mode","Awakening").put("candidates",JSONArray().put(candidate(ok)))
        val choice=JSONObject(candidate(ok).toString()).put("action",30).put("ego",20107).put("control",11).put("holdMs",700)
        val ego=JSONObject().put("open",open).put("encounterKnown",true).put("focused",true).put("theme",theme)
            .put("slots",JSONArray().put(slot)).put("choices",JSONArray().apply{if(open)put(choice)})
        val battle=JSONObject().put("active",true).put("supported",true).put("turnKnown",true).put("controllerId",1).put("round",round)
            .put("selectedAll",true).put("endEnabled",true).put("ego",ego)
            .put("defenseSlots",JSONArray().put(JSONObject().put("action",30).put("targetAction",40).put("selectedDefense",defense)))
        val controls=listOf(1 to "battle_winrate",2 to "battle_start",10 to "battle_defense_portrait",11 to "battle_ego_choice",12 to "battle_ego_restore")
            .map{CruiseControl(it.first,"BattleUI/${it.first}",emptyList(),100.0,100.0,it.second)}
        return CruiseFrame(1,g,g*1000,1200,800,controls,"battle",JSONObject().put("battle",battle))
    }
    @Test fun specifiedEgoMustBeObservedBeforeStartingAndDoesNotRepeatAfterPause() {
        val s=state()
        assertEquals("battle_ego_open",CruiseBattle.next(s,frame(),1000)?.purpose)
        assertEquals("battle_ego_select",CruiseBattle.next(s,frame(2,true),2000)?.purpose)
        // Restart/pause keeps the in-flight intent; no second portrait hold is issued.
        val resumed=JSONObject(s.toString());CruiseEgo.resumed(resumed,2500,2)
        assertNull(CruiseBattle.next(resumed,frame(3,false,20107),3000))
        assertEquals("start",CruiseBattle.next(resumed,frame(4,false,20107),4000)?.purpose)
        CruiseEgo.transitioned(resumed);CruiseEgo.transitioned(resumed)
        assertEquals(1,resumed.getJSONObject("egoLedger").getJSONObject("uses").getInt("0"))
        assertEquals("start",CruiseBattle.next(resumed,frame(5,round=2),5000)?.purpose)
    }
    @Test fun unsupportedResourcesThemeFriendlyFireAndDefenseKeepOrdinarySelection() {
        assertEquals("start",CruiseBattle.next(state(),frame(ok=false),1000)?.purpose)
        assertEquals("start",CruiseBattle.next(state(),frame(theme=102),1000)?.purpose)
        assertEquals("start",CruiseBattle.next(state(),frame(defense=true),1000)?.purpose)
        assertFalse(rule.matches(1,null,true))
        assertFalse(rule.copy(encounter=CruiseEgoEncounter.Focused).matches(1,101,null))
        val c=candidate();c.getJSONObject("awakening").put("friendlyFire",true)
        assertFalse(CruiseEgo.usable(c,rule));assertTrue(CruiseEgo.usable(c,rule.copy(allowFriendlyFire=true)))
        c.getJSONObject("awakening").put("sanityAfter",-1)
        assertFalse(CruiseEgo.usable(c,rule.copy(allowFriendlyFire=true)))
        assertFalse(CruiseEgo.usable(c,rule.copy(mode=CruiseEgoMode.StableOverclock)))
    }
    @Test fun resourceChangeAfterOpeningRestoresOrdinarySkillInsteadOfSelectingAnotherEgo() {
        val s=state();CruiseBattle.next(s,frame(),1000)
        assertEquals("battle_ego_restore",CruiseBattle.next(s,frame(2,true,ok=false),2000)?.purpose)
        assertEquals("start",CruiseBattle.next(s,frame(3),3000)?.purpose)
        assertFalse(s.has("egoIntent"));assertEquals("running",s.optString("status"))
    }
    @Test fun deliveredTouchWithoutSelectionNeverStartsAndHasBoundedWait() {
        val s=state();CruiseBattle.next(s,frame(),1000);CruiseBattle.next(s,frame(2,true),2000)
        assertNull(CruiseBattle.next(s,frame(3),3000))
        assertNull(CruiseBattle.next(s,frame(11),11000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun accelerationRequiresEnabledOptionAndMatchingLiveAnimationOwner() {
        val s=state();val f=frame().copy(controls=listOf(CruiseControl(77,"EGO/View",emptyList(),300.0,300.0,"battle_ego_hold")))
        f.raw.getJSONObject("battle").put("egoAnimation",77)
        assertNull(CruiseEgo.acceleration(s,f))
        s.put("battleOptions",CruiseBattleOptions(accelerateEgo=true).json())
        assertEquals(900,CruiseEgo.acceleration(s,f)?.holdMs)
        f.raw.getJSONObject("battle").put("egoAnimation",78)
        assertNull(CruiseEgo.acceleration(s,f))
    }
    @Test fun newFeaturesRoundTripThroughExportShareAndImport() {
        val profile=AutomationProfile("test","测试",AalcImportKind.Team,1,CruiseTestTeams.imported().data,emptyList())
        val plan=CruisePlanSettings(mirror=true,battleOptions=CruiseBattleOptions(egoRules=listOf(rule.copy(mode=CruiseEgoMode.StableOverclock,allowFriendlyFire=true)),accelerateEgo=true),
            strategy=MirrorStrategy(fusionGoals=listOf(CruiseFusionGoal(9174,2,"Sinking",2))))
        val file=CruiseConfigExport.build(profile,plan,"winrate",false)
        assertEquals(7,JSONObject(file.text).getInt("version"))
        for(text in listOf(file.text,CruiseShareCode.encode(file.text))) {
            val result=AalcImport(JSONObject()).read(text.toByteArray())
            assertEquals(plan,CruisePlanSettings.parse(result.data.getJSONObject("_bybus_plan")))
        }
        val aalc=CruiseConfigExport.build(profile,plan,"winrate",true)
        assertTrue(aalc.warnings.any{it.contains("E.G.O")});assertTrue(aalc.warnings.any{it.contains("目标合成")})
        assertTrue(aalc.text.contains("do_not_fuse: true"))
    }
}
