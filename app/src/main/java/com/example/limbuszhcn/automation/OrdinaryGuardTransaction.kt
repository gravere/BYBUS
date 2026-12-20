package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusOrdinaryGuardEvidence
import org.json.JSONObject

/** A collapsed drawer is a distinct readback outcome, not permission to replay a card. */
internal object OrdinaryGuardTransaction {
    private const val KEY="guardTransaction"
    enum class Check { None, Waiting, Reopen, Commit, Blocked }

    private fun slot(row:JSONObject)=JSONObject().also{out->
        for(k in listOf("action","identity","unit","portrait","defense","picked","equipped","selectedDefense"))
            if(row.has(k))out.put(k,row.get(k))
    }

    fun sent(s:JSONObject,move:JSONObject,f:CruiseFrame,b:JSONObject,input:JSONObject,now:Long) {
        if(b.opt("focused")!=false||input.optString("stage")!="card"||input.optInt("skill",-1)!=0||
            !input.has("picked")||move.has(KEY))return
        // A lightweight/legacy read may drive its existing normal selection, but
        // it cannot authorize recovery of a delivered input without a timed source.
        val captured=f.raw.optLong("capturedElapsed")
        if(!f.raw.has("capturedElapsed")||!f.raw.has("displayEpoch")||captured<=0||
            f.raw.optLong("displayEpoch",-1)<0||now-captured !in 0..1500||
            f.raw.optBoolean("truncated")||f.raw.optBoolean("touchActive")||f.raw.optBoolean("displayTransition"))return
        val row=SmartPlanner.rows(b.optJSONArray("defenseSlots")).singleOrNull {
            it.optInt("action")==input.optInt("action")&&it.optInt("identity")==input.optInt("identity")
        }?:return
        val others=LimbusOrdinaryGuardEvidence.otherSlots(b,row.optInt("action"))?:return
        if(!row.optBoolean("equipped")||row.optBoolean("selectedDefense")||row.optInt("defense")!=input.optInt("control")||
            row.optInt("unit")==0||row.optInt("portrait")==0||row.optInt("picked",-1)!=input.optInt("picked"))return
        if(input.optInt("picked")!=0&&SmartPlanner.rows(row.optJSONArray("hand")).count {
                it.optInt("id")==input.optInt("picked")&&it.optInt("skill")>0
            }!=1)return
        move.put(KEY,JSONObject(input.toString()).put("after",now).put("generation",f.generation)
            .put("scope","${f.pid}/${b.optInt("controllerId")}/${b.optInt("round")}")
            .put("unit",row.getInt("unit")).put("portrait",row.getInt("portrait")).put("others",others)
            .put("epoch",f.raw.optLong("displayEpoch",-1)).put("width",f.width).put("height",f.height)
            .put("privateDisplay",f.raw.optBoolean("privateDisplay")).put("draws",f.raw.optLong("displayFrames")))
        s.put("smartGuardEvidence",JSONObject().put("pid",f.pid).put("controller",b.optInt("controllerId"))
            .put("round",b.optInt("round")).put("action",row.optInt("action")).put("identity",row.optInt("identity"))
            .put("unit",row.optInt("unit")).put("generation",f.generation).put("epoch",f.raw.optLong("displayEpoch"))
            .put("stage","card").put("status","sent").put("before",slot(row)))
    }

    // A scheduled sweep follows the first live gap, which can move backwards
    // independently of moves[at]. Keep its one in-flight edit on the hand.
    private fun current(hand:JSONObject):JSONObject? =
        if(tracked(hand)) hand else hand.optJSONArray("moves")?.optJSONObject(hand.optInt("at",-1))

    fun clearSweep(hand:JSONObject) { hand.remove(KEY) }

    fun delivered(s:JSONObject,p:JSONObject,r:JSONObject) {
        val hand=s.optJSONObject("smartHand")?:return
        val move=current(hand)?:return
        val tx=move.optJSONObject(KEY)?:return
        val input=p.optJSONObject("smartInput")?:return
        if(p.optString("purpose")!=SmartBattle.PURPOSE||
            p.optString("id").isBlank()||p.optString("id")!=r.optString("id")||r.opt("delivered")!=true||
            p.optLong("createdAt")<tx.optLong("after")||r.optLong("at")<p.optLong("createdAt")||
            tx.optString("scope")!="${p.optInt("pid")}/${p.optInt("battleController")}/${p.optInt("battleRound",-1)}")return
        if(tx.optBoolean("reopened")) {
            val commit=input.has("ordinaryGuardCommit")
            val proof=tx.optJSONObject(if(commit)"commitProof" else "proof")?:return
            val requested=input.optJSONObject(if(commit)"ordinaryGuardCommit" else "ordinaryGuardReopen")?:return
            if(!LimbusOrdinaryGuardEvidence.same(proof,requested)||p.optLong("generation")!=proof.optLong("generation")||
                p.optInt("control")!=proof.optInt("control")||input.optInt("action")!=tx.optInt("action")||
                input.optInt("identity")!=tx.optInt("identity")||input.optString("stage")!=(if(commit)"card" else "open"))return
            tx.put(if(commit)"commitDeliveredAt" else "reopenDeliveredAt",r.getLong("at"))
            s.optJSONObject("smartGuardEvidence")?.put("status",if(commit)"commit_delivered" else "reopen_delivered")
                ?.put("deliveredAt",r.getLong("at"))
            return
        }
        if(
            input.optString("stage")!="card"||listOf("action","identity","control","skill","picked").any {
                !input.has(it)||input.optInt(it)!=tx.optInt(it)
            }||p.optInt("control")!=tx.optInt("control")||p.optLong("generation")!=tx.optLong("generation")||
            input.optBoolean("quick")!=tx.optBoolean("quick"))return
        tx.put("deliveredAt",r.getLong("at"))
        s.optJSONObject("smartGuardEvidence")?.put("status","delivered")?.put("deliveredAt",r.getLong("at"))
    }

    fun check(s:JSONObject,f:CruiseFrame,b:JSONObject,move:JSONObject,row:JSONObject,now:Long)=
        phase(s,f,b,move,row,now,false)

    fun commit(s:JSONObject,f:CruiseFrame,b:JSONObject,move:JSONObject,row:JSONObject,now:Long):Check {
        val tx=move.optJSONObject(KEY)?:return Check.None
        if(!tx.optBoolean("reopened"))return Check.None
        return phase(s,f,b,move,row,now,true)
    }

    private fun phase(s:JSONObject,f:CruiseFrame,b:JSONObject,move:JSONObject,row:JSONObject,now:Long,commit:Boolean):Check {
        val tx=move.optJSONObject(KEY)?:return Check.None
        if(!commit&&(row.optBoolean("equipped")||row.optBoolean("selectedDefense")))return Check.None
        fun block(reason:String):Check {
            tx.put("blocked",reason)
            s.optJSONObject("smartGuardEvidence")?.put("status","blocked")?.put("reason",reason)
            runCatching{com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise",
                "GuardTransaction blocked scope=${tx.optString("scope")} action=${tx.optInt("action")} reason=$reason")}
            return Check.Blocked
        }
        if(tx.has("blocked"))return Check.Blocked
        if(!commit&&tx.optBoolean("reopened")||commit&&tx.optBoolean("commitSent"))return block("recovery_exhausted")
        val atKey=if(commit)"reopenDeliveredAt" else "deliveredAt"
        if(!tx.has(atKey))return block("missing_matching_delivery")
        val at=tx.getLong(atKey)
        val visibleAge=CruiseWaitClock.elapsed(s,at,now)
        if(visibleAge>4800)return block("readback_timeout")
        if(s.has("pending")||b.opt("focused")!=false||b.opt("selectedAll")!=false||
            tx.optString("scope")!="${f.pid}/${b.optInt("controllerId")}/${b.optInt("round")}"||
            f.width!=tx.optInt("width")||f.height!=tx.optInt("height")||
            f.raw.optLong("displayEpoch",-1)!=tx.optLong("epoch",-2)||
            f.raw.optBoolean("privateDisplay")!=tx.optBoolean("privateDisplay")||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1)>=tx.optLong("after"))return block("context_changed")
        val captured=f.raw.optLong("capturedElapsed")
        val privateDisplay=f.raw.optBoolean("privateDisplay")
        if(visibleAge<(if(commit)300 else 1100)||f.generation<=tx.optLong("generation")||captured<=at||now-captured !in 0..1500||
            f.raw.optBoolean("truncated")||f.raw.optBoolean("touchActive")||f.raw.optBoolean("displayTransition")||
            privateDisplay&&(f.raw.optLong("displayFrames")<=tx.optLong("draws")||f.raw.optLong("displayLastFrameElapsed")<=at)) {
            tx.remove("sample");return Check.Waiting
        }
        s.optJSONObject("smartGuardEvidence")?.put("after",slot(row))?.put("generation",f.generation)
        val board=LimbusOrdinaryGuardEvidence.board(b)?:return Check.Waiting.also{tx.remove("sample")}
        if(LimbusOrdinaryGuardEvidence.otherSlots(b,tx.optInt("action"))!=tx.optString("others"))return block("other_slots_changed")
        if(listOf("action","identity","unit","portrait").any{!row.has(it)||row.optInt(it)!=tx.optInt(it)}||
            row.optInt("picked",-1)!=0||!row.optBoolean("playable")||row.optBoolean("selectedDefense")||
            row.opt("equipped")!=commit||(if(commit)row.optInt("defense")==0 else row.optInt("defense")!=0))
            return block("collapsed_slot_changed")
        if(SmartPlanner.rows(b.optJSONArray("defenseSlots")).count{it.optInt("portrait")==tx.optInt("portrait")}!=1)
            return block("shared_portrait")
        val c=f.controls.singleOrNull{it.id==(if(commit)row.optInt("defense") else tx.optInt("portrait"))&&
            it.role==(if(commit)"battle_defense_skill" else "battle_defense_portrait")}
            ?:return Check.Waiting.also{tx.remove("sample")}
        if(!c.x.isFinite()||!c.y.isFinite()||c.x<0||c.y<0||c.x>=f.width||c.y>=f.height)return block("invalid_portrait")
        val sample=tx.optJSONObject("sample")
        if(sample==null||sample.optString("board")!=board||sample.optDouble("x")!=c.x||sample.optDouble("y")!=c.y||
            captured-sample.optLong("captured")>1600) {
            tx.put("sample",JSONObject().put("board",board).put("generation",f.generation).put("captured",captured)
                .put("draws",f.raw.optLong("displayFrames")).put("x",c.x).put("y",c.y));return Check.Waiting
        }
        if(f.generation<=sample.optLong("generation")||captured-sample.optLong("captured")<200||
            privateDisplay&&(f.raw.optLong("displayFrames")<=sample.optLong("draws")||f.raw.optLong("displayLastFrameElapsed")<=sample.optLong("captured")))return Check.Waiting
        tx.put(if(commit)"commitSent" else "reopened",true).put(if(commit)"commitProof" else "proof",
            JSONObject().put("board",board).put("after",tx.getLong("after"))
            .put("deliveredAt",at).put("capturedElapsed",captured).put("generation",f.generation)
            .put("renderedAfter",sample.getLong("captured")).put("epoch",tx.getLong("epoch"))
            .put("displayFrames",f.raw.optLong("displayFrames")).put("width",f.width).put("height",f.height)
            .put("privateDisplay",privateDisplay).put("action",tx.getInt("action")).put("identity",tx.getInt("identity"))
            .put("unit",tx.getInt("unit")).put("portrait",tx.getInt("portrait")).put("control",c.id))
        tx.remove("sample")
        s.optJSONObject("smartGuardEvidence")?.put("status",if(commit)"commit_planned" else "reopen_planned")
            ?.put("stage",if(commit)"card" else "open")
        runCatching{com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise",
            "GuardTransaction reopen scope=${tx.optString("scope")} action=${tx.optInt("action")} generation=${f.generation}")}
        return if(commit)Check.Commit else Check.Reopen
    }

    fun proof(move:JSONObject,commit:Boolean=false)=JSONObject(move.getJSONObject(KEY).getJSONObject(if(commit)"commitProof" else "proof").toString())

    fun confirmed(s:JSONObject,move:JSONObject,f:CruiseFrame,b:JSONObject,row:JSONObject,now:Long):Boolean {
        val tx=move.optJSONObject(KEY)?:return true
        val commit=tx.optBoolean("commitSent")
        val reopened=tx.optBoolean("reopened")
        val atKey=if(commit)"commitDeliveredAt" else if(reopened)"reopenDeliveredAt" else "deliveredAt"
        if(!tx.has(atKey))return false
        val at=tx.getLong(atKey)
        val source=if(commit)tx.optJSONObject("commitProof") else if(reopened)tx.optJSONObject("proof") else tx
        if(source==null||s.has("pending")||b.opt("focused")!=false||
            tx.optString("scope")!="${f.pid}/${b.optInt("controllerId")}/${b.optInt("round")}"||
            f.width!=tx.optInt("width")||f.height!=tx.optInt("height")||
            f.raw.optLong("displayEpoch",-1)!=tx.optLong("epoch",-2)||
            f.raw.optBoolean("privateDisplay")!=tx.optBoolean("privateDisplay")||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1)>=tx.optLong("after")||
            f.raw.optBoolean("truncated")||f.raw.optBoolean("touchActive")||f.raw.optBoolean("displayTransition")||
            f.generation<=source.optLong("generation")||f.raw.optLong("capturedElapsed")<=at||
            now-f.raw.optLong("capturedElapsed") !in 0..1500||
            tx.optBoolean("privateDisplay")&&(f.raw.optLong("displayLastFrameElapsed")<=at||
                f.raw.optLong("displayFrames")<=source.optLong(if(reopened)"displayFrames" else "draws")))return false
        // The initial guard can legitimately cut/rebuild the ordinary tail.
        // Only a recovery leg must preserve the frozen other-slot selection.
        if((reopened||tx.has("blocked"))&&LimbusOrdinaryGuardEvidence.otherSlots(b,tx.optInt("action"))!=tx.optString("others")||
            listOf("action","identity","unit","portrait").any{!row.has(it)||row.optInt(it)!=tx.optInt(it)}||
            !row.optBoolean("playable")||!row.optBoolean("equipped")||!row.optBoolean("selectedDefense")||
            row.optInt("defense")==0||(!reopened||commit)&&row.optInt("defense")!=source.optInt("control")||
            SmartPlanner.rows(b.optJSONArray("defenseSlots")).count{it.optInt("portrait")==row.optInt("portrait")}!=1||
            SmartPlanner.rows(b.optJSONArray("defenseSlots")).count{it.optInt("defense")==row.optInt("defense")}!=1)return false
        tx.put("confirmed",true)
        s.optJSONObject("smartGuardEvidence")?.put("after",slot(row))?.put("generation",f.generation)?.put("status","confirmed")
        return true
    }

    fun tracked(move:JSONObject)=move.has(KEY)

    fun blocked(move:JSONObject)=move.optJSONObject(KEY)?.has("blocked")==true

    fun recoveryPending(move:JSONObject)=move.optJSONObject(KEY)?.optBoolean("reopened")==true

    fun stop(s:JSONObject,move:JSONObject,reason:String) {
        move.optJSONObject(KEY)?.put("blocked",reason)
        s.optJSONObject("smartGuardEvidence")?.put("status","blocked")?.put("reason",reason)
        s.put("status","paused")
    }

    // Popup planning skips SmartBattle, so an old sample otherwise survives an
    // interruption and could be incorrectly paired with the first unlocked frame.
    fun interrupted(s:JSONObject) {
        val hand=s.optJSONObject("smartHand")?:return
        hand.optJSONObject(KEY)?.remove("sample")
        for(move in SmartPlanner.rows(hand.optJSONArray("moves")))
            move.optJSONObject(KEY)?.remove("sample")
    }

    fun observe(hand:JSONObject,f:CruiseFrame,b:JSONObject,incomplete:Boolean) {
        val holders=if(tracked(hand))listOf(hand) else SmartPlanner.rows(hand.optJSONArray("moves"))
        for(move in holders) {
            val tx=move.optJSONObject(KEY)?:continue
            val sample=tx.optJSONObject("sample")?:continue
            if(incomplete||f.raw.optBoolean("truncated")||f.raw.optBoolean("touchActive")||f.raw.optBoolean("displayTransition")||
                LimbusOrdinaryGuardEvidence.board(b)!=sample.optString("board"))tx.remove("sample")
        }
    }

    fun rejected(s:JSONObject,hand:JSONObject,p:JSONObject):Boolean {
        val input=p.optJSONObject("smartInput")?:return false
        val move=current(hand)?:return false
        val tx=move.optJSONObject(KEY)?:return false
        if(input.optInt("action")!=tx.optInt("action")||input.optInt("identity")!=tx.optInt("identity"))return false
        if(!input.has("ordinaryGuardReopen")&&!input.has("ordinaryGuardCommit")) {
            // This callback is only entered for a matching receipt with attempted=false.
            // The old send never reached DOWN, so a later planned send needs its own journal.
            if(!tx.has("deliveredAt")&&!tx.optBoolean("reopened")&&p.optLong("generation")==tx.optLong("generation")&&
                input.optInt("control")==tx.optInt("control")&&input.optString("stage")=="card"&&
                tx.optString("scope")=="${p.optInt("pid")}/${p.optInt("battleController")}/${p.optInt("battleRound",-1)}") {
                move.remove(KEY)
                s.optJSONObject("smartGuardEvidence")?.put("status","not_dispatched")
            }
            return false
        }
        tx.put("blocked","recovery_input_rejected")
        s.optJSONObject("smartGuardEvidence")?.put("status","blocked")?.put("reason","recovery_input_rejected")
        s.put("status","paused")
        return true
    }
}
