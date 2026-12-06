package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Mail job evidence without message contents, control IDs, paths, or translated text. */
internal object CruiseMailDiagnostics {
    fun capture(task:JSONObject?,models:List<JSONObject>,controls:JSONArray?):JSONObject? {
        if(task==null)return null
        val step=task.optJSONObject("plan")?.optJSONArray("steps")
            ?.optJSONObject(task.optInt("planStep"))?:return null
        if(step.optString("job")!=AutomationJob.ClaimMail.name)return null

        val mailbox=models.filter{it.optString("type")=="MainUI.MailUIPopup"}
        fun reachable(panel:JSONObject,key:String):Boolean {
            val id=panel.optInt(key)
            return id!=0&&(0 until minOf(controls?.length()?:0,512)).mapNotNull{controls?.optJSONObject(it)}
                .singleOrNull{it.optInt("id")==id}?.let{it.optBoolean("enabled")&&
                    it.optBoolean("located")&&it.optBoolean("centered")&&
                    (!it.has("navigationReachable")||it.optBoolean("navigationReachable"))}==true
        }
        return JSONObject().put("models",mailbox.size)
            .put("emptyNotice",mailbox.any{it.optString("empty").isNotBlank()})
            .put("claimBound",mailbox.any{it.optInt("claim")!=0})
            .put("claimReachable",mailbox.any{reachable(it,"claim")})
            .put("closeBound",mailbox.any{it.optInt("close")!=0})
            .put("closeReachable",mailbox.any{reachable(it,"close")})
    }
}
