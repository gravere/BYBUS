package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusMirrorDirectoryEvidence
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseMirrorMapRecoveryTest {
    private val pid=28825
    private val oldPid=19322
    private val panel=-32892
    private val side=CruiseControl(-35138,CruiseMirrorMapRecovery.REVIEW,emptyList(),100.0,150.0,"")
    private val confirm=CruiseControl(-35139,CruiseMirrorMapRecovery.CONFIRM,emptyList(),90.0,140.0,"")
    // Control ancestry, save and typed manager are from the original F1
    // tablet map snapshot; subsequent receipt/epochs are deterministic fixtures.
    private val node=CruiseControl(-22365,"Map Canvas/MirrorDungeonFloorUI_ScrollRect/[Rect]Map/MirrorDungeonSectorUI_ScrollRect/MirrorDungeonNodeUI_ScrollRect (0)/[Rect]ImageCollection/[Button]Node",emptyList(),60.0,30.0,"")
    private val run="0:-1:1004:false:false"
    private val id="saved-spider"
    private fun save(type:String)=JSONObject().put("type",type).put("running",true)
        .put("ended",false).put("cleared",false).put("hard",false).put("infinity",false)
        .put("floor",0).put("clearedFloor",-1).put("theme",1004).put("dungeon",8)
    private fun task():JSONObject {
        val options=JSONObject().put("saveRewards",true).put("repeatUntilNoReward",false)
            .put("existingMirror","Continue").put("useRemainingStock",false)
            .put("strategy",JSONObject().put("themeRefreshLimit",0).put("convertRemainingPoints",false))
            .put("supply",JSONObject().put("boxes",false).put("lunacy",false))
        val plan=AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,options)),AutomationBudget(5,0)).json()
            .put("repeat",false).put("maxLunacyRefills",0)
        val journal=JSONObject().put("task",id).put("run",run).put("pid",pid).put("epoch",2000L)
            .put("display",1).put("generation",80).put("stage",-3216).put("opened",-263).put("openGeneration",95)
        val anchor=JSONObject().put("pid",oldPid).put("battle",19399628).put("battleActive",true).put("battleRound",2)
            .put("mirrorRun",run).put("mirrorDungeon",8).put("lastInputAt",1000).put("step",0).put("completed",0)
            .put("directoryRefresh",journal)
        return JSONObject().put("id",id).put("status","recovering").put("planStep",0).put("completedInStep",0)
            .put("plan",plan).put("battleRejoin",anchor).put("resumeStartedAt",2000L).put("resumeTouchAt",1900L)
            .put("inputEpochStartedAt",2000L).put("turns",1).put("modulesUsed",0).put("observationSpent",70)
            .put("recoverySteps",0).put("seenBattle",true).put("battlePhase","selecting")
            .put("smartHand",JSONObject()).put("smartInput",JSONObject()).put("defenseWaiting",JSONObject())
            .put("egoLedger",JSONObject()).put("selectedStage",305).put(CruiseBattleWait.KEY,JSONObject())
    }
    private fun frame(g:Long,t:Long,c:CruiseControl,models:JSONArray,physical:Boolean=true,pid:Int=this.pid):CruiseFrame {
        val ctrl=JSONObject().put("id",c.id).put("enabled",true).put("located",physical)
            .put("centered",true).put("path",JSONArray(c.path.split('/')))
        val raw=JSONObject().put("navigationSchema",1).put("focused",true).put("capturedElapsed",t)
            .put("displayEpoch",1).put("pid",pid).put("generation",g)
            .put("models",models.put(JSONObject().put("type","Cruise.UserResources").put("modules",99)))
            .put("controls",JSONArray().put(ctrl))
        return CruiseFrame(pid,g,t,3096,2064,listOf(c),"fixture",raw)
    }
    @Test fun completedMirrorCanResumeToKeepRewardsAfterManualWinOnlyWithMatchingOwners() {
        val s=task()
        val owner=s.getJSONObject("battleRejoin").put("pid",pid).put("mirrorRun","4:3:1130:true:false")
        owner.remove("directoryRefresh")
        fun finished(type:String)=save(type).put("ended",true).put("cleared",true).put("hard",true)
            .put("floor",4).put("clearedFloor",4).put("theme",1130).put("dungeon",8)
        val map=finished("Dungeon.Mirror.MirrorDungeonUIManager").put("instance",912)
        val slot=finished("Cruise.MirrorSave").put("floors",5)
        val result=JSONObject().put("type",CruiseMirrorSummary.TYPE).put("instance",918)
            .put("page",5).put("lastPage",5).put("nextAvailable",false)
        fun live(g:Long,t:Long)=frame(g,t,node,JSONArray().put(slot).put(map).put(result))
        map.put("theme",1129)
        assertNull(CruiseMirrorSummary.clearedReturn(live(141,2410),owner))
        map.put("theme",1130)
        slot.put("cleared",false)
        assertNull(CruiseMirrorSummary.clearedReturn(live(142,2520),owner))
        slot.put("cleared",true)
        assertNull(poll(s,live(143,2660)))
        assertTrue(s.has("battleRejoin"))
        assertNull(poll(s,live(144,3100)))
        assertFalse(s.has("battleRejoin"))
        assertEquals("running",s.getString("status"))
        assertFalse(s.has("pending"))
        assertEquals(0,s.getInt("modulesUsed"))
    }

    private fun directory(g:Long,t:Long,c:CruiseControl):CruiseFrame {
        val ask=c==confirm
        val proof=save("").apply{remove("type")}.put("schema",1).put("panel",panel).put("item",-221)
            .put("review",if(ask)0 else c.id).put("confirm",if(ask)c.id else 0)
        val model=save("MainUI.MirrorDungeonEntranceScrollUIPanel").put("instance",panel).put("existingDirectory",proof)
        if(ask)model.put("resumeConfirm",confirm.id)
        val ms=JSONArray().put(model).put(save("Cruise.MirrorSave"))
        if(ask)ms.put(JSONObject().put("type","MirrorDungeonAskPopup").put("resume",confirm.id))
        return frame(g,t,c,ms)
    }
    private fun map(g:Long,t:Long,physical:Boolean=true,pid:Int=this.pid):CruiseFrame {
        val m=save("Dungeon.Mirror.MirrorDungeonUIManager").put("instance",18964892)
        val row=JSONObject().put("type","Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI")
            .put("node",1902).put("enter",node.id).put("shown",true).put("next",true).put("interactable",true)
        return frame(g,t,node,JSONArray().put(m).put(save("Cruise.MirrorSave")).put(row),physical,pid)
    }
    private fun poll(s:JSONObject,f:CruiseFrame)=CruiseResume.next(s,f,f.elapsed)
    private fun navigationReceipt(c:CruiseControl,g:Long,at:Long) = JSONObject()
        .put("purpose",LimbusMirrorDirectoryEvidence.PURPOSE).put("pid",pid).put("epoch",2000L)
        .put("generation",g).put("at",at).put("path",c.path).put("control",c.id)
        .put("attempted",true).put("delivered",true)
    private fun afterReview(s:JSONObject=task()):JSONObject {
        s.put("lastInput",JSONObject().put("purpose",LimbusMirrorDirectoryEvidence.REFRESH)
            .put("pid",pid).put("epoch",2000L).put("generation",95L).put("at",2400L)
            .put("attempted",true).put("delivered",true))
        assertNull(poll(s,directory(101,3000,side)))
        assertEquals(side,poll(s,directory(110,3600,side))?.control)
        return s.put("lastInput",navigationReceipt(side,110,3800))
    }
    private fun afterConfirm(s:JSONObject=afterReview()):JSONObject {
        assertNull(poll(s,directory(121,4200,confirm)))
        assertEquals(confirm,poll(s,directory(130,4800,confirm))?.control)
        return s.put("lastInput",navigationReceipt(confirm,130,5000))
    }
    private fun twoMaps(s:JSONObject) {
        assertNull(poll(s,map(144,5600)))
        assertNull(poll(s,map(152,6200)))
    }
    private fun noAdoption(s:JSONObject) {
        assertFalse(s.has(CruiseMirrorMapRecovery.SCOPE));assertNotEquals("running",s.optString("status"))
        assertEquals(1,s.optInt("turns"));assertEquals(0,s.optInt("completedInStep"))
    }
    private fun inactiveRetained():JSONObject = task().apply {
        remove("battleRejoin")
        put("status","paused").put("turns",4)
        put("checkpoint",JSONObject().put("pid",oldPid).put("battle",0).put("battleActive",false)
            .put("mirrorRun",run).put("mirrorDungeon",8).put("lastInputAt",0L).put("capturedAt",1600L))
        put("lastInput",JSONObject().put("purpose","battle_outro").put("pid",oldPid)
            .put("attempted",true).put("delivered",true).put("at",1500L))
        put(CruiseMirrorMapRecovery.SCOPE,JSONObject().put("task",id).put("pid",oldPid).put("run",run)
            .put("dungeon",8).put("floor",0).put("manualAt",0L).put("display",1).put("capturedElapsed",1250L)
            .put("modulesUsed",0).put("moduleBank",99).put("observationSpent",70).put("packSpent",0)
            .put("accountStarlight",2637))
    }

    @Test fun replacementSameRunMapDoesNotOverwriteInactivePostBattleCheckpoint() {
        for (lootVisible in listOf(false,true)) {
            val s=inactiveRetained()
            val original=s.getJSONObject("checkpoint").toString()
            val oldScope=s.getJSONObject(CruiseMirrorMapRecovery.SCOPE).toString()
            fun sample(g:Long,at:Long)=map(g,at).also {
                // Preinstall F1 node 101 is visited, but EGOSTOCK/COST may still be unacknowledged.
                val models=it.raw.getJSONArray("models")
                models.put(JSONObject().put("type","Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI")
                    .put("node",101).put("visited",true).put("routeNext",JSONArray(listOf(200,201))))
                if(lootVisible)models.put(JSONObject().put("type","MirrorDungeonBattleRewardPopup")
                    .put("instance",2458904).put("selectedCount",0).put("maximum",1)
                    .put("rewardTypes",JSONArray(listOf("EGOSTOCK","COST"))))
            }
            assertTrue(CruiseResume.begin(s,sample(141,2700),null,2800L))
            assertNull(poll(s,sample(144,3100)))
            assertNull(poll(s,sample(152,4500)))
            assertEquals("an unproved new-process map cannot replace the original checkpoint",
                original,s.getJSONObject("checkpoint").toString())
            assertEquals(oldScope,s.getJSONObject(CruiseMirrorMapRecovery.SCOPE).toString())
            assertEquals("paused",s.getString("status"));assertFalse(s.has("pending"));assertFalse(s.has("battleRejoin"))
            assertEquals(4,s.getInt("turns"));assertEquals(0,s.getInt("modulesUsed"))
            assertEquals(70,s.getInt("observationSpent"));assertEquals(0,s.getInt("completedInStep"))
        }
    }

    @Test fun replacementTypedReviewAndConfirmDoNotBecomeInactiveDirectoryAuthority() {
        val s=inactiveRetained()
        val original=s.getJSONObject("checkpoint").toString()
        val review=directory(101,2700,side)
        assertTrue(CruiseResume.begin(s,review,null,2800L))
        assertFalse(s.has("battleRejoin"))
        assertFalse(LimbusMirrorDirectoryEvidence.matches(s,review.raw,side.id,side.path))
        val confirmFrame=directory(121,4500,confirm)
        assertFalse(LimbusMirrorDirectoryEvidence.matches(s,confirmFrame.raw,confirm.id,confirm.path))
        assertFalse(LimbusMirrorDirectoryEvidence.refresh(s,review.raw,side.id,side.path,false))
        assertNull(CruiseMirrorMapRecovery.manualCutoff(s,review))
        assertNull(CruiseMirrorMapRecovery.manualCutoff(s,confirmFrame))
        assertNull(poll(s,review.copy(elapsed=3200L)))
        assertNull(poll(s,confirmFrame))
        assertEquals(original,s.getJSONObject("checkpoint").toString())
        assertEquals("paused",s.getString("status"));assertFalse(s.has("pending"));assertFalse(s.has("battleRejoin"))
    }

    @Test fun liveSpiderAndLaterFloorReturnsDoNotNeedAColdDirectoryReceipt() {
        for (floor in listOf(0,3)) {
            val s=task()
            val owner=s.getJSONObject("battleRejoin").put("pid",pid).put("battleRound",3)
            owner.remove("directoryRefresh")
            owner.put("mirrorRun","$floor:"+(floor-1)+":1004:false:false")
            fun live(g:Long,t:Long)=map(g,t).also { f ->
                for (type in listOf("Cruise.MirrorSave","Dungeon.Mirror.MirrorDungeonUIManager"))
                    f.models(type).single().put("floor",floor).put("clearedFloor",floor-1)
            }
            val first=live(441,3000)
            assertNull(poll(s,first));assertNull(poll(s,first))
            assertEquals("recovering",s.getString("status"))
            assertNull(poll(s,live(445,3500)))
            assertEquals("running",s.getString("status"))
            assertFalse(s.has("battleRejoin"));assertFalse(s.has("pending"));assertFalse(s.has("smartHand"))
            assertEquals(1,s.optInt("turns"));assertEquals(0,s.optInt("completedInStep"))
            assertEquals(70,s.getInt("observationSpent"));assertEquals(0,s.getInt("modulesUsed"))
            assertFalse(s.has(CruiseMirrorMapRecovery.SCOPE))
        }
    }

    @Test fun aMapBehindAnUnresolvedPurchaseOrWithoutOwnershipNeverRestartsThePlanner() {
        for (mode in listOf("foreign","unreachable","budget","save","covered","noBattle")) {
            val s=task()
            val owner=s.getJSONObject("battleRejoin").put("pid",pid)
            owner.remove("directoryRefresh")
            if(mode=="foreign")owner.put("pid",oldPid)
            if(mode=="budget")s.put("shopTransaction",JSONObject().put("phase","sent"))
            if(mode=="noBattle")s.remove("seenBattle")
            for ((g,t) in listOf(441L to 3000L,445L to 3500L)) {
                val f=map(g,t,mode!="unreachable")
                if(mode=="save")f.models("Cruise.MirrorSave").single().put("theme",1234)
                if(mode=="covered")f.raw.getJSONArray("models").put(JSONObject().put("type","MirrorDungeonExitPopup"))
                assertNull(poll(s,f))
            }
            assertNotEquals(mode,"running",s.getString("status"));assertFalse(s.has("pending"))
        }
    }

    @Test fun existingProcessMapContinuesUnderSameBoundScope() {
        val s=inactiveRetained()
        assertTrue(CruiseResume.begin(s,map(141,2700,pid=oldPid),null,2800L))
        assertNull(poll(s,map(144,3100,pid=oldPid)))
        val f=map(152,4500,pid=oldPid)
        assertNull(poll(s,f))
        assertEquals("running",s.getString("status"))
        assertEquals(oldPid,s.getJSONObject("checkpoint").getInt("pid"))
        assertNotNull(CruiseMirrorMapRecovery.manualCutoff(s,f))
        assertEquals(4,s.getInt("turns"));assertEquals(0,s.getInt("modulesUsed"))
    }

    @Test fun twoFreshSameRunFramesReadBackTheMapWithoutCreditingOldTurnOrResult() {
        val s=afterConfirm()
        assertNull(poll(s,map(144,5600)));assertFalse(s.has(CruiseMirrorMapRecovery.SCOPE))
        assertNull(poll(s,map(152,6200)))
        assertEquals("running",s.getString("status"));assertTrue(s.has(CruiseMirrorMapRecovery.SCOPE))
        assertEquals(1,s.optInt("turns"));assertEquals(0,s.optInt("completedInStep"))
        assertEquals(0,s.optInt("modulesUsed"));assertEquals(70,s.optInt("observationSpent"))
        assertEquals(pid,s.getJSONObject("checkpoint").getInt("pid"))
        for(k in listOf("battleRejoin","smartHand","smartInput","defenseWaiting","egoLedger","lastInput",
            "seenBattle","selectedStage","battlePhase",CruiseBattleWait.KEY))assertFalse(k,s.has(k))
        assertFalse(CruiseMirrorMapRecovery.pauseIfUnsafe(s,map(160,6800)))
    }
    @Test fun onlyReviewOrUnconfirmedConfirmIsNotAuthorityForMapTakeover() {
        val reviewed=afterReview();twoMaps(reviewed);noAdoption(reviewed)
        for(key in listOf("delivered","attempted","control","path","epoch","pid","generation","at")) {
            val s=afterConfirm();s.getJSONObject("lastInput").remove(key)
            twoMaps(s);noAdoption(s)
        }
    }
    @Test fun newPidTargetOrIdentityChangesDoNotBecomeReentryProof() {
        for(edit in listOf<(CruiseFrame)->Unit>(
            {it.raw.getJSONArray("models").getJSONObject(0).put("theme",1005)},
            {it.raw.getJSONArray("models").getJSONObject(1).put("dungeon",9)},
            {it.raw.getJSONArray("models").getJSONObject(0).put("floor",1)},
            {it.raw.getJSONArray("models").getJSONObject(0).put("clearedFloor",0)},
            {it.raw.getJSONArray("models").getJSONObject(0).put("cleared",true)},
            {it.raw.put("displayEpoch",2)},
            {it.raw.getJSONArray("models").put(save("MainUI.MirrorDungeonEntranceScrollUIPanel"))},
            {it.raw.getJSONArray("models").put(JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4"))},
            {it.raw.getJSONArray("models").put(JSONObject().put("type","MainUI.FormationUIPanel"))},
            {it.raw.getJSONArray("models").getJSONObject(2).put("interactable",false)},
            {it.raw.getJSONArray("models").getJSONObject(3).put("modules",98)},
            {it.raw.getJSONArray("controls").getJSONObject(0).put("located",false)}
        )){
            val s=afterConfirm()
            assertNull(poll(s,map(144,5600).also(edit)));assertNull(poll(s,map(152,6200).also(edit)))
            noAdoption(s)
        }
        val other=afterConfirm()
        assertNull(poll(other,map(144,5600,pid=42325)));assertNull(poll(other,map(152,6200,pid=42325)))
        noAdoption(other)
    }
    @Test fun identicalOrPreReceiptFrameCannotFinishReadback() {
        val s=afterConfirm()
        assertNull(poll(s,map(145,4990)));assertFalse(s.has(CruiseMirrorMapRecovery.SCOPE))
        assertNull(poll(s,map(145,5600)));assertNull(poll(s,map(145,6200)))
        noAdoption(s)
    }
    @Test fun obscuredMapKeepsTheOriginalTaskAndTheOwnedRewardPauseCannotCreditVictory() {
        val s=afterConfirm();twoMaps(s);assertEquals("running",s.getString("status"))
        val g=map(158,6800).also{it.raw.getJSONArray("models").put(JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4"))}
        assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(s,g))
        assertEquals("running",s.optString("status")) // Model alone is ambiguous, no dispatch.
        assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(s,g.copy(elapsed=g.elapsed+8_100L)))
        assertEquals("paused",s.optString("status"));assertTrue(s.has(CruiseMirrorMapRecovery.SCOPE))
        assertFalse(s.has("mirrorRewardTx"));assertEquals(0,s.optInt("completedInStep"));assertEquals(1,s.optInt("turns"))
    }
    @Test fun laterDirectoryAndAnyExtraResourceAuthorityStayFenced() {
        val s=afterConfirm();twoMaps(s);assertEquals("running",s.getString("status"))
        val before=s.toString()
        val defeat=map(155,6400).also{it.raw.getJSONArray("models").put(JSONObject().put("type","AskAfterDefeatBattlePopup"))}
        val defeatState=JSONObject(before)
        assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(defeatState,defeat))
        assertFalse(defeatState.has("failedMirror"));assertFalse(defeatState.has("battleRetry"))
        val lobby=directory(155,6400,side)
        assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(s,lobby))
        assertEquals("paused",s.optString("status"));assertFalse(s.has("pending"))
        for(k in listOf("observationTx","startBuffConfirm","mirrorRewardTx","themeRefreshTx","supplyTransaction")) {
            val copy=JSONObject(before).put(k,JSONObject())
            assertTrue(CruiseMirrorMapRecovery.pauseIfUnsafe(copy,map(158,6800)))
            assertEquals(0,copy.optInt("modulesUsed"));assertEquals(70,copy.optInt("observationSpent"))
            assertTrue(copy.has(k));assertFalse(copy.has("pending"))
        }
    }

    @Test fun aLateHandOnlyGestureNoLongerParksTheSameLiveMapForever() {
        for(purpose in listOf("battle_ego_speed","battle_smart","select","start")){
            val s=task()
            val anchor=s.getJSONObject("battleRejoin").put("pid",pid)
            anchor.remove("directoryRefresh")
            val expired=JSONObject().put("task",id).put("id","expired").put("battleController",anchor.getInt("battle"))
                .put("pid",pid).put("battleRound",2).put("generation",131).put("createdAt",1200L)
                .put("expires",2600L).put("purpose",purpose)
            anchor.put("uncertain",expired)
            s.put("unconfirmedInput",expired)
            fun sample(gen:Long,at:Long,draw:Long)=map(gen,at).also{
                it.raw.put("privateDisplay",true).put("displayFrames",draw).put("displayLastFrameElapsed",at-12)
            }
            assertNull(poll(s,sample(441,3000,101)))
            assertNull(poll(s,sample(442,3480,101)))
            assertEquals("recovering",s.getString("status"));assertTrue(s.has("unconfirmedInput"))
            assertNull(poll(s,sample(445,3600,105)))
            assertEquals("running",s.getString("status"))
            assertFalse(s.has("unconfirmedInput"));assertFalse(s.has("battleRejoin"))
            assertFalse(s.has("pending"))
            assertEquals(1,s.getInt("turns"));assertEquals(0,s.getInt("completedInStep"))
            assertEquals(70,s.getInt("observationSpent"));assertEquals(0,s.getInt("modulesUsed"))
        }
    }

    @Test fun aForeignOrUnresolvedOperationCannotBeDiscardedForAMap(){
        for(reason in listOf("task","pid","controller","round","pending","expired","purchase","feed","covered","generation","noID")){
            val s=task()
            val owner=s.getJSONObject("battleRejoin").put("pid",pid)
            owner.remove("directoryRefresh")
            val op=JSONObject().put("task",id).put("id","expired").put("battleController",owner.getInt("battle"))
                .put("pid",pid).put("battleRound",2).put("generation",131).put("createdAt",1200L)
                .put("expires",2600L).put("purpose","battle_ego_speed")
            s.put("unconfirmedInput",op)
            when(reason){
                "task"->op.put("task","different")
                "pid"->op.put("pid",oldPid)
                "controller"->op.put("battleController",99)
                "round"->op.put("battleRound",1)
                "expired"->op.put("expires",4000L)
                "pending"->s.put("shopTransaction",JSONObject().put("phase","sent"))
                "purchase"->op.put("purpose","plan_shop_service")
                "feed"->op.put("purpose","plan_refill")
                "generation"->op.put("generation",441)
                "noID"->op.remove("id")
            }
            for((g,t) in listOf(441L to 3000L,445L to 3500L)){
                val frame=map(g,t)
                if(reason=="covered")frame.raw.getJSONArray("models").put(JSONObject().put("type","MirrorDungeonExitPopup"))
                assertNull(poll(s,frame))
            }
            assertNotEquals(reason,"running",s.getString("status"))
            assertTrue(s.has("unconfirmedInput"))
            assertFalse(s.has("pending"))
        }
    }

    @Test fun liveBattleRewardRetiresOnlyTheSameExpiredGestureAfterTwoDraws() {
        fun sample(g:Long,t:Long,draw:Long)=map(g,t).also {
            it.raw.put("privateDisplay",true).put("displayFrames",draw).put("displayLastFrameElapsed",t-12)
            val models=it.raw.getJSONArray("models")
            models.put(JSONObject().put("type","MirrorDungeonBattleRewardPopup")
                .put("instance",2458904).put("selectedCount",0).put("maximum",1)
                .put("rewardTypes",JSONArray(listOf("EGOSTOCK","COST"))))
            for(i in 0..1)models.put(JSONObject().put("type","MirrorDungeonBattleRewardCardUI")
                .put("selected",false).put("index",i).put("select",if(i==0)node.id else 913))
        }
        for(why in listOf("valid","task","pid","controller","round","live","shop","purchase","wrongRun","pending","differentHand","stale")) {
            val s=task()
            val owner=s.getJSONObject("battleRejoin").put("pid",pid)
            owner.remove("directoryRefresh")
            val op=JSONObject().put("task",id).put("id","old-hold").put("battleController",owner.getInt("battle"))
                .put("pid",pid).put("battleRound",2).put("generation",131).put("createdAt",1200L)
                .put("expires",2600L).put("purpose","battle_ego_speed")
            owner.put("uncertain",op)
            s.put("unconfirmedInput",op)
            when(why) {
                "task"->op.put("task","foreign")
                "pid"->op.put("pid",oldPid)
                "controller"->op.put("battleController",22)
                "round"->op.put("battleRound",4)
                "live"->op.put("expires",5000L)
                "shop"->s.put("shopTransaction",JSONObject())
                "purchase"->op.put("purpose","plan_shop_buy")
                "wrongRun"->owner.put("mirrorRun","1:0:1:false:false")
                "pending"->s.put("pending",JSONObject())
                "differentHand"->owner.put("uncertain",JSONObject().put("id","foreign"))
            }
            assertNull(poll(s,sample(441,3000,101)))
            assertTrue(s.has("unconfirmedInput"))
            assertNull(poll(s,sample(445,3600,if(why=="stale")101 else 105)))
            assertEquals(why,why=="valid",s.optString("status")=="running")
            assertEquals(why,why!="valid",s.has("unconfirmedInput"))
            if(why=="valid"){
                assertFalse(s.has("pending")||s.has("battleRejoin")||s.has("smartHand"))
                assertEquals(0,s.getInt("modulesUsed"))
                assertEquals(70,s.getInt("observationSpent"))
                assertEquals(1,s.getInt("turns"))
                assertEquals(0,s.getInt("completedInStep"))
            }
        }
    }

    @Test fun cancelledEgoPlaybackDoesNotWaitForANonexistentTurnOnEncounterCards() {
        // Same-process display resumed after a 6.5-second acceleration. Four
        // choice cards bind after battle has disappeared. Nothing here claims a payout.
        fun sample(g:Long,at:Long,frames:Long,cleared:Boolean=false)=map(g,at).also { f ->
            f.raw.put("privateDisplay",true).put("displayFrames",frames).put("displayLastFrameElapsed",at-12)
                .put("battle",JSONObject().put("controllerId",0).put("active",false))
            if(cleared)for(k in listOf("Cruise.MirrorSave","Dungeon.Mirror.MirrorDungeonUIManager"))
                f.models(k).single().put("clearedFloor",0)
            val models=f.raw.getJSONArray("models")
            models.put(JSONObject().put("type","MirrorDungeonBattleRewardPopup")
                .put("instance",2458).put("selectedCount",0).put("maximum",1)
                .put("rewardTypes",JSONArray(listOf("COST","EGOSTOCK","EGOGIFT","STARLIGHT_MIN_MAX"))))
            repeat(4) {i->models.put(JSONObject().put("type","MirrorDungeonBattleRewardCardUI")
                .put("selected",false).put("index",i).put("select",if(i==0)node.id else 100+i))}
        }
        for(why in listOf("cancelled","handoff","prior-build","wrong-run","outstanding-purchase","start")) {
            val s=task().put("resumeStartedAt",1180L)
            val owner=s.getJSONObject("battleRejoin").put("pid",pid)
            owner.remove("directoryRefresh")
            val op=JSONObject().put("task",id).put("id","hold").put("battleController",owner.getInt("battle"))
                .put("pid",pid).put("battleRound",2).put("generation",1899L).put("createdAt",13200L)
                .put("expires",15700L).put("purpose",if(why=="start")"start" else "battle_ego_speed")
            val result=JSONObject().put("id","hold").put("attempted",true).put("delivered",false)
                .put("reason","touch_cancelled").put("touchMillis",6531)
            s.put("pending",op).put("checkpoint",JSONObject(owner.toString())).put("status","running")
            if(why=="handoff" || why=="start"){
                assertEquals(if(why=="start")CruiseFrameLoss.Result.RECOVER else CruiseFrameLoss.Result.WAIT,
                    CruiseFrameLoss.observe(s,false,19900,13200,20000,true))
                if(why=="start")continue
                assertEquals(CruiseFrameLoss.Result.RECOVER,CruiseFrameLoss.observe(s,false,29000,13200,20000,true))
            }
            s.put("status","paused")
            assertTrue(CruiseResume.begin(s,map(1904,30001),result,30002))
            assertFalse(s.has("unconfirmedInput"))
            if(why=="prior-build"){
                owner.put("uncertain",op)
                s.put("unconfirmedInput",op)
            }
            if(why=="wrong-run")owner.put("mirrorRun","0:-1:4010:false:false")
            if(why=="outstanding-purchase")s.put("shopTransaction",JSONObject())
            val changed=why=="prior-build"
            assertNull(poll(s,sample(1930,51000,18330,changed)))
            assertEquals("recovering",s.getString("status"))
            val last=sample(1932,52518,18405,changed)
            assertNull(poll(s,last))
            val ok=why !in listOf("wrong-run","outstanding-purchase")
            assertEquals(why,ok,s.optString("status")=="running")
            assertEquals(0,s.getInt("completedInStep"))
            assertFalse(s.has("pending"))
            if (ok) {
                assertFalse(s.has("battleRejoin")||s.has("unconfirmedInput"))
                assertEquals(node.id,CruiseMirrorScenes.reward(s,last,52519)?.control?.id)
            }
        }
    }

}
