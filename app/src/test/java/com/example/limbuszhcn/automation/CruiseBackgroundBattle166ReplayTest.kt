package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusBackgroundBattleStart
import com.lody.virtual.client.automation.LimbusBattleSlots
import com.lody.virtual.client.automation.LimbusBattleStartEvidence
import com.lody.virtual.client.automation.LimbusSmartInput
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Structural replay from #166: select without Start, R2 closed bar on a
 * verified background display, live draws, then the same controller's R3. */
class CruiseBackgroundBattle166ReplayTest {
    private val after=100_000L
    private val firstHidden=133_000L

    private fun selecting():JSONObject {
        val s=JSONObject().put("status","running").put("turns",6)
            .put("battleOptions",CruiseBattleOptions(smart=SmartPolicy(enabled=true,rules=emptyList())).json())
            .put("pending",JSONObject().put("id","select").put("pid",18600)
                .put("purpose","select").put("createdAt",after-120).put("generation",758)
                .put("battleController",2184392).put("battleRound",2).put("displayEpoch",10)
                .put("battleWave",1))
        assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","select")
            .put("attempted",true).put("delivered",true).put("at",after)))
        return s
    }

    private fun frame(at:Long,n:Long,round:Int=2,mode:String="hidden",epoch:Int=20,
                      wave:Int=1,privateDisplay:Boolean=true,draws:Long=n):CruiseFrame {
        val controls=mutableListOf<CruiseControl>()
        val rawControls=JSONArray()
        fun control(id:Int,path:String,role:String="",enabled:Boolean=true) {
            if(enabled)controls+=CruiseControl(id,path,emptyList(),200.0,115.0,role)
            rawControls.put(JSONObject().put("id",id).put("path",JSONArray(path.split('/')))
                .put("role",role).put("enabled",enabled).put("located",true).put("centered",true))
        }
        if(mode!="blank")control(8,"Battle/Hud")
        if(mode in setOf("ready","changedHand","disabledStart","ambiguousStart","missingCard"))
            control(9,"Battle/Start","battle_start",enabled=mode!="disabledStart")
        if(mode=="ambiguousStart")control(10,"Battle/OtherStart","battle_start",enabled=false)
        val full=mode in setOf("ready","changedHand","ambiguousStart","missingCard")
        val slots=JSONArray()
        if(full) for(i in 1..7) {
            val picked=100+i
            val skill=if(mode=="changedHand"&&i==3)9876 else 200+i
            slots.put(JSONObject().put("action",i).put("unit",40+i).put("identity",10500+i)
                .put("picked",picked).put("playable",true).put("selectedDefense",false)
                .put("hand",if(mode=="missingCard"&&i==7)JSONArray()
                    else JSONArray().put(JSONObject().put("id",picked).put("skill",skill))))
        }
        val battle=JSONObject().put("active",true).put("supported",true).put("turnKnown",true)
            .put("round",round).put("controllerId",2184392).put("liveControllers",1).put("slotCount",7)
            .put("waveIndex",wave).put("barRead",7).put("selectedAll",true).put("endEnabled",true)
            .put("tactics",true).put("focused",false).put("defenseComplete",full).put("defenseSlots",slots)
        if(mode=="ego")battle.put("ego",JSONObject().put("open",true))
        if(mode=="animation")battle.put("egoAnimation",42)
        val raw=JSONObject().put("pid",18600).put("generation",n).put("status","observing")
            .put("focused",!privateDisplay).put("privateDisplay",privateDisplay)
            .put("displayState",if(privateDisplay)"background" else "ready")
            .put("displayEpoch",epoch).put("displayFrames",draws).put("displayLastFrameElapsed",at)
            .put("capturedElapsed",at).put("receivedElapsed",at).put("battle",battle).put("controls",rawControls)
        if(mode=="truncated")raw.put("truncated",true)
        if(mode=="touch")raw.put("touchActive",true)
        if(mode=="transition")raw.put("displayTransition",true)
        if(mode=="noRender")raw.put("displayLastFrameElapsed",at-3_000)
        return CruiseFrame(18600,n,at,640,290,controls,"battle",raw)
    }

    @Test fun liveSameBackgroundRoundDoesNotHitTheOldFalsePauseBeforeRealProgress() {
        val s=selecting()
        for(i in 0L..65) {
            val at=firstHidden+i*750
            assertNull("same battle never dispatches a second action",CruiseBattle.next(s,frame(at,801+i),at))
            assertEquals("background frame "+i,"running",s.getString("status"))
        }
        val at=183_000L
        assertNull(CruiseBattle.next(s,frame(at,880,round=3,mode="ready"),at))
        assertEquals("ready",s.getString("battlePhase"))
        assertFalse(s.has(CruiseBattleWait.KEY))
        assertEquals(6,s.getInt("turns"))
    }

    @Test fun anOldOrUntrustedSurfaceCannotArmPassiveBackgroundReadback() {
        val at=firstHidden
        for(mode in listOf("blank","disabledStart","ambiguousStart","ego","animation","truncated","touch","transition","noRender")) {
            val s=selecting()
            assertFalse(mode,CruiseBackgroundBattleReadback.defer(s,frame(at,801,mode=mode),at))
        }
        for(f in listOf(frame(at,801,epoch=10),frame(at,801,privateDisplay=false),
                frame(at,801,wave=2),frame(at,801,round=5),frame(at,801).copy(pid=19001))) {
            val s=selecting()
            // Explicit replay metadata even when running this fixture on a pre-fix build.
            s.getJSONObject(CruiseBattleWait.KEY).put("requestWave",1)
            assertFalse(CruiseBackgroundBattleReadback.defer(s,f,at))
        }
        val s=selecting().put("pending",JSONObject().put("id","start"))
        assertFalse(CruiseBackgroundBattleReadback.defer(s,frame(at,801),at))
        // Pure P doesn't capture complete tactics rows and stays on its existing path.
        val plain=selecting()
        plain.remove("battleOptions")
        assertFalse(CruiseBackgroundBattleReadback.defer(plain,frame(at,801),at))
    }

    @Test fun repeatedSnapshotOrSameRenderCounterCannotProveAnimation() {
        val s=selecting()
        val first=frame(firstHidden,801,draws=44)
        assertTrue(CruiseBackgroundBattleReadback.defer(s,first,firstHidden))
        for(i in 1..3) {
            val at=firstHidden+i*700
            assertTrue(CruiseBackgroundBattleReadback.defer(s,frame(at,801+i.toLong(),draws=44),at))
        }
        // Losing the hidden surface before a second actually rendered sample
        // returns control to the ordinary watchdog, not a 75-second hold.
        val at=firstHidden+2600
        assertFalse(CruiseBackgroundBattleReadback.defer(s,frame(at,806,mode="blank"),at))
        assertEquals("running",s.getString("status"))
    }

    @Test fun onlyTwoFreshReadsOfTheExactCompleteHandReturnControlToThePlanner() {
        val s=selecting()
        fun step(ms:Long,index:Long,mode:String,epoch:Int=20):Boolean {
            val at=firstHidden+ms
            return CruiseBackgroundBattleReadback.defer(s,frame(at,801+index,mode=mode,epoch=epoch),at)
        }
        assertTrue(step(0,0,"hidden"));assertTrue(step(750,1,"hidden"))
        assertTrue(step(1500,2,"ready"));assertTrue(step(2250,3,"hidden"))
        assertTrue(step(3000,4,"missingCard"));assertTrue(step(3750,5,"ambiguousStart"))
        assertTrue(step(4500,6,"ready"));assertTrue(step(5250,7,"changedHand"))
        assertTrue(step(6000,8,"changedHand",epoch=21))
        assertFalse(step(6750,9,"changedHand",epoch=21))
        assertEquals(6,s.getInt("turns"))
        assertFalse(s.has("pending"))
    }

    @Test fun timeoutKeepsTheExactTaskAndResourceJournalsWithoutAClick() {
        val s=selecting().put("id","same-run").put("mirrorRewardTx",JSONObject().put("phase","unsubmitted"))
        for(i in 0L..100) {
            val at=firstHidden+i*750
            assertNull(CruiseBattle.next(s,frame(at,801+i),at))
        }
        assertEquals("paused",s.getString("status"))
        assertEquals("same-run",s.getString("id"))
        assertEquals("unsubmitted",s.getJSONObject("mirrorRewardTx").getString("phase"))
        assertEquals(6,s.getInt("turns"))
        assertEquals("background_hidden_bar",s.getJSONObject(CruiseBattleWait.KEY).getString("limit"))
    }

    private data class Ready(
        val state:JSONObject, val source:CruiseFrame, val ready:JSONObject, val request:JSONObject,
        val now:Long
    )

    private fun readyFocused():Ready {
        val s=selecting()
        val smart=s.getJSONObject("battleOptions").getJSONObject("smart")
        s.put("helmBase",JSONObject(smart.toString()).put("floors",JSONArray())).put("helmFloor",1)
        assertTrue(com.lody.virtual.client.automation.LimbusHelmCapture.flags(s,smart) and 4 != 0)
        fun sample(delay:Long,n:Long,mode:String):Pair<CruiseFrame,CruiseBattle.Action?> {
            val f=frame(firstHidden+delay,n,mode=mode)
            val b=f.raw.getJSONObject("battle").put("focused",true)
                .put("stageType","MIRROR_DUNGEON").put("guardFloorIndex",0)
            val slots=b.getJSONArray("defenseSlots")
            for(i in 0 until slots.length())slots.getJSONObject(i).put("targetAction",901+i)
            return f to CruiseBattle.next(s,f,firstHidden+delay)
        }
        assertNull(sample(0,801,"hidden").second)
        assertNull(sample(750,802,"hidden").second)
        assertNull(sample(1500,803,"ready").second)
        val (source,action)=sample(2250,804,"ready")
        assertEquals("start",action?.purpose)
        assertEquals(6,s.getInt("turns"))
        assertFalse(s.optJSONObject("smartHand")?.optBoolean("slotRebased")==true)
        val b=source.raw.getJSONObject("battle")
        assertNotNull(LimbusBattleSlots.selections(b))
        assertNull(LimbusBattleStartEvidence.mixedChain(b))
        val req=JSONObject().put("id","new-start").put("purpose","start").put("battleController",2184392)
            .put("battleRound",2).put("battleWave",1).put("pid",source.pid).put("generation",source.generation)
            .put("displayEpoch",source.raw.optLong("displayEpoch"))
            .put("control",action!!.control.id).put("path",action.control.path)
            .put("createdAt",source.elapsed+30).put("slotTopology",LimbusBattleSlots.layout(b))
        val now=source.elapsed+310
        val latest=JSONObject(source.raw.toString()).put("generation",805)
            .put("capturedElapsed",source.elapsed+270).put("receivedElapsed",source.elapsed+270)
            .put("displayLastFrameElapsed",source.elapsed+300).put("displayFrames",805)
        return Ready(s,source,latest,req,now)
    }

    private fun Ready.enqueue() {
        assertTrue(LimbusBackgroundBattleStart.amend(state,source.raw,request,request.getLong("createdAt")))
        state.put("pending",request)
        assertTrue(LimbusBackgroundBattleStart.required(state,request))
        assertTrue(LimbusBattleSlots.matches(ready,request))
        assertTrue(LimbusBackgroundBattleStart.matches(state,ready,request,now,0))
    }

    @Test fun scopedStartRejectsNewTargetOrSkillWithTheSameTopologyBeforeDown() {
        val p=readyFocused()
        p.enqueue()
        for(change in listOf("target","skill")) {
            val actual=JSONObject(p.ready.toString())
            val row=actual.getJSONObject("battle").getJSONArray("defenseSlots").getJSONObject(2)
            if(change=="target")row.put("targetAction",999)
            else row.getJSONArray("hand").getJSONObject(0).put("skill",99999)
            assertEquals(change,p.request.optString("slotTopology"),LimbusBattleSlots.layout(actual.getJSONObject("battle")))
            assertFalse(change,LimbusBattleSlots.matches(actual,p.request))
            assertFalse(change,LimbusBackgroundBattleStart.matches(p.state,actual,p.request,p.now,0))
        }
    }

    @Test fun scopedStartHonorsManualInterventionBeforeEnqueueAndBeforeDown() {
        val p=readyFocused()
        p.enqueue()
        val at=p.source.elapsed+10
        val getCutoff=LimbusSmartInput::class.java.getDeclaredMethod("manualCutoff",JSONObject::class.java)
        getCutoff.isAccessible=true
        assertEquals(p.source.elapsed,getCutoff.invoke(null,p.request) as Long)
        assertTrue(at<p.request.optLong("createdAt"))
        assertFalse(LimbusBackgroundBattleStart.matches(p.state,p.ready,p.request,p.now,at))
        assertFalse(LimbusBackgroundBattleStart.matches(p.state,p.ready,p.request,p.now,p.now))
        val earlierFence=JSONObject(p.request.toString()).put("sameMirrorManualCutoff",p.source.elapsed-20)
        assertEquals(p.source.elapsed-20,getCutoff.invoke(null,earlierFence) as Long)
    }

    @Test fun matchingDeliveredStartStillSettlesExactlyOnceThroughOriginalReceiptPath() {
        val p=readyFocused()
        p.enqueue()
        val receipt=JSONObject().put("id","new-start").put("attempted",true).put("delivered",true).put("at",p.now)
        assertTrue(CruiseReceipts.settle(p.state,receipt))
        assertEquals("await_transition",p.state.optString("battlePhase"))
        assertTrue(p.state.getJSONObject(CruiseBattleWait.KEY).optBoolean("start"))
        assertEquals(7,p.state.getInt("turns"))
        assertTrue(CruiseReceipts.settle(p.state,receipt))
        assertEquals(7,p.state.getInt("turns"))
    }

    @Test fun scopedStartNeverUsesExpiredOrPausedOrOldDisplayEvidence() {
        val stale=readyFocused()
        val later=stale.source.elapsed+2_501
        stale.request.put("createdAt",later)
        assertFalse(LimbusBackgroundBattleStart.amend(stale.state,stale.source.raw,stale.request,later))
        assertFalse(stale.state.has("pending"))
        val p=readyFocused()
        p.enqueue()
        assertFalse(LimbusBackgroundBattleStart.matches(p.state,p.ready,p.request,p.source.elapsed+2_501,0))
        assertFalse(LimbusBackgroundBattleStart.matches(p.state,JSONObject(p.ready.toString()).put("displayEpoch",21),p.request,p.now,0))
        val stoppedRenderer=JSONObject(p.ready.toString())
            .put("displayFrames",p.source.raw.optLong("displayFrames"))
            .put("displayLastFrameElapsed",p.source.raw.optLong("displayLastFrameElapsed"))
        assertFalse(LimbusBackgroundBattleStart.matches(p.state,stoppedRenderer,p.request,p.now,0))
        p.state.put("status","paused")
        assertFalse(LimbusBackgroundBattleStart.matches(p.state,p.ready,p.request,p.now,0))
        assertEquals(p.request.getString("id"),p.state.getJSONObject("pending").getString("id"))
    }

    @Test fun noSecondStartOrUnscopedRequestAdmittedByTheBackgroundFence() {
        val p=readyFocused()
        p.enqueue()
        val untagged=JSONObject(p.request.toString())
        untagged.remove("backgroundStartCapturedAt")
        assertTrue(LimbusBackgroundBattleStart.required(p.state,untagged))
        assertFalse(LimbusBackgroundBattleStart.matches(p.state,p.ready,untagged,p.now,0))
        assertFalse(LimbusBackgroundBattleStart.amend(p.state,p.source.raw,
            JSONObject(p.request.toString()).put("id","another"),p.now))
        // Rejected before DOWN: passive recheck holds the old select, never
        // lets this evidence manufacture another Start or change the hand.
        assertTrue(CruiseReceipts.settle(p.state,JSONObject().put("id","new-start")
            .put("attempted",false).put("delivered",false).put("reason","background_start_proof_changed")))
        assertFalse(p.state.has("pending"))
        val frame=p.source.copy(generation=805,elapsed=p.now,raw=p.ready)
        assertNull(CruiseBattle.next(p.state,frame,p.now))
        assertEquals(6,p.state.getInt("turns"))

        val unrelated=selecting() // Neither ordinary/Helm path has the recovered hold.
        val normal=JSONObject(untagged.toString())
        normal.remove("slotSelections")
        val before=normal.toString()
        assertFalse(LimbusBackgroundBattleStart.required(unrelated,normal))
        assertTrue(LimbusBackgroundBattleStart.amend(unrelated,p.source.raw,normal,p.now))
        assertEquals(before,normal.toString())
    }
}
