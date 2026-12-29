package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseBattleRejoinTest {
    private val button = CruiseControl(71,"Battle/Auto", emptyList(),100.0,60.0,"battle_winrate")
    private val ids = (0..11).map { 10101 + 100 * it }
    private val deployment = listOf(6,3,0,9,8,4,5,7,1,11,2,10).map { ids[it] }
    private val lead = deployment.take(7)

    private fun frame(g:Long, t:Long, pid:Int=22, battle:JSONObject?=null,
        models:List<JSONObject> = emptyList(), controls:List<CruiseControl> = listOf(button)):CruiseFrame {
        val raw=JSONObject().put("status","observing").put("generation",g).put("pid",pid)
            .put("receivedElapsed",t).put("capturedElapsed",t).put("navigationSchema",1)
            .put("focused",false).put("privateDisplay",true).put("displayState","embedded")
            .put("displayEpoch",17).put("displayFrames",g+40).put("displayLastFrameElapsed",t)
            .put("models",JSONArray(models)).put("controls",JSONArray()).put("battle",battle)
        return CruiseFrame(pid,g,t,1280,576,controls,"screen:"+models.joinToString { it.optString("type") },raw)
    }

    private fun hand(kind:String="THREAD_DUNGEON", units:List<Int> = lead, batch:Int=1) = JSONObject()
        .put("active",true).put("turnKnown",true).put("supported",true).put("controllerId",84)
        .put("liveControllers",1).put("focused",true).put("round",1).put("firstRound",true)
        .put("stageType",kind).put("battleStage",503).put("dailyBatch",batch)
        .put("selectionEmpty",true).put("endEnabled",true).put("selectedAll",false)
        .put("defenseComplete",true).put("slotCount",units.size)
        .put("defenseSlots",JSONArray(units.mapIndexed { i,id -> JSONObject()
            .put("identity",id).put("unit",id+2000).put("action",100+i).put("portrait",500+i)
            .put("selectedDefense",false).put("equipped",false).put("targetAction",0) }))

    private fun task(job:AutomationJob=AutomationJob.Thread,batch:Int=1):JSONObject {
        val exp=job==AutomationJob.Experience
        val plan=AutomationPlan(listOf(AutomationStep(AutomationJob.MakeModules,1),
            AutomationStep(job,3,JSONObject().put("stageNumber",5).put("continuous",batch>1)),
            AutomationStep(AutomationJob.ClaimMissions,1)),AutomationBudget(10))
        val s=JSONObject().put("id","keep-my-plan").put("hostSession","before").put("status","running")
            .put("teamSnapshot",CruiseSinners.set(JSONObject().put("team_number",1),deployment.map { ids.indexOf(it) }))
            .put("plan",plan.json()).put("planStep",1).put("completedInStep",1)
            .put("modulesUsed",2).put("turns",9).put("phaseSince",200)
        CruiseHistory.result(s,0,1,true)
        val entry=JSONObject().put("type",if(exp)"MainUI.ExpDungeonItem" else "MainUI.ThreadDungeonSelectStageButton")
            .put("stage",503).put("index",4).put("numberText","5").put("usesModules",true)
            .put("unitCost",2).put("count",batch).put("cost",2*batch).put("unlocked",true).put("skip",false)
        val panel=JSONObject().put("type","MainUI.FormationUIPanel").put("battle",true).put("start",71)
            .put("stage",503).put("cost",2).put("usesModules",true).put("canStart",true).put("showDeck",true)
            .put("dailyKind",if(exp)"exp" else "thread").put("maximum",12).put("activeMaximum",7)
            .put("dailyBatonPass",true).put("dataSelectedCount",12).put("frontSelectedCount",7)
        val deck=JSONObject().put("type","MainUI.FormationUIDeckToggle").put("index",0).put("selected",true)
        val people=ids.map { id-> JSONObject().put("type","MainUI.FormationPersonalityUI").put("identity",id)
            .put("order",deployment.indexOf(id)+1).put("hasData",true).put("blocked",false).put("selected",true) }
        CruiseDaily.rememberEntry(s,frame(1,240,11),entry,2*batch,batch,250)
        val formation=frame(2,300,11,models=people+panel+deck)
        assertNull(CruisePlanRunner.next(s,formation,300))
        assertEquals("plan_daily_entry",CruisePlanRunner.next(s,frame(3,450,11,models=people+panel+deck),450)?.purpose)
        val proof=s.getJSONObject("dailyEntryProof").getJSONArray("deployed")
        assertEquals(lead.sorted(),(0 until proof.length()).map { proof.getInt(it) })
        val first=frame(4,550,11,hand(if(exp)"EXP_DUNGEON" else "THREAD_DUNGEON",batch=batch))
        s.put("checkpoint",formation.checkpoint())
        CruisePlanRunner.observeCheckpoint(s,first)
        CruisePlanRunner.next(s,first,550)
        assertFalse(s.has("planTransaction"))
        assertEquals(2+2*batch,s.getInt("modulesUsed"))
        s.remove("pending")
        val battle=first.raw.getJSONObject("battle").put("controllerId",42).put("round",6).put("firstRound",false)
        s.put("checkpoint",frame(10,1250,11,battle).checkpoint()).put("battlePhase","selecting")
            .put("smartHand",JSONObject().put("scope","11/42/6").put("links",battle.getJSONArray("defenseSlots")))
        assertTrue(CruiseRecovery.restoreSession(s,"after"))
        return s
    }

    private fun resume(s:JSONObject, fresh:JSONObject=hand(), auto:Boolean=false) {
        assertTrue(CruiseResume.begin(s,frame(20,2000,battle=fresh),null,2000,auto))
        for((g,t) in listOf(21L to 2200L,22L to 2780L)) {
            assertNull(CruiseResume.next(s,frame(g,t,battle=fresh),t))
            if(g==21L)assertNotEquals("running",s.optString("status"))
            if(s.optString("status")=="paused")break
        }
    }

    @Test fun userCanReopenPaidDailyWithoutLosingThePlanOrIssuingAnotherEntry() {
        for(job in listOf(AutomationJob.Thread,AutomationJob.Experience))for(batch in 1..2) {
            val s=task(job,batch)
            val plan=s.getJSONObject("plan").toString()
            val fresh=hand(if(job==AutomationJob.Thread)"THREAD_DUNGEON" else "EXP_DUNGEON",lead.reversed(),batch)
            resume(s,fresh)
            assertEquals(s.optString("label"),"running",s.getString("status"))
            assertTrue(CruisePlanRunner.ownsNavigationBattle(s,frame(23,3010,battle=fresh)))
            assertEquals("keep-my-plan",s.getString("id"))
            assertEquals(plan,s.getJSONObject("plan").toString())
            assertEquals(1,s.getInt("completedInStep"))
            assertEquals(1,s.getInt("planStep"))
            assertEquals(2+2*batch,s.getInt("modulesUsed"))
            assertEquals("success",s.getJSONObject("stepResults").getJSONObject("0").getString("status"))
            for(k in listOf("pending","smartHand","battleRejoin","battlePhase","planTransaction"))assertFalse(k,s.has(k))
            val victory=JSONObject().put("type","MainUI.BattleResultUIPanel").put("stage",503)
                .put("progressCount",batch).put("victory",true).put("defeat",false).put("confirm",71)
            fun results(g:Long,t:Long)=frame(g,t,models=listOf(victory))
            assertNull(CruisePlanRunner.next(s,results(24,3150),3150))
            assertEquals(71,CruisePlanRunner.next(s,results(25,3450),3450)?.control?.id)
            assertEquals(1,s.getInt("completedInStep"))
            for(t in listOf(3830L,4290L))assertNull(CruisePlanRunner.next(s,frame(t,t),t))
            assertEquals(1+batch,s.getJSONObject("stepResults").getJSONObject("1").getInt("completed"))
            assertEquals(if(batch==1)1 else 2,s.getInt("planStep"))
            assertEquals(2+2*batch,s.getInt("modulesUsed"))
            assertFalse(s.has("dailyEntryProof"))
        }
    }

    @Test fun foreignStageChangedRosterAutomaticResumeAndMissingProofNeverAuthorizePlaying() {
        val original=task().toString()
        for(reason in listOf("stage","kind","identity","batch","manual","automatic","late","paid","skip","missing",
                "price","notEmpty","wrongProgress","slot","selection","duplicate","otherFight","noProof","hold","oldResult")) {
            val s=JSONObject(original)
            val fresh=hand()
            val slots=fresh.getJSONArray("defenseSlots")
            when(reason) {
                "stage"->fresh.put("battleStage",504)
                "kind"->fresh.put("stageType","EXP_DUNGEON")
                "identity"->slots.getJSONObject(0).put("identity",deployment.last())
                "batch"->fresh.put("dailyBatch",2)
                "manual"->fresh.put("guardDrawing",true)
                "late"->s.put("unconfirmedInput",JSONObject())
                "paid"->s.put("planTransaction",JSONObject().put("kind","daily_entry"))
                "skip"->s.getJSONObject("plan").getJSONArray("steps").getJSONObject(1).getJSONObject("options").put("skip",true)
                "missing"->s.remove("dailyEntryProof")
                "price"->s.put("selectedCost",1)
                "notEmpty"->fresh.put("selectionEmpty",false)
                "wrongProgress"->s.put("completedInStep",2)
                "slot"->slots.remove(1)
                "selection"->slots.getJSONObject(0).put("picked",200)
                "duplicate"->slots.getJSONObject(0).put("action",101)
                "otherFight"->fresh.put("liveControllers",2)
                "noProof"->fresh.remove("battleStage")
                "hold"->fresh.put("round",3)
                "oldResult"->s.put("jobState","result_seen")
            }
            resume(s,fresh,reason=="automatic")
            assertNotEquals(reason,"running",s.optString("status"))
            assertEquals(reason,11,s.getJSONObject("checkpoint").getInt("pid"))
            assertEquals(reason,4,s.getInt("modulesUsed"))
        }
    }

    @Test fun manualLobbyResumeExplainsHowToContinueButDoesNotSpend() {
        val s=task()
        fun lobby(g:Long,t:Long)=frame(g,t,models=listOf(JSONObject().put("type","MainUI.LowerMenuButtonSlot")
            .put("navigationPhase","Lobby").put("navigationSelected",true)))
        assertTrue(CruiseResume.begin(s,lobby(1,2000),null,2000))
        for(t in listOf(2310L,2990L))assertNull(CruiseResume.next(s,lobby(t,t),t))
        assertEquals("paused",s.getString("status"))
        assertTrue(s.getString("label").contains("同一关"))
        assertEquals(4,s.getInt("modulesUsed"))
        resume(s)
        assertEquals("running",s.getString("status"))
    }

    @Test fun newSurfaceOrLateManualTouchCannotConsumeOldConsent() {
        for(reason in listOf("epoch","touch","stale","hidden","owner","frozen")) {
            val s=task()
            assertTrue(CruiseResume.begin(s,frame(10,2000,battle=hand()),null,2000))
            for((g,t) in listOf(11L to 2200L,12L to 2780L)) {
                val f=frame(g,t,battle=hand())
                when(reason) {
                    "epoch"->f.raw.put("displayEpoch",18)
                    "touch"->f.raw.put("lastUserInput",JSONObject().put("at",2100))
                    "stale"->f.raw.put("capturedElapsed",1900)
                    "hidden"->f.raw.put("displayState","background")
                    "owner"->f.raw.getJSONObject("battle").put("controllerId",85)
                    "frozen"->f.raw.put("displayFrames",46)
                }
                assertNull(CruiseResume.next(s,f,t))
                assertNotEquals("running",s.optString("status"))
                if(s.optString("status")=="paused")break
            }
        }
    }

    private fun mirrorSave()=JSONObject().put("type","Cruise.MirrorSave").put("dungeon",8).put("running",true)
        .put("ended",false).put("cleared",false).put("floor",3).put("clearedFloor",2)
        .put("theme",9301).put("infinity",false).put("hard",true)

    private fun other(kind:String, job:AutomationJob):JSONObject {
        val models=if(kind=="MIRROR_DUNGEON")listOf(mirrorSave()) else emptyList()
        val battle=hand(kind).put("battleNode",13).put("controllerId",42)
        val origin=frame(2,1200,11,battle,models)
        val plan=AutomationPlan(listOf(AutomationStep(job,1)),AutomationBudget())
        val s=JSONObject().put("status","running").put("id","old").put("plan",plan.json())
            .put("seenBattle",true).put("planStep",0).put("completedInStep",0).put("modulesUsed",0)
            .put("checkpoint",origin.checkpoint()).put("boughTurn","old").put("turns",5)
        battle.put("round",6).put("firstRound",false)
        CruisePlanRunner.observeCheckpoint(s,frame(3,1600,11,battle,models))
        assertTrue(CruiseRecovery.restoreSession(s,"after"))
        return s
    }

    private fun reenter(s:JSONObject,fresh:JSONObject, models:List<JSONObject>, pid:Int=22, auto:Boolean=false) {
        fun observe(g:Long,t:Long)=frame(g,t,pid,fresh,models)
        assertTrue(CruiseResume.begin(s,observe(7,2000),null,2000,auto))
        for((g,t) in listOf(8L to 2400L,9L to 3100L)) {
            assertNull(CruiseResume.next(s,observe(g,t),t))
            if(s.optString("status")=="paused")break
            if(g==8L)assertEquals("recovering",s.optString("status"))
        }
    }

    @Test fun repeatedContinueBindsOnlyTheRealStageAndNeverReplaysTheOldBattle() {
        for(kind in listOf("MIRROR_DUNGEON","NORMAL_BATTLE","STORY_DUNGEON","STORY_MIRROR_DUNGEON",
                "RAILWAY_DUNGEON","EVENT_DAWN_OF_GREEN","PROJECT_GS","BOSS_RAID","THREAD_DUNGEON","EXP_DUNGEON")) {
            val s=other(kind,if(kind=="MIRROR_DUNGEON")AutomationJob.Mirror else AutomationJob.Battle)
            val save=if(kind=="MIRROR_DUNGEON")listOf(mirrorSave()) else emptyList()
            for(pid in listOf(22,33)) {
                val battle=hand(kind,lead.reversed()).put("battleNode",13)
                reenter(s,battle,save,pid)
                assertEquals(kind+s.optString("label"),"running",s.getString("status"))
                assertEquals("old",s.getString("id"))
                assertEquals(0,s.getInt("modulesUsed"))
                assertEquals(0,s.getInt("completedInStep"))
                assertEquals(5,s.getInt("turns"))
                assertEquals(pid,s.getJSONObject("checkpoint").getInt("pid"))
                assertFalse(s.has("battleRejoin"))
                assertFalse(s.has("boughTurn"))
                assertFalse(s.has("pending"))
                s.put("status","paused")
            }
        }
    }

    @Test fun sameTurnReattachmentPreservesLimitedUseCounters() {
        val s=other("MIRROR_DUNGEON",AutomationJob.Mirror)
            .put("egoLedger",JSONObject().put("round",6).put("scope","0:0:11:42")
                .put("uses",JSONObject().put("1",2)).put("done",JSONObject().put("2","selected"))
                .put("waiting",JSONObject()))
            .put("boughTurn","11/42/6").put("boughFreePick",JSONObject()).put("soloDefenseUsed",2)
        val fresh=hand("MIRROR_DUNGEON").put("battleNode",13).put("round",6).put("firstRound",false)
        reenter(s,fresh,listOf(mirrorSave()),pid=11)
        assertEquals("running",s.getString("status"))
        assertEquals("11/84/6",s.getString("boughTurn"))
        assertFalse(s.has("boughFreePick"))
        val ledger=s.getJSONObject("egoLedger")
        assertEquals("0:0:11:84",ledger.getString("scope"))
        assertFalse(ledger.has("waiting"))
        assertEquals(2,ledger.getJSONObject("uses").getInt("1"))
        assertEquals("selected",ledger.getJSONObject("done").getString("2"))
        assertEquals(2,s.getInt("soloDefenseUsed"))
        assertEquals(6,s.getJSONObject("egoLedger").getInt("round"))
        assertEquals(84,s.getJSONObject("checkpoint").getInt("battle"))
    }

    @Test fun noAmbiguousFightCanAdoptTheCheckpoint() {
        for(reason in listOf("floor","theme","node","noNode","stage","venue","row","auto","late","unconfirmed",
                "settlement","sideEffect","mapScope","staleProof","otherRound","duplicateSave","foreignSave","unconfirmedStart")) {
            val s=other("MIRROR_DUNGEON",AutomationJob.Mirror)
            val save=mirrorSave()
            val fresh=hand("MIRROR_DUNGEON").put("battleNode",13)
            when(reason) {
                "floor"->save.put("floor",4)
                "theme"->save.put("theme",9302)
                "node"->fresh.put("battleNode",14)
                "noNode"->fresh.remove("battleNode")
                "stage"->fresh.put("battleStage",500)
                "venue"->fresh.put("stageType","RAILWAY_DUNGEON")
                "row"->fresh.getJSONArray("defenseSlots").getJSONObject(3).put("identity",deployment.last())
                "late"->s.put("expectedBattleEntry",JSONObject())
                "unconfirmed"->s.put("unconfirmedInput",JSONObject())
                "settlement"->s.put("mirrorRewardTx",JSONObject())
                "sideEffect"->s.put("observationTx",JSONObject())
                "mapScope"->s.put(CruiseMirrorMapRecovery.SCOPE,JSONObject())
                "staleProof"->s.getJSONObject("checkpoint").remove("battleStage")
                "otherRound"->fresh.put("round",2).put("firstRound",false)
                "foreignSave"->save.put("dungeon",9)
                "unconfirmedStart"->s.put(CruiseBattleReceipt.KEY,JSONObject().put("pid",11).put("battleController",42))
            }
            reenter(s,fresh,if(reason=="duplicateSave")listOf(save,save)else listOf(save),auto=reason=="auto")
            assertNotEquals(reason,"running",s.optString("status"))
            assertEquals(reason,11,s.getJSONObject("checkpoint").getInt("pid"))
            assertFalse(s.has("pending"))
        }
    }

    @Test fun originalLineupSurvivesKnockoutsButNotAStageChange() {
        val first=hand("NORMAL_BATTLE")
        val cp=frame(30,100,battle=first).checkpoint()
        val later=hand("NORMAL_BATTLE",lead.take(4)).put("round",6).put("firstRound",false)
        val saved=frame(31,800,battle=later).checkpoint(cp)
        assertEquals(7,saved.getJSONArray("openingRoster").length())
        assertEquals(4,saved.getJSONArray("liveRoster").length())
        val next=frame(32,1200,battle=later.put("battleStage",700)).checkpoint(saved)
        assertFalse(next.has("openingRoster"))
        assertEquals(4,next.getJSONArray("liveRoster").length())
    }

    @Test fun onePausedDailyCanSurviveTwoNewProcessesAndOneOldStyleCheckpoint() {
        val s=task()
        val proof=s.getJSONObject("dailyEntryProof")
        proof.remove("deployed")
        proof.remove("completed")
        proof.remove("number")
        s.getJSONObject("checkpoint").remove("battleStage")
        resume(s)
        assertEquals("running",s.getString("status"))
        assertEquals(22,proof.getInt("ownerPid"))
        assertEquals(11,proof.getInt("pid"))
        s.put("status","paused").put("smartHand",JSONObject().put("scope","22/84/1")
            .put("links",hand().getJSONArray("defenseSlots")))
        reenter(s,hand().put("controllerId",94),emptyList(),33)
        assertEquals("running",s.getString("status"))
        assertEquals(33,proof.getInt("ownerPid"))
        assertEquals(11,proof.getInt("pid"))
        assertEquals(4,s.getInt("modulesUsed"))
        assertEquals(1,s.getInt("completedInStep"))
    }

    @Test fun elapsedClockFromAnEarlierBootCannotHideAUserTouchAfterResume() {
        val s=task()
        s.getJSONObject("checkpoint").put("lastInputAt",3_500_000L)
        assertTrue(CruiseResume.begin(s,frame(20,2000,battle=hand()),null,2000))
        for (t in listOf(2300L,2900L)) {
            val f=frame(t,t,battle=hand())
            f.raw.put("lastUserInput",JSONObject().put("at",2120L))
            assertNull(CruiseResume.next(s,f,t))
            if(s.optString("status")=="paused")break
        }
        assertNotEquals("running",s.optString("status"))
        assertEquals(11,s.getJSONObject("checkpoint").getInt("pid"))
    }

    @Test fun anInterveningSwitchDisarmsAUserRequestAndRequiresAnotherExplicitContinue() {
        val s=task()
        val stale=frame(22,2800,battle=hand())
        assertTrue(CruiseResume.begin(s,frame(20,2000,battle=hand()),null,2000))
        assertNull(CruiseResume.next(s,frame(21,2200,battle=hand()),2200))
        assertTrue(CruiseResume.begin(s,stale,null,2800,automatic=true))
        assertNull(CruiseResume.next(s,frame(23,2900,battle=hand()),2900))
        assertEquals("paused",s.getString("status"))
        assertEquals(1,s.getInt("completedInStep"))
        assertFalse(s.has("pending"))
    }

    @Test fun unknownSceneOrChangedStageUnderReusedControllerIsRejected() {
        val s=other("NONE",AutomationJob.Battle)
        reenter(s,hand("NONE"),emptyList())
        assertEquals("paused",s.getString("status"))
        val other=other("NORMAL_BATTLE",AutomationJob.Battle)
        val newStage=hand("NORMAL_BATTLE").put("controllerId",42).put("battleStage",812)
        reenter(other,newStage,emptyList(),11)
        assertEquals("paused",other.getString("status"))
        assertEquals(503,other.getJSONObject("checkpoint").getInt("battleStage"))
    }
}
