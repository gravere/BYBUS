package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Only roll back a provisional transition if the exact touch was rejected before DOWN.
 * Never replay a gesture. The next observation must pass the original panel/quote checks. */
internal object MirrorDispatch {
    fun mark(tx:JSONObject,f:CruiseFrame,action:CruiseBattle.Action,previous:String) {
        tx.put("dispatch",JSONObject().put("pid",f.pid).put("generation",f.generation)
            .put("control",action.control.id).put("purpose",action.purpose).put("previous",previous))
    }

    fun settle(s:JSONObject,pending:JSONObject,result:JSONObject):Boolean {
        val purpose=pending.optString("purpose")
        if(pending.optString("id").isBlank()||pending.optString("id")!=result.optString("id")||
            pending.optString("id")!=s.optJSONObject("pending")?.optString("id"))return false
        // Both the exit popup and the pack chooser use plan_navigate. Match the
        // concrete request, never infer its owner from a previous page.
        val keys=when(purpose) {
            "plan_existing_discard","plan_existing_discard_review"->listOf("existingMirrorTx")
            "plan_retry_confirm"->listOf("battleRetry")
            "plan_navigate"->listOf("existingMirrorTx",CruisePackObservation.KEY,"themeRefreshTx")
            else->return false
        }
        val key=keys.singleOrNull { owner->
            val mark=s.optJSONObject(owner)?.optJSONObject("dispatch")?:return@singleOrNull false
            purpose==mark.optString("purpose")&&pending.optInt("pid")>0&&pending.optInt("pid")==mark.optInt("pid")&&
                pending.optLong("generation",-1)==mark.optLong("generation",-2)&&
                pending.has("control")&&pending.optInt("control")==mark.optInt("control")
        }?:return false
        val tx=s.getJSONObject(key)
        val mark=tx.getJSONObject("dispatch")
        tx.remove("dispatch")
        if(key=="battleRetry")CruiseMirrorLink.receipt(tx,mark.optString("previous"),result)
        if(key=="themeRefreshTx" && result.opt("delivered")==false && result.opt("attempted")==true &&
            result.optString("reason") in setOf("touch_cancelled","game_frames_stalled") &&
            result.optLong("at")>=pending.optLong("createdAt") && result.optLong("at")>0) {
            // DOWN may have reached Unity. Only the picker can reconcile this, never resend here.
            tx.put("interruptedAt",result.optLong("at"))
        }
        if(result.opt("delivered")!=false||result.opt("attempted")!=false)return false
        val previous=mark.getString("previous")
        when(key) {
            "battleRetry"->{
                if(previous=="exit"){
                    s.remove("failedMirror")
                }else s.put("battleRetries",(s.optInt("battleRetries")-1).coerceAtLeast(0))
                tx.remove("sent")
            }
            "existingMirrorTx"->{
                tx.put("phase",previous)
                tx.remove("sentAt")
            }
            else->if(previous=="begin")s.remove(key) else tx.put("phase",previous)
        }
        val last=s.optJSONObject("mirrorRejected")
        val attempts=if(last?.optString("purpose")==purpose&&last.optInt("pid")==pending.getInt("pid")&&
            last.optString("previous")==previous)last.optInt("count")+1 else 1
        s.put("mirrorRejected",JSONObject().put("id",pending.getString("id")).put("purpose",purpose).put("previous",previous)
            .put("pid",pending.getInt("pid")).put("count",attempts))
        if(attempts>=4)CruisePlanRunner.stop(s,"弹窗持续被遮挡，请检查后继续")
        return true
    }
}
