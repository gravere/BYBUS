package com.example.limbuszhcn.automation

import org.json.JSONObject
import java.util.UUID

/** A pause must not discard an in-flight result or turn an uncertain operation into a retry. */
internal object CruiseReceipts {
    // Match the gesture admitted by the guest. A slot pair is a real drag,
    // even though it carries live control IDs instead of a drag distance.
    fun dragging(p:JSONObject):Boolean = p.has("dragY") || p.has("dragX") ||
        (p.optInt("slotEnd")!=0 && p.optString("purpose") in setOf(SmartBattle.PURPOSE,"battle_ego_slot")) ||
        (p.optString("purpose")==SmartBattle.PURPOSE&&p.optJSONObject("smartInput")?.has("swapTo")==true)

    /** Replan a rejected battle tap; never replay an attempted or uncertain touch. */
    fun retryBattle(state: JSONObject, frame: CruiseFrame, receipt: JSONObject, now: Long): Boolean {
        val pending = state.optJSONObject("pending") ?: return false
        val purpose = pending.optString("purpose")
        val battle = frame.raw.optJSONObject("battle") ?: return false
        // A first Start rejected before DOWN may acquire a fresh exact hand.
        // Once a corrective Start was planned, a changed hand is never replayed.
        val untouchedMixedStart=purpose=="start"&&pending.has("selectionChain")&&!pending.optBoolean("guardStartRetry")&&
            receipt.optString("reason")=="battle_selection_changed"
        if (purpose !in setOf("select", "start", "battle_defense") || receipt.optString("id") != pending.optString("id") ||
            receipt.optBoolean("delivered") || !receipt.has("attempted") || receipt.optBoolean("attempted") ||
            !untouchedMixedStart&&receipt.optString("reason") !in setOf("target_missing", "target_disabled", "target_unlocated",
                "capture_incomplete", "expired", "hit_test_pending", "battle_order_changed", "battle_guard_changed", "battle_defense_changed") || frame.pid != pending.optInt("pid") ||
            frame.generation < pending.optLong("generation") || frame.raw.optBoolean("truncated") ||
            !CruiseFrameLoss.playable(frame.raw) ||
            !battle.optBoolean("active") || !battle.optBoolean("turnKnown") ||
            pending.optInt("battleController") == 0 || pending.optInt("battleController") != battle.optInt("controllerId") ||
            pending.optInt("battleRound", -1) != battle.optInt("round") ||
            (frame.raw.optJSONObject("lastUserInput")?.optLong("at") ?: 0) > pending.optLong("createdAt") ||
            now - pending.optLong("createdAt") !in 0..10_000) return false
        val previous = state.optJSONObject("battleInputRetry")
        val same = previous?.optInt("controller") == battle.optInt("controllerId") &&
            previous.optInt("round") == battle.optInt("round") && previous.optString("purpose") == purpose
        val attempts = if (same) previous!!.optInt("attempts") else 0
        if (attempts >= 3) return false
        state.put("battleInputRetry", JSONObject().put("controller", battle.optInt("controllerId"))
            .put("round", battle.optInt("round")).put("purpose", purpose).put("attempts", attempts + 1))
            .put("nextActionAt", now + 1400).put("phaseSince", now)
        return true
    }
    /** Only an epoch rejection before DOWN may be recomputed after a display handoff. */
    fun retryHandoff(state:JSONObject,frame:CruiseFrame,receipt:JSONObject,now:Long):Boolean {
        val pending=state.optJSONObject("pending")?:return false
        if(receipt.optString("id")!=pending.optString("id")||receipt.optBoolean("delivered")||
            !receipt.has("attempted")||receipt.optBoolean("attempted")||receipt.optString("reason")!="display_changed"||
            frame.pid!=pending.optInt("pid")||
            (frame.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)>pending.optLong("createdAt"))return false
        state.put("nextActionAt",now+1500)
        return true
    }
    /** A rejected, never-attempted navigation is safe to recompute after a scene animation. */
    fun retryNavigation(state:JSONObject,frame:CruiseFrame,receipt:JSONObject,now:Long):Boolean {
        val pending=state.optJSONObject("pending")?:return false
        val title=pending.optString("purpose")=="plan_login"&&
            pending.optString("path").startsWith("[Script]LoginSceneManager/")
        val team=pending.optString("purpose")=="plan_team_select"
        val paste=pending.optString("purpose")=="plan_team_paste"
        val summary=pending.optString("purpose")=="plan_mirror_summary_open"&&
            pending.optString("path").startsWith("[Canvas]MirrorDungeonPanels/MirrorDungeonFinishedPanel/")
        if(receipt.optString("id")!=pending.optString("id")||receipt.optBoolean("delivered")||
            !receipt.has("attempted")||receipt.optBoolean("attempted")||(!title&&!team&&!paste&&pending.optString("purpose")!="plan_navigate"&&!summary)||
            frame.pid!=pending.optInt("pid")||!CruiseFrameLoss.playable(frame.raw)||frame.generation<pending.optLong("generation")||
            (frame.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)>pending.optLong("createdAt")||
            (state.has("planTransaction")||state.has("shopTransaction")||state.has("mirrorRewardTx")||state.has("supplyTransaction")))return false
        if(paste)return CruiseTeamApply.waitForPopup(state,frame,pending,receipt,now)
        // The previous sheet can disappear after a successful transition, before a queued
        // navigation reaches it. Nothing was touched: re-enter the semantic planner with
        // the current frame instead of requiring the obsolete button to remain present.
        val untouchedTransition=receipt.optString("reason") in
            setOf("target_not_ready","target_missing","target_disabled","target_unlocated")
        // Login may already be progressing when its old title target is covered.
        // Replan after the animation; no input was sent and no account choice is replayed.
        val titleTransition=title&&receipt.optString("reason") in setOf("occluded","hit_test_pending","expired")
        if(title&&!untouchedTransition&&!titleTransition)return false
        if(!untouchedTransition&&!titleTransition&&frame.controls.none{it.path==pending.optString("path")}&&
            !CruiseMirror.enteredExploration(state,frame,pending.optString("path")))return false
        val previous=state.optJSONObject("navigationRetry")
        val same=previous?.optString("path")==pending.optString("path")&&previous.optInt("pid")==frame.pid
        val attempts=if(same)previous!!.optInt("attempts") else 0
        if(attempts>=3)return false
        state.put("navigationRetry",JSONObject().put("path",pending.optString("path")).put("pid",frame.pid).put("attempts",attempts+1))
            .put("nextActionAt",now+when {
                team -> 650L
                untouchedTransition && eventPreamble(state,frame,pending,now) -> 250L
                else -> {
                    if(untouchedTransition)CruiseEventHandoffRetry.record(state,frame,pending,receipt,now)
                    2000L
                }
            })
        return true
    }

    /** Faster re-observation only, never replay: personPicker must prove a new action on two frames. */
    private fun eventPreamble(state:JSONObject,frame:CruiseFrame,pending:JSONObject,now:Long):Boolean {
        val nav=state.optJSONObject("planNavigation")?:return false
        val path=pending.optString("path")
        if(pending.optString("purpose")!="plan_navigate" || nav.optString("pickerStep") !in setOf("open","text") ||
            nav.optInt("id")==0 || nav.optInt("id")!=pending.optInt("control") || nav.optString("pickerPath")!=path ||
            !CruiseFrame.current(frame.raw,now) || frame.raw.optBoolean("displayTransition") ||
            frame.raw.optBoolean("touchActive") || frame.raw.optBoolean("truncated") ||
            !state.optString("eventState").startsWith("picker:"))return false
        val c=CruisePlanRunner.data(frame,"ChoiceEvent.ChoiceEventController").filter{it.optBoolean("active")}.singleOrNull()
            ?:return false
        if(c.optString("eventType")!="COIN_EVENT" || c.optBoolean("resultVisible"))return false
        val root=c.optJSONArray("root")?.let { p->(0 until p.length()).joinToString("/"){p.optString(it)} }.orEmpty()
        val owner=listOf(frame.pid,c.optInt("instance"),c.optInt("event"),c.optInt("mirrorPack"),root).joinToString(":")
        if(root.isBlank() || !path.startsWith("$root/") || nav.optString("pickerOwner")!=owner)return false
        state.remove("eventState")
        return true
    }

    fun cancellation(state: JSONObject?): JSONObject = JSONObject().put("schema", 1)
        .put("id", state?.optJSONObject("pending")?.optString("id")?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString())
        .put("cancelled", true)

    fun settle(state: JSONObject, receipt: JSONObject?): Boolean {
        val pending = state.optJSONObject("pending") ?: return true
        if (receipt?.optString("id") != pending.optString("id")) return false
        if(receipt.optBoolean("delivered"))state.remove("mirrorRejected")
        MirrorDispatch.settle(state,pending,receipt)
        CruisePopups.receipt(state,pending,receipt)
        CruisePackEventChoices.receipt(state,pending,receipt)
        if(receipt.optBoolean("delivered")&&pending.optString("purpose")=="plan_battle_entry")
            state.optJSONObject("expectedBattleEntry")?.put("delivered",true)
        if(receipt.optBoolean("delivered")) { state.remove("navigationRetry"); state.remove("battleInputRetry") }
        if (receipt.optBoolean("delivered") && pending.optString("purpose") in setOf("select", "start"))
            CruiseBattleWait.delivered(state, pending, receipt)
        if (receipt.optBoolean("delivered") && receipt.optLong("at") >= pending.optLong("createdAt") &&
            receipt.optLong("at") > 0) {
            // Dispatch may itself take longer than the verification window on a slow
            // renderer. Start timing the game's response at UP, never at enqueue.
            val at=receipt.getLong("at")
            when (pending.optString("purpose")) {
                SmartBattle.PURPOSE -> {
                    val input=state.optJSONObject("smartInput")
                    val hand=state.optJSONObject("smartHand")
                    if (hand!=null && input!=null && input.optInt("control")==pending.optInt("control") &&
                        hand.optLong("generation")==pending.optLong("generation",-1) && at>=hand.optLong("since")) {
                        hand.put("since",at)
                        if(receipt.opt("attempted")==true) {
                            FocusedPicker.delivered(hand,input,pending,at)
                            FocusedGuardCorrection.delivered(hand,input,pending,at)
                        }
                        state.put("phaseSince",at)
                    }
                    OrdinaryLink.delivered(state,pending,receipt)
                    OrdinaryGuardTransaction.delivered(state,pending,receipt)
                }
                "battle_defense" -> if (state.has("defenseWaiting"))
                    state.put("defenseWaitingAt",maxOf(at,state.optLong("defenseWaitingAt")))
            }
        }
        if (receipt.optBoolean("delivered")) when (pending.optString("purpose")) {
            "plan_login" -> state.put("loginDeliveredAt", pending.optLong("createdAt"))
            "plan_start_buffs_confirm" -> CruiseRewardStarlight.openingDelivered(state,pending)
            "select" -> state.put("selected", true).put("battlePhase", "selecting")
                .put("phaseSince", pending.optLong("createdAt"))
            "start" -> state.put("selected", false).put("turns", state.optInt("turns") + if(pending.optBoolean("guardStartRetry"))0 else 1)
                .put("battlePhase", "await_transition").put("phaseSince", pending.optLong("createdAt"))
        }
        if (!receipt.optBoolean("delivered") && receipt.has("attempted") && !receipt.optBoolean("attempted") &&
            pending.optString("purpose")=="battle_description") state.remove("descriptionSent")
        if(!receipt.optBoolean("delivered")&&receipt.has("attempted")&&!receipt.optBoolean("attempted")&&
            pending.optString("purpose")=="battle_defense") {
            state.remove("defenseWaiting");state.remove("defenseInput")
        }
        if(!receipt.optBoolean("delivered")&&receipt.has("attempted")&&!receipt.optBoolean("attempted")&&
            pending.optString("purpose")=="start")state.remove("defenseStarted")
        if (!receipt.optBoolean("delivered") && receipt.has("attempted") && !receipt.optBoolean("attempted") &&
            pending.optString("purpose").startsWith("plan_")) {
            // Reject only the journal created for this exact action. Closing a menu or
            // reopening a purchase panel cannot erase an earlier unconfirmed purchase.
            val purpose = pending.optString("purpose")
            val kind = state.optJSONObject("planTransaction")?.optString("kind")
            if (purpose == "plan_refill" && kind == "refill" || purpose == "plan_module" && kind == "module" ||
                purpose == "plan_daily_entry" && kind == "daily_entry") state.remove("planTransaction")
            if (purpose == "plan_battle_entry") state.remove("expectedBattleEntry")
            state.remove("planNavigation")
            when(pending.optString("purpose")) {
                "plan_daily_skip" -> state.remove("dailySkipTx")
                "plan_team_select" -> if(state.optJSONObject("teamApplyWait")?.optString("phase")=="select")state.remove("teamApplyWait")
                "plan_supply_module","plan_supply_box","plan_supply_lunacy" -> {
                    if(state.optJSONObject("supplyTransaction")?.optString("kind")==purpose.removePrefix("plan_supply_"))state.remove("supplyTransaction")
                }
                "plan_observation_review" -> state.remove("observationTx")
                "plan_observation_confirm" -> state.optJSONObject("observationTx")?.put("phase","review")
                "plan_start_buffs_review" -> state.remove("startBuffConfirm")
                "plan_start_buffs_confirm" -> state.optJSONObject("startBuffConfirm")?.put("phase","review")
                "plan_mirror_review" -> state.remove("mirrorRewardTx")
                "plan_mirror_receive" -> state.optJSONObject("mirrorRewardTx")?.put("phase","review")
                "plan_level_notice" -> {state.remove("levelNotice");state.remove("levelNoticeAt")}
                // A rejected retry cannot undo the earlier delivered title touch.
                // Keep waiting for that login instead of repeatedly redispatching
                // the disappearing title until the navigation retry budget runs out.
                "plan_login" -> if (!state.has("loginDeliveredAt")) state.remove("loginSentAt")
                "plan_shop_buy" -> state.optJSONObject("shopTransaction")?.put("phase","open")
                "plan_shop_fuse" -> state.optJSONObject("shopTransaction")?.put("phase","select")
                "plan_shop_service" -> state.optJSONObject("shopTransaction")?.let {tx->
                    // A rejected DOWN is not a reusable modal sample.
                    tx.remove("saleWindow")
                    if(tx.optString("kind") in setOf("refresh","keywordRefresh"))state.remove("shopTransaction")
                    else tx.put("phase",when(tx.optString("kind")){"heal"->if(tx.optString("action") in setOf("revive","focusHeal"))
                        tx.optString("retryPhase").takeIf{it in setOf("reviveSelect","reviveConfirm")}?:"reviveSelect" else "open";"skill","skillSearch"->"review";else->"selected"})
                }
                "plan_team_confirm" -> {state.remove("appliedTeamCode");state.remove("teamApplyWait")}
                "plan_team_input" -> state.optJSONObject("teamCodeInput")?.remove("sent")
                "plan_navigate" -> state.optJSONObject("shopTransaction")?.let{tx->
                    when(tx.optString("phase")) {
                        "open","enter" -> when {
                        tx.optString("kind")=="skillSearch"&&tx.optBoolean("portraitChosen")->tx.remove("selectionSent")
                        tx.optString("kind") in setOf("skill","skillSearch")&&tx.has("currencySwitchAt")->tx.remove("currencySwitchAt")
                        else->state.remove("shopTransaction")
                    }
                    "review" -> if(tx.optString("kind") in setOf("skill","skillSearch")&&tx.has("review")) {
                        tx.remove("review");tx.put("phase","select")
                    }
                        "selected" -> if(CruiseShopServices.handles(tx)) {
                            // An undelivered selection must not keep a provisional sale
                            // gift as though it were a committed or visible selection.
                            val kind=tx.optString("kind")
                            if(kind in setOf("sell","enhance")&&!CruiseShop.saleMayHaveBeenSubmitted(tx)) {
                                val gift=tx.optInt("gift")
                                tx.remove("gift")
                                if(kind=="sell") {
                                    tx.put("saleSelectionRejected",true)
                                    val pick=tx.optJSONObject("salePick")
                                    val progress=state.optJSONObject("shopProgress")
                                    // Only a rejected slot selection, never a quote or a
                                    // submitted transaction, may substitute another offer.
                                    if(gift>0&&receipt.opt("delivered")==false&&receipt.opt("attempted")==false&&
                                        receipt.optString("reason")=="occluded"&&pick!=null&&progress!=null&&
                                        !progress.has("blockedSaleGift")&&progress.optString("key")==pick.optString("key")&&
                                        pick.optInt("control")!=0&&pick.optInt("control")==pending.optInt("control")&&
                                        pick.optInt("pid")==pending.optInt("pid")&&pick.optLong("generation")==pending.optLong("generation")) {
                                        progress.put("blockedSaleGift",gift)
                                        tx.put("tryAlternateSale",gift)
                                    }
                                    tx.remove("salePick")
                                }
                                else if(gift>0) {
                                    val failures=tx.optJSONObject("selectionFailures")?:JSONObject().also{tx.put("selectionFailures",it)}
                                    val count=failures.optInt(gift.toString())+1
                                    failures.put(gift.toString(),count)
                                    if(count>=3) {
                                        val skipped=tx.optJSONArray("skippedEnhancements")?:org.json.JSONArray().also{tx.put("skippedEnhancements",it)}
                                        skipped.put(gift)
                                    }
                                }
                            }
                            tx.put("phase","select")
                        }
                    }
                }
            }
            if(pending.optString("purpose")=="plan_reward") {
                state.remove("rewardMission"); state.remove("claimSent"); state.remove("claimObserved"); state.remove("passClaim"); state.remove("mailClaim")
            }
        }
        state.remove("pending")
        return true
    }
}
