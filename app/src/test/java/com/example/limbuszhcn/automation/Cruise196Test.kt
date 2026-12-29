package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class Cruise196Test {
    @Test fun failedBackgroundPickerDragReacquiresAfterPopupOnlyOnFreshUnselectedCard() {
        val panel=JSONObject().put("type","MirrorDungeonSelectThemeUIPanel").put("instance",9)
        val card=JSONObject().put("theme",10).put("normal",true).put("select",1).put("cardHeight",400)
        val f=CruiseFrame(7,4,3000,1200,800,listOf(CruiseControl(1,"card",emptyList(),300.0,120.0,"mirror_theme")),"picker",
            JSONObject().put("models",JSONArray().put(panel)))
        val s=state();val strategy=MirrorStrategy(themeRefreshLimit=0)
        fun next(at:Long,gen:Long)=CruiseThemes.next(s,f.copy(generation=gen,elapsed=at),listOf(card),strategy,false,at)
        assertNotNull(next(3000,4))
        val pending=JSONObject().put("id","t").put("purpose","plan_theme").put("control",1).put("pid",7).put("generation",4).put("dragY",.5)
        val result=JSONObject().put("id","t").put("attempted",true).put("delivered",false).put("reason","game_frames_stalled").put("at",4600)
        assertFalse(CruiseThemes.receipt(s,pending.put("pid",8),result))
        assertTrue(CruiseThemes.receipt(s,pending.put("pid",7),result))
        s.put("lastInput",JSONObject().put("purpose","plan_notice").put("delivered",true))
        assertNull(next(6000,5));assertNull(next(6500,4))
        card.put("pinOn",true);assertNull(next(6600,6))
        card.put("pinOn",false)
        assertNotNull(next(6800,7))
        assertTrue(CruiseThemes.receipt(s,pending.put("generation",7),result.put("at",8300)))
        assertNull(next(10200,8));assertEquals("paused",s.optString("status"))
    }
    @Test fun rejectedRetryRetainsTheDeliveredLoginAndWaitsForSceneTransition() {
        val trigger=CruiseControl(12,"[Script]LoginSceneManager/[Canvas]/[Trigger]TouchArea",emptyList(),100.0,100.0,"login_start")
        val f=CruiseFrame(7,1,1000,1000,500,listOf(trigger),"title",JSONObject().put("focused",true)
            .put("models",JSONArray().put(JSONObject().put("type","LoginSceneManager").put("inputReady",true))))
        val s=state()
        assertNotNull(CruiseLogin.next(s,f,1000))
        fun pending(id:String,at:Long,generation:Long)=JSONObject().put("id",id).put("purpose","plan_login")
            .put("pid",7).put("generation",generation).put("path",trigger.path).put("createdAt",at)
        val delivered=JSONObject().put("id","first").put("attempted",true).put("delivered",true).put("reason","delivered")
        s.put("pending",pending("first",1000,1))
        assertTrue(CruiseReceipts.settle(s,delivered))
        s.put("lastInput",JSONObject().put("purpose","plan_login").put("delivered",true).put("at",1100))
        assertNotNull(CruiseLogin.next(s,f.copy(generation=2,elapsed=6500),6500))
        val rejected=JSONObject().put("id","retry").put("attempted",false).put("delivered",false).put("reason","target_missing")
        s.put("pending",pending("retry",6500,2))
        assertTrue(CruiseReceipts.retryNavigation(s,f.copy(generation=3,elapsed=7000),rejected,7000))
        assertTrue(CruiseReceipts.settle(s,rejected))
        s.put("lastInput",JSONObject().put("purpose","plan_login").put("delivered",false).put("attempted",false).put("at",7000))
        for(now in listOf(10000L,20000L,40000L))assertNull(CruiseLogin.next(s,f.copy(generation=4,elapsed=now),now))
        assertEquals("running",s.getString("status"));assertEquals(1,s.getJSONObject("navigationRetry").getInt("attempts"))
        assertEquals(2,s.getInt("loginAttempts"));assertEquals(1000L,s.getLong("loginDeliveredAt"))
        assertFalse(CruiseLogin.present(f.copy(controls=emptyList(),scene="home")))
        assertNotNull(CruiseLogin.next(s,f.copy(pid=8,generation=1,elapsed=50000),50000))
        assertFalse(s.has("loginDeliveredAt"));assertEquals(1,s.getInt("loginAttempts"))
    }
    @Test fun coveredTitleDoesNotPauseAnAlreadyProgressingLogin() {
        val pending=JSONObject().put("id","title").put("purpose","plan_login").put("pid",7).put("generation",1)
            .put("path","[Script]LoginSceneManager/[Canvas]/[Trigger]TouchArea").put("createdAt",1000)
        val receipt=JSONObject().put("id","title").put("attempted",false).put("delivered",false).put("reason","occluded")
        val f=CruiseFrame(7,2,1200,1000,500,emptyList(),"loading",JSONObject().put("focused",true))
        val s=state().put("pending",pending).put("loginSentAt",1000)
        assertTrue(CruiseReceipts.retryNavigation(s,f,receipt,1300))
        assertTrue(CruiseReceipts.retryNavigation(s,f,receipt,3300))
        assertTrue(CruiseReceipts.retryNavigation(s,f,receipt,5300))
        assertFalse(CruiseReceipts.retryNavigation(s,f,receipt,7300))
        assertFalse(CruiseReceipts.retryNavigation(state().put("pending",pending),f,JSONObject(receipt.toString()).put("attempted",true),1300))
        assertFalse(CruiseReceipts.retryNavigation(state().put("pending",JSONObject(pending.toString()).put("path","TitleLogin/Google")),f,receipt,1300))
        CruiseReceipts.settle(s,receipt)
        assertFalse(s.has("pending"));assertFalse(s.has("loginSentAt"))
    }
    @Test fun titleRetryRequiresAReadyFreshFrameAndStopsAfterThreeTouches() {
        val trigger=CruiseControl(12,"[Script]LoginSceneManager/Start",emptyList(),100.0,100.0,"login_start")
        val model=JSONObject().put("type","LoginSceneManager").put("inputReady",true)
        val f=CruiseFrame(7,1,100,1000,500,listOf(trigger),"title",JSONObject().put("models",JSONArray().put(model)))
        val s=state()
        assertEquals("plan_login",CruiseLogin.next(s,f,100)?.purpose)
        s.put("lastInput",JSONObject().put("purpose","plan_login").put("delivered",true).put("at",150))
        assertNull(CruiseLogin.next(s,f.copy(elapsed=5200),5200))
        model.put("inputReady",false)
        assertNull(CruiseLogin.next(s,f.copy(generation=2,elapsed=5200),5200))
        model.put("inputReady",true)
        assertNotNull(CruiseLogin.next(s,f.copy(generation=2,elapsed=5200),5200))
        assertNotNull(CruiseLogin.next(s,f.copy(generation=3,elapsed=10400),10400))
        assertNull(CruiseLogin.next(s,f.copy(generation=4,elapsed=16000),16000))
        assertEquals(3,s.getInt("loginAttempts"))
    }
    @Test fun titleRetryNeverTouchesAnAccountChoiceOrUnknownBlocker() {
        val trigger=CruiseControl(12,"[Script]LoginSceneManager/Start",emptyList(),100.0,100.0,"login_start")
        val f=CruiseFrame(7,2,6000,1000,500,listOf(trigger),"title",JSONObject())
        val s=state().put("loginPid",7).put("loginSentAt",100).put("loginGeneration",1)
            .put("lastInput",JSONObject().put("purpose","plan_login").put("delivered",true).put("at",150))
        assertNull(CruiseLogin.next(s,f,6000))
        val account=f.copy(controls=listOf(trigger.copy(role="",path="TitleLogin/Google")))
        assertNull(CruiseLogin.next(s,account,7000))
    }
    private fun state(id:String="test")=JSONObject().put("schema",1).put("id",id).put("status","running").put("startedAt",1000)
    private fun panel()=JSONObject().put("type","MirrorDungeonStartBuffCardUIPanel").put("instance",10)
        .put("points",65).put("spent",0).put("charged",false).put("starlightCost",-65).put("purchasable",true)
        .put("purchaseConfirm",2).put("convertToggle",3).put("convertRemainingPoints",true)
        .put("quotePoints",65).put("quoteSpent",0).put("quoteStarlightCost",-65)
    private fun frame(p:JSONObject)=CruiseFrame(7,4,3000,1200,800,(1..4).map{CruiseControl(it,"UI/Button$it",emptyList(),100.0,100.0)},"opening",
        JSONObject().put("models",JSONArray().put(p).put(JSONObject().put("type","MirrorDungeonStartBuffCardUI")
            .put("instance",11).put("cost",10).put("selected",false))))

    @Test fun conversionOffIsReadBackBeforeConfirmingAndConfirmCannotRepeat() {
        val s=state();val p=panel();val strategy=MirrorStrategy(startBuffs=emptyList())
        assertEquals(3,CruiseStartBuffs.next(s,frame(p),strategy,3000)?.control?.id)
        assertNull(CruiseStartBuffs.next(s,frame(p),strategy,4000))
        assertFalse(s.has("startBuffConfirm"))
        p.put("convertRemainingPoints",false)
        assertEquals("plan_start_buffs_confirm",CruiseStartBuffs.next(s,frame(p).copy(generation=5),strategy,4500)?.purpose)
        assertNull(CruiseStartBuffs.next(JSONObject(s.toString()),frame(p),strategy,5000))
    }
    @Test fun conversionOnAndUnknownStateNeverSilentlyConfirm() {
        val p=panel().put("convertRemainingPoints",false);val s=state()
        assertEquals(3,CruiseStartBuffs.next(s,frame(p),MirrorStrategy(startBuffs=emptyList(),convertRemainingPoints=true),3000)?.control?.id)
        p.remove("convertRemainingPoints")
        assertNull(CruiseStartBuffs.next(state(),frame(p),MirrorStrategy(startBuffs=emptyList()),4000))
    }
    @Test fun enablingConversionDoesNotAuthorizeExtraStarlight() {
        val p=panel().put("quoteStarlightCost",10)
        val s=state();assertNull(CruiseStartBuffs.next(s,frame(p),MirrorStrategy(startBuffs=emptyList(),convertRemainingPoints=true),3000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun cardGestureUsesCardGeometryOnPhonesAndTabletsWithoutLeavingSurface() {
        for(h in listOf(720,1080,1600))for(ratio in listOf(.36,.55,.66)) {
            val c=CruiseControl(1,"card",emptyList(),100.0,h*.18,"mirror_theme")
            val card=JSONObject().put("cardHeight",h*ratio).put("dragDistance",h*ratio*.9)
            val drag=requireNotNull(CruiseThemes.dragDistance(card,c,h))
            assertTrue(drag>.30);assertTrue(drag<=.70);assertTrue(c.y+drag*h<h)
        }
        assertNull(CruiseThemes.dragDistance(JSONObject().put("cardHeight",600),CruiseControl(1,"card",emptyList(),20.0,700.0,"mirror_theme"),800))
        assertNull(CruiseThemes.dragDistance(JSONObject(),CruiseControl(1,"card",emptyList(),20.0,100.0,"mirror_theme"),800))
    }
    @Test fun ordinaryNavigationAlsoRequiresAnObservationAfterInput() {
        val s=state().put("lastInput",JSONObject().put("delivered",true).put("purpose","plan_navigate").put("at",3100))
        assertFalse(CruisePacing.fresh(s,frame(panel())))
        assertTrue(CruisePacing.fresh(s,frame(panel()).copy(elapsed=3200)))
    }
    @Test fun cardRetryIsBoundedEvenBeforeFloorObservationArrives() {
        val p=JSONObject().put("type","MirrorDungeonSelectThemeUIPanel").put("instance",9)
        val card=JSONObject().put("theme",10).put("normal",true).put("select",1).put("cardHeight",400)
        val f=CruiseFrame(7,4,3000,1200,800,listOf(CruiseControl(1,"card",emptyList(),300.0,120.0,"mirror_theme")),"picker",
            JSONObject().put("models",JSONArray().put(p)))
        val s=state();val strategy=MirrorStrategy(themeRefreshLimit=0)
        assertNotNull(CruiseThemes.next(s,f,listOf(card),strategy,false,3000))
        s.put("lastInput",JSONObject().put("purpose","plan_theme").put("delivered",true).put("at",3100))
        assertNotNull(CruiseThemes.next(s,f.copy(generation=5,elapsed=5200),listOf(card),strategy,false,5200))
        assertEquals(2,s.getJSONObject("themeSelection").getInt("attempts"))
        s.put("lastInput",JSONObject().put("purpose","plan_theme").put("delivered",true).put("at",5300))
        assertNull(CruiseThemes.next(s,f.copy(generation=6,elapsed=7400),listOf(card),strategy,false,7400))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun historySurvivesNewTasksAndDoesNotMoveCompletedTimestampOnPolling() {
        val dir=Files.createTempDirectory("cruise-history").toFile()
        try {
            val store=AutomationStore(dir);val now=System.currentTimeMillis()
            val old=state().put("status","done").put("startedAt",now-1000).put("updatedAt",now)
            store.write("cruise.json",old)
            val first=store.read(CruiseHistory.FILE)!!
            assertNull(CruiseHistory.update(first,old,now+3000))
            store.write("cruise.json",state("new").put("status","waiting").put("startedAt",now))
            val all=CruiseHistory.today(AutomationStore(dir).read(CruiseHistory.FILE),now+5000)
            assertEquals(2,all.size);assertEquals(1,all.count{it.status=="success"})
        } finally {dir.deleteRecursively()}
    }
    @Test fun stoppingInfiniteRunDoesNotMarkLaterTasksSuccessful() {
        val plan=CruisePlanSettings(mirror=true,mirrorRuns=0,saveRewards=false,mail=true).plan()
        val s=state().put("plan",plan.json()).put("completedInStep",2)
        CruisePlanRunner.stopRepeating(s,"模块不足",true)
        val entries=CruiseHistory.project(s,System.currentTimeMillis())
        assertEquals("stopped",entries.first().getString("status"));assertEquals(2,entries.first().getInt("completed"))
        assertEquals("pending",entries.last().getString("status"));assertEquals("模块不足",entries.first().getString("reason"))
    }
    @Test fun pausedAndFailedOutcomesRetainReasonAndHistoryIsBounded() {
        val now=System.currentTimeMillis();val s=state().put("status","paused").put("label","页面没有切换，已暂停")
        assertEquals("paused",CruiseHistory.project(s,now).single().getString("status"))
        s.put("status","ended").put("failureReason","页面没有切换")
        assertEquals("页面没有切换",CruiseHistory.project(s,now).single().getString("reason"))
        val entries=JSONArray((0..550).map{JSONObject().put("key","old$it").put("at",now).put("status","success")})
        val updated=CruiseHistory.update(JSONObject().put("schema",1).put("entries",entries),s,now)!!
        assertEquals(500,updated.getJSONArray("entries").length())
    }

    @Test fun titleWaitDoesNotUseLastAttemptWhileConnectionIsInProgress() {
        val model=JSONObject().put("type","LoginSceneManager").put("inputReady",true)
        val net=JSONObject().put("type","NetworkingUI").put("connecting",true)
        val trigger=CruiseControl(12,"[Script]LoginSceneManager/Start",emptyList(),100.0,100.0,"login_start")
        val f=CruiseFrame(7,52,24001,1000,500,listOf(trigger),"title",JSONObject().put("models",JSONArray().put(model).put(net)))
        val s=state().put("loginAttempts",2).put("loginGeneration",20).put("loginPid",7).put("loginSentAt",100)
            .put("lastInput",JSONObject().put("purpose","plan_login").put("delivered",true).put("at",110))
        assertNull(CruiseLogin.next(s,f,24001))
        assertEquals(2,s.getInt("loginAttempts"))
        net.put("connecting",false)
        assertNull(CruiseLogin.next(s,f.copy(generation=53,elapsed=25000),25000))
        assertEquals("plan_login",CruiseLogin.next(s,f.copy(generation=54,elapsed=30100),30100)?.purpose)
        assertEquals(3,s.getInt("loginAttempts"))
    }
}
