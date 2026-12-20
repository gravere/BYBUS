package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Redacted title projections are real. The bootstrap and second close sample
 * are controlled test inputs; the actual g48 and g125 were not consecutive. */
class CruiseLateColdSavedTitleTest {
    companion object {
        private const val OLD=110
        private const val NEW=6678
        private const val PROFILE="qa-profile"
        private const val TASK="qa-saved-mirror-run"
        private const val RUN="0:-1:1004:false:false"
        private const val ARM=100_000L
        private const val OPEN=99_400L
        private const val CUT=99_920L
        private val shapes:JSONObject by lazy { JSONObject(requireNotNull(
            CruiseLateColdSavedTitleTest::class.java.getResourceAsStream("/late-cold-title-1e08-physical-shapes.json")
        ).bufferedReader().use { it.readText() }) }
    }

    private fun task():JSONObject {
        val opts=JSONObject().put("saveRewards",true).put("repeatUntilNoReward",false)
            .put("existingMirror","Continue").put("useRemainingStock",false)
            .put("strategy",JSONObject().put("themeRefreshLimit",0).put("convertRemainingPoints",false))
            .put("supply",JSONObject().put("boxes",false).put("lunacy",false))
        val plan=AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,opts)),AutomationBudget(5,0)).json()
            .put("profileId",PROFILE).put("repeat",false).put("maxLunacyRefills",0)
        val cp=JSONObject().put("pid",OLD).put("battle",0).put("battleActive",false)
            .put("mirrorRun",RUN).put("mirrorDungeon",8).put("lastInputAt",12).put("capturedAt",1900L)
        val scope=JSONObject().put("task",TASK).put("pid",OLD).put("run",RUN)
            .put("dungeon",8).put("floor",0).put("manualAt",12L).put("display",1)
            .put("epoch",1000L).put("capturedElapsed",1800L).put("modulesUsed",0)
            .put("moduleBank",99).put("observationSpent",70).put("packSpent",0)
            .put("accountStarlight",2637).put("runStarlight",2614)
        val code=FormationCode.write(Formation("test",(1..12).map {
            FormationMember(it,10000+it*100+1,if(it<6)it else 0,listOf(0,0,0,0,0))
        }))
        val team=JSONObject().put("_gameFormationId",14).put("team_code",code).put("profileId",PROFILE)
        return JSONObject().put("id",TASK).put("hostSession","qa-owned-service").put("status","paused")
            .put("turns",4).put("profileId",PROFILE).put("checkpoint",cp).put(CruiseMirrorMapRecovery.SCOPE,scope)
            .put("teamSnapshot",team).put("plan",plan).put("planStep",0).put("completedInStep",0)
            .put("modulesUsed",0).put("observationSpent",70).put("refillsUsed",0)
            .put("loginPid",OLD).put("loginSentAt",1700L).put("loginAttempts",2)
    }

    private fun materialize(r:JSONObject,at:Long,g:Long):CruiseFrame {
        r.put("generation",g).put("capturedElapsed",at).put("receivedElapsed",at)
        // Truncated/current rejection is tested by withdrawing the parsed frame,
        // just as CruiseService does, rather than constructing an actionable one.
        return requireNotNull(CruiseFrame.read(r,at))
    }

    private fun title(name:String="g48",at:Long=ARM+shapes.getJSONObject(name).getLong("elapsedAfterRecovery"),
                      g:Long=shapes.getJSONObject(name).getLong("generation"),modify:(JSONObject)->Unit={}):CruiseFrame {
        val r=JSONObject(shapes.getJSONObject(name).toString())
        r.remove("elapsedAfterRecovery"); modify(r)
        return materialize(r,at,g)
    }

    private fun boot(at:Long=CUT,g:Long=1,pid:Int=NEW,modify:(JSONObject)->Unit={}):CruiseFrame {
        val raw=JSONObject(shapes.getJSONObject("g48").toString())
        raw.remove("elapsedAfterRecovery")
        // Native emits this owner only with a visible raw title path. Keep the
        // actual two passive paths and model a not-yet-actionable cold observation.
        val paths = raw.getJSONArray("controls")
        val passive = JSONArray()
        for (i in 0 until paths.length()) {
            val c=paths.getJSONObject(i)
            if(c.optString("role")!="login_start")passive.put(c.put("enabled",false))
        }
        raw.put("pid",pid).put("displayState","idle").put("controls",passive)
        raw.getJSONArray("models").getJSONObject(1).put("inputReady",false)
        modify(raw)
        return materialize(raw,at,g)
    }

    private fun window(f:CruiseFrame,now:Long=f.elapsed+12L,pid:Int=f.pid):JSONObject =
        JSONObject().put("pid",pid).put("foreground",true).put("focused",true).put("observedElapsed",now)

    private fun launch(s:JSONObject,f:CruiseFrame=boot(),now:Long=ARM,opened:Long=OPEN):CruiseNotificationResume.Launch {
        assertTrue(CruiseNotificationResume.request(s,TASK,opened))
        return requireNotNull(CruiseNotificationResume.Launch.take(s,f,window(f,now),now))
    }

    private fun begin(s:JSONObject=task(),f:CruiseFrame=boot()):JSONObject {
        val l=launch(s,f)
        assertFalse(s.has(CruiseNotificationResume.KEY))
        assertTrue(CruiseResume.beginFromLaunch(s,f,null,ARM,l))
        return s
    }

    private fun tick(s:JSONObject,f:CruiseFrame,now:Long=f.elapsed+12L,w:JSONObject?=window(f,now)):CruiseBattle.Action? {
        CruiseParkedMirrorRecovery.continuity(s,f,now)
        CruiseLateColdSavedTitle.observe(s,f,w,now)
        return CruiseResume.next(s,f,now)
    }

    private fun nextReady(s:JSONObject):Pair<CruiseFrame,CruiseBattle.Action> {
        val first=title()
        assertNull(tick(s,first))
        val second=title(at=first.elapsed+360,g=49)
        return second to requireNotNull(tick(s,second))
    }

    private fun dispatch(s:JSONObject,f:CruiseFrame,a:CruiseBattle.Action,now:Long=f.elapsed+14L):Long? =
        CruiseMirrorMapRecovery.dispatchCutoff(s,f,a.control,a.purpose,now)

    @Test fun emptyNativeBootIsNotTheFirstSceneOfAStoredMirrorLaunch() {
        val s=task()
        assertTrue(CruiseNotificationResume.request(s,TASK,OPEN))
        val empty=boot(g=8) {
            it.put("totalControls",0).put("controls",JSONArray()).put("models",JSONArray())
                .put("displayState","ready")
        }
        assertNull(CruiseNotificationResume.Launch.take(s,empty,window(empty,ARM),ARM))
        assertEquals(OPEN,s.getLong(CruiseNotificationResume.KEY))
        assertEquals("paused",s.getString("status"))
        val first=title(at=ARM+1600,g=9)
        val l=requireNotNull(CruiseNotificationResume.Launch.take(s,first,window(first),first.elapsed+12))
        assertTrue(CruiseResume.beginFromLaunch(s,first,null,first.elapsed+12,l))
        assertNull(tick(s,title(at=ARM+2210,g=10)))
        assertEquals("plan_login",tick(s,title(at=ARM+2750,g=11))?.purpose)
        val expired=task()
        assertTrue(CruiseNotificationResume.request(expired,TASK,OPEN))
        assertEquals(CruiseNotificationResume.Decision.EXPIRED,
            CruiseNotificationResume.decision(expired,empty,window(empty),OPEN+60_000))
    }

    @Test fun loginChooserOverTitlePreservesTheCheckpointAndDoesNotClickThrough() {
        val s=begin()
        val picker=title { frame ->
            val rows=frame.getJSONArray("controls")
            val base=rows.getJSONObject(0)
            for ((index,option) in listOf("Google","Apple","Guest").withIndex()) {
                rows.put(JSONObject(base.toString()).put("id",70000+index).put("enabled",true)
                    .put("located",true).put("centered",true).put("role","")
                    .put("path",JSONArray(listOf("[Script]LoginSceneManager","Canvas","[Script]SwitchAccount",
                        "MainPanel","[Layout]Buttons","Button_"+option))))
            }
            frame.put("totalControls",rows.length())
        }
        assertNull(tick(s,picker))
        assertEquals("paused",s.getString("status"))
        assertTrue(s.getString("label").contains("原账号"))
        assertEquals(OLD,s.getJSONObject("checkpoint").getInt("pid"))
        assertFalse(s.has("pending"))
    }

    @Test fun physicalLateTitleShapeGetsExactlyOneProposalWithOriginalColdCutoff() {
        val s=begin()
        assertTrue(CruiseLateColdSavedTitle.owns(s))
        val held=listOf("checkpoint","teamSnapshot","plan",CruiseMirrorMapRecovery.SCOPE).associateWith{s.getJSONObject(it).toString()}
        assertNull(tick(s,boot(at=ARM+10000,g=20)))
        val first=title()
        assertEquals(35809L,first.elapsed-ARM)
        assertNull(tick(s,first)); assertNull(tick(s,first))
        assertNull(tick(s,title(at=first.elapsed+180,g=48)))  // a capture with the old generation
        assertNull(tick(s,title(at=first.elapsed+180,g=49)))  // a new generation but same capture time
        val second=title(at=first.elapsed+360,g=50)
        val a=requireNotNull(tick(s,second))
        assertEquals("plan_login",a.purpose)
        assertEquals("[Script]LoginSceneManager/[Canvas]/[Trigger]TouchArea",a.control.path)
        assertNull(CruiseMirrorMapRecovery.dispatchCutoff(s,second,a.control,"recover",second.elapsed+14L))
        assertEquals(CUT,dispatch(s,second,a))
        assertNull(dispatch(s,second,a))
        assertNull(tick(s,title(at=second.elapsed+400,g=51)))
        assertNull(CruiseLogin.next(s,title(at=second.elapsed+5400,g=58),second.elapsed+5400))
        assertEquals(ARM,s.getLong("resumeStartedAt"))
        assertEquals(ARM,s.getLong("inputEpochStartedAt"))
        assertEquals(0L,s.getLong("resumeTouchAt"))
        assertEquals(OLD,s.getInt("loginPid"))
        assertEquals(1700L,s.getLong("loginSentAt"))
        assertEquals(4,s.getInt("turns"))
        assertEquals(0,s.getInt("modulesUsed"))
        assertEquals(70,s.getInt("observationSpent"))
        assertEquals("recovering",s.getString("status"))
        held.forEach { (k,v)->assertEquals(k,v,s.getJSONObject(k).toString()) }
    }

    @Test fun freshWindowCanBePublishedAfterSnapshotButNotAfterTheDecisionClock() {
        val s=begin()
        val first=title()
        assertNull(tick(s,first,now=first.elapsed+23L,w=window(first,first.elapsed+20L)))
        val f=title(at=first.elapsed+360,g=49)
        val a=requireNotNull(tick(s,f,now=f.elapsed+23L,w=window(f,f.elapsed+20L)))
        assertEquals(CUT,dispatch(s,f,a,now=f.elapsed+23L))
        val bad=begin()
        assertNull(tick(bad,first,now=first.elapsed+10L,w=window(first,first.elapsed+20L)))
        assertNull(tick(bad,f))
    }

    @Test fun idleOrParkedBootstrapCanWaitButOnlyTwoReadySamplesAuthorize() {
        val s=begin(f=boot(modify={it.put("displayState","parked")}))
        assertTrue(CruiseLateColdSavedTitle.owns(s))
        assertNull(tick(s,title(at=ARM+35_120L,g=47,modify={it.put("displayState","parked")})))
        val (f,a)=nextReady(s)
        assertEquals(CUT,dispatch(s,f,a))
        val lost=begin()
        assertNull(tick(lost,title()))
        assertNull(tick(lost,title(at=ARM+36_120L,g=49,modify={it.put("displayState","parked")})))
        assertNull(tick(lost,title(at=ARM+36_420L,g=50)))
        val unknown=begin(f=boot(modify={it.put("displayState","cleanup")}))
        assertFalse(CruiseLateColdSavedTitle.owns(unknown))
    }

    @Test fun originalG125IsBeyondParkedWindowAndCannotPairWithOriginalG48() {
        val s=begin()
        assertNull(tick(s,title()))
        val tooLate=title("g125")
        assertEquals(94396L,tooLate.elapsed-ARM)
        assertNull(tick(s,tooLate))
        assertEquals("paused",s.getString("status"))
        assertNull(CruiseLogin.next(s,tooLate,tooLate.elapsed))
        assertFalse(s.has("pending"))
    }

    @Test fun remainingGuestWindowAndLocalReadyPairExpiryAreSeparate() {
        val s=begin()
        assertNull(tick(s,title(at=ARM+37_210)))
        assertNull(tick(s,title(at=ARM+37_610,g=49)))  // < 2.5 seconds until parked authority ends
        assertNull(CruiseLateColdSavedTitle.next(s,title(at=ARM+37_650,g=50),ARM+37_650))
        val before=begin()
        assertNull(tick(before,title(at=ARM+10_000L)))
        assertNull(tick(before,title(at=ARM+18_001L,g=49))) // ready window over even with ample parked time
        assertNull(tick(before,title(at=ARM+18_401L,g=50)))
    }

    @Test fun onlyAConsumedForegroundContinueLaunchTicketCanWaitForTheLateTitle() {
        val noTicket=task()
        assertTrue(CruiseResume.begin(noTicket,boot(),null,ARM))
        assertFalse(CruiseLateColdSavedTitle.owns(noTicket))
        assertNull(tick(noTicket,title()))
        assertNull(tick(noTicket,title(at=ARM+36_230,g=49)))
        val automatic=task()
        assertTrue(CruiseResume.begin(automatic,boot(),null,ARM,automatic=true))
        assertFalse(CruiseLateColdSavedTitle.owns(automatic))
        val pending=task()
        assertNull(CruiseNotificationResume.Launch.take(pending,boot(),window(boot(),ARM),ARM))
        assertTrue(CruiseNotificationResume.request(pending,TASK,OPEN))
        assertNull(CruiseNotificationResume.Launch.take(pending,boot(),window(boot(),ARM,pid=NEW+1),ARM))
        assertNull(CruiseNotificationResume.Launch.take(pending,boot(),window(boot(),ARM+60_000),ARM+60_000))
    }

    @Test fun ticketCannotMoveToADifferentTaskHostOrBeConsumedTwice() {
        val s=task()
        val f=boot()
        assertTrue(CruiseNotificationResume.request(s,TASK,OPEN))
        assertFalse(CruiseNotificationResume.request(s,TASK,OPEN+200))
        assertEquals(OPEN,s.getLong(CruiseNotificationResume.KEY))
        val ticket=requireNotNull(CruiseNotificationResume.Launch.take(s,f,window(f,ARM),ARM))
        val other=task().put("hostSession","another-host")
        assertFalse(CruiseResume.beginFromLaunch(other,f,null,ARM,ticket))
        assertFalse(CruiseLateColdSavedTitle.owns(other))
        assertTrue(CruiseResume.beginFromLaunch(s,f,null,ARM,ticket))
        s.put("status","paused")
        assertFalse(CruiseResume.beginFromLaunch(s,f,null,ARM+20L,ticket))
        assertEquals("paused",s.getString("status"))
    }

    @Test fun onlyPassiveTitleSiblingsDoNotNeedToBeDisabledToIdentifyColdOwner() {
        val f=boot(modify={
            val rows=it.getJSONArray("controls")
            for (i in 0 until rows.length()) rows.getJSONObject(i).put("enabled",true)
        })
        val s=begin(f=f)
        assertTrue(CruiseLateColdSavedTitle.owns(s))
        assertNull(tick(s,f,now=ARM+12L))
        val (r,a)=nextReady(s)
        assertEquals("plan_login",a.purpose)
        assertFalse(a.control.path.contains("SwitchAccount")||a.control.path.contains("AllCacheClear"))
        assertEquals(CUT,dispatch(s,r,a))
    }

    @Test fun bootstrapCannotBeAMapOrIdentityPopupOrUntrustedIncompleteShape() {
        for(bad in listOf<(JSONObject)->Unit>(
            { it.getJSONArray("models").put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager")) },
            { it.getJSONArray("models").put(JSONObject().put("type","AccountSelectPopup")) },
            { it.put("models",JSONArray()) },
            { it.put("models",JSONArray().put(JSONObject().put("type","Cruise.Localization"))) },
            { it.getJSONArray("models").getJSONObject(1).put("inputReady",true) },
            { it.remove("teamCodeEditor") },
            { it.put("totalControls",1) },
            { it.put("controls",JSONArray()) },
            { it.getJSONArray("controls").getJSONObject(0).put("path",JSONArray().put("IdentityPopup")) },
            { it.getJSONArray("controls").getJSONObject(0).put("role","login_start") },
            { it.put("lastUserInput",JSONObject().put("at",CUT-1).put("path","")) }
        )) {
            val s=begin(f=boot(modify=bad))
            assertFalse(CruiseLateColdSavedTitle.owns(s))
            assertNull(tick(s,title()));assertNull(tick(s,title(at=ARM+36_126,g=49)))
        }
    }

    @Test fun unknownOrBlockedFrameAndAnyManualMarkerRetireRatherThanRestartPair() {
        val alternatives=listOf<(JSONObject)->Unit>(
            { it.put("lastUserInput",JSONObject().put("at",ARM+35_900).put("path","")) },
            { it.put("lastUserInput",JSONObject.NULL) },
            { it.put("pid",NEW+1) },
            { it.put("displayEpoch",2) },
            { it.getJSONArray("models").getJSONObject(1).put("instance",7373) },
            { it.put("touchActive",true) },
            { it.getJSONArray("models").put(JSONObject().put("type","AccountSelectPopup")) },
            { it.getJSONArray("controls").put(JSONObject().put("id",999)
                .put("role","login_start").put("path",JSONArray().put("Other"))) })
        for(m in alternatives) {
            val s=begin()
            assertNull(tick(s,title()))
            assertNull(tick(s,title(at=ARM+36_050,g=49,modify=m)))
            assertNull(tick(s,title(at=ARM+36_450,g=50)))
            assertNull(tick(s,title(at=ARM+36_850,g=51)))
        }
    }

    @Test fun foregroundWrongWindowAndMissingCaptureRevokeDuringTheWait() {
        for(kind in listOf("other-pid","background","missing","truncated")) {
            val s=begin()
            assertNull(tick(s,title()))
            val between=title(at=ARM+36_105,g=49)
            when(kind) {
                "other-pid"->assertNull(tick(s,between,w=window(between,pid=NEW+1)))
                "background"->assertNull(tick(s,between,w=window(between).put("focused",false)))
                "missing"->CruiseLateColdSavedTitle.observe(s,null,null,ARM+36_105L)
                else->{
                    val torn=JSONObject(between.raw.toString()).put("truncated",true)
                    assertNull(CruiseFrame.read(torn,between.elapsed))
                    CruiseLateColdSavedTitle.observe(s,null,window(between),ARM+36_105L)
                }
            }
            assertNull(tick(s,title(at=ARM+36_430,g=50)))
        }
    }

    @Test fun changedFrozenTeamBudgetOrScopeAndDisconnectedProposalCannotAuthorize() {
        for(redo in listOf<(JSONObject)->Unit>(
            { it.getJSONObject("teamSnapshot").put("_gameFormationId",13) },
            { it.put("observationSpent",71) },
            { it.getJSONObject("checkpoint").put("scene","another-observation") },
            { it.put("hostSession","another-host") }
        )) {
            val s=begin()
            assertNull(tick(s,title()))
            redo(s)
            assertNull(tick(s,title(at=ARM+36_260,g=49)))
        }
        val s=begin()
        val (f,a)=nextReady(s)
        CruiseLateColdSavedTitle.observe(s,null,null,f.elapsed+40)
        assertNull(dispatch(s,f,a))
        assertNull(tick(s,title(at=ARM+36_700,g=50)))
    }

    @Test fun guestCancellationOrReturnToTitleCannotRequeueSameLaunchEvenAfterItsWindow() {
        val s=begin()
        val (f,a)=nextReady(s)
        assertEquals(CUT,dispatch(s,f,a))
        // A negative/undelivered guest outcome changes no scoped permit.
        s.put("lastInput",JSONObject().put("purpose","plan_login").put("delivered",false).put("at",f.elapsed+32))
        assertNull(tick(s,title(at=ARM+36_850,g=51)))
        val returned=title(at=ARM+41_500,g=70)
        assertNull(tick(s,returned))
        assertNull(CruiseLogin.next(s,returned,returned.elapsed))
        assertNull(dispatch(s,f,a))
        assertEquals(OLD,s.getJSONObject(CruiseMirrorMapRecovery.SCOPE).getInt("pid"))
    }
}
