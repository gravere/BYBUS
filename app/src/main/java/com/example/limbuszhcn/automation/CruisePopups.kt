package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Interruptions run before login, recovery and jobs. They cannot settle job transactions. */
internal object CruisePopups {
    const val ACK = "plan_popup_ack"
    const val RECONNECT = "plan_network_retry"
    private val generic = setOf("MainUI.TextOkUIPopup", "MainUI.MinimalTextOkUIPopup")
    private val informational = setOf("GlobalPopupUI", "MainUI.AlarmUIPopup")
    private val levelDescriptions = setOf("stage_recommend_level_popup_battle_participant_desc",
        "stage_recommend_level_popup_dungeon_entrance_desc", "mirror_hard_recommended_level_popup_desctiption")
    data class Decision(val handled: Boolean, val action: CruiseBattle.Action? = null)

    private fun models(f: CruiseFrame) = f.raw.optJSONArray("models")?.let { a ->
        (0 until a.length()).mapNotNull(a::optJSONObject)
    }.orEmpty()
    private fun button(f: CruiseFrame, m: JSONObject, key: String) = CruisePlanRunner.button(f, m, key)
    private fun reachable(m:JSONObject,key:String)=!m.has(key+"Reachable")||m.optBoolean(key+"Reachable")
    private fun signature(f: CruiseFrame, m: JSONObject) =
        "${f.pid}:${m.optString("type")}:${m.optInt("instance")}:${m.optString("description")}:${m.optString("confirmMethod")}".take(1600)

    private fun networkActive(m: JSONObject) = m.optString("type") == "NetworkingUI" &&
        (m.optBoolean("errorActive") || m.optBoolean("connecting") || m.optBoolean("reportActive") ||
            m.optInt("update") != 0 && m.optBoolean("updateReachable"))
    private fun liveRetry(f: CruiseFrame, m: JSONObject) =
        m.optBoolean("errorActive") && m.opt("retryEnabled")!=false && m.optBoolean("retryReachable") && button(f, m, "retry") != null

    fun networkErrorPresent(f:CruiseFrame)=models(f).any {
        it.optString("type")=="NetworkingUI"&&(it.optBoolean("errorActive")||it.optBoolean("reportActive"))
    }

    fun present(f: CruiseFrame) = models(f).any {
        it.optString("type") in generic + informational || networkActive(it)
    } || CruiseNotices.present(f) || CruiseAttendance.present(f)

    /** The connection spinner is not a dialog. This permission is for
     * observation only, never for dispatching through an overlay. */
    fun onlyConnecting(f:CruiseFrame):Boolean {
        val all=models(f)
        val network=all.singleOrNull { it.optString("type")=="NetworkingUI" }?:return false
        return network.opt("connecting")==true && network.opt("errorActive")==false &&
            network.opt("reportActive")==false && network.opt("autoQuit")==false &&
            network.opt("quitVisible")==false && network.opt("retryReachable")==false &&
            network.opt("updateReachable")==false && !network.optBoolean("retryTimer") &&
            !network.optBoolean("retryEnabled") && all.none { it.optString("type") in generic + informational } &&
            !CruiseNotices.present(f) && !CruiseAttendance.present(f)
    }

    // A pending gesture must never hide the start of a genuine network wait.
    // This observes typed UI only; it does not dispatch input or close a span.
    fun observeNetworkBlock(s:JSONObject,f:CruiseFrame,now:Long) {
        if(!models(f).any(::networkActive))return
        CruiseEgo.networkInterrupted(s)
        CruiseResume.networkInterrupted(s)
        CruiseWaitClock.observe(s,true,now)
        OrdinaryGuardTransaction.interrupted(s)
    }

    fun next(s: JSONObject, f: CruiseFrame, now: Long): Decision {
        val all = models(f)
        val panels = all.filter(::networkActive)
        CruiseWaitClock.observe(s, panels.isNotEmpty(), now)
        if(panels.isNotEmpty())OrdinaryGuardTransaction.interrupted(s)
        // A retry claims foreground only when its exact native control is in this
        // frame. A stale or omitted control must not starve a reachable game alert.
        if (panels.any { liveRetry(f, it) }) return network(s,f,panels,now)
        if(panels.isEmpty() && CruiseAttendance.purchasing(f))
            return stop(s,"签到补签需要手动确认，未购买")
        val dialogs = all.filter { it.optString("type") in generic + informational &&
            (reachable(it,"confirm")||it.optInt("cancel")!=0&&reachable(it,"cancel")) }
        // Task-specific confirmations still belong to their resource/selection reconciler.
        val interrupts = dialogs.filterNot { ownedByTask(s, f, it) }
        if (interrupts.isNotEmpty()) {
            val m = interrupts.filter{it.optBoolean("confirmReachable")||it.optBoolean("cancelReachable")}.singleOrNull()
                ?:interrupts.singleOrNull() ?: return wait(s, now, "等待前台提示就绪")
            val key = signature(f, m)
            s.put("popupLast", JSONObject().put("type", m.optString("type")).put("title", m.optString("title").take(160))
                .put("description", m.optString("description").take(1024)).put("pid", f.pid))
            if (s.optString("popupKey") != key) {
                s.put("popupKey", key).put("popupSeenAt", now)
                s.remove("popupAck"); s.remove("popupInputRetries");s.remove("popupAckAttempts")
            }
            val level = m.optString("descriptionId") in levelDescriptions || m.optString("confirmDeclaringType").let {
                it == "LimbusCompany.WarningUILibs.WarningStageRecommendLevel" ||
                    it.startsWith("LimbusCompany.WarningUILibs.WarningStageRecommendLevel+")
            } && m.optString("confirmMethod").startsWith("<OpenStageRecommendLevelAlramPopup>")
            val plain = m.optString("type") in informational ||
                m.has("hasConfirmAction") && !m.getBoolean("hasConfirmAction") && m.optInt("cancel") == 0
            val dismiss = if(level||plain)"confirm" else "cancel"
            if (level || plain || m.optInt("cancel")!=0 && reachable(m,"cancel")) {
                val c = button(f, m, dismiss)?.takeIf{reachable(m,dismiss)} ?: return wait(s, now, "等待提示按钮就绪")
                val sent = s.optJSONObject("popupAck")
                if (sent != null) {
                    if(now-sent.optLong("at")<8000||f.elapsed<=sent.optLong("at")) {
                        s.put("label","等待提示关闭");return Decision(true)
                    }
                    if(s.optInt("popupAckAttempts")>=3)return stop(s,"提示连续三次未响应，已暂停")
                }
                s.remove("popupWaitAt")
                s.put("popupAck", JSONObject().put("key", key).put("at", now))
                    .put("popupAckAttempts",s.optInt("popupAckAttempts")+1)
                    .put("label", if (level) "确认等级提醒" else if(dismiss=="cancel")"关闭非任务提示" else "确认游戏提示")
                return Decision(true, CruiseBattle.Action(c, ACK))
            }
            // A single OK button may still buy, abandon, log out or accept an agreement.
            // Save its actual content for the task details instead of clicking by caption.
            if (now - s.optLong("popupSeenAt", now) >= 1600)
                return stop(s, "有待确认的游戏提示，已暂停")
            else s.put("label", "正在识别游戏提示")
            return Decision(true)
        }
        for (k in listOf("popupKey", "popupSeenAt", "popupAck", "popupWaitAt", "popupInputRetries","popupAckAttempts")) s.remove(k)
        if (CruiseNotices.present(f)) return Decision(true, CruiseNotices.next(s, f, now))
        CruiseNotices.cleared(s, now)
        if(panels.isEmpty() && CruiseAttendance.present(f))return CruiseAttendance.next(s,f,now)
        if(!CruiseAttendance.present(f))s.remove(CruiseAttendance.KEY)
        return network(s, f, panels, now)
    }

    private fun ownedByTask(s: JSONObject, f: CruiseFrame, m: JSONObject): Boolean {
        // A theme price review is also collected as its base TextOk popup.
        // Reserve only that same instance/button. Unrelated dialogs still run.
        if(m.optString("type") in generic&&s.has(CruisePackObservation.KEY)&&
            CruisePlanRunner.data(f,CruisePackObservation.REVIEW).any { row->
                row.optInt("instance")!=0&&row.optInt("instance")==m.optInt("instance")||
                    row.optInt("confirm")!=0&&row.optInt("confirm")==m.optInt("confirm")||
                    row.optInt("cancel")!=0&&row.optInt("cancel")==m.optInt("cancel")
            })return true
        if (m.optString("type") != "MainUI.TextOkUIPopup") return false
        if(CruiseMirrorRewards.reservesReviewPopup(s,f,m))return true
        val id = m.optInt("confirm", m.optInt("receive"))
        if (id == 0) return false
        val owner = m.optInt("confirmationOwner")
        if (owner != 0 && (s.optJSONObject("existingMirrorTx")?.optInt("rewardOwner") == owner ||
                CruisePlanRunner.data(f, "MainUI.MirrorDungeonRewardPopup_Season4").any { it.optInt("instance") == owner })) return true
        // Exact button references from typed panels, never just a visible shop behind an alert.
        return CruisePlanRunner.data(f, "Dungeon.Shop.MirrorDungeonShopUIController").any { it.optInt("confirm") == id } ||
            CruisePlanRunner.data(f,"MirrorDungeonStartBuffCardUIPanel").any{it.optInt("purchaseConfirm")==id} ||
            CruisePlanRunner.data(f, "MainUI.ObservationEgoGiftUI").any {
                it.optInt("purchaseConfirm") == id || it.optInt("cancelConfirm") == id
            } ||
            CruisePlanRunner.data(f, "MainUI.MirrorDungeonRewardPopup_Season4").any {
                it.optInt("receive") == id || it.optString("receiveExpectedText").isNotBlank() &&
                    it.optString("receiveExpectedText") == m.optString("description")
            }
    }

    private fun network(s: JSONObject, f: CruiseFrame, panels: List<JSONObject>, now: Long): Decision {
        val liveRetries = panels.filter { liveRetry(f, it) }
        if(liveRetries.size>1 || liveRetries.isEmpty()&&panels.size>1)
            return wait(s, now, "网络提示不明确，已暂停","popupNetworkAmbiguousAt")
        val m = liveRetries.singleOrNull() ?: panels.singleOrNull()
        s.remove("popupNetworkAmbiguousAt")
        val error = m?.optBoolean("errorActive") == true
        val connecting = m?.optBoolean("connecting") == true
        var n = s.optJSONObject("popupNetwork")
        if (m == null) {
            if (n != null) {
                n.put("leftError", true)
                if (!n.has("clearAt")) n.put("clearAt", now).put("clearFrame", f.elapsed)
                if (now - n.optLong("clearAt") >= 5000 && f.elapsed > n.optLong("clearFrame") &&
                    CruisePlanRunner.ready(f) && !present(f)) s.remove("popupNetwork")
            }
            return Decision(false)
        }
        if (n == null) {
            n = JSONObject().put("attempts", 0).put("failures", 0).put("since", now)
            s.put("popupNetwork", n)
        }
        n.remove("clearAt"); n.remove("clearFrame")
        s.put("popupLast", JSONObject().put("type", "NetworkingUI").put("description", m.optString("description").take(1024)))
        if (m.optBoolean("autoQuit") || m.optInt("update") != 0 && reachable(m,"update") ||
            m.optBoolean("reportActive") && !liveRetry(f,m))
            return stop(s, "游戏要求更新或处理错误，已暂停")
        if (n.optBoolean("halted")) return stop(s, "重连连续失败 ${n.optInt("failures")} 次，已暂停")
        val c = button(f, m, "retry")?.takeIf{m.opt("retryEnabled")!=false&&reachable(m,"retry")}
        // Some builds keep the connecting spinner active beneath the error. A
        // reachable retry owns input and must not wait on that stale spinner.
        if (connecting && !m.optBoolean("retryReachable") || !error || c == null) {
            n.put("leftError", true)
            // A live background error can leave Retry disabled for longer than a
            // normal response deadline. Keep observing, without faking a retry or
            // clicking Quit/Report. Resume as soon as the actual control is enabled.
            val disabled=error&&!connecting&&m.opt("retryEnabled")==false
            val live=disabled&&f.raw.opt("privateDisplay")==true&&!f.raw.optBoolean("displayTransition")&&
                f.raw.optLong("displayLastFrameElapsed",-1) in (now-3000L).coerceAtLeast(0)..now&&
                (m.optBoolean("retryTimer")||!m.optBoolean("quitVisible"))
            s.put("label",if(disabled)"等待游戏开放重试" else "等待网络恢复")
            if (now - n.optLong("sentAt", n.optLong("since", now)) > (if(live)600_000L else 120_000L))
                return stop(s,if(disabled)"游戏未开放重试，已保留进度" else "网络长时间未响应，已暂停")
            return Decision(true)
        }
        if (n.optString("phase") == "sent") {
            // A cancelled/expired input may never produce a receipt. Reconcile
            // the current network modal instead of waiting forever for that id.
            // Reconnect is idempotent; no purchase/reward confirmation uses this.
            val sentAt=n.optLong("sentAt",now)
            if(s.optJSONObject("pending")?.optString("purpose")!=RECONNECT &&
                now-sentAt>=8000 && f.elapsed>sentAt) {
                n.put("phase","uncertain").put("deliveredAt",sentAt)
            } else {
                s.put("label", "等待重连结果")
                return Decision(true)
            }
        }
        if (n.optString("phase") in setOf("delivered","uncertain")) {
            if (f.elapsed <= n.optLong("deliveredAt") ||
                !n.optBoolean("leftError") && now - n.optLong("deliveredAt") < 8000) {
                s.put("label", "等待重连结果"); return Decision(true)
            }
            val failed = n.optInt("failures") + 1
            n.put("failures", failed).put("phase", "ready").put("nextAt", now + minOf(10_000L, failed * 1000L))
            if (failed > 10) {
                n.put("halted", true)
                return stop(s, "重连连续失败 $failed 次，已暂停")
            }
        }
        if (now < n.optLong("nextAt")) { s.put("label", "等待再次重连"); return Decision(true) }
        n.put("phase", "sent").put("sentAt", now).put("leftError", false)
        s.put("label", "正在重连 · 第 ${n.optInt("attempts") + 1} 次")
        return Decision(true, CruiseBattle.Action(c, RECONNECT))
    }

    /** Count only a matching delivered tap, not polls, pending inputs or hit-test rejections. */
    fun receipt(s: JSONObject, pending: JSONObject, result: JSONObject) {
        if (result.optString("id") != pending.optString("id")) return
        if(result.optBoolean("delivered")) {
            s.remove("popupInputRetries");s.remove("networkInputRetries")
        }
        if (pending.optString("purpose") == RECONNECT) {
            val n = s.optJSONObject("popupNetwork") ?: return
            if (result.optBoolean("delivered")) {
                n.put("attempts", n.optInt("attempts") + 1).put("phase", "delivered")
                    .put("deliveredAt", result.optLong("at", pending.optLong("createdAt")))
            } else if (result.has("attempted") && !result.optBoolean("attempted")) n.put("phase", "ready")
            else n.put("phase","uncertain").put("deliveredAt",result.optLong("at",pending.optLong("createdAt")))
        } else if (pending.optString("purpose") == ACK && result.has("attempted") && !result.optBoolean("attempted")) {
            s.remove("popupAck")
        }
    }

    fun retry(s: JSONObject, f: CruiseFrame, result: JSONObject, now: Long): Boolean {
        val p = s.optJSONObject("pending") ?: return false
        val counter=if(p.optString("purpose")==RECONNECT)"networkInputRetries" else "popupInputRetries"
        if (p.optString("purpose") !in setOf(ACK, RECONNECT, "plan_level_notice") || result.optString("id") != p.optString("id") ||
            result.optBoolean("delivered") || !result.has("attempted") || result.optBoolean("attempted") ||
            f.pid != p.optInt("pid") || now - p.optLong("createdAt") !in 0..10_000 ||
            s.optInt(counter) >= 3) return false
        s.put(counter, s.optInt(counter) + 1).put("nextActionAt", now + 1500)
        return true
    }

    fun deferInterruptedInput(s:JSONObject,f:CruiseFrame,result:JSONObject,now:Long):Boolean {
        val p=s.optJSONObject("pending")?:return false
        if(result.optString("id")!=p.optString("id")||result.optBoolean("delivered")||
            !result.has("attempted")||result.optBoolean("attempted")||f.pid!=p.optInt("pid")||
            f.generation<p.optLong("generation")||now-p.optLong("createdAt") !in 0..10_000||
            result.optString("reason") !in setOf("occluded","hit_test_pending","target_missing","target_disabled","target_unlocated","target_not_ready")||
            p.optString("purpose") in setOf(ACK,RECONNECT,"plan_level_notice")||!present(f))return false
        s.put("nextActionAt",now+600)
        return true
    }

    fun resumed(s: JSONObject, now: Long) {
        s.remove(CruiseAttendance.KEY)
        for (k in listOf("popupAck", "popupWaitAt", "popupNetworkAmbiguousAt", "popupKey", "popupSeenAt", "popupInputRetries", "networkInputRetries", "popupBlockedAt", "popupPaused","popupAckAttempts")) s.remove(k)
        if(s.optJSONObject("giftNoticeState")?.optInt("attempts")==3)s.remove("giftNoticeState")
        // The user's explicit Continue starts a new retry budget after the limit, not a service restart.
        if (s.optJSONObject("popupNetwork")?.optBoolean("halted") == true) s.remove("popupNetwork")
        else s.optJSONObject("popupNetwork")?.let {
            it.put("since",now).put("sentAt",now)
            if(it.optString("phase")=="sent")it.put("phase","ready")
        }
    }

    /** Shift navigation-only clocks while a modal owns input. Their consumers use wall
     * differences, not CruiseWaitClock, so network time is not credited twice.
     * Transaction timestamps remain untouched and use CruiseWaitClock instead. */
    fun holdNavigationClock(s: JSONObject, handled: Boolean, now: Long) {
        if(s.has("popupBlockedAt")) {
            val delta=(now-s.optLong("popupBlockedAt")).coerceAtLeast(0)
            for(key in listOf("phaseSince","jobSceneSince","resumeStartedAt","eventSince","loginSentAt"))
                if(s.has(key))s.put(key,s.optLong(key)+delta)
            s.optJSONObject("planWait")?.let{it.put("since",it.optLong("since")+delta)}
            s.optJSONObject("planNavigation")?.let{it.put("at",it.optLong("at")+delta)}
        }
        if(handled)s.put("popupBlockedAt",now) else s.remove("popupBlockedAt")
    }

    private fun wait(s: JSONObject, now: Long, label: String, key:String="popupWaitAt"): Decision {
        if (!s.has(key)) s.put(key, now)
        s.put("label", label)
        if (now - s.optLong(key) > 12_000) return stop(s, label)
        return Decision(true)
    }
    private fun stop(s: JSONObject, label: String): Decision {
        s.put("popupPaused",true)
        CruisePlanRunner.stop(s, label); return Decision(true)
    }
}
