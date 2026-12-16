package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MirrorDispatchTest {
    private val s=JSONObject().put("status","running").put("plan", AutomationPlan(listOf(
        AutomationStep(AutomationJob.Mirror,1,JSONObject().put("existingMirror","Discard"))),AutomationBudget(0,0)).json())
        .put("existingMirrorTx",JSONObject().put("pid",12).put("mode","Discard").put("phase","discardReview")
            .put("rewardOwner",-45876).put("modulesBefore",127))
    private fun frame(gen:Long,owner:Int=-45876,control:Int=7):CruiseFrame {
        val popup=JSONObject().put("type","MainUI.TextOkUIPopup").put("confirmationOwner",owner).put("receive",control)
        return CruiseFrame(12,gen,gen*1000,1200,800,listOf(CruiseControl(control,"Popup/Confirm",emptyList(),100.0,100.0)),
            "reward",JSONObject().put("models",JSONArray().put(popup)))
    }
    private fun request(gen:Long) {
        val action=requireNotNull(CruiseExistingMirror.next(s,frame(gen),gen*1000))
        assertEquals("plan_existing_discard",action.purpose)
        assertEquals("discardSent",s.getJSONObject("existingMirrorTx").optString("phase"))
        s.put("pending",JSONObject().put("purpose",action.purpose).put("pid",12).put("generation",gen)
            .put("control",action.control.id).put("id","tap$gen"))
    }
    private fun rejected(gen:Long)=JSONObject().put("id","tap$gen").put("attempted",false).put("delivered",false)
        .put("reason","occluded")
    @Test fun neverTouchedDiscardRechecksExactOrigin(){
        request(1)
        assertFalse(CruiseReceipts.settle(s,rejected(2)))
        assertTrue(CruiseReceipts.settle(s,rejected(1)))
        assertEquals("discardReview",s.getJSONObject("existingMirrorTx").getString("phase"))
        assertNull(CruiseExistingMirror.next(s,frame(2,owner=-811),2000))
        request(3)
        CruiseReceipts.settle(s,rejected(3))
        assertNull(CruiseExistingMirror.next(s,frame(4,control=17),4000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun ambiguousOrAttemptedNeverReplayed(){
        request(1)
        val unknown=rejected(1).also{it.remove("attempted")}
        val missing=rejected(1).also{it.remove("delivered")}
        for(result in listOf(unknown,missing,rejected(1).put("attempted",true),rejected(1).put("delivered",true))){
            val copy=JSONObject(s.toString())
            CruiseReceipts.settle(copy,result)
            assertEquals("discardSent",copy.getJSONObject("existingMirrorTx").getString("phase"))
            assertNull(CruiseExistingMirror.next(copy,frame(2),2000))
        }
    }
    private fun exitFrame(gen:Long,giveUp:Boolean=true)=CruiseFrame(12,gen,gen*1000,1200,800,
        listOf(CruiseControl(7,"MirrorDungeonExitPopup/Confirm",emptyList(),100.0,100.0)),"map",
        JSONObject().put("models",JSONArray().put(JSONObject().put("type","Cruise.MirrorSave")
            .put("floor",3).put("running",true).put("hard",false).put("ended",false))
            .put(JSONObject().put("type","MirrorDungeonExitPopup").put("giveUp",giveUp).put("confirm",7))))
    private fun requestExit() {
        val task=MirrorGuide.Rabbit.task(160)
        val strategy=task.strategy.copy(picks=task.strategy.picks.copy(restartLimit=1))
        s.remove("existingMirrorTx")
        s.put("plan",task.copy(strategy=strategy).plan().json()).put("failedMirror",JSONObject()
            .put("pid",12).put("floor",3).put("step",0))
        val action=requireNotNull(CruiseExistingMirror.next(s,exitFrame(1),1000))
        assertEquals("plan_navigate",action.purpose)
        s.put("pending",JSONObject().put("purpose",action.purpose).put("pid",12).put("generation",1)
            .put("control",action.control.id).put("id","tap1"))
    }
    @Test fun occludedExitRechecksTheFreshFailedRunPopup(){
        requestExit()
        s.put(CruisePackObservation.KEY,JSONObject().put("phase","unrelated"))
        CruiseReceipts.settle(s,rejected(1))
        assertEquals("navigate",s.getJSONObject("existingMirrorTx").getString("phase"))
        assertEquals("unrelated",s.getJSONObject(CruisePackObservation.KEY).getString("phase"))
        assertEquals(7,CruiseExistingMirror.next(s,exitFrame(2),2000)?.control?.id)
        assertNull(CruiseExistingMirror.next(s,exitFrame(3),3000))
        assertFalse(s.has("failedRestarts"))
    }
    @Test fun exitWillNotRepeatOnAttemptOrChangedPopup(){
        requestExit()
        val changed=JSONObject(s.toString())
        CruiseReceipts.settle(changed,rejected(1))
        assertNull(CruiseExistingMirror.next(changed,exitFrame(2,false),2000))
        assertEquals("paused",changed.optString("status"))
        CruiseReceipts.settle(s,rejected(1).put("attempted",true))
        assertNull(CruiseExistingMirror.next(s,exitFrame(2),2000))
        assertEquals("ending",s.getJSONObject("existingMirrorTx").getString("phase"))
    }
    @Test fun restartCannotInheritCraftsOrTheOpeningQuote(){
        requestExit()
        s.put("targetFusion",JSONObject().put("done_9070",true)).put("openingStarlightReceipt",true)
        CruiseExistingMirror.finish(s)
        assertEquals(1,s.getInt("failedRestarts"))
        assertFalse(s.has("targetFusion"))
        assertFalse(s.has("openingStarlightReceipt"))
    }
    @Test fun obstructionHasALimit(){
        for(i in 1L..4L){request(i);CruiseReceipts.settle(s,rejected(i))}
        assertEquals("paused",s.getString("status"))
        assertFalse(s.has("failedRestarts"))
    }
    @Test fun rejectionDoesNotSpendARetryOrThePackBudget(){
        for(previous in listOf("retry","exit","review")) {
            val pack=previous=="review"
            val key=if(pack)CruisePackObservation.KEY else "battleRetry"
            val action=CruiseBattle.Action(frame(1).controls.single(),if(pack)"plan_navigate" else "plan_retry_confirm")
            val tx=JSONObject().put("phase","sent").put("sent",true)
            MirrorDispatch.mark(tx,frame(1),action,previous)
            s.put(key,tx).put("battleRetries",1).put("packSpent",60)
            if(previous=="exit")s.put("failedMirror",JSONObject())
            s.put("pending",JSONObject().put("pid",12).put("id","tap1").put("generation",1)
                .put("control",7).put("purpose",action.purpose))
            CruiseReceipts.settle(s,rejected(1))
            if(pack)assertEquals("review",tx.getString("phase")) else assertFalse(tx.has("sent"))
            assertFalse(s.has("failedMirror"))
            assertEquals(if(previous=="retry")0 else 1,s.getInt("battleRetries"))
            assertEquals(60,s.getInt("packSpent"))
        }
    }
}
