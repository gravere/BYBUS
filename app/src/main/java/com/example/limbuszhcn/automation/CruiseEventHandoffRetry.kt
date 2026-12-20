package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Shortens only the wait to re-observe an interrupted coin-event preamble.
 * It does not replay its control and never bypasses the event's two-frame proof. */
internal object CruiseEventHandoffRetry {
    private const val KEY="eventPreambleRecheck"
    private const val FAST=250L
    private const val NORMAL=2_000L

    private fun owner(f:CruiseFrame):String? {
        val e=f.models("ChoiceEvent.ChoiceEventController").filter{it.optBoolean("active")}.singleOrNull()?:return null
        if(e.optString("eventType")!="COIN_EVENT"||e.opt("resultVisible")!=false||
            e.optInt("instance")==0||e.optInt("event")<=0)return null
        val root=e.optJSONArray("root")?.let{p->(0 until p.length()).joinToString("/"){p.optString(it)}}.orEmpty()
        if(root.isBlank())return null
        return listOf(f.pid,e.optInt("instance"),e.optInt("event"),e.optInt("mirrorPack"),root).joinToString(":")
    }

    fun record(s:JSONObject,f:CruiseFrame,p:JSONObject,r:JSONObject,now:Long) {
        s.remove(KEY)
        val nav=s.optJSONObject("planNavigation")?:return
        val path=p.optString("path")
        val oldOwner=nav.optString("pickerOwner")
        val oldState=s.optString("eventState")
        val known=owner(f)
        // We only re-arm a wait from an exact unattempted input on the known
        // old preamble. Contradictory owners, positive outcomes and
        // unrelated plan_navigate requests never get a ticket.
        if(p.optString("purpose")!="plan_navigate"||s.optString("status")!="running"||
            r.opt("attempted")!=false||r.opt("delivered")!=false||r.optString("id").isBlank()||
            r.optString("id")!=p.optString("id")||p.optInt("pid")!=f.pid||
            p.optLong("displayEpoch",-1)<0||p.optLong("createdAt")<=0||
            p.optLong("generation")<=0||r.optLong("at")<p.optLong("createdAt")||
            nav.optString("pickerStep") !in setOf("open","text")||
            nav.optInt("id")==0||nav.optInt("id")!=p.optInt("control")||nav.optString("pickerPath")!=path||
            !oldOwner.startsWith("${f.pid}:")||!oldState.startsWith("picker:$oldOwner:")||
            (known!=oldOwner&&f.models("ChoiceEvent.ChoiceEventController").any{it.optBoolean("active")}))return
        s.put(KEY,JSONObject().put("owner",oldOwner).put("pid",f.pid).put("generation",p.optLong("generation"))
            .put("display",p.optLong("displayEpoch")).put("after",r.optLong("at"))
            .put("created",p.optLong("createdAt")).put("deadline",now+NORMAL))
    }

    fun reobserve(s:JSONObject,f:CruiseFrame,now:Long):Boolean {
        val ticket=s.optJSONObject(KEY)?:return false
        fun drop():Boolean{s.remove(KEY);return false}
        val last=s.optJSONObject("lastInput")?:return drop()
        val at=ticket.optLong("after")
        val captured=f.raw.optLong("capturedElapsed")
        if(now>=ticket.optLong("deadline")||s.optLong("nextActionAt")!=ticket.optLong("deadline")||
            s.optString("status")!="running"||s.has("pending")||
            f.pid!=ticket.optInt("pid")||f.raw.optLong("displayEpoch",-1)!=ticket.optLong("display")||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L)>ticket.optLong("created")||
            last.optString("purpose")!="plan_navigate"||last.opt("attempted")!=false||last.opt("delivered")!=false||
            last.optLong("at")!=at||last.optLong("generation")!=ticket.optLong("generation")||
            last.optInt("pid")!=f.pid||s.has("shopTransaction")||s.has("planTransaction")||
            s.has("mirrorRewardTx")||s.has("supplyTransaction"))return drop()
        if(!CruiseFrame.current(f.raw,now)||f.generation<=ticket.optLong("generation")||captured<=at||
            now-at<FAST||f.raw.optBoolean("displayTransition")||f.raw.optBoolean("touchActive")||
            !(f.raw.optBoolean("focused")||f.raw.optBoolean("privateDisplay")))return false
        if(f.raw.optBoolean("privateDisplay")&&(f.raw.optLong("displayFrames")<=0||
                f.raw.optLong("displayLastFrameElapsed")<=at))return false
        val expected=ticket.optString("owner")
        val current=owner(f)?:return if(f.models("ChoiceEvent.ChoiceEventController")
            .any{it.optBoolean("active")&&it.optBoolean("resultVisible")})drop() else false
        if(current!=expected)return drop()
        val models=f.raw.optJSONArray("models")
        if((0 until (models?.length()?:0)).any { i->
                val type=models?.optJSONObject(i)?.optString("type").orEmpty()
                type.contains("RewardPopup")||type.contains("MirrorDungeonFinishedPanel")||
                    type.contains("MirrorDungeonProgressPopup")||type.contains("BattleResultUIPanel")||
                    type.contains("MirrorDungeonEntranceScrollUIPanel")
            })return drop()
        if(f.models("TutorialUIManager").any{it.optBoolean("blocksEvent")}||
            f.models("ChoiceEvent.ResultSectionUI").any{it.optBoolean("blocked",true)}||
            f.raw.optJSONObject("battle")?.optBoolean("active")==true)return false
        // No input request here. The caller re-enters ordinary routing; the
        // first permitted event input still requires two fresh matching frames.
        s.remove(KEY)
        if(s.optString("eventState").startsWith("picker:$expected:"))s.remove("eventState")
        s.put("nextActionAt",now)
        return true
    }
}
