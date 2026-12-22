package com.example.limbuszhcn.automation

import org.json.JSONObject

internal object CruiseCompletion {
    fun returnTab(s:JSONObject)=if(s.optBoolean("syncOnly"))1 else 0
    fun shouldReturn(s:JSONObject,session:String)=s.optString("status")=="done" &&
        s.optString("hostSession")==session && !s.optBoolean("returnClaimed") &&
        (s.optBoolean("syncOnly")||s.optBoolean("catalogOnly")||s.optBoolean("inventoryOnly"))

    // A one-run choice belongs to the running record, never a profile or shared plan.
    const val EXIT="exitAfterCruise"
    private const val CLAIMED="exitClaimed"
    private fun runnable(s:JSONObject):Boolean {
        if(s.optString("id").isBlank())return false
        val steps=s.optJSONObject("plan")?.optJSONArray("steps")?:return false
        if(steps.length()==0 || s.has(CLAIMED))return false
        if(listOf("syncOnly","catalogOnly","inventoryOnly","teamSyncOnly","smartOnly").any{s.optBoolean(it)})return false
        return (0 until steps.length()).none {
            steps.optJSONObject(it)?.optJSONObject("options")?.optBoolean(CruiseSettlementConsent.PREVIEW)==true
        }
    }

    fun editable(s:JSONObject)=CruiseRecovery.unfinished(s)&&runnable(s)

    fun claimExit(s:JSONObject,session:String):Boolean {
        if(s.optString("status")!="done" || s.opt(EXIT)!=true || !runnable(s) ||
            session.isEmpty() || s.optString("hostSession")!=session || s.optInt("completionPid")<=0 ||
            s.has("pending") || s.has("planStoppedAt") || s.has("stopReason") ||
            s.optInt("planStep",-1)!=s.getJSONObject("plan").getJSONArray("steps").length() ||
            (s.has("earningsStart")&&!s.optBoolean("earningsSettled")))return false
        s.put(CLAIMED,true)
        return true
    }

    fun stillExiting(latest:JSONObject?,id:String,pid:Int)=latest!=null && id.isNotBlank() && pid>0 &&
        latest.optString("id")==id && latest.optString("status")=="done" &&
        latest.optInt("completionPid")==pid && latest.opt(CLAIMED)==true
}
