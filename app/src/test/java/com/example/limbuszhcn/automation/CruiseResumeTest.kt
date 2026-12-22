package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseResumeTest {
    private fun task(job: AutomationJob = AutomationJob.Mirror) = JSONObject().put("id", "saved")
        .put("status", "paused").put("startedElapsed", 100).put("planStep", 0).put("completedInStep", 1)
        .put("modulesUsed", 6).put("lunacyUsed", 26).put("refillsUsed", 1)
        .put("plan", AutomationPlan(listOf(AutomationStep(job, 3)), AutomationBudget(60, 2)).json())
        .put("checkpoint", JSONObject().put("pid", 10).put("scene", "old-screen"))
    private fun control(path: String, id: Int = 1) = CruiseControl(id, path, emptyList(), 300.0, 200.0)
    private fun frame(scene: String, vararg controls: CruiseControl, pid: Int = 10, models: List<JSONObject> = emptyList()) =
        CruiseFrame(pid, 4, 5000, 1200, 800, controls.toList(), scene,
            JSONObject().put("focused", true).put("models", JSONArray(models)))
    private fun stable(s: JSONObject, f: CruiseFrame, now: Long = 5000): CruiseBattle.Action? {
        CruiseResume.next(s, f, now)
        return CruiseResume.next(s, f.copy(elapsed = now + 1300), now + 1300)
    }
    @Test fun homeAfterGameRestartReentersMirrorWithoutRecordedRoutesOrLosingBudget() {
        val s = task().put("mirrorProgressPid", 10).put("mirrorFloor", 2)
        val home = frame("home", control("UI/[Script]LowerMenuButtonSlot (2)"), pid = 20)
        assertTrue(CruiseResume.begin(s, home, null, 5000))
        stable(s, home)
        assertEquals("running", s.getString("status"))
        assertEquals(1, s.getInt("completedInStep")); assertEquals(6, s.getInt("modulesUsed")); assertEquals(26, s.getInt("lunacyUsed"))
        CruisePlanRunner.next(s, home, 6500)
        val action = CruisePlanRunner.next(s, home.copy(generation = 5, elapsed = 8000), 8000)
        assertEquals(home.controls.single(), action!!.control)
        assertEquals("plan_navigate", action.purpose)
        val map = frame("map", pid = 20, models = listOf(JSONObject().put("type", "Dungeon.Mirror.MirrorDungeonUIManager")
            .put("running", true).put("floor", 2).put("floors", 5)))
        CruiseProgress.observe(s, map)
        assertEquals("镜像迷宫 · 第 3 层 / 共 5 层", CruiseProgress.location(s))
    }
    @Test fun changedDailyFormationReturnsAndReselectsRequestedStageInsteadOfDemandingManualNavigation() {
        val s = task(AutomationJob.Experience).put("selectedStage", 44).put("selectedPid", 10).put("selectedCost", 6)
        val formation = frame("formation", control("UI/Formation/[Button]Back"), models = listOf(
            JSONObject().put("type", "MainUI.FormationUIPanel").put("battle", true).put("stage", 45)))
        assertTrue(CruiseResume.begin(s, formation, null, 5000))
        assertEquals("recover", stable(s, formation)!!.purpose)
        assertNull(CruiseResume.next(s, formation.copy(elapsed = 8000), 8000))
        assertEquals("recovering", s.getString("status")) // Old code paused at this point.
        val home = frame("home", control("UI/[Script]LowerMenuButtonSlot (2)"))
        stable(s, home.copy(elapsed = 9000), 9000)
        assertEquals("running", s.getString("status")); assertFalse(s.has("selectedStage"))
        assertEquals(6, s.getInt("modulesUsed"))
    }
    @Test fun slowTransitionWaitsAndRetriesOnlyTwiceWithFreshControl() {
        val s = task(); val menu = frame("settings", control("UI/Settings/Button_Close"))
        CruiseResume.begin(s, menu, null, 5000)
        assertNotNull(stable(s, menu))
        assertNull(CruiseResume.next(s, menu.copy(elapsed = 10_000), 10_000))
        assertEquals("recovering", s.getString("status"))
        val moved = menu.copy(elapsed = 15_000, controls = listOf(control("UI/Settings/Button_Close", 99)))
        assertEquals(99, CruiseResume.next(s, moved, 15_000)!!.control.id)
        assertNull(CruiseResume.next(s, moved.copy(elapsed = 24_000), 24_000))
        assertEquals("paused", s.getString("status"))
    }
    @Test fun battleMenuResumesWithoutAnyLearnedRouteAndRetainsInFlightTurn() {
        val path = "[Script]BattleUIRoot/[Canvas]BattleFrontUI/[Script]BattlePopupController/[Canvas]OptionPopUp/Prefab_OptionPopUp(Clone)/[Rect]Active/[Rect]ButtonField/[Button]Resumption"
        val s = task().put("battlePhase", "await_transition").put("turns", 4)
        val menu = frame("battle-menu", control(path)).also { it.raw.put("battle", JSONObject().put("active", true)) }
        CruiseResume.begin(s, menu, null, 5000)
        assertEquals(path, stable(s, menu)!!.control.path)
        val battle = menu.copy(scene = "battle", elapsed = 8000, controls = emptyList())
        stable(s, battle, 8000)
        assertEquals("running", s.getString("status")); assertEquals("await_transition", s.getString("battlePhase"))
        assertEquals(4, s.getInt("turns"))
    }
    @Test fun oldManualInputDoesNotImmediatelyPauseResumedOrRestartedService() {
        val s = task(); val f = frame("home").also {it.raw.put("lastUserInput", JSONObject().put("at", 4500))}
        CruiseResume.begin(s, f, null, 5000)
        assertFalse(CruiseResume.manualInput(s, 4500, 0))
        assertTrue(CruiseResume.manualInput(s, 5100, 4500))
        s.put("startedElapsed", 500_000) // Device reboot reset the monotonic clock.
        assertTrue(CruiseResume.manualInput(s, 5100, 4500))
    }
    @Test fun gameDownloadOverlayWaitsWithoutBlindlyTappingTheTitleOrLosingRecovery() {
        val s = task().put("loginSentAt", 1000)
        val f = frame("download", control("GlobalGameManager/AddressableManager/Canvas/[Script]DownloadUI/[Button]Yes"),
            CruiseControl(2, "[Script]LoginSceneManager/TouchArea", emptyList(), 100.0, 100.0, "login_start"))
        CruiseResume.begin(s, f, null, 5000)
        assertNull(CruiseResume.next(s, f, 5000))
        assertEquals("等待游戏资源更新", s.getString("label")); assertEquals("recovering", s.getString("status"))
        assertFalse(s.has("loginSentAt")); assertFalse(s.has("pending"))
    }
    @Test fun expiredNavigationCanReplanButKeepsEarlierUnconfirmedPurchase() {
        val tx = JSONObject().put("kind", "refill").put("before", 0).put("cost", 26).put("pid", 10)
        val s = task(AutomationJob.RefillEnergy).put("planTransaction", tx)
            .put("pending", JSONObject().put("id", "old").put("purpose", "plan_navigate").put("pid", 10).put("createdAt", 1000))
        assertFalse(CruiseResume.begin(s, frame("home"), null, 5000))
        assertTrue(s.has("pending"));assertSame(tx,s.getJSONObject("planTransaction"))
        assertTrue(CruiseResume.begin(s, frame("home"), null, 6200))
        assertFalse(s.has("pending")); assertTrue(s.has("unconfirmedInput")); assertSame(tx, s.getJSONObject("planTransaction"))
        assertEquals(26, s.getInt("lunacyUsed"))
    }
    @Test fun missingResourceReceiptHandsOffToItsJournalWithoutInferringSuccess() {
        val s = task(AutomationJob.MakeModules).put("planTransaction", JSONObject().put("kind", "module").put("before", 5))
            .put("pending", JSONObject().put("id", "m").put("purpose", "plan_module").put("pid", 10).put("createdAt", 1000))
        assertTrue(CruiseResume.begin(s, frame("home", pid = 20), null, 5000))
        assertTrue(s.has("planTransaction")); assertEquals(1, s.getInt("completedInStep"))
        val unknown = task().put("pending", JSONObject().put("id", "reward").put("purpose", "plan_reward").put("pid", 10).put("createdAt", 1000))
        assertFalse(CruiseResume.begin(unknown, frame("home"), null, 5000)); assertTrue(unknown.has("pending"))
    }
    @Test fun moduleConfirmedJustBeforePauseSettlesAfterRestartWithoutAnotherPurchase() {
        val s = task(AutomationJob.MakeModules).put("completedInStep", 1)
            .put("planTransaction", JSONObject().put("kind", "module").put("before", 36).put("energy", 262).put("cost", 20).put("at", 4000))
        val f = frame("home", control("UI/[Script]LowerMenuButtonSlot"), pid = 20, models = listOf(
            JSONObject().put("type", "Cruise.UserResources").put("modules", 37).put("energy", 242)))
        assertTrue(CruiseResume.begin(s, f, null, 5000))
        stable(s, f)
        CruisePlanRunner.next(s, f, 6500)
        assertNull(CruisePlanRunner.next(s, f.copy(generation = 5, elapsed = 8000), 8000))
        assertEquals(2, s.getInt("completedInStep")); assertFalse(s.has("planTransaction"))
        CruisePlanRunner.next(s, f.copy(generation = 6, elapsed = 8500), 8500)
        assertEquals(2, s.getInt("completedInStep"))
    }
    @Test fun rejectedNavigationCannotEraseAnotherActionsTransaction() {
        for (purpose in listOf("plan_navigate", "plan_notice", "plan_login")) {
            val s = task().put("planTransaction", JSONObject().put("kind", "refill").put("cost", 26))
                .put("expectedBattleEntry", JSONObject().put("pid", 10))
                .put("pending", JSONObject().put("id", "a").put("purpose", purpose))
            CruiseReceipts.settle(s, JSONObject().put("id", "a").put("delivered", false).put("attempted", false))
            assertTrue(s.has("planTransaction")); assertTrue(s.has("expectedBattleEntry"))
        }
        val s = task().put("planTransaction", JSONObject().put("kind", "refill"))
            .put("pending", JSONObject().put("id", "r").put("purpose", "plan_refill"))
        CruiseReceipts.settle(s, JSONObject().put("id", "r").put("delivered", false).put("attempted", false))
        assertFalse(s.has("planTransaction"))
    }
    @Test fun unattemptedRecoveryRetriesButPartialDeliveryDoesNot() {
        val s = task().put("status", "recovering").put("resumeStartedAt", 5000)
            .put("pending", JSONObject().put("id", "r").put("purpose", "recover"))
        val receipt = JSONObject().put("id", "r").put("delivered", false).put("attempted", false)
        assertTrue(CruiseResume.retry(s, receipt, 6000))
        assertFalse(CruiseResume.retry(s, receipt.put("attempted", true), 6000))
        assertFalse(CruiseResume.retry(s, receipt.put("attempted", false), 130_001))
    }
    @Test fun unknownModalHasNoBlindBackOrAbandonAndKeepsTaskIntact() {
        val s = task(); val f = frame("unknown", control("UI/ConfirmAbandon"))
        CruiseResume.begin(s, f, null, 5000)
        assertNull(stable(s, f)); assertEquals("recovering", s.getString("status"))
        assertNull(CruiseResume.next(s, f.copy(elapsed = 130_000), 130_000))
        assertEquals("paused", s.getString("status")); assertEquals(1, s.getInt("completedInStep"))
    }
    @Test fun actualDailyResultCanSettleEntryThatFinishedDuringPauseOnlyOnce() {
        val s = task(AutomationJob.Experience).put("status", "running").put("selectedStage", 44).put("selectedBatch", 1)
            .put("planTransaction", JSONObject().put("kind", "daily_entry").put("cost", 2).put("at", 4000))
        val result = frame("result", control("UI/BattleResult/Confirm"), models = listOf(JSONObject()
            .put("type", "MainUI.BattleResultUIPanel").put("victory", true).put("stage", 44).put("confirm", 1)))
        CruisePlanRunner.next(s, result, 5000)
        assertEquals(8, s.getInt("modulesUsed")); assertTrue(s.getBoolean("seenBattle"))
        CruisePlanRunner.next(s, result.copy(generation = 5, elapsed = 6500), 6500)
        assertEquals(8, s.getInt("modulesUsed")); assertEquals("result_seen", s.getString("jobState"))
        assertEquals(1, s.getInt("completedInStep")) // Completion waits for the result to close.
    }
    @Test fun typedResumeDoesNotUseCoveredSlotOrLegacyIndex() {
        val tab = control("UI/[Script]LowerMenuButtonSlot (2)",4)
        val stage=JSONObject().put("type","MainUI.LowerMenuButtonSlot").put("instance",4)
            .put("navigationPhase","Stage").put("navigationSelected",false)
        val s=task()
        val f=frame("different",tab,models=listOf(stage))
        val raw=JSONObject().put("id",4).put("navigationReachable",false)
        f.raw.put("navigationSchema",1).put("controls",JSONArray(listOf(raw)))
        CruiseResume.begin(s,f,null,5000)
        assertNull(stable(s,f))
        assertEquals("recovering",s.optString("status"))
        raw.put("navigationReachable",true)
        assertNull(CruiseResume.next(s,f.copy(elapsed=8100),8100))
        assertEquals("running",s.optString("status"))
    }

    @Test fun selectedLobbyCanResumeOnlyItsOwnRewardEntry() {
        val lobby=JSONObject().put("type","MainUI.LowerMenuButtonSlot")
            .put("navigationPhase","Lobby").put("navigationSelected",true).put("instance",77)
        val mail=control("UI/Top/[Button]Mail",9)
        val f=frame("lobby",mail,models=listOf(lobby))
        f.raw.put("navigationSchema",1)
        val s=task(AutomationJob.ClaimMail)
        assertTrue(CruisePlanRunner.readyForPlan(s,f))
        assertFalse(CruisePlanRunner.readyForPlan(task(AutomationJob.ClaimPass),f))
        assertTrue(CruiseResume.begin(s,f,null,5000))
        assertNull(stable(s,f))
        assertEquals("running",s.optString("status"))
        // The resume observation cannot double as permission to send a tap.
        assertNull(CruisePlanRunner.next(s,f.copy(elapsed=6600),6600))
        assertEquals(9,CruisePlanRunner.next(s,f.copy(generation=5,elapsed=8000),8000)?.control?.id)
        assertFalse(CruiseRewards.atLobby(f.copy(controls=listOf(mail,mail.copy(id=8))),AutomationJob.ClaimMail))
        val covered=frame("dialog",mail,models=listOf(lobby,JSONObject().put("type","MainUI.TextOkUIPopup")))
        covered.raw.put("navigationSchema",1)
        val occluded=task(AutomationJob.ClaimMail)
        CruiseResume.begin(occluded,covered,null,5000)
        assertNull(stable(occluded,covered))
        assertEquals("recovering",occluded.optString("status"))
    }

    @Test fun typedUnknownConfirmationCannotReplayLearnedClose() {
        val s=task(AutomationJob.ClaimMail)
        val f=frame("dialog",control("UI/UnknownPopup/[Button]Cancel",9),models=listOf(
            JSONObject().put("type","MainUI.TextOkUIPopup").put("cancel",9)))
        f.raw.put("navigationSchema",1).put("controls",JSONArray(listOf(JSONObject()
            .put("id",9).put("navigationReachable",true))))
        val routes=JSONArray(listOf(JSONObject().put("pid",10).put("from","dialog")
            .put("to","old-screen").put("control",f.controls.single().path)))
        CruiseResume.begin(s,f,null,5000)
        assertNull(CruiseResume.next(s,f,5000,routes))
        assertNull(CruiseResume.next(s,f.copy(elapsed=6300),6300,routes))
        assertEquals("recovering",s.optString("status"))
        assertFalse(s.has("resumeNavigation"))
    }

    @Test fun typedResumeKeepsForeignBattleUntouched() {
        val s=task().put("seenBattle",true)
        s.getJSONObject("checkpoint").put("battle",8)
        val f=frame("unrelated").also { it.raw.put("navigationSchema",1)
            .put("battle",JSONObject().put("active",true).put("controllerId",42)) }
        CruiseResume.begin(s,f,null,5000)
        assertNull(stable(s,f))
        assertEquals("paused",s.optString("status"))
        assertEquals(8,s.getJSONObject("checkpoint").optInt("battle"))
        assertEquals(6,s.optInt("modulesUsed"))
    }

    @Test fun typedResumeHandsExistingMirrorPreflightItsOwnPage() {
        val s=task()
        s.put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.MakeModules,3),
            AutomationStep(AutomationJob.Mirror,1,JSONObject().put("existingMirror","Discard"))),AutomationBudget(60,2)).json())
        val back=control("UI/MirrorDungeonEntranceScrollUIPanel(Clone)/[Button]Back",9)
        val f=frame("mirror-directory",back,models=listOf(JSONObject()
            .put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",false)))
        f.raw.put("navigationSchema",1)
            .put("controls",JSONArray(listOf(JSONObject().put("id",9).put("navigationReachable",true))))
        s.put("blockedNavigation",JSONObject().put("pid",10).put("scene",f.scene))
        CruiseResume.begin(s,f,null,5000)
        assertNull(stable(s,f))
        assertEquals("running",s.optString("status"))
        assertEquals(0,s.optInt("planStep"))
        assertEquals(6,s.optInt("modulesUsed"))
        assertFalse(s.optBoolean("existingMirrorChecked"))
    }
}
