package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Regular encounters form an ordered chain. On every live hand find the first
 * missing guard again, even if the game dropped an earlier link. */
internal object OrdinaryGuard {
    fun pending(b:JSONObject,p:SmartPolicy):Boolean {
        if(b.optBoolean("focused",true)||b.optBoolean("selectedAll")||p.guardIdentity!=0||
            p.guardThisTurn(b)!=true||!b.optBoolean("tactics")||!b.optBoolean("defenseComplete"))return false
        val slots=SmartPlanner.rows(b.optJSONArray("defenseSlots"))
        return slots.size>=2&&slots.size==b.optInt("slotCount")&&
            slots.distinctBy{it.optInt("action")}.size==slots.size&&
            slots.all{it.optInt("action")!=0&&it.optInt("identity")>0&&it.has("picked")}&&
            slots.any{it.optBoolean("selectedDefense")||it.optBoolean("equipped")}&&
            slots.any{it.optBoolean("playable")&&!it.optBoolean("selectedDefense")}
    }

    fun startKey(s:JSONObject,b:JSONObject,pid:Int=0):String? {
        val signature=com.lody.virtual.client.automation.LimbusSmartInput.guardChain(b)?:return null
        if(!SmartBattle.canSubmit(s,b))return null
        val schedule=SmartBattle.schedule(s)
        if(schedule!=null && schedule.guardIdentity==0 && schedule.guardThisTurn(b)==true)return signature

        // A custom rule for turns 1..5 can produce exactly the same full
        // guard board as the schedule. Require the finished planner hand for
        // every live slot, not just a count or the current selectedAll bit.
        val hand=s.optJSONObject("smartHand")?:return null
        if(!SmartBattle.enabled(s) || pid<=0 || b.opt("active")!=true || b.opt("turnKnown")!=true ||
            b.optInt("controllerId")==0 || b.optInt("round")<=0 || b.optBoolean("guardDrawing") ||
            hand.optString("scope")!="${pid}/${b.getInt("controllerId")}/${b.getInt("round")}" ||
            hand.optBoolean("partial") || hand.optBoolean("focused") || hand.has("stage") || hand.has("skip"))return null
        val moves=SmartPlanner.rows(hand.optJSONArray("moves"))
        val live=SmartPlanner.rows(b.optJSONArray("defenseSlots")).filterNot{it.optBoolean("unableToAct")}
        if(moves.isEmpty() || hand.optInt("at")!=moves.size || moves.size!=live.size || live.any{row->
            row.opt("equipped")!=true || row.optInt("picked")==0 || row.optInt("defense")==0 ||
            row.optInt("unit")==0 || moves.count{m->m.opt("guard")==true &&
                m.optInt("action")==row.optInt("action") && m.optInt("identity")==row.optInt("identity") &&
                m.optInt("unit")==row.optInt("unit")}!=1
        })return null
        return signature
    }

    fun rejected(hand:JSONObject,input:JSONObject?,transient:Boolean,request:JSONObject,receipt:JSONObject):Boolean {
        val cursor=hand.optJSONObject("ordinaryCursor")?:return false
        if(input==null||!listOf("action","identity","control").all{cursor.optInt(it)==input.optInt(it)})return false
        cursor.put("rejected",true)
        // On slower devices a queued card can expire before DOWN. Keep
        // the per-slot cap, but allow the live planner to resolve it again
        // after the same turn, topology, selection and display are proven.
        if(!transient) {
            val sent=request.optJSONObject("smartInput")
            val scope="${request.optInt("pid")}/${request.optInt("battleController")}/${request.optInt("battleRound",-1)}"
            val expiry=request.optLong("expires")
            val expired=receipt.optString("reason")=="expired" && receipt.opt("attempted")==false &&
                receipt.opt("delivered")==false && request.optString("id").isNotBlank() &&
                request.optLong("createdAt") in 1 until expiry && receipt.optLong("at")>=expiry &&
                request.optInt("control")==cursor.optInt("control") && request.optLong("generation")>0 &&
                request.optLong("generation")==hand.optLong("generation") &&
                request.optLong("displayEpoch",-1)>=0 && request.optInt("battleWave",-1)>=0 &&
                request.optInt("battleWave")==hand.optInt("slotWave",-1) &&
                request.optString("slotTopology").isNotBlank() &&
                request.optString("slotTopology")==hand.optString("slotTopology") &&
                hand.optString("slotScope")==scope && hand.optString("scope")==scope && hand.opt("focused")==false &&
                sent!=null && sent.optString("stage") in setOf("card","open") &&
                !sent.has("ordinaryGuardReopen") && !sent.has("ordinaryGuardCommit") &&
                listOf("action","identity","control","stage","picked","skill","attempt").all{
                    sent.has(it)&&sent.opt(it)==input.opt(it)&&sent.opt(it)==cursor.opt(it)}
            if(expired)cursor.put("refreshAfter",receipt.getLong("at")).put("epoch",request.getLong("displayEpoch"))
            else cursor.put("blocked",true)
        }
        return true
    }

    // Null hands off to the final board and Start checks only after every guard is linked.
    fun next(s:JSONObject,f:CruiseFrame,b:JSONObject,hand:JSONObject,slots:List<JSONObject>,now:Long):CruiseDefense.Decision? {
        val links=SmartPlanner.rows(hand.optJSONArray("links"))
        fun wait(reason:String):CruiseDefense.Decision {
            if(!hand.has("guardWait"))hand.put("guardWait",now)
            if(CruiseWaitClock.elapsed(s,hand.getLong("guardWait"),now)>=5500){
                hand.remove("guardWait")
                runCatching{com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise","GuardQueue timeout $reason")}
                s.put("status","paused").put("label","守备连线未确认，已保留当前选招")
            }else s.put("label",reason)
            return CruiseDefense.Decision(true)
        }
        val last=hand.optJSONObject("ordinaryCursor")
        if(hand.has("since")&&f.generation<=hand.optLong("generation"))return wait("核对守备设置")
        val ordered=links.map{link->
            slots.singleOrNull{row->row.optInt("action")==link.optInt("action")&&
                row.optInt("identity")==link.optInt("identity")}?:return wait("核对守备顺序")
        }
        if(ordered.size!=slots.count{!it.optBoolean("unableToAct")}||ordered.isEmpty())
            return wait("核对行动槽")
        val gap=ordered.indexOfFirst{it.optBoolean("playable")&&!it.optBoolean("selectedDefense")}
        val row=ordered.getOrNull(gap)
        val live=row?.let{FocusedGuard.control(f,it)}
        if(hand.optInt("guardNotes")<40){
            val mask=ordered.joinToString("") { when {
                it.optBoolean("selectedDefense")->"D"
                !it.optBoolean("playable")->"-"
                it.optInt("picked")!=0->if(it.optBoolean("equipped"))"A" else "a"
                else -> if(it.optBoolean("equipped"))"E" else "_"
            }}
            val key="$mask/$gap/${live!=null}/${last?.optString("stage")}/${last?.optInt("attempt")}/${last?.optBoolean("rejected")}"
            if(hand.optString("guardShape")!=key){
                hand.put("guardShape",key).put("guardNotes",hand.optInt("guardNotes")+1)
                runCatching{com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise","GuardQueue $key")}
            }
        }
        val touch=f.raw.optJSONObject("lastUserInput")?.optLong("at")?:-1
        if(touch>=hand.optLong("since",now)){
            // Discard the old tap after a real gesture. Re-read the chain on the
            // next frame; never play back the former cursor over a user's link.
            if(now-touch<700||f.elapsed<=touch)return wait("核对手动选招")
            OrdinaryGuardTransaction.clearSweep(hand)
            hand.remove("ordinaryCursor");hand.remove("guardWait");s.remove("smartInput")
            hand.put("since",now).put("generation",f.generation)
            return wait("重新核对当前连线")
        }
        val tx=OrdinaryGuardTransaction
        val elapsed=CruiseWaitClock.elapsed(s,hand.optLong("since"),now)
        var recovery:JSONObject?=null
        if(tx.tracked(hand)){
            // Resolve the previous input before changing gaps. In particular,
            // selectedAll can also mean that an old attack was linked again.
            val prior=ordered.singleOrNull{last!=null&&it.optInt("action")==last.optInt("action")&&
                it.optInt("identity")==last.optInt("identity")}
                ?:return wait("核对原守备槽")
            if(tx.blocked(hand))return wait("守备输入未确认，保留当前连线")
            if(prior.optBoolean("selectedDefense")){
                if(!tx.confirmed(s,hand,f,b,prior,now))return wait("核对守备生效")
                tx.clearSweep(hand)
            }else{
                if(prior!==row||s.has("pending"))return wait("核对原守备连线")
                val reopened=tx.recoveryPending(hand)
                val equipped=prior.optBoolean("equipped")
                if(reopened && (last?.optString("stage")=="card"||!equipped))
                    return wait("核对守备恢复结果")
                if(!reopened&&equipped)return wait("等待游戏确认守备牌")
                val result=if(reopened)tx.commit(s,f,b,hand,prior,now) else tx.check(s,f,b,hand,prior,now)
                when(result){
                    OrdinaryGuardTransaction.Check.Reopen, OrdinaryGuardTransaction.Check.Commit ->
                        recovery=tx.proof(hand,reopened)
                    OrdinaryGuardTransaction.Check.Blocked -> {
                        s.put("status","paused").put("label","守备槽状态已变化，已保留当前连线")
                        return CruiseDefense.Decision(true)
                    }
                    else -> return wait("核对第 ${gap+1} 个守备槽")
                }
            }
        }
        if(row==null){
            if(!b.optBoolean("selectedAll"))return wait("核对最后一条连线")
            // A touch while the last card is sliding in can be ignored.
            if(last!=null&&elapsed<390)return wait("等待开始按钮就绪")
            hand.remove("ordinaryCursor");hand.remove("guardWait");s.remove("smartInput")
            hand.put("at",hand.getJSONArray("moves").length())
            return null
        }
        if(live==null||!row.has("picked"))return wait("等待第 ${gap+1} 个守备控件")
        val equipped=row.optBoolean("equipped")
        val stage=if(equipped)"card" else "open"
        val picked=row.optInt("picked")
        if(picked!=0&&SmartPlanner.rows(row.optJSONArray("hand")).count{it.optInt("id")==picked&&it.optInt("skill")>0}!=1)
            return wait("核对当前已选技能")
        val link=links[gap]
        val attempt=link.optInt(stage)
        // After changing an earlier card the tail may collapse. The next
        // card can be raycastable mid-transition, before its hit area settles.
        if(recovery==null&&last!=null&&equipped&&picked==0&&!b.optBoolean("selectedAll")){
            val moving=FocusedGuard.moving(link,f,live)
            if(elapsed<230||moving)return wait("核对守备牌位置")
        }
        if(recovery==null&&last!=null&&last.optInt("action")==row.optInt("action")){
            if(last.optBoolean("blocked"))return wait("核对守备按钮")
            if(last.has("refreshAfter") && (s.has("pending") || b.opt("focused")!=false ||
                last.optLong("epoch")!=f.raw.optLong("displayEpoch",-1) ||
                !BattleSlotTopology.confirmedAfter(hand,f,b,now,last.getLong("refreshAfter")) ||
                last.optInt("identity")!=row.optInt("identity") || last.optInt("picked",-1)!=picked ||
                last.optString("stage")!=stage || live.id!=last.optInt("control")))
                return wait("核对上次未送达的守备槽")
            if(last.optString("stage")==stage){
                if(!last.optBoolean("rejected")&&last.optInt("control")!=live.id)return wait("守备技能已变化")
                if(elapsed<(if(last.optBoolean("rejected"))300 else if(equipped&&picked==0)560 else 1050))
                    return wait("核对第 ${gap+1} 条连线")
            }else if(!equipped){
                // A tap may retract the guard instead of linking it. Reopen
                // only the same confirmed empty slot via its live portrait.
                if(last.optString("stage")!="card"||last.optBoolean("rejected")||
                    !row.has("equipped")||picked!=0||elapsed<320)return wait("核对守备状态")
            }
        }
        if(attempt>=3)return wait("核对第 ${gap+1} 个守备")
        // Alternate a short tap with a frame-paced tap only on the same live gap.
        val quick=recovery==null&&equipped&&attempt!=1&&
            ((b.optBoolean("selectedAll")&&picked!=0)||(!b.optBoolean("selectedAll")&&picked==0))
        val input=JSONObject().put("action",row.getInt("action")).put("identity",row.getInt("identity"))
            .put("stage",stage).put("picked",picked).put("skill",0).put("control",live.id).put("target",0)
            .put("quick",quick).put("attempt",attempt+1)
        if(recovery!=null)input.put(if(equipped)"ordinaryGuardCommit" else "ordinaryGuardReopen",recovery)
        else if(equipped)tx.sent(s,hand,f,b,input,now)
        link.put(stage,attempt+1)
        hand.remove("guardWait")
        hand.put("ordinaryCursor",JSONObject(input.toString())).put("since",now).put("generation",f.generation)
        s.put("smartInput",input).put("phaseSince",now).put("label","守备连线 · ${gap+1}/${ordered.size}")
        return CruiseDefense.Decision(true,CruiseBattle.Action(live,SmartBattle.PURPOSE))
    }
}
