package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusBattleSlots
import com.lody.virtual.client.automation.LimbusEgoInput
import com.lody.virtual.client.automation.LimbusSmartInput
import org.json.JSONObject

/** Sync the host plan to confirmed changes in the game's actions, not UI view count. */
internal object BattleSlotTopology {
    const val RECOVERY="battleSlotRecovery"
    private const val CANDIDATE="battleSlotCandidate"
    private const val WAIT="battleSlotWaitSince"
    private const val UNREAD="battleSlotUnreadSince"
    private const val SNAPSHOT="slotTopology"

    private fun scope(f:CruiseFrame,b:JSONObject)=""+f.pid+"/"+b.optInt("controllerId")+"/"+b.optInt("round")
    private fun capture(f:CruiseFrame,now:Long):Long?=f.raw.optLong("capturedElapsed").takeIf {
        it>0 && now-it in 0..1500 && f.raw.optLong("displayEpoch",-1)>=0 &&
            !f.raw.optBoolean("touchActive")&&!f.raw.optBoolean("truncated")&&!f.raw.optBoolean("displayTransition")
    }
    private fun wave(b:JSONObject):Int?=(b.opt("waveIndex") as? Number)?.toInt()
    private fun held(s:JSONObject,b:JSONObject)=s.has("pending")||b.optInt("egoAnimation")!=0||
        b.optJSONObject("ego")?.optBoolean("open")==true

    fun clear(s:JSONObject) {
        for (k in listOf(RECOVERY, CANDIDATE, WAIT, UNREAD)) s.remove(k)
    }

    fun seed(owner:JSONObject,f:CruiseFrame,b:JSONObject,now:Long) {
        val at=capture(f,now)?:return
        val layout=LimbusBattleSlots.layout(b)?:return
        owner.put(SNAPSHOT,layout).put("slotCaptureAt",at).put("slotScope",scope(f,b))
        wave(b)?.let{owner.put("slotWave",it)}
    }

    // A never-dispatched portrait may be resolved again only against a later,
    // complete capture of the same logical actions, including the same wave.
    fun confirmedAfter(owner:JSONObject,f:CruiseFrame,b:JSONObject,now:Long,after:Long):Boolean =
        f.generation>owner.optLong("generation") && (capture(f,now)?:0)>after &&
            owner.optString("slotScope")==scope(f,b) && wave(b)==owner.optInt("slotWave",-1) &&
            owner.optString(SNAPSHOT)==LimbusBattleSlots.layout(b)

    private fun waitFor(s:JSONObject,now:Long,label:String):Boolean {
        if(!s.has(WAIT))s.put(WAIT,now)
        if(CruiseWaitClock.elapsed(s,s.optLong(WAIT),now)>=8000)
            s.put("status","paused").put("label","行动槽变化尚未确认，已保留当前选招")
        else s.put("label",label)
        return true
    }

    private fun modern(f:CruiseFrame,b:JSONObject)=f.raw.has("capturedElapsed")&&f.raw.has("displayEpoch")&&
        b.optBoolean("active")&&b.has("barRead")&&b.optBoolean("tactics")&&b.optInt("slotCount")>0

    /** Do not turn a UI-read timeout into permission to submit an unknown board. */
    fun incompleteBeforeEdit(s:JSONObject,f:CruiseFrame,b:JSONObject,now:Long):Boolean {
        if(!modern(f,b)||!f.controls.any{it.role in setOf("battle_winrate","battle_damage","battle_start")}||
            capture(f,now)!=null && (LimbusBattleSlots.layout(b)!=null ||
                s.optString("battlePhase","ready")=="ready" && !held(s,b) && !s.has("smartHand") &&
                    !s.has(RECOVERY) && !s.has("egoIntent") && LimbusBattleSlots.readyForAutoSelect(b))) {
            s.remove(UNREAD)
            return false
        }
        if(!s.has(UNREAD))s.put(UNREAD,now)
        if(CruiseWaitClock.elapsed(s,s.optLong(UNREAD),now)>=35000)
            s.put("status","paused").put("label","未读全本回合行动槽，已保留当前选招")
        else s.put("label","正在重新读取完整行动槽")
        return true
    }

    fun egoHandReadable(f:CruiseFrame,b:JSONObject,ego:JSONObject,intent:JSONObject):Boolean {
        if(!f.raw.has("capturedElapsed")||!f.raw.has("displayEpoch"))return true
        if(b.optBoolean("tactics")) {
            if(LimbusBattleSlots.layout(b)==null||b.optBoolean("guardDrawing"))return false
            // The caller has already verified the requested form with
            // selectedAsRequested, which also understands a proved preview when
            // this game version cannot name the enum. All other slots still need readback.
            return SmartPlanner.rows(b.optJSONArray("defenseSlots")).all { row ->
                when {
                    row.optBoolean("unableToAct")->true
                    row.optInt("action")==intent.optInt("action")->LimbusBattleSlots.selectedEgo(b,row,false)!=null
                    row.optBoolean("selectedDefense")->row.optBoolean("equipped")&&row.optInt("defense")!=0&&row.optInt("picked")!=0
                    else->LimbusSmartInput.pickedOrdinarySkill(row)>0||LimbusBattleSlots.selectedEgo(b,row)!=null
                }
            }
        }
        val count=b.optInt("slotCount"); val rows=SmartPlanner.rows(ego.optJSONArray("chain"))
        if(count<=0||rows.size<count||rows.size>64||rows.distinctBy{it.optInt("action")}.size!=rows.size||
            rows.any{it.optInt("action")==0||it.optInt("unit")==0||it.opt("selectedControl") !is Number})return false
        return rows.size==count||rows.count{it.optInt("inactiveUnit")==0}==count
    }

    /** Must run before defense/policy, but never take ownership of a visible editor. */
    fun waitForChange(s:JSONObject,f:CruiseFrame,b:JSONObject,now:Long):Boolean {
        if(held(s,b)) { s.remove(CANDIDATE); return false }
        val hand=s.optJSONObject("smartHand")
        val intent=s.optJSONObject("egoIntent")
        val recovery=s.optJSONObject(RECOVERY)
        val base=hand?.takeIf{it.has(SNAPSHOT)}?:intent?.takeIf{it.has(SNAPSHOT)}?:recovery ?: return false
        val liveScope=scope(f,b)
        val knownWave=wave(b)
        val crossedScope=base.optString("slotScope")!=liveScope
        val crossedWave=knownWave!=null&&base.has("slotWave")&&base.optInt("slotWave")!=knownWave
        val layout=LimbusBattleSlots.layout(b)
        val time=capture(f,now)
        val uncertainOrdinaryRestore=intent?.optString("phase")=="restoring"&&intent.optBoolean("strictSlotOwner")&&
            !crossedScope&&!crossedWave&&b.opt("focused")==false
        if(layout==null||time==null) {
            s.remove(CANDIDATE)
            // A torn capture can hide a changed layout. Do not let a stale
            // selectedAll flag retire the restoring intent in the editor.
            if(uncertainOrdinaryRestore) {
                intent?.put("restoreSawSlotChange",true)
                return waitFor(s,now,"正在重新读取全部行动槽")
            }
            if(s.has(WAIT)||recovery!=null) return waitFor(s,now,"正在重新读取完整行动槽")
            return false // existing animation/partial capture logic owns this
        }
        val changed=layout!=base.optString(SNAPSHOT)
        // A single old-layout read cannot bypass restoration after this
        // same intent already observed a slot change.
        if(changed&&!crossedScope&&!crossedWave&&intent?.optString("phase")=="restoring"&&
            intent.optBoolean("strictSlotOwner"))intent.put("restoreSawSlotChange",true)
        val rebounding=intent?.optBoolean("restoreSawSlotChange")==true
        if(!changed&&!crossedScope&&!crossedWave&&!rebounding) {
            s.remove(CANDIDATE); s.remove(WAIT)
            knownWave?.let {base.put("slotWave",it)}
            return false
        }
        // A failed preview is distinct from an interrupted confirmation.
        // A shrinking board must not block a proved restoration before the
        // ordinary E.G.O. handler gets a chance to release it.
        val restored=if(intent!=null&&!crossedScope&&!crossedWave)restoredOriginal(s,f,b,intent,time) else null
        val restoredKey=restored?.key().orEmpty()
        val epoch=f.raw.optLong("displayEpoch")
        val old=s.optJSONObject(CANDIDATE)
        if(old==null||old.optString("layout")!=layout||old.optString("scope")!=liveScope||
            old.optLong("epoch")!=epoch||old.optInt("width")!=f.width||old.optInt("height")!=f.height||
            old.optBoolean("private")!=f.raw.optBoolean("privateDisplay")||
            old.optString("restoredOriginal")!=restoredKey||
            old.optInt("wave",-1)!=(knownWave?:-1)||time-old.optLong("at")>1500) {
            s.put(CANDIDATE,JSONObject().put("layout",layout).put("scope",liveScope).put("at",time)
                .put("epoch",epoch).put("generation",f.generation).put("wave",knownWave?:-1)
                .put("width",f.width).put("height",f.height).put("private",f.raw.optBoolean("privateDisplay"))
                .put("restoredOriginal",restoredKey)
                .put("draws",f.raw.optLong("displayFrames")))
            return waitFor(s,now,"正在核对行动槽变动")
        }
        if(f.generation<=old.optLong("generation")||time-old.optLong("at")<200||
            f.raw.optBoolean("privateDisplay")&&(f.raw.optLong("displayFrames")<=old.optLong("draws")||
                f.raw.optLong("displayLastFrameElapsed")<=old.optLong("at")))
            return waitFor(s,now,"正在核对行动槽变动")
        // An active E.G.O. can change the card drawer without changing an action.
        // Once the layout changes, release only a proved cast, loss of its
        // owner, or an exact ordinary selection after a pre-confirm restore.
        if(intent!=null&&!crossedScope&&!crossedWave&&!releaseEgo(s,b,intent,restored!=null))
            return waitFor(s,now,"正在保留并核对当前 E.G.O.")
        if(crossedScope||crossedWave) {
            s.remove("egoIntent")
            s.remove("smartInput");s.remove("smartHand");s.remove("smartReading")
            s.remove(CruiseBattleWait.KEY)
            CruiseDefense.transitioned(s)
            if(!b.optBoolean("selectedAll"))s.put("battlePhase","ready")
            s.remove(RECOVERY)
        } else {
            val carry=hand?:recovery?.optJSONObject("previous")
            val next=JSONObject().apply {
                if(carry!=null)put("previous",carry)
                s.optJSONObject("smartInput")?.let { put("oldInput",it) }
                put("mode",if(intent!=null)"ego" else "layout")
                val previousCutoff=carry?.optJSONObject("ordinaryLinkPlan")?.optLong("after")?.takeIf{it>0}
                    ?:carry?.optLong("slotCaptureAt")?.takeIf{it>0}
                val proof=restored?.json()?:carry?.optJSONObject("restoredOrdinary")?:recovery?.optJSONObject("restoredOrdinary")
                // Only a settled layout may retire the original caster if it
                // disappeared or no longer has an actionable slot.
                if(proof!=null&&SmartPlanner.rows(b.optJSONArray("defenseSlots")).any{
                        legacyToken(proof,it)&&!it.optBoolean("unableToAct")})put("restoredOrdinary",proof)
                val intentCutoff=intent?.optLong("slotCaptureAt")?.takeIf{it>0&&restored!=null}
                val fence=restored!=null||carry?.optBoolean(LimbusSmartInput.RESTORED_ORDINARY_FENCE)==true||
                    recovery?.optBoolean(LimbusSmartInput.RESTORED_ORDINARY_FENCE)==true
                if(fence)put(LimbusSmartInput.RESTORED_ORDINARY_FENCE,true)
                val olderCutoff=(carry?.optLong("slotManualAfter")?.takeIf{it>0}
                    ?:recovery?.optLong("manualAfter")?.takeIf{it>0})?.takeIf{fence}
                put("manualAfter",listOfNotNull(previousCutoff,intentCutoff,olderCutoff).minOrNull()?:time)
            }
            seed(next,f,b,now)
            s.put(RECOVERY,next)
            s.remove("smartHand");s.remove("smartInput");s.remove("smartReading")
            s.put("battlePhase","selecting")
        }
        s.remove(CANDIDATE);s.remove(WAIT)
        s.put("phaseSince",now).put("slotRecoveryEvent",JSONObject().put("at",now)
            .put("round",b.optInt("round")).put("cause",if(crossedScope||crossedWave)"newTurn" else "rebase")
            .put("before",base.optString(SNAPSHOT).count{it==';'}).put("after",b.optInt("slotCount")))
        s.put("label",if(crossedScope||crossedWave)"按本回合重新读取选招" else "行动槽已变化，保留有效选招")
        return true
    }



    private fun token(o:JSONObject)=""+o.optInt("action")+"/"+o.optInt("unit")+"/"+o.optInt("identity")
    private fun legacyToken(o:JSONObject, row:JSONObject)=o.optInt("action")==row.optInt("action")&&
        o.optInt("identity")==row.optInt("identity")&&o.optInt("unit",row.optInt("unit"))==row.optInt("unit")
    private fun copy(o:JSONObject)=JSONObject(o.toString())

    /** Adopt only the current identities and preserve exact selections. New empty
     * slots use a fresh policy pick, or one verified ordinary card in that slot. */
    fun rebuild(hand:JSONObject,f:CruiseFrame,b:JSONObject,rows:List<JSONObject>,recovery:JSONObject,policy:String,now:Long) {
        val previous=recovery.optJSONObject("previous")
        val prevLinks=SmartPlanner.rows(previous?.optJSONArray("links"))
        val prevMoves=SmartPlanner.rows(previous?.optJSONArray("moves"))
        val proposed=SmartPlanner.rows(hand.optJSONArray("moves")).associateBy{it.optInt("action")}
        val proposedLinks=SmartPlanner.rows(hand.optJSONArray("links")).associateBy{it.optInt("action")}
        val priorSpider=SmartPlanner.rows(previous?.optJSONObject("spiderProof")?.optJSONArray("steps"))
        val freshSpider=SmartPlanner.rows(hand.optJSONObject("spiderProof")?.optJSONArray("steps"))
        val previousTopology=previous?.optString(SNAPSHOT).orEmpty()
        val formerly=previousTopology.substringAfter(':').split(';').map{it.substringBeforeLast('/')}.toSet()
        val previouslyActive=previousTopology.substringAfter(':').split(';').filter{it.endsWith("/A")}.map{it.substringBeforeLast('/')}.toSet()
        val moves=org.json.JSONArray()
        val links=org.json.JSONArray()
        val preserved=org.json.JSONArray()
        val unresolved=org.json.JSONArray()
        val castKeys=org.json.JSONArray()
        val focused=b.optBoolean("focused")
        val enemy=if(focused)FocusedGuard.targets(f,b) else emptyList()
        val interrupted=previous?.optJSONObject("ordinaryLink")
        val oldInput=recovery.optJSONObject("oldInput")
        val cutoff=recovery.optLong("manualAfter",now)
        hand.put("slotRebased",true).put("slotRebasedAt",now).put("slotManualAfter",cutoff)
            .put("slotKeptEgo",castKeys).put("slotUnresolved",unresolved).put("slotPreserved",preserved)
        recovery.optJSONObject("restoredOrdinary")?.let{hand.put("restoredOrdinary",copy(it))}
        if(recovery.optBoolean(LimbusSmartInput.RESTORED_ORDINARY_FENCE))
            hand.put(LimbusSmartInput.RESTORED_ORDINARY_FENCE,true)
        fun identity(row:JSONObject)=JSONObject().put("action",row.optInt("action"))
            .put("identity",row.optInt("identity")).put("unit",row.optInt("unit"))
        fun addMove(row:JSONObject,src:JSONObject,control:Int,skill:Int) {
            val m=identity(row).put("skill",skill).put("control",control)
                .put("guard",src.optBoolean("guard")).put("source",src.optString("source","恢复本回合连线"))
                .put("ordered",src.optBoolean("ordered")).put("requireGuard",src.optBoolean("requireGuard"))
                .put("preferred",src.optInt("preferred")).put("cover",src.optBoolean("cover"))
                .put("original",row.optInt("targetAction").takeIf{it!=0}?:src.optInt("original"))
            if(m.optBoolean("guard")&&row.optBoolean("equipped")&&row.optInt("defense")!=0&&
                row.optInt("defense")==src.optInt("linkedDefense"))m.put("linkedDefense",row.optInt("defense"))
            moves.put(m)
        }
        for(row in rows) {
            val action=row.optInt("action")
            if(row.optBoolean("unableToAct"))continue
            val isFreshSpider=freshSpider.any{legacyToken(it,row)}
            val oldSpider=priorSpider.any{legacyToken(it,row)}
            val original=prevLinks.singleOrNull{legacyToken(it,row)}?.takeUnless{oldSpider||isFreshSpider}
            // An old action id cannot import duties unless the unit also matches.
            // The current Spider proof owns the layout, not stale S3 totals.
            val previousMove=if(token(row) in formerly&&!oldSpider&&!isFreshSpider)
                prevMoves.singleOrNull{legacyToken(it,row)} else null
            val fresh=proposed[action]?:proposedLinks[action]?.takeIf{it.optBoolean("ordered")}
            val required=fresh?.takeIf{isFreshSpider}
                ?:previousMove?.takeIf{it.optBoolean("requireGuard")||it.optBoolean("ordered")}
                ?:original?.takeIf{it.optBoolean("ordered")}
                ?:fresh?.takeIf{token(row) !in previouslyActive && (it.optBoolean("guard")||it.optBoolean("ordered"))}
            val cast=LimbusBattleSlots.selectedEgo(b,row)
            if(cast!=null) {
                castKeys.put(identity(row).put("ego",cast.optInt("selected"))
                    .put("skill",cast.optInt("selectedSkill")).put("mode",cast.optString("mode")))
                continue
            }
            val cards=SmartPlanner.rows(row.optJSONArray("hand"))
            val picked=row.optInt("picked")
            val liveSkill=LimbusSmartInput.pickedOrdinarySkill(row)
            val live=if(liveSkill>0)JSONObject().put("id",picked).put("skill",liveSkill) else null
            if(row.optBoolean("selectedDefense")&&row.optBoolean("equipped")&&row.optInt("defense")!=0&&
                required?.optBoolean("ordered")!=true) {
                val guard=identity(row).put("guard",true).put("skill",0).put("linkedDefense",row.optInt("defense"))
                    .put("control",row.optInt("defense")).put("evade",row.optBoolean("evade"))
                val expected=required?.optInt("preferred")?:0
                if(!focused||expected==0||row.optInt("targetAction")==expected) {
                    if(!focused)links.put(guard)
                    preserved.put(guard)
                } else unresolved.put(identity(row).put("originalGuardTarget",expected))
                continue
            }
            if(live!=null && (required==null || required.optBoolean("ordered")&&
                required.optInt("skill")==live.optInt("skill")&&
                (!focused||required.optInt("preferred")==0||required.optInt("preferred")==row.optInt("targetAction")))) {
                val saved=identity(row).put("control",live.optInt("id")).put("skill",live.optInt("skill"))
                    .put("original",row.optInt("targetAction"))
                if(required?.optBoolean("ordered")==true)saved.put("ordered",true).put("preferred",required.optInt("preferred"))
                if(!focused||saved.optBoolean("ordered"))links.put(saved)
                preserved.put(copy(saved));continue
            }
            // An unknown active selection is neither an empty slot nor permission
            // to cancel a hidden/spent E.G.O. or play a different card.
            if(picked!=0&&live==null&&!row.optBoolean("selectedDefense")) {
                unresolved.put(identity(row));continue
            }
            if(!row.optBoolean("playable")) { unresolved.put(identity(row));continue }
            if((interrupted?.let{legacyToken(it,row)&&it.has("deliveredAt")}==true||
                oldInput?.let{token(row) in formerly&&legacyToken(it,row)}==true)&&live==null&&!row.optBoolean("selectedDefense")) {
                unresolved.put(identity(row).put("skill",oldInput?.optInt("skill")?:interrupted?.optInt("skill")?:0))
                continue
            }
            val want=required?:previousMove?.takeIf{it.optBoolean("guard")}?:original?:fresh
            if(want?.optBoolean("guard")==true) {
                if(focused&&want.optInt("preferred")!=0&&enemy.none{it.optInt("action")==want.optInt("preferred")}) {
                    unresolved.put(identity(row).put("originalGuardTarget",want.optInt("preferred")));continue
                }
                addMove(row,want,0,0)
                if(!focused)links.put(identity(row).put("guard",true).put("skill",0)
                    .put("linkedDefense",want.optInt("linkedDefense")))
                continue
            }
            // Reuse a logically identical skill only if still uniquely located
            // in this action. A new action receives a fresh normal hand choice.
            val card=if(want!=null&&want.optInt("skill")>0) {
                cards.singleOrNull{it.optInt("id")==want.optInt("control")&&it.optInt("skill")==want.optInt("skill")}
                    ?:cards.singleOrNull{it.optInt("skill")==want.optInt("skill")}
            } else if(token(row) !in previouslyActive && want==null&&picked==0){
                cards.filter{it.optInt("id")!=0&&it.optInt("skill")>0&&it.optInt("tier") in 1..3}
                    .maxWithOrNull(compareBy<JSONObject> { c -> if(policy=="damage")c.optInt("weight") else c.optInt("power") }
                        .thenBy{it.optInt("tier")})
            } else null
            val id=card?.optInt("id")?:0
            val skill=card?.optInt("skill")?:0
            val ownsCard=rows.sumOf{r->SmartPlanner.rows(r.optJSONArray("hand")).count{it.optInt("id")==id}}==1
            if(id==0||skill<=0||!ownsCard) {unresolved.put(identity(row));continue}
            val step=if(want!=null)copy(want) else JSONObject().put("source","新增行动槽")
            if(focused&&step.optInt("preferred")==0&&row.optInt("targetAction")==0&&step.optInt("original")==0) {
                val target=enemy.firstOrNull()?.optInt("action")?:0
                if(target==0){unresolved.put(identity(row));continue}
                step.put("preferred",target)
            }
            if(focused||step.optBoolean("ordered"))addMove(row,step,id,skill)
            val link=identity(row).put("skill",skill).put("control",id)
                .put("ordered",step.optBoolean("ordered")).put("preferred",step.optInt("preferred"))
                .put("original",row.optInt("targetAction"))
            if(!focused||link.optBoolean("ordered"))links.put(link)
        }
        hand.put("moves",moves).put("links",links)
            .put("orders",SmartPlanner.rows(links).count{it.optBoolean("ordered")})
    }

    private fun sameCast(b:JSONObject,expected:JSONObject,row:JSONObject?):Boolean =
        row!=null&&legacyToken(expected,row)&&LimbusBattleSlots.selectedEgo(b,row)?.let {
            it.optInt("selected")==expected.optInt("ego")&&it.optInt("selectedSkill")==expected.optInt("skill")&&
                it.optString("mode")==expected.optString("mode")
        }==true

    fun lockReason(hand:JSONObject,f:CruiseFrame,b:JSONObject):String {
        if(!hand.optBoolean("slotRebased"))return ""
        val manual=f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0
        if(manual>0&&manual>=hand.optLong("slotManualAfter"))return "检测到手动选招，已保留当前行动"
        val rows=SmartPlanner.rows(b.optJSONArray("defenseSlots"))
        if(LimbusBattleSlots.layout(b)==null)return "" // incomplete capture owns the wait
        if(!restoredStillMatches(hand,b))return "恢复后原技能未确认，已保留当前行动"
        val casts=SmartPlanner.rows(hand.optJSONArray("slotKeptEgo"))
        if(casts.any{expected->!sameCast(b,expected,rows.singleOrNull{legacyToken(expected,it)})})
            return "正在核对已选 E.G.O.，不重复释放"
        val unresolved=SmartPlanner.rows(hand.optJSONArray("slotUnresolved"))
        if(unresolved.any { q ->
            val r=rows.singleOrNull{legacyToken(q,it)}?:return@any true
            if(q.has("originalGuardTarget"))return@any !r.optBoolean("selectedDefense")||r.optInt("targetAction")!=q.optInt("originalGuardTarget")
            if(r.optBoolean("selectedDefense"))return@any q.optInt("skill")>0
            val skill=LimbusSmartInput.pickedOrdinarySkill(r)
            val cast=LimbusBattleSlots.selectedEgo(b,r)
            if(q.optInt("skill")>0)skill!=q.optInt("skill") else skill<=0&&cast==null
        })return "行动槽当前选招未确认，已保留原选择"
        if(casts.isNotEmpty()&&!b.optBoolean("focused")) {
            // An ordinary-chain edit to the left can clear a suffix, including
            // an already selected cast. Do not attempt a cancel/re-cast.
            val waiting=SmartPlanner.rows(hand.optJSONArray("moves")).filter{m->m.optBoolean("guard")}.map{it.optInt("action")}.toSet()
            val edits=rows.filter{!it.optBoolean("unableToAct")&&!it.optBoolean("selectedDefense")&&
                (it.optInt("picked")==0||it.optInt("action") in waiting)}
            if(edits.isNotEmpty()) {
                fun visualX(row:JSONObject)=f.controls.singleOrNull{it.id==row.optInt("portrait")&&
                    it.role=="battle_defense_portrait"}?.x?.takeIf{it.isFinite()&&it>=0&&it<f.width}
                val castPositions=rows.filter{r->casts.any{legacyToken(it,r)}}.mapNotNull(::visualX)
                val rightmost=castPositions.maxOrNull()
                if(castPositions.size!=casts.size||rightmost==null||edits.any{r->visualX(r)?.let{it<=rightmost}?:true})
                    return "保留已选 E.G.O.，不重新连接前置行动"
            }
        }
        return ""
    }

    private data class RestoredOrdinary(val action:Int,val unit:Int,val identity:Int,val skill:Int,
                                        val picked:Int,val receipt:Long) {
        fun key()="$action/$unit/$identity/$skill/$picked/$receipt"
        fun json()=JSONObject().put("action",action).put("unit",unit).put("identity",identity).put("skill",skill)
    }

    private fun restoredStillMatches(hand:JSONObject,b:JSONObject):Boolean {
        if(!hand.has("restoredOrdinary"))return true
        val proof=hand.optJSONObject("restoredOrdinary")?:return false
        val skill=proof.optInt("skill")
        if(proof.optInt("action")==0||proof.optInt("unit")==0||proof.optInt("identity")<=0||skill<=0)return false
        val owner=SmartPlanner.rows(b.optJSONArray("defenseSlots")).singleOrNull{it.optInt("action")==proof.optInt("action")}
            ?.takeIf{legacyToken(proof,it)}?:return false
        return !owner.optBoolean("unableToAct")&&LimbusSmartInput.pickedOrdinarySkill(owner)==skill
    }

    private fun restoredOriginal(s:JSONObject,f:CruiseFrame,b:JSONObject,intent:JSONObject,time:Long):RestoredOrdinary? {
        val delivered=intent.optLong("restoreDeliveredAt")
        if(delivered<=0||intent.optLong("slotCaptureAt")<=0||time<=delivered||f.generation<=intent.optLong("generation")||
            intent.optLong("restoreGeneration")<=0||f.generation<=intent.optLong("restoreGeneration")||
            intent.optLong("restoreEpoch",-1)<0||f.raw.optLong("displayEpoch",-1)!=intent.optLong("restoreEpoch")||
            (intent.has("slotWave")&&wave(b)!=intent.optInt("slotWave"))||
            intent.optString("phase")!="restoring"||!intent.optBoolean("restoreSent")||
            intent.opt("confirmEverRequested")!=false||intent.has("confirmedPreview")||intent.optBoolean("confirmDelivered")||
            !intent.optBoolean("strictSlotOwner")||intent.optString("slotScope")!=scope(f,b)||
            b.opt("focused")!=false||b.optBoolean("guardDrawing"))return null
        val ego=b.optJSONObject("ego")?:return null
        if(ego.opt("open")!=false||ego.opt("focused")!=false||ego.opt("encounterKnown")!=true||
            !LimbusEgoInput.sameSlotOwner(intent,ego))return null
        val a=intent.optInt("action")
        val unit=intent.optInt("slotOwnerUnit")
        val identity=intent.optInt("slotOwnerIdentity")
        val idx=intent.optInt("rule",-1)
        val rule=s.optJSONObject("battleOptions")?.optJSONArray("egoRules")?.optJSONObject(idx)?:return null
        if(a==0||unit==0||identity<=0||rule.optInt("identity")!=identity||rule.optInt("ego")==0)return null
        fun matching(array:org.json.JSONArray?):JSONObject? {
            if(array==null||array.length() !in 1..64)return null
            return SmartPlanner.rows(array).singleOrNull{it.optInt("action")==a}?.takeIf{it.optInt("unit")==unit}
        }
        val previous=matching(intent.optJSONArray("chain"))?:return null
        val live=matching(ego.optJSONArray("chain"))?:return null
        val slot=matching(ego.optJSONArray("slots"))?:return null
        val owner=matching(b.optJSONArray("defenseSlots"))?:return null
        val skill=(previous.opt("selectedSkill") as? Number)?.toInt()?:return null
        val control=previous.optInt("selectedControl")
        val picked=owner.optInt("picked")
        if(skill/100!=identity||control==0||control!=intent.optInt("restore")||
            picked==0||live.optInt("selectedControl")!=picked||
            live.optInt("inactiveUnit")!=0||live.optInt("selectedSkill")!=skill||
            slot.optInt("identity")!=identity||slot.opt("selected") !is Number||slot.optInt("selected")!=0||
            slot.optInt("selectedSkill")!=skill||LimbusEgoInput.isForcedSlot(slot)||
            owner.optInt("identity")!=identity||LimbusSmartInput.pickedOrdinarySkill(owner)!=skill||
            LimbusBattleSlots.selectedEgo(b,owner,false)!=null)return null
        val original=SmartPlanner.rows(previous.optJSONArray("choices")).singleOrNull{it.optInt("control")==control}
            ?:return null
        if(original.opt("ordinaryAttack")!=true||original.optInt("skill")!=skill)return null
        val card=SmartPlanner.rows(slot.optJSONArray("candidates")).singleOrNull{it.optInt("id")==rule.optInt("ego")}
            ?:return null
        if(card.opt("equippedKnown")!=true||card.opt("equipped")!=false)return null
        return RestoredOrdinary(a,unit,identity,skill,picked,delivered)
    }

    private fun releaseEgo(s:JSONObject,b:JSONObject,intent:JSONObject,restored:Boolean):Boolean {
        val ego=b.optJSONObject("ego")?:return false
        if(ego.opt("open")!=false || !ego.optBoolean("encounterKnown")) return false
        val a=intent.optInt("action")
        if(a==0)return false
        val rows=SmartPlanner.rows(b.optJSONArray("defenseSlots"))
        val owner=rows.singleOrNull{it.optInt("action")==a}
        val oldUnit=intent.optInt("slotOwnerUnit")
        val oldIdentity=intent.optInt("slotOwnerIdentity")
        val idx=intent.optInt("rule",-1)
        val rule=s.optJSONObject("battleOptions")?.optJSONArray("egoRules")?.optJSONObject(idx)?:return false
        val ledger=s.optJSONObject("egoLedger")?.takeIf{it.optInt("round")==b.optInt("round")}?:return false
        val done=ledger.optJSONObject("done")?:return false
        if(oldUnit==0||oldIdentity<=0)return false
        val same=owner!=null&&owner.optInt("unit")==oldUnit&&owner.optInt("identity")==oldIdentity
        val selected=if(same)LimbusBattleSlots.selectedEgo(b,owner) else null
        val selectedAsRequested=selected!=null&&LimbusEgoInput.selectedAsRequested(intent,selected,rule)
        val ownerLost=!same||owner?.optBoolean("unableToAct")==true
        if(!selectedAsRequested&&!ownerLost&&!restored)return false
        done.put(idx.toString(),when {
            selectedAsRequested->"selected"
            ownerLost->"topologyOwnerLost"
            else->"skipped"
        })
        s.remove("egoIntent")
        return true
    }

    fun candidate(s:JSONObject)=s.has(CANDIDATE)||s.has(WAIT)||s.has(UNREAD)

    fun recovery(s:JSONObject,f:CruiseFrame,b:JSONObject):JSONObject? = s.optJSONObject(RECOVERY)?.takeIf {
        it.optString("slotScope")==scope(f,b)&&it.optString(SNAPSHOT)==LimbusBattleSlots.layout(b)&&
            (wave(b)?.let{live->!it.has("slotWave")||it.optInt("slotWave")==live}?:true)
    }

    fun canSubmit(s:JSONObject,b:JSONObject):Boolean {
        if(candidate(s)||s.has(RECOVERY))return false
        val hand=s.optJSONObject("smartHand")?:return true
        if(!hand.optBoolean("slotRebased"))return true
        return hand.optString(SNAPSHOT)==LimbusBattleSlots.layout(b)&&LimbusBattleSlots.selections(b)!=null&&
            restoredStillMatches(hand,b)
    }
}
