package com.example.limbuszhcn.automation

import org.json.JSONObject

/** An expired input without a receipt is not a cancellation. A fresh game can
 * reconcile it on an explicit Continue, without resending the old command. */
internal object CruiseModuleRecovery {
    const val CHECK="moduleResumeCheck"

    fun begin(s:JSONObject,f:CruiseFrame,receipt:JSONObject?,now:Long,automatic:Boolean) {
        val tx=s.optJSONObject("planTransaction")?.takeIf{it.optString("kind")=="module"}?:return
        tx.remove(CHECK)
        if(automatic || s.optString("status")!="paused" || s.has("pending") ||
            tx.optBoolean("replanned") || tx.optBoolean("receiptSeen") || !CruiseWaitClock.expired(s,tx.optLong("at",now),now))return
        val old=s.optJSONObject("unconfirmedInput")?:return
        val id=old.optString("id")
        if(id.isBlank() || s.optString("id").isBlank() || old.optString("task")!=s.optString("id") ||
            old.optString("purpose")!="plan_module" || old.optInt("pid")<=0 || old.optInt("pid")==f.pid ||
            old.optLong("createdAt")<=0 || old.optLong("expires") !in old.optLong("createdAt") until now ||
            tx.has("requestId") && tx.optString("requestId")!=id ||
            old.optBoolean("attempted") || old.optBoolean("delivered"))return
        if(receipt?.optString("id")==id) {
            tx.put("receiptSeen",true)
            return
        }
        val last=s.optJSONObject("lastInput")
        if(last?.optString("purpose")=="plan_module" && last.optLong("at")>=old.optLong("createdAt") &&
            (last.optBoolean("attempted") || last.optBoolean("delivered")))return
        tx.put(CHECK,JSONObject().put("pid",f.pid).put("at",now).put("step",s.optInt("planStep"))
            .put("done",s.optInt("completedInStep")).put("id",id))
    }

    /** An input result can arrive after the first balance sample. Do not
     * turn a known or ambiguous delivery into a second purchase. */
    fun lateReceipt(s:JSONObject,receipt:JSONObject?) {
        val tx=s.optJSONObject("planTransaction")?:return
        val check=tx.optJSONObject(CHECK)?:return
        if(receipt?.optString("id")!=check.optString("id"))return
        tx.remove(CHECK)
        // Even if another command later replaces this receipt on disk, this
        // journal must not qualify as an orphan on a subsequent Continue.
        tx.put("receiptSeen",true)
    }

    enum class Result { STOP, OBSERVE, REPLAN }
    fun check(s:JSONObject,tx:JSONObject,f:CruiseFrame,now:Long,panel:JSONObject,resources:JSONObject?):Result {
        val check=tx.optJSONObject(CHECK)?:return Result.STOP
        val before=tx.optInt("before",-1)
        val energy=tx.optInt("energy",-1)
        val cost=tx.optInt("cost",-1)
        val started=check.optLong("at")
        val raw=f.raw
        val captured=raw.optLong("capturedElapsed",-1)
        if(f.pid!=check.optInt("pid") || check.optInt("step")!=s.optInt("planStep") ||
            check.optInt("done")!=s.optInt("completedInStep") || s.optString("status")!="running" ||
            s.optJSONObject("unconfirmedInput")?.optString("id")!=check.optString("id") ||
            s.has("pending") || s.has("supplyTransaction") || raw.optBoolean("truncated") ||
            !raw.optBoolean("focused") || raw.optBoolean("touchActive") || raw.optBoolean("displayTransition") ||
            (raw.optJSONObject("lastUserInput")?.optLong("at")?:0)>started ||
            captured<=started || captured>f.elapsed || now-captured !in 0..2500L || now-started !in 0..120_000L ||
            before<0 || cost<=0 || energy<cost || panel.optInt("quantity")!=1 ||
            panel.optInt("unitEnergy")!=cost || panel.optInt("owned",-1)!=before ||
            panel.optInt("energy",-1)!=energy || resources?.optInt("modules",-1)!=before ||
            resources.optInt("energy",-1)!=energy || CruisePlanRunner.button(f,panel,"confirm")==null)
            return Result.STOP
        // A cached frame can be polled many times. Require two independent
        // captures on this exact screen and restart the sample after a gap.
        val dt=captured-check.optLong("sample",-1)
        if(!check.has("sample") || dt<0 || dt>5000 || check.optString("scene")!=f.scene) {
            check.put("scene",f.scene).put("sample",captured)
            return Result.OBSERVE
        }
        return if(dt>=1200L)Result.REPLAN else Result.OBSERVE
    }

    fun clearOrphan(s:JSONObject) {
        if(s.optJSONObject("unconfirmedInput")?.optString("purpose")=="plan_module")s.remove("unconfirmedInput")
    }
}
