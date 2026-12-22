package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusTeamCodeWriter
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise191Test {
    @Test fun openingUsesOnlyRosterPointsAndRechecksTheConfirmationQuote() {
        val panel=JSONObject().put("type","MirrorDungeonStartBuffCardUIPanel").put("charged",false)
            .put("points",65).put("spent",0).put("starlightCost",-65).put("purchasable",true).put("confirm",4)
        fun card(id:Int,cost:Int,control:Int)=JSONObject().put("type","MirrorDungeonStartBuffCardUI")
            .put("key","mirror_dungeon_5_buffs_title_$id").put("instance",control).put("select",control)
            .put("cost",cost).put("selected",false)
        val a=card(100,10,1);val b=card(103,20,2);val c=card(104,30,3)
        val s=state();val f=frame(panel,a,b,c);val strategy=MirrorStrategy()
        assertEquals(1,CruiseStartBuffs.next(s,f,strategy,3000)?.control?.id)
        a.put("selected",true);panel.put("spent",10)
        assertEquals(2,CruiseStartBuffs.next(s,f,strategy,4000)?.control?.id)
        b.put("selected",true);c.put("selected",true);panel.put("spent",60)
        assertEquals(4,CruiseStartBuffs.next(s,f,strategy,5000)?.control?.id)
        s.remove("planNavigation");panel.put("purchaseConfirm",5).put("convertRemainingPoints",false).put("quotePoints",65).put("quoteSpent",60).put("quoteStarlightCost",-5)
        assertEquals(5,CruiseStartBuffs.next(s,f,strategy,6000)?.control?.id)
        s.remove("planNavigation");s.remove("startBuffConfirm");panel.put("quoteStarlightCost",1)
        assertNull(CruiseStartBuffs.next(s,f,strategy,7000));assertEquals("paused",s.getString("status"))
    }
    @Test fun openingNeverUsesAnUnknownOrChargedBudgetAndSettingsRoundTrip() {
        val s=state();val p=JSONObject().put("type","MirrorDungeonStartBuffCardUIPanel").put("charged",true)
        assertNull(CruiseStartBuffs.next(s,frame(p),MirrorStrategy(),3000));assertEquals("paused",s.getString("status"))
        val strategy=MirrorStrategy(startBuffs=listOf(103,100))
        assertEquals(strategy,MirrorStrategy.parse(strategy.json()))
        assertTrue(runCatching{MirrorStrategy(startBuffs=listOf(100,100))}.isFailure)
    }
    @Test fun freshMirrorRosterIsNotMistakenForAnExistingNormalRun() {
        val saved=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",true)
            .put("hard",false).put("cleared",false).put("ended",false).put("theme",0).put("floor",0).put("clearedFloor",-1)
        val roster=JSONObject().put("type","MainUI.FormationUIPanel").put("battle",false).put("mirrorFormation",true)
            .put("start",1).put("canStart",true)
        val slot=JSONObject().put("type","MainUI.FormationUIDeckToggle").put("formationId",0).put("selected",true)
        val s=state().put("teamSnapshot",JSONObject().put("team_number",1))
        assertEquals(1,CruiseMirror.next(s,frame(saved,roster,slot),settings().plan().steps.single(),3000)?.control?.id)
        saved.put("theme",1002);s.remove("planNavigation")
        assertNull(CruiseMirror.next(s,frame(saved,roster,slot),settings().plan().steps.single(),4000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun entranceConfirmsItsPopupOnlyAfterReadingTheRequestedFloorMode() {
        val panel=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",false)
            .put("infinityMode",true).put("infinityToggle",1).put("enter",2).put("entryConfirm",3).put("entryCancel",4)
        val s=state();val step=settings().plan().steps.single()
        assertEquals(4,CruiseMirror.next(s,frame(panel),step,3000)?.control?.id)
        panel.remove("entryConfirm");panel.remove("entryCancel");s.remove("planNavigation")
        assertEquals(1,CruiseMirror.next(s,frame(panel),step,4000)?.control?.id)
        panel.put("infinityMode",false).put("entryConfirm",3);s.remove("planNavigation")
        assertEquals(3,CruiseMirror.next(s,frame(panel),step,5000)?.control?.id)
        val extended=settings().copy(endFloor=15).plan().steps.single();s.remove("planNavigation")
        assertEquals(1,CruiseMirror.next(s,frame(panel),extended,6000)?.control?.id)
    }
    @Test fun editorCommitsWithoutClipboardAndNeverSubmitsChangedOrFilteredText() {
        class Editor: LimbusTeamCodeWriter.Editor {
            var active=true
            var text=""
            var filter=false
            var replaceFails=false
            var loseFocus=false
            var doneFails=false
            var submits=0
            var writes=0
            override fun current()=active
            override fun read():CharSequence=text
            override fun replace(code:String) {
                if(replaceFails)throw IllegalStateException("keep private")
                writes++
                text=if(filter)code.take(2) else code
                if(loseFocus)active=false
            }
            override fun done() { if(doneFails)error("private");submits++ }
            fun submit()=LimbusTeamCodeWriter.commit(this,"YWJj")
        }
        val exact=Editor()
        assertEquals("delivered",exact.submit())
        assertEquals("YWJj",exact.text)
        assertEquals(1,exact.submits)
        assertEquals(1,exact.writes)
        assertEquals("delivered",exact.submit())
        assertEquals(1,exact.writes)
        val other=Editor().apply{text="manual"}
        assertEquals("team_code_occupied",other.submit())
        assertEquals("manual",other.text)
        val clipped=Editor().apply{filter=true}
        assertEquals("team_code_readback_failed",clipped.submit())
        assertEquals(0,clipped.submits)
        assertEquals("team_code_editor_changed",Editor().apply{loseFocus=true}.submit())
        assertEquals("team_code_write_failed",Editor().apply{replaceFails=true}.submit())
        assertEquals("team_code_done_failed",Editor().apply{doneFails=true}.submit())
        assertEquals("team_code_invalid",LimbusTeamCodeWriter.commit(other,"not a code"))
    }

    @Test fun rejectedEditorWaitsForNewCaptureAndNeverCyclesBackToNavigation() {
        val popup=JSONObject().put("type","LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup")
            .put("instance",9).put("pasting",true).put("input",2).put("confirm",3).put("code","")
        val s=JSONObject().put("status","running").put("teamSnapshot",JSONObject().put("team_code","YWJj"))
        val f=frame(popup);val panel=JSONObject().put("instance",8)
        f.raw.put("teamCodeEditor",true).put("capturedElapsed",3000)
        val input=JSONObject().put("purpose","plan_team_input").put("id","abc").put("control",2)
        val result=JSONObject().put("id","abc").put("reason","team_code_target_mismatch")
            .put("attempted",true).put("delivered",false).put("at",3100)
        assertEquals("plan_team_input",CruiseTeamApply.next(s,f,panel,3000)?.purpose)
        assertTrue(CruiseTeamApply.editorFailure(s,input,result,3200))
        assertNull(CruiseTeamApply.next(s,f,panel,3250))
        f.raw.put("capturedElapsed",3300)
        assertEquals("plan_team_input",CruiseTeamApply.next(s,f.copy(elapsed=3300),panel,3400)?.purpose)
        assertTrue(CruiseTeamApply.editorFailure(s,input.put("id","b"),result.put("id","b"),3500))
        assertEquals("paused",s.getString("status"))
        assertFalse(s.has("appliedTeamCode"))
    }

    @Test fun pasteModeRequiresActualTextEntryAndReadbackBeforeConfirmation() {
        val popup=JSONObject().put("type","LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup")
            .put("instance",9).put("paste",1).put("input",2).put("confirm",3).put("code","")
        val s=JSONObject().put("status","running").put("teamSnapshot",JSONObject().put("team_code","YWJj"))
        val f=frame(popup);val panel=JSONObject().put("instance",8)
        assertEquals("plan_team_paste",CruiseTeamApply.next(s,f,panel,3000)?.purpose)
        popup.put("pasting",true).remove("paste")
        assertNull(CruiseTeamApply.next(s,f,panel,4000))
        f.raw.put("teamCodeEditor",true)
        assertEquals("plan_team_input",CruiseTeamApply.next(s,f,panel,5000)?.purpose)
        assertNull(CruiseTeamApply.next(s,f,panel,6000))
        assertFalse(s.has("appliedTeamCode"))
        popup.put("code","YWJj");f.raw.put("teamCodeEditor",false)
        assertEquals("plan_team_confirm",CruiseTeamApply.next(s,f,panel,7000)?.purpose)
    }
    @Test fun missingEditorIsBoundedAndNeverConfirmsTheWrongCode() {
        val popup=JSONObject().put("type","LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup")
            .put("instance",9).put("pasting",true).put("input",2).put("confirm",3).put("code","d3Jvbmc=")
        val s=JSONObject().put("status","running").put("teamSnapshot",JSONObject().put("team_code","YWJj"))
        val f=frame(popup);val panel=JSONObject().put("instance",8)
        assertNull(CruiseTeamApply.next(s,f,panel,3000))
        assertNull(CruiseTeamApply.next(s,f,panel,24000))
        assertEquals("paused",s.getString("status"));assertFalse(s.has("appliedTeamCode"))
    }
    @Test fun importedTeamPreparationReplansOnlyAnUntouchedNavigation() {
        val f=frame().copy(raw=JSONObject().put("focused",true))
        val pending=JSONObject().put("id","nav").put("purpose","plan_navigate").put("pid",f.pid)
            .put("generation",f.generation).put("createdAt",1000).put("path","old-formation/Back")
        val s=JSONObject().put("prepareTeams",true).put("teamTransfer",JSONObject()).put("pending",pending)
        val result=JSONObject().put("id","nav").put("attempted",false).put("delivered",false).put("reason","target_missing")
        repeat(3){assertTrue(CruiseReceipts.retryNavigation(s,f,result,2000))}
        assertFalse(CruiseReceipts.retryNavigation(s,f,result,2000))
        s.remove("navigationRetry");result.put("attempted",true)
        assertFalse(CruiseReceipts.retryNavigation(s,f,result,2000))
        result.put("attempted",false);s.put("planTransaction",JSONObject())
        assertFalse(CruiseReceipts.retryNavigation(s,f,result,2000))
    }
    private fun settings(bonus:Int=0)=CruisePlanSettings(mirror=true,hard=true,constraints=0,saveRewards=false,weeklyBonus=bonus)
    @Test fun endFlagDoesNotBlockTheVisibleFinalVictoryOrFinishWithoutAReceipt() {
        val saved=JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager")
            .put("running",true).put("hard",true).put("cleared",true).put("ended",true)
        val result=JSONObject().put("type","MainUI.BattleResultUIPanel").put("victory",true).put("defeat",false).put("confirm",1)
        val confirm=CruiseControl(1,"[Canvas]MirrorDungeonPanels/BattleResultPanel_renewal/[Rect]Right/Button_OK",emptyList(),300.0,400.0)
        val s=state();val step=settings().plan().steps.single()
        assertEquals(1,CruiseMirror.next(s,frame(saved,result).copy(controls=listOf(confirm)),step,3000)?.control?.id)
        assertEquals("running",s.getString("status"));assertFalse(s.has("mirrorRewardTx"));assertEquals(0,s.optInt("planStep"))
        val gap=state().put("jobSceneSince",3000)
        assertNull(CruiseMirror.next(gap,frame(saved),step,4000))
        assertEquals("等待通关结果",gap.getString("label"));assertEquals("running",gap.getString("status"))
    }
    @Test fun endedSavedRunCanReopenForZeroBonusSettlementWithoutClaiming() {
        val root="[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/"
        val saved=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel")
            .put("running",true).put("hard",true).put("cleared",true).put("ended",true).put("enter",1)
        val s=state();val step=settings().plan().steps.single()
        val enter=CruiseControl(1,root+"Prefab_MirrorDungeonEntranceItemView/[Rect]Selectable/[Button]Stage Frame",emptyList(),300.0,400.0)
        assertEquals(1,CruiseMirror.next(s,frame(saved).copy(controls=listOf(enter)),step,3000)?.control?.id)
        assertFalse(s.has("mirrorRewardTx"));assertEquals(0,s.optInt("planStep"))
        s.remove("planNavigation")
        val resume=enter.copy(id=2,path=root+"[Rect]CheckPopup/PanelGroup/PopupBase/Container/[Script]ReEntryPanel/[Button]ConfirmReEnter")
        assertEquals(2,CruiseMirror.next(s,frame(saved).copy(controls=listOf(enter,resume)),step,4000)?.control?.id)
    }
    private fun state(settings:CruisePlanSettings=settings())=JSONObject().put("status","running").put("plan",settings.plan().json())
    private fun panel(bonus:Int=0,cost:Int=5)=JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4")
        .put("hard",true).put("cleared",true).put("selectedBonus",bonus).put("rewardBonus",bonus)
        .put("remainingBonus",3).put("moduleCost",cost).put("starlightCost",0).put("confirmable",true).put("confirm",1)
    private fun resource(modules:Int=40)=JSONObject().put("type","Cruise.UserResources").put("modules",modules)
    private fun frame(vararg models:JSONObject)=CruiseFrame(7,3,3000,1200,800,(1..5).map{ id ->
        val input=models.any{it.optString("type")=="LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup"&&it.optInt("input")==id}
        CruiseControl(id,"UI/Button$id",emptyList(),100.0+id,100.0,if(input)"formation_code_input" else "")
    },
        "rewards",JSONObject().put("models",JSONArray(models.toList())))
    @Test fun fifteenFloorRulesSurviveRoundTripWithoutMakingNormalFifteen() {
        val rules=(1..15).associate{CruiseFloorThemes.key(true,it) to listOf(100+it)}+
            (1..5).associate{CruiseFloorThemes.key(false,it) to listOf(200+it)}
        val v=settings(3).copy(endFloor=15,strategy=MirrorStrategy(floorThemes=rules))
        assertEquals(v,CruisePlanSettings.parse(v.json()))
        assertEquals(listOf(115),CruiseFloorThemes.choices(v.strategy,true,15))
        assertTrue(runCatching{CruiseFloorThemes.key(false,6)}.isFailure)
        assertTrue(runCatching{CruiseFloorThemes.validate(mapOf("hard:16" to listOf(1)))}.isFailure)
        assertTrue(runCatching{v.copy(hard=false).plan()}.isFailure)
    }
    @Test fun settlementStartsOnlyWhenZeroBonusAndActualPriceMatch() {
        val s=state();val step=settings().plan().steps.single()
        assertEquals("plan_mirror_review",CruiseMirrorRewards.next(s,frame(panel(),resource()),step,3000)?.purpose)
        assertEquals(0,s.getJSONObject("mirrorRewardTx").getInt("bonus"))
        assertNull(CruiseMirrorRewards.next(s,frame(panel(),resource()),step,4000))
    }
    @Test fun zeroBonusDeselectsTheCurrentGameSelectionBeforeAnyClaim() {
        val s=state();val p=panel(3)
        val choice=JSONObject().put("type","MirrorDungeonRewardCheckChanceButtonUI").put("count",3).put("selected",true).put("clickable",true).put("select",2)
        assertEquals(2,CruiseMirrorRewards.next(s,frame(p,resource(),choice),settings().plan().steps.single(),3000)?.control?.id)
        assertFalse(s.has("mirrorRewardTx"))
    }
    @Test fun unknownPricesWrongCurrencyAndOverspendNeverClaim() {
        val invalid=listOf(panel().apply{remove("moduleCost")},panel().put("starlightCost",1),panel(cost=25),panel().put("rewardBonus",1),panel().apply{remove("remainingBonus")})
        for(p in invalid) {
            val s=state();assertNull(CruiseMirrorRewards.next(s,frame(p,resource()),settings().plan().steps.single(),3000))
            assertFalse(s.has("mirrorRewardTx"));assertEquals("paused",s.optString("status"))
        }
    }
    @Test fun missingOrInsufficientWeeklyChoicePreservesRewards() {
        val cfg=settings(3);val step=cfg.plan().steps.single();val s=state(cfg)
        assertNull(CruiseMirrorRewards.next(s,frame(panel().put("remainingBonus",2),resource()),step,3000))
        assertEquals("paused",s.optString("status"))
        val old=step.copy(options=JSONObject(step.options.toString()).apply{remove("weeklyBonus")})
        assertNull(CruiseMirrorRewards.next(state(cfg),frame(panel(),resource()),old,3000))
    }
    @Test fun mirrorGainsRequireReconciledSettlementAndNeverCountTheWeeklyBalance() {
        val cfg=settings(1)
        val step=cfg.plan().steps.single()
        val s=state(cfg)
        val entrance=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",false)
        CruiseMirrorEarnings.entrance(s,entrance.put("weeklyProjection","985/1000"))
        val quote=panel(1).put("projectionGain",15).put("passGain",45).put("accountGain",72)
        CruiseMirrorRewards.next(s,frame(quote,resource()),step,3000)
        assertEquals(listOf("本周投影进度" to "985 / 1000"),CruiseEarnings.summary(s))
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(s,frame(quote.put("receive",3),resource()),step,4000)?.purpose)
        assertFalse(CruiseEarnings.summary(s).toMap().containsKey("镜像投影度"))
        val restored=JSONObject(s.toString())
        val result=frame(entrance.put("weeklyProjection","1000/1000"),resource(35))
        CruiseMirrorRewards.next(restored,starFrame(result,7000),step,7000)
        assertFalse(restored.has("mirrorEarnings"))
        CruiseMirrorRewards.next(restored,starFrame(result,10100),step,10100)
        val ui=CruiseEarnings.summary(CruiseProgress.uiSnapshot(restored)).toMap()
        assertEquals("+15 点",ui["镜像投影度"])
        assertEquals("1000 / 1000",ui["本周投影进度"])
        assertEquals("+45 点",ui["迷宫通行证经验"])
        assertEquals("+72 点",ui["迷宫账号经验"])
        assertEquals("1 次",ui["已用周常加成"])
        assertFalse(restored.has("mirrorRewardTx"))
    }
    @Test fun confirmAndReceiptAreSeparateAndNoDuplicateAfterRestart() {
        val s=state();val step=settings().plan().steps.single()
        CruiseMirrorRewards.next(s,frame(panel(),resource()),step,3000)
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(s,frame(panel().put("receive",3),resource()),step,4000)?.purpose)
        assertNull(CruiseMirrorRewards.next(s,frame(panel().put("receive",3),resource()),step,5000))
        val copied=JSONObject(s.toString())
        assertNull(CruiseMirrorRewards.next(copied,frame(panel(),resource()).copy(pid=8),step,6000))
        assertEquals("paused",copied.optString("status"));assertTrue(copied.has("mirrorRewardTx"))
        val empty=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",false)
        CruiseMirrorRewards.next(s,starFrame(frame(empty,resource(35)),7000),step,7000)
        assertEquals(0,s.optInt("planStep"))
        // A new control generation alone does not prove a new observed frame.
        val stale=starFrame(frame(empty,resource(35)).copy(generation=4),10000).copy(elapsed=7000)
        assertNull(CruiseMirrorRewards.next(s,stale,step,10000))
        assertEquals(0,s.optInt("planStep"))
        // A genuinely new snapshot can reuse the original controls.
        CruiseMirrorRewards.next(s,starFrame(frame(empty,resource(35)),10100),step,10100)
        assertEquals(1,s.getInt("planStep"));assertEquals(5,s.getInt("modulesUsed"));assertEquals(0,s.getInt("weeklyBonusesUsed"))
    }
    @Test fun changedQuoteAndUnprovenAccountDeltaCannotFinish() {
        val step=settings().plan().steps.single();val s=state()
        CruiseMirrorRewards.next(s,frame(panel(),resource()),step,3000)
        assertNull(CruiseMirrorRewards.next(s,frame(panel(cost=6).put("receive",3),resource()),step,4000))
        assertEquals("paused",s.optString("status"));assertTrue(s.has("mirrorRewardTx"))
        val s2=state();CruiseMirrorRewards.next(s2,frame(panel(),resource()),step,3000)
        val empty=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",false)
        CruiseMirrorRewards.next(s2,frame(empty,resource(34)),step,7000)
        assertEquals(0,s2.optInt("planStep"));assertTrue(s2.has("mirrorRewardTx"))
    }
    @Test fun factoryConfirmationRequiresOneCompleteMatchingTypedPromptAndItsOwnButton() {
        val expected="每周加成的次数仍有剩余，确定不使用加成领取奖励吗？"
        val main=panel().put("instance",20).put("receiveExpectedText",expected)
        val popup=JSONObject().put("type","MainUI.TextOkUIPopup").put("description",expected).put("receive",3).put("confirmationOwner",20)
        val control=CruiseControl(3,"[Canvas]RatioMainUI/[Rect]PopupRoot/TextOkPopup_Canvas Variant(Clone)/PanelGroup/PopupBase/Container/[Rect]Buttons/[Button]Ok",emptyList(),300.0,400.0)
        fun f(vararg m:JSONObject)=frame(*m).copy(controls=listOf(control))
        assertEquals(3,CruiseMirrorRewards.receiveControl(f(popup),main)?.id)
        assertNull(CruiseMirrorRewards.receiveControl(f(popup,popup),main))
        assertNull(CruiseMirrorRewards.receiveControl(f(popup),panel()))
        assertNull(CruiseMirrorRewards.receiveControl(f(popup),main.put("receiveExpectedText",expected.take(12))))
        main.put("receiveExpectedText",expected)
        assertEquals(3,CruiseMirrorRewards.receiveControl(f(popup).copy(controls=listOf(control.copy(path="[Canvas]MirrorDungeonPanels/TextOkPopup Variant/[Rect]Buttons/[Button]Ok"))),main)?.id)
        assertNull(CruiseMirrorRewards.receiveControl(f(JSONObject(popup.toString()).put("confirmationOwner",21)),main))
        val s=state();val step=settings().plan().steps.single()
        CruiseMirrorRewards.next(s,frame(main,resource()),step,3000)
        assertEquals("plan_mirror_receive",CruiseMirrorRewards.next(s,f(main,resource(),popup),step,4000)?.purpose)
        assertEquals("sent",s.getJSONObject("mirrorRewardTx").getString("phase"))
        assertNull(CruiseMirrorRewards.next(s,f(main,resource(),popup),step,5000))
    }
    @Test fun latePassLevelNoticeClosesBeforeConfirmedRewardCompletes() {
        val s=state();val step=settings().plan().steps.single()
        CruiseMirrorRewards.next(s,frame(panel(),resource()),step,3000)
        CruiseMirrorRewards.next(s,frame(panel().put("receive",3),resource()),step,4000)
        val empty=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",false)
        val clear=frame(empty,resource(35))
        assertNull(CruiseMirrorRewards.next(s,clear,step,5000))
        val popup=JSONObject().put("type","MainUI.BattlePassLevelExpPopup").put("instance",20).put("confirm",3)
        val shown=frame(empty,resource(35),popup).copy(generation=4)
        assertEquals("plan_level_notice",CruiseMirrorRewards.next(s,shown,step,6000)?.purpose)
        assertFalse(s.getJSONObject("mirrorRewardTx").has("clearSince"))
        assertNull(CruiseMirrorRewards.next(s,shown,step,6500))
        assertEquals(0,s.optInt("planStep"))
        CruiseNotices.cleared(s,7000)
        assertNull(CruiseMirrorRewards.next(s,starFrame(clear.copy(generation=5),7000),step,7000))
        assertNull(CruiseMirrorRewards.next(s,clear.copy(generation=5),step,12000)) // stale frame cannot finish
        assertEquals(0,s.optInt("planStep"))
        assertNull(CruiseMirrorRewards.next(s,starFrame(clear.copy(generation=6),12500),step,12500))
        assertEquals(1,s.optInt("planStep"));assertEquals(5,s.optInt("modulesUsed"))
    }
    private fun starFrame(f:CruiseFrame,time:Long)=f.copy(elapsed=time,raw=JSONObject(f.raw.toString()).put("capturedMs",time)
        .put("inventory",JSONObject().put("ready",true).put("session","${f.pid}-1").put("sampledAt",time)
            .put("starlight",250).put("personalityPoints",JSONArray())))
    @Test fun unrelatedPopupNeverCountsAsRewardCompletionOrLevelNotice() {
        val s=state();val step=settings().plan().steps.single()
        CruiseMirrorRewards.next(s,frame(panel(),resource()),step,3000)
        assertNotNull(CruiseMirrorRewards.next(s,frame(panel().put("receive",3),resource()),step,4000))
        val empty=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",false)
        val foreign=JSONObject().put("type","MainUI.BattlePassLevelPayment").put("confirm",3)
        val f=frame(empty,resource(35),foreign).copy(controls=listOf(CruiseControl(3,
            "[Canvas]RatioMainUI/[Rect]PopupRoot/UnknownPopup/Confirm",emptyList(),100.0,100.0)))
        assertFalse(CruiseNotices.present(f))
        assertNull(CruiseMirrorRewards.next(s,f,step,7000))
        assertEquals(0,s.optInt("planStep"));assertTrue(s.getJSONObject("mirrorRewardTx").optBoolean("observed"))
        assertFalse(s.getJSONObject("mirrorRewardTx").has("clearSince"))
    }
}
