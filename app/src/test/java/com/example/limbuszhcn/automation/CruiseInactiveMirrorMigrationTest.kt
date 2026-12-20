package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusParkedMirrorDirectory as Guard
import com.lody.virtual.client.automation.LimbusConsentedMirrorTrial as TrialGuard
import com.lody.virtual.client.automation.LimbusMirrorSavedBattleEntry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Real read-only hierarchy shapes, with the times, plan, formation code,
 * same-window IDs/nonce and all request receipts synthesized here. The two
 * different historical PIDs are not being treated as live dispatch evidence.
 */
class CruiseInactiveMirrorMigrationTest {
    private val shapes=JSONObject(requireNotNull(javaClass.getResourceAsStream("/legacy-mirror-consent-real-shapes.json"))
        .bufferedReader().use{it.readText()})
    private val wall=System.currentTimeMillis()
    private val code=FormationCode.write(Formation("qa",(1..12).map { i->
        FormationMember(i,10000+100*i+1,if(i<6)i else 0,listOf(0,0,0,0,0))
    }))
    private val run="0:-1:1004:false:false"
    private val taskId="legacy-qa"
    private val oldPid=110
    private val pid=220
    private val arm=10_000L
    private val approveAt=10_950L

    private fun task():JSONObject {
        val options=JSONObject().put("existingMirror","Continue").put("saveRewards",true)
            .put("repeatUntilNoReward",false).put("useRemainingStock",false)
            .put("strategy",JSONObject().put("themeRefreshLimit",0).put("convertRemainingPoints",false))
            .put("supply",JSONObject().put("boxes",false).put("lunacy",false))
        val plan=AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1,options)),AutomationBudget(5,0)).json()
            .put("profileId","fixed").put("repeat",false).put("maxLunacyRefills",0)
        val old=JSONObject().put("task",taskId).put("pid",oldPid).put("run",run).put("dungeon",8).put("floor",0)
            .put("epoch",1000L).put("display",1).put("capturedElapsed",1800L).put("manualAt",7L)
            .put("modulesUsed",0).put("moduleBank",99).put("accountStarlight",2637).put("runStarlight",2614)
            .put("observationSpent",70).put("packSpent",0)
        val cp=JSONObject().put("pid",oldPid).put("capturedAt",1900L).put("battle",0).put("battleActive",false)
            .put("mirrorRun",run).put("mirrorDungeon",8).put("lastInputAt",7L)
        return JSONObject().put("id",taskId).put("hostSession","qa-host").put("status","paused").put("profileId","fixed")
            .put("plan",plan).put("planStep",0).put("completedInStep",0).put("turns",4).put("modulesUsed",0)
            .put("lunacyUsed",0).put("refillsUsed",0).put("observationSpent",70)
            .put("teamSnapshot",JSONObject().put("_gameFormationId",14).put("team_code",code).put("profileId","fixed"))
            .put("checkpoint",cp).put(CruiseMirrorMapRecovery.SCOPE,old)
    }

    private fun frame(scene:String,g:Long,t:Long,teamAt:Long=wall,
                      edit:(JSONObject)->Unit={}):CruiseFrame {
        val shape=shapes.optJSONObject(scene)?.let{JSONObject(it.toString())}?:JSONObject()
        val models=shape.optJSONArray("models")?:JSONArray()
        val controls=shape.optJSONArray("controls")?:JSONArray()
        for(i in 0 until models.length()) {
            val v=models.getJSONObject(i)
            if(v.optString("type") in setOf(Guard.DIRECTORY,Guard.SAVE))v.put("cost",510)
        }
        models.put(JSONObject().put("type","Cruise.UserResources").put("modules",105))
        val raw=JSONObject().put("status","observing").put("navigationSchema",1).put("focused",true)
            .put("privateDisplay",false).put("touchActive",false).put("displayTransition",false).put("truncated",false)
            .put("capturedElapsed",t).put("receivedElapsed",t).put("capturedMs",t).put("displayEpoch",3)
            .put("pid",pid).put("generation",g).put("width",3096).put("height",2064)
            .put("models",models).put("controls",controls)
            .put("battle",JSONObject().put("active",scene=="battle").put("controllerId",if(scene=="battle")121 else 0))
            .put("lastUserInput",JSONObject().put("at",9200L))
            .put("formationsAt",teamAt).put("formations",JSONArray().put(JSONObject().put("id",14)
                .put("current",true).put("code",code)))
            .put("inventory",JSONObject().put("ready",true).put("complete",true).put("sampledAt",t-40)
                .put("starlight",2637).put("modules",105).put("session","$pid-27"))
        edit(raw)
        return requireNotNull(CruiseFrame.read(raw,t))
    }
    private fun row(f:JSONObject,type:String):JSONObject =
        f.getJSONArray("models").let { a->(0 until a.length()).map(a::getJSONObject).first{it.optString("type")==type} }
    private fun poll(s:JSONObject,f:CruiseFrame)=CruiseResume.next(s,f,f.elapsed)

    private fun offer():JSONObject {
        val s=task()
        assertTrue(CruiseResume.begin(s,frame("directory",10,arm-100),null,arm))
        assertNull(poll(s,frame("directory",11,10400)))
        assertNull(poll(s,frame("directory",12,10850)))
        assertEquals("paused",s.getString("status"))
        assertEquals(CruiseInactiveMirrorMigration.PROMPT,s.getString("label"))
        assertTrue(CruiseInactiveMirrorMigration.visibleOffer(s,approveAt)!=null)
        return s
    }
    private fun approved():JSONObject = offer().also { s->
        val offer=requireNotNull(CruiseInactiveMirrorMigration.visibleOffer(s,approveAt))
        assertTrue(CruiseInactiveMirrorMigration.accept(s,frame("directory",12,10850),taskId,offer.nonce,approveAt,wall))
        assertEquals("recovering",s.getString("status"))
    }
    private fun guard(s:JSONObject,f:CruiseFrame,q:JSONObject,t:Long):Boolean =
        Guard::class.java.getDeclaredMethod("matches",JSONObject::class.java,JSONObject::class.java,JSONObject::class.java,
            Long::class.javaPrimitiveType).apply { isAccessible=true }.invoke(null,s,f.raw,q,t) as Boolean
    private fun queue(s:JSONObject,f:CruiseFrame,a:CruiseBattle.Action,id:String):JSONObject {
        val q=JSONObject().put("id",id).put("schema",1).put("task",taskId).put("path",a.control.path)
            .put("control",a.control.id).put("purpose",a.purpose).put("pid",f.pid).put("generation",f.generation)
            .put("displayEpoch",f.raw.getLong("displayEpoch")).put("createdAt",f.elapsed+25)
        assertEquals(9201L,CruiseInactiveMirrorMigration.dispatch(s,f,a.control,q,f.elapsed+25))
        s.put("pending",q)
        assertTrue(guard(s,f,q,f.elapsed+40))
        return q
    }
    private fun ack(s:JSONObject,q:JSONObject,delivered:Boolean=true,attempted:Boolean=delivered) {
        val at=q.getLong("createdAt")+80
        assertTrue(CruiseInactiveMirrorMigration.receipt(s,q,JSONObject().put("id",q.getString("id")).put("at",at)
            .put("attempted",attempted).put("delivered",delivered),at+40))
        s.remove("pending")
    }
    private fun review(s:JSONObject):JSONObject {
        assertNull(poll(s,frame("directory",13,11400)))
        val f=frame("directory",14,11900)
        val a=requireNotNull(poll(s,f))
        assertEquals(Guard.REVIEW,a.control.path)
        assertEquals(Guard.PURPOSE,a.purpose)
        return queue(s,f,a,"review")
    }
    private fun confirm(s:JSONObject):JSONObject {
        assertNull(poll(s,frame("modal",15,12500)))
        val f=frame("modal",16,13000)
        val a=requireNotNull(poll(s,f))
        assertEquals(Guard.CONFIRM,a.control.path)
        return queue(s,f,a,"confirm")
    }
    private fun waitingForMap():JSONObject = approved().also { s->ack(s,review(s));ack(s,confirm(s)) }

    @Test fun exactExistingOwnerShapesAreDistinguishedAndNeverNewRunControls() {
        val review=Guard.owner(frame("directory",10,9950).raw,8,run,false)
        val modal=Guard.owner(frame("modal",20,11000).raw,8,run,true)
        assertNotNull(review);assertNotNull(modal)
        assertEquals(review.getInt("item"),modal.getInt("item"))
        assertEquals(review.getInt("panel"),modal.getInt("panel"))
        assertNull(Guard.owner(frame("modal",20,11000).raw,8,run,false))
        assertNull(Guard.owner(frame("directory",10,9950).raw,8,run,true))
        assertNull(Guard.owner(frame("directory",10,9950){row(it,Guard.DIRECTORY).put("entryConfirm",55)}.raw,8,run,false))
        assertNull(Guard.owner(frame("modal",20,11000){row(it,Guard.DIRECTORY).getJSONObject("existingDirectory")
            .getJSONObject("controlProof").put("askScenario",false)}.raw,8,run,true))
    }

    @Test fun ordinaryContinueAndWrongNonceDoNotAuthorizeAnything() {
        val s=offer()
        val f=frame("directory",12,10850)
        assertFalse(CruiseResume.begin(s,f,null,approveAt))
        assertFalse(CruiseInactiveMirrorMigration.accept(s,f,taskId,"stale",approveAt,wall))
        assertNull(CruiseInactiveMirrorMigration.next(s,f,approveAt,wall))
        assertNull(poll(s,frame("modal",13,11400)))
        val issue=requireNotNull(CruiseInactiveMirrorMigration.visibleOffer(s,approveAt))
        assertTrue(issue.description.contains("无法确认是否为原探索"))
        assertTrue(issue.description.contains("首回合"))
        assertTrue(issue.description.contains("不消耗资源"))
        assertTrue(issue.description.contains("不领奖"))
        val ui=CruiseProgress.uiSnapshot(s)
        assertFalse(ui.has(CruiseInactiveMirrorMigration.KEY))
        assertEquals(issue,CruiseInactiveMirrorMigration.visibleOffer(ui,approveAt))
        assertFalse(ui.toString().contains(code))
        assertTrue(CruiseInactiveMirrorMigration.dismiss(s,taskId,issue.nonce))
        assertFalse(CruiseInactiveMirrorMigration.accept(s,f,taskId,issue.nonce,approveAt,wall))
        assertEquals("paused",s.getString("status"))
        assertEquals(oldPid,s.getJSONObject("checkpoint").getInt("pid"))
    }

    @Test fun liveScopedReviewAndConfirmReceiptsPlusTwoIndependentMapAndTeamSamplesAreRequired() {
        val s=waitingForMap()
        val old=s.getJSONObject("checkpoint").toString()
        assertEquals(oldPid,s.getJSONObject(CruiseMirrorMapRecovery.SCOPE).getInt("pid"))
        assertNull(poll(s,frame("map",17,13700,wall-4200)))
        assertNull(poll(s,frame("map",18,14700,wall-4200)))
        assertEquals("recovering",s.getString("status"))
        assertEquals(old,s.getJSONObject("checkpoint").toString())
        assertNull(poll(s,frame("map",19,17300,wall-2200)))
        assertNull(poll(s,frame("map",20,18000,wall-50) {
            it.getJSONObject("inventory").put("sampledAt",17260L)
        }))
        assertEquals("recovering",s.getString("status"))
        val map=frame("map",21,20100,wall)
        assertNull(poll(s,map))
        assertEquals("running",s.getString("status"))
        assertEquals(pid,s.getInt("mirrorProgressPid"))
        assertEquals(0,s.getInt("mirrorFloor"))
        assertFalse(s.getBoolean("mirrorProgressStale"))
        assertNotNull(CruiseProgress.location(CruiseProgress.uiSnapshot(s)))
        assertEquals(pid,s.getJSONObject("checkpoint").getInt("pid"))
        assertEquals(old,s.getJSONObject(CruiseInactiveMirrorMigration.PRIOR).getJSONObject("checkpoint").toString())
        assertFalse(s.getJSONObject(CruiseInactiveMirrorMigration.PRIOR).getBoolean("resultCarried"))
        assertEquals(0,s.getInt("turns"));assertEquals(0,s.getInt("modulesUsed"))
        assertEquals(4,s.getJSONObject(CruiseInactiveMirrorMigration.PRIOR).getJSONObject("metrics").getInt("turns"))
        assertTrue(CruiseHistory.project(s,20120).single().getString("key").startsWith("legacy-check-"))
        assertEquals(70,s.getInt("observationSpent"))
        assertFalse(s.has("seenBattle"));assertFalse(s.has("expectedBattleEntry"));assertFalse(s.has("pending"))
        val scope=s.getJSONObject(CruiseMirrorMapRecovery.SCOPE)
        assertEquals(105,scope.getInt("moduleBank"));assertEquals(2637,scope.getInt("accountStarlight"))
        assertEquals(9201L,CruiseMirrorMapRecovery.manualCutoff(s,map))
        assertTrue(CruiseParkedMirrorRecovery.holdsFrozenTeam(s,map))
    }

    @Test fun guardRejectsNewRunWrongOwnerNewSessionManualTouchWrongRequestAndOutOfOrderPhase() {
        val s=approved();val q=review(s)
        val f=frame("directory",14,11900)
        for(edit in listOf<(JSONObject)->Unit>(
            { it.getJSONObject("inventory").put("session","$pid-28") },
            { it.put("lastUserInput",JSONObject().put("at",11870L).put("path","")) },
            { it.put("displayEpoch",4) },
            { it.getJSONArray("formations").getJSONObject(0).put("id",15) },
            { it.getJSONArray("formations").getJSONObject(0).put("code","different") },
            { row(it,Guard.DIRECTORY).getJSONObject("existingDirectory").put("item",123) },
            { row(it,Guard.DIRECTORY).put("entryConfirm",135) },
            { it.getJSONArray("models").put(JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4")) }
        ))assertFalse(guard(s,frame("directory",14,11900,edit=edit),q,11940))
        assertFalse(guard(s,f,JSONObject(q.toString()).put("id","wrong"),11940))
        assertFalse(guard(s,f,JSONObject(q.toString()).put("path",Guard.CONFIRM),11940))
        assertFalse(guard(s,f,q,approveAt+46_000))
        val modal=frame("modal",15,12500)
        assertFalse(guard(s,modal,q,12540))
    }

    @Test fun rejectedOrMissingReviewReceiptDoesNotAuthorizeConfirmOrMap() {
        val s=approved();val q=review(s)
        assertNull(CruiseInactiveMirrorMigration.next(s,frame("modal",15,12500),12500,wall))
        ack(s,q,false,true)
        assertEquals("paused",s.getString("status"))
        assertFalse(s.has(CruiseInactiveMirrorMigration.KEY))
        assertEquals(oldPid,s.getJSONObject("checkpoint").getInt("pid"))
        val missing=approved();review(missing)
        assertNull(CruiseInactiveMirrorMigration.next(missing,frame("map",20,13700),13700,wall))
        assertEquals(oldPid,missing.getJSONObject("checkpoint").getInt("pid"))
    }

    @Test fun unrelatedManualInputOrDifferentLiveSessionRetiresTheExplicitOfferOrMigration() {
        val edits=listOf<(JSONObject)->Unit>(
            { it.put("lastUserInput",JSONObject().put("at",12340).put("path","")) },
            { it.getJSONObject("inventory").put("session","$pid-29") },
            { it.getJSONObject("inventory").put("modules",104);row(it,"Cruise.UserResources").put("modules",104) }
        )
        for(edit in edits) {
            val s=approved()
            CruiseInactiveMirrorMigration.continuity(s,frame("directory",16,12600,edit=edit),12600)
            assertFalse(s.has(CruiseInactiveMirrorMigration.KEY))
            assertEquals("paused",s.getString("status"))
            assertEquals(oldPid,s.getJSONObject("checkpoint").getInt("pid"))
        }
    }

    @Test fun unreadGapCannotJoinMapSamplesAndBattleOrLootCannotReplaceOldCheckpoint() {
        val s=waitingForMap()
        assertNull(poll(s,frame("map",17,13700,wall-4200)))
        CruiseInactiveMirrorMigration.continuity(s,null,14500)
        assertNull(poll(s,frame("map",19,17100,wall)))
        assertEquals("recovering",s.getString("status"))
        for(scene in listOf("battle","loot")) {
            val stalled=waitingForMap()
            assertNull(poll(stalled,frame(scene,17,13700,wall-4200)))
            assertNull(poll(stalled,frame(scene,19,17100,wall)))
            assertNotEquals("running",stalled.getString("status"))
            assertEquals(oldPid,stalled.getJSONObject("checkpoint").getInt("pid"))
            assertFalse(stalled.has(CruiseInactiveMirrorMigration.PRIOR))
        }
    }

    @Test fun mapWithLaterChangedModuleBankOrWrongGraphNeverInheritsConsent() {
        val s=waitingForMap()
        assertNull(poll(s,frame("map",17,13700,wall-4200)))
        val next=frame("map",19,17100,wall) {
            it.getJSONObject("inventory").put("modules",104)
            row(it,"Cruise.UserResources").put("modules",104)
        }
        assertNull(poll(s,next));assertEquals("paused",s.getString("status"))
        assertEquals(oldPid,s.getJSONObject("checkpoint").getInt("pid"))
        val graph=waitingForMap()
        assertNull(poll(graph,frame("map",17,13700,wall-4200)))
        assertNull(poll(graph,frame("map",19,17100,wall) {
            row(it,"Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").put("routeNext",JSONArray().put(99999))
        }))
        assertNotEquals("running",graph.getString("status"))
    }

    private fun trial():JSONObject = waitingForMap().also { s->
        assertNull(poll(s,frame("map",17,13700,wall-5400)))
        assertNull(poll(s,frame("map",18,16600,wall-2700)))
        assertNull(poll(s,frame("map",19,19500,wall)))
        assertEquals("running",s.optString("status"))
    }
    private fun scope(s:JSONObject)=s.getJSONObject(CruiseMirrorMapRecovery.SCOPE).getJSONObject(CruiseConsentedMirrorTrial.KEY)
    private fun trialRequest(s:JSONObject,f:CruiseFrame,a:CruiseBattle.Action,id:String):JSONObject {
        val q=JSONObject().put("id",id).put("schema",1).put("task",taskId).put("path",a.control.path)
            .put("control",a.control.id).put("purpose",a.purpose).put("pid",f.pid).put("generation",f.generation)
            .put("displayEpoch",3).put("createdAt",f.elapsed+25)
        if(a.purpose=="plan_battle_entry")q.put(LimbusMirrorSavedBattleEntry.PROOF,
            LimbusMirrorSavedBattleEntry.proof(s,f.raw,a.control.id,a.control.path))
        if(a.purpose in setOf("start","select","battle_smart","battle_defense")) {
            q.put("battleController",f.raw.getJSONObject("battle").getInt("controllerId"))
            q.put("battleRound",f.raw.getJSONObject("battle").getInt("round"))
        }
        assertTrue(CruiseConsentedMirrorTrial.dispatch(s,f,a.control,q,f.elapsed+25))
        s.put("pending",q)
        val rows=f.raw.getJSONArray("controls")
        val target=(0 until rows.length()).map(rows::getJSONObject).single{it.optInt("id")==a.control.id}
        assertTrue(TrialGuard.matches(s,f.raw,q,target,f.elapsed+40))
        return q
    }
    private fun trialAck(s:JSONObject,f:CruiseFrame,q:JSONObject,resultEdit:(JSONObject)->Unit={}) {
        val at=q.getLong("createdAt")+40
        val result=JSONObject().put("id",q.getString("id")).put("attempted",true).put("delivered",true).put("at",at)
        resultEdit(result)
        assertTrue(CruiseConsentedMirrorTrial.completeReceipt(s,f,q,result,q.getLong("createdAt")+100))
        assertFalse(s.has("pending"))
    }
    private fun stageInfo(g:Long,at:Long):CruiseFrame=frame("map",g,at) { raw ->
        raw.getJSONArray("controls").put(control(7099,"[Script]UIFrontCanvas/[UIPanel]StageInfoUI/[Rect]Buttons/[Button]EnterButton",""))
    }
    private fun strictStage(s:JSONObject) {
        assertNull(CruiseConsentedMirrorTrial.next(s,stageInfo(21,20600),20600))
        val f=stageInfo(22,21100);val action=requireNotNull(CruiseConsentedMirrorTrial.next(s,f,21100))
        assertEquals(7099,action.control.id)
        trialAck(s,f,trialRequest(s,f,action,"ordinary-stage-detail"))
    }
    private fun form(g:Long,at:Long,paid:Boolean=false):CruiseFrame=frame("map",g,at) { raw ->
        val rows=raw.getJSONArray("models")
        val form=JSONObject().put("type","MainUI.FormationUIPanel").put("instance",770).put("stage",305)
            .put("start",771).put("cost",if(paid)1 else 0).put("ordinaryNode",true).put("showDeck",false)
            .put("battle",true).put("mirrorFormation",true).put("canStart",true).put("formationId",14)
            .put("maximum",7).put("selectedCount",5).put("dataSelectedCount",5)
        rows.put(form)
        for(i in 1..12)rows.put(JSONObject().put("type","MainUI.FormationPersonalityUI").put("hasData",true)
            .put("identity",10000+100*i+1).put("selected",i in 1..5).put("blocked",false).put("order",i))
        raw.getJSONArray("controls").put(control(771,"[Canvas]RatioMainUI/[UIPanel]PersonalityFormationUIPanel(Clone)/[Button]StartBattle",""))
    }
    private fun control(id:Int,path:String,role:String)=JSONObject().put("id",id).put("path",JSONArray(path.split('/')))
        .put("role",role).put("enabled",true).put("located",true).put("centered",true).put("x",10).put("y",10)
    private fun battle(g:Long,at:Long,round:Int,deferred:Boolean=false,selected:Boolean=true)=frame("map",g,at) { raw ->
        raw.put("battle",JSONObject().put("active",true).put("supported",true).put("controllerId",1902).put("turnKnown",true)
            .put("round",round).put("selectedAll",selected).put("endEnabled",selected))
        raw.getJSONArray("controls").put(control(4031,"[Script]BattleUIRoot/[Button]Start","battle_start"))
        raw.getJSONArray("controls").put(control(4032,"[Script]BattleUIRoot/[Button]WinRate","battle_winrate"))
        if(deferred)raw.put("inventory",JSONObject.NULL).put("formations",JSONObject.NULL).put("formationsAt",0)
            .put("battleRosterDeferred",true)
    }

    // On a re-entry the bus is already on the unfinished fight. It alone is
    // interactive, even though the save marks the bus location visited.
    private fun resumedNode(change:(List<JSONObject>)->Unit={}):CruiseFrame=frame("map",20,20000) { raw ->
        val models=raw.getJSONArray("models")
        val rows=(0 until models.length()).map(models::getJSONObject).filter{it.optString("type").endsWith("MirrorDungeonNodeUI")}
        rows.single{it.optInt("node")==201}.put("visited",true)
        val event=rows.single{it.optInt("node")==200}.put("interactable",false).put("next",false)
        val controls=raw.getJSONArray("controls")
        (0 until controls.length()).map(controls::getJSONObject).single{it.optInt("id")==event.optInt("enter")}.put("enabled",false)
        change(rows)
    }

    @Test fun resumeUnfinishedCurrentBattleRequiresTheSameSoleFrontierAtDispatch() {
        val s=trial()
        val map=resumedNode()
        val action=requireNotNull(CruiseConsentedMirrorTrial.next(s,map,20000))
        val q=trialRequest(s,map,action,"reenter")
        assertEquals(201,scope(s).getJSONObject("issued").getInt("node"))
        val changed=resumedNode{rows->rows.single{it.optInt("node")==201}.put("visited",false)}
        val controls=changed.raw.getJSONArray("controls")
        val target=(0 until controls.length()).map(controls::getJSONObject).single{it.optInt("id")==action.control.id}
        assertFalse(TrialGuard.matches(s,changed.raw,q,target,20050))
        trialAck(s,map,q)
        strictStage(s)
    }

    @Test fun noReentryIfTheMapContainsOtherChoicesBrokenRoutesOrLaterVisits() {
        for(mode in listOf("event","fork","future","detached","wrongFloor","ambiguous","missingRoute")) {
            val s=trial()
            val map=resumedNode { rows ->
                val node=rows.single{it.optInt("node")==201}
                when(mode){
                    "event"->node.put("encounterName","EVENT")
                    "fork"->rows.first{it.optInt("node")==200}.put("interactable",true)
                    "future"->rows.first{it.optInt("node")==300}.put("visited",true)
                    "detached"->rows.first{it.optInt("node")==101}.put("routeNext",JSONArray().put(200))
                    "wrongFloor"->node.put("nodeFloor",1)
                    "ambiguous"->rows.first{it.optInt("node")==102}.put("visited",true)
                    "missingRoute"->node.remove("routeNext")
                }
            }
            assertNull(mode,CruiseConsentedMirrorTrial.next(s,map,20000))
        }
    }

    @Test fun failedBeforeAnyNodeInputRequiresFreshExplicitConsent() {
        val s=trial()
        val f=resumedNode{it.single{r->r.optInt("node")==201}.put("next",false)}
        assertNull(CruiseConsentedMirrorTrial.next(s,f,20000))
        assertEquals("paused",s.getString("status"))
        val directory=frame("directory",22,21000)
        val copy=JSONObject(s.toString())
        assertFalse(CruiseResume.begin(copy,directory,null,21100,automatic=true))
        for(key in listOf("issued","nodeReceipt","entryReceipt","start","afterGen")){
            val closed=JSONObject(s.toString())
            scope(closed).put(key,"prior")
            assertFalse(key,CruiseResume.begin(closed,directory,null,21100))
        }
        assertTrue(CruiseResume.begin(s,directory,null,21100))
        assertEquals(4,s.getInt("turns"))
        assertNull(poll(s,frame("directory",23,21500)))
        assertNull(poll(s,frame("directory",24,21900)))
        assertNotNull(CruiseInactiveMirrorMigration.visibleOffer(s,22000))
        assertFalse(s.has("pending"))
    }

    @Test fun boundedLaneOnlySelectsTheUniqueOrdinaryBattleAndRefusesPaidEntry() {
        val s=trial()
        s.put("earningsReceipts",JSONArray())
        val map=frame("map",20,20000)
        val a=requireNotNull(CruiseConsentedMirrorTrial.next(s,map,20000))
        val paid=JSONObject().put("purpose","plan_shop_buy")
        assertFalse(CruiseConsentedMirrorTrial.dispatch(s,map,a.control,paid,20025))
        assertEquals(201,map.models("Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").single{it.optInt("enter")==a.control.id}.getInt("node"))
        val q=trialRequest(s,map,a,"next-node")
        trialAck(s,map,q)
        assertEquals("stage",scope(s).getString("phase"))
        assertFalse(CruiseConsentedMirrorTrial.dispatch(s,map,a.control,paid,20500))
        strictStage(s)
        assertEquals("formation",scope(s).getString("phase"))
        val price=form(25,22000,paid=true)
        assertNull(CruiseConsentedMirrorTrial.next(s,price,22000))
        assertFalse(s.has("pending"))
        assertFalse(s.has("expectedBattleEntry"))
        assertEquals(0,s.getInt("turns"))
        assertNull(CruiseConsentedMirrorTrial.next(s,frame("map",26,22500) {
            it.getJSONArray("models").put(JSONObject().put("type","MainUI.PurchaseEnkephalinModulePanel"))
        },22500))
        assertEquals("paused",s.getString("status"))
    }

    private fun entered():JSONObject {
        val s=trial()
        val map=frame("map",20,20000)
        trialAck(s,map,trialRequest(s,map,requireNotNull(CruiseConsentedMirrorTrial.next(s,map,20000)),"node"))
        strictStage(s)
        val f=form(25,22000)
        val entry=requireNotNull(CruiseConsentedMirrorTrial.next(s,f,22000))
        trialAck(s,f,trialRequest(s,f,entry,"free-entry"))
        return s
    }

    private fun connecting(error:Boolean=false)=form(26,22500).also { f ->
        f.raw.getJSONArray("models").put(JSONObject().put("type","NetworkingUI").put("connecting",true)
            .put("errorActive",error).put("reportActive",false).put("autoQuit",false).put("retryTimer",false)
            .put("quitVisible",false).put("retryReachable",false).put("updateReachable",false))
    }

    @Test fun connectingAfterFreeEntryDoesNotCloseTheTrialOrRepeatTheEntry() {
        val s=entered()
        val wait=connecting()
        assertNull(CruiseConsentedMirrorTrial.next(s,wait,22500))
        assertEquals("running",s.optString("status"))
        assertEquals("battle",scope(s).getString("phase"))
        assertEquals("free-entry",scope(s).getString("entryReceipt"))
        assertFalse(s.has("pending"))
        assertNull(CruiseConsentedMirrorTrial.next(s,battle(30,24000,1,selected=false),24000))
        assertEquals("select",CruiseConsentedMirrorTrial.next(s,battle(31,24500,1,true,false),24500)?.purpose)
    }

    @Test fun connectionCannotHideARealDialogOrChangeOfAccount() {
        for(mode in 0..3){
            val s=entered()
            val f=connecting(mode==0)
            when(mode){
                1->f.raw.getJSONArray("models").put(JSONObject().put("type","MirrorDungeonExitPopup"))
                2->f.raw.put("pid",12345).getJSONObject("inventory").put("modules",1)
                3->f.models("NetworkingUI").single().put("reportActive",true)
            }
            assertNull(CruiseConsentedMirrorTrial.next(s,f,22500))
            assertEquals("paused",s.optString("status"))
            assertFalse(s.has("pending"))
        }
    }

    @Test fun closedOnEntryAllowsOnlyANewProcessToFindTheSaveAfterExplicitContinue() {
        val s=entered()
        CruiseConsentedMirrorTrial.interrupt(s)
        val control=frame("directory",30,24400)
        assertFalse(CruiseResume.begin(JSONObject(s.toString()),control,null,24500))
        val other=frame("directory",31,24600) { it.put("pid",99991) }
        for (blocked in listOf("start","issued","controller","battleSample","battleIdentityAt")){
            val candidate=JSONObject(s.toString())
            scope(candidate).put(blocked,1)
            assertFalse(CruiseResume.begin(candidate,other,null,24700))
        }
        val wrong=JSONObject(s.toString())
        wrong.getJSONObject("expectedBattleEntry").put("freeStage",0)
        assertFalse(CruiseResume.begin(wrong,other,null,24700))
        assertTrue(CruiseResume.begin(s,other,null,24700))
        assertEquals(4,s.getInt("turns"))
        assertTrue(CruiseParkedMirrorRecovery.inProgress(s))
        assertFalse(s.has("expectedBattleEntry"))
        assertFalse(s.has("pending"))
        assertFalse(CruiseConsentedMirrorTrial.owns(s))
    }

    @Test fun genuineStartCountsOnceAndDeferredSecondFrameCanProveAdvanceWithoutAnotherInput() {
        val s=trial()
        val map=frame("map",20,20000)
        trialAck(s,map,trialRequest(s,map,requireNotNull(CruiseConsentedMirrorTrial.next(s,map,20000)),"node"))
        strictStage(s)
        val f=form(25,22000)
        val entry=requireNotNull(CruiseConsentedMirrorTrial.next(s,f,22000))
        assertEquals("plan_battle_entry",entry.purpose)
        trialAck(s,f,trialRequest(s,f,entry,"free-entry"))
        assertTrue(s.getJSONObject("expectedBattleEntry").optBoolean("delivered"))
        val b1=battle(30,24000,1,selected=false)
        assertNull(CruiseConsentedMirrorTrial.next(s,b1,24000))
        val b2=battle(31,24500,1,true,selected=false)
        // A complete sample scoped the new owned controller in b1. The exact
        // native deferred shape is permitted only for that same controller.
        assertTrue(TrialGuard.deferredBattle(b2.raw,scope(s),24500))
        val select=requireNotNull(CruiseConsentedMirrorTrial.next(s,b2,24500))
        assertEquals("select",select.purpose)
        trialAck(s,b2,trialRequest(s,b2,select,"real-planner-select"))
        val linked=battle(32,25800,1,true)
        val autoStart=requireNotNull(CruiseConsentedMirrorTrial.next(s,linked,25800))
        assertEquals("start",autoStart.purpose)
        val start=trialRequest(s,linked,autoStart,"only-start")
        trialAck(s,linked,start)
        assertEquals(1,s.getInt("turns"))
        assertEquals("advancement",scope(s).getString("phase"))
        assertNull(CruiseConsentedMirrorTrial.next(s,battle(33,26700,1,true),26700))
        assertFalse(scope(s).optBoolean("testPassed"))
        assertNull(CruiseConsentedMirrorTrial.next(s,battle(34,27300,2,true),27300))
        assertNull(CruiseConsentedMirrorTrial.next(s,battle(35,27900,2,true),27900))
        assertTrue(scope(s).getBoolean("testPassed"))
        assertEquals("paused",s.getString("status"))
        assertEquals(1,s.getInt("turns"))
        assertNull(CruiseConsentedMirrorTrial.next(s,battle(36,28500,2,true),28500))
    }

    @Test fun forgedDeliveryAndUnsupportedRosterOmissionNeverAdvanceOrIncreaseTurns() {
        val s=trial()
        val t=scope(s)
        val f=battle(30,24000,1,true)
        t.put("phase","battle").put("entryReceipt","entry").put("controller",1902)
        assertFalse(TrialGuard.deferredBattle(f.raw,t,24000))
        t.put("identityController",1902).put("battleIdentityAt",23900)
        assertFalse(TrialGuard.deferredBattle(JSONObject(f.raw.toString()).put("battleRosterDeferred",false),t,24000))
        assertFalse(TrialGuard.deferredBattle(f.raw,t,39000))
        val q=JSONObject().put("id","forged").put("purpose","start").put("createdAt",24025L)
            .put("parkedTrial",t.getString("nonce"))
        s.put("pending",q)
        trialAck(s,f,q)
        assertEquals(0,s.getInt("turns"))
        assertEquals("paused",s.getString("status"))
    }

    @Test fun actualConflictClosesTrialRatherThanBorrowingAPreviousCadenceLease() {
        val s=trial()
        val t=scope(s)
        t.put("phase","battle").put("entryReceipt","confirmed").put("identityController",1902)
            .put("controller",1902).put("battleIdentityAt",23900)
        val bad=battle(30,24000,1).also {
            it.raw.getJSONObject("inventory").put("modules",104)
            row(it.raw,"Cruise.UserResources").put("modules",104)
        }
        assertNull(CruiseConsentedMirrorTrial.next(s,bad,24000))
        assertEquals("paused",s.getString("status"))
        assertFalse(TrialGuard.deferredBattle(battle(31,24500,1,true).raw,t,24500))
        assertFalse(t.has("battleIdentityAt"))
    }

    @Test fun onlyAlreadySelectedFrozenLineupMayBeginAndNotATruncatedPrefix() {
        val s=trial()
        val map=frame("map",20,20000)
        trialAck(s,map,trialRequest(s,map,requireNotNull(CruiseConsentedMirrorTrial.next(s,map,20000)),"node"))
        strictStage(s)
        val truncated=form(25,22000).also {
            val raw=it.raw
            val a=raw.getJSONArray("models")
            for(i in 0 until a.length()) {
                val row=a.getJSONObject(i)
                if(row.optString("type")=="MainUI.FormationPersonalityUI")row.put("selected",row.optInt("identity")==10101)
            }
            row(raw,"MainUI.FormationUIPanel").put("selectedCount",1).put("dataSelectedCount",1)
        }
        assertNull(CruiseConsentedMirrorTrial.next(s,truncated,22000))
        assertEquals("paused",s.getString("status"))
        assertFalse(s.has("expectedBattleEntry"))
        assertFalse(s.has("pending"))
    }

    @Test fun existingOrInterruptedStageInfoCannotSpendTheNodeReceipt() {
        val existing=trial()
        val already=stageInfo(20,20000)
        assertNull(CruiseConsentedMirrorTrial.next(existing,already,20000))
        assertEquals("paused",existing.getString("status"))
        assertFalse(existing.has("pending"))
        val s=trial()
        val map=frame("map",20,20000)
        trialAck(s,map,trialRequest(s,map,requireNotNull(CruiseConsentedMirrorTrial.next(s,map,20000)),"node"))
        assertNull(CruiseConsentedMirrorTrial.next(s,stageInfo(21,20600),20600))
        CruiseConsentedMirrorTrial.continuity(s,frame("map",22,20900),20900)
        assertNull(CruiseConsentedMirrorTrial.next(s,stageInfo(23,21400),21400))
        assertNotNull(CruiseConsentedMirrorTrial.next(s,stageInfo(24,21900),21900))
    }
}
