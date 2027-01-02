package com.example.limbuszhcn.automation

import com.example.limbuszhcn.PersistentDiagnosticLog
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Structural evidence only. Never export teams, account inventory, UI text or input commands. */
internal object CruiseDiagnostics {
    private val identifier=Regex("[A-Za-z][A-Za-z0-9_.$:-]{0,95}")
    private var lastAt=0L
    private var lastEvent=""

    private fun select(source:JSONObject?,numbers:String,flags:String="",identifiers:String=""):JSONObject {
        val out=JSONObject()
        numbers.split(' ').filter(String::isNotEmpty).forEach { key ->
            (source?.opt(key) as? Number)?.takeIf{it.toDouble().isFinite()}?.let{out.put(key,it)}
        }
        flags.split(' ').filter(String::isNotEmpty).forEach { key ->
            (source?.opt(key) as? Boolean)?.let{out.put(key,it)}
        }
        identifiers.split(' ').filter(String::isNotEmpty).forEach { key ->
            (source?.opt(key) as? String)?.takeIf(identifier::matches)?.let{out.put(key,it)}
        }
        return out
    }

    private fun guardEvidence(task:JSONObject?,frame:JSONObject?):JSONObject? {
        // This record outlives the planner hand. Do not export that hand, its
        // recovery proof, or use an unrelated paused frame as the after-state.
        val source=task?.optJSONObject("smartGuardEvidence")?:return null
        fun int(row:JSONObject?,key:String)=(row?.opt(key) as? Number)?.let { n ->
            n.toInt().takeIf{it.toDouble()==n.toDouble()}
        }
        val pid=int(source,"pid")?.takeIf{it>0}?:return null
        val controller=int(source,"controller")?.takeIf{it!=0}?:return null
        val round=int(source,"round")?.takeIf{it>=0}?:return null
        val action=int(source,"action")?.takeIf{it!=0}?:return null
        val identity=int(source,"identity")?.takeIf{it>0}?:return null
        val unit=int(source,"unit")?.takeIf{it!=0}?:return null
        val stage=source.optString("stage").takeIf{it=="open"||it=="card"}?:return null
        val status=source.optString("status").takeIf{it in setOf("sent","delivered","reopen_planned","reopen_delivered",
            "commit_planned","commit_delivered","blocked","confirmed")}?:return null
        val battle=frame?.optJSONObject("battle")
        val observedPid=int(frame,"pid")?.takeIf{it>0}
        val observedController=int(battle,"controllerId")?.takeIf{it!=0}
        val observedRound=int(battle,"round")?.takeIf{it>=0&&battle?.opt("turnKnown")==true}
        val different=observedPid!=null&&observedPid!=pid||observedController!=null&&observedController!=controller||
            observedRound!=null&&observedRound!=round
        if(different&&status!="blocked")return null
        val before=source.optJSONObject("before")?.takeIf {
            int(it,"action")==action&&int(it,"identity")==identity&&int(it,"unit")==unit
        }?:return null
        fun slot(row:JSONObject)=select(row,"action identity unit portrait defense picked","equipped selectedDefense")
        val out=select(source,"pid controller round action identity unit generation epoch deliveredAt")
            .put("stage",stage).put("status",status).put("before",slot(before))
        if(different||observedPid!=null&&observedController!=null&&observedRound!=null)
            out.put("scopeMatchesFrame",!different)
        source.optJSONObject("after")?.takeIf{int(it,"action")==action}?.let{out.put("after",slot(it))}
        source.optString("reason").takeIf{status=="blocked"&&it in setOf("missing_matching_delivery","readback_timeout",
            "context_changed","other_slots_changed","collapsed_slot_changed","shared_portrait","invalid_portrait","recovery_exhausted","recovery_input_rejected")}
            ?.let{out.put("reason",it)}
        return out
    }

    private fun formationCatalogue(rows:org.json.JSONArray?):JSONObject {
        val count=rows?.length()?:0
        val out=JSONObject().put("present",rows!=null).put("count",count)
            .put("namesReady",(0 until minOf(count,40)).count{rows?.optJSONObject(it)?.optBoolean("namesReady")==true})
        if(count !in 1..40)return out
        var malformed=0;var invalidSlot=0;var emptySlot=0;var missingCode=0
        var unrecognizedCode=0;var inactiveRoster=0;var eligible=0;var duplicateEligible=0
        var confirmed=0;var filled=0;var conflicts=0
        var unreadableNames=0;var verifiedDefaults=0
        val checked=rows?.let{org.json.JSONArray(it.toString())}
        EquippedRoster.check(checked)
        val slots=HashSet<Int>()
        for(i in 0 until count) {
            val row=checked?.optJSONObject(i)
            if(row==null){malformed++;continue}
            when(row.optString("rosterCheck")) {
                "confirmed"->confirmed++
                "filled"->filled++
                "conflict"->conflicts++
            }
            val slot=row.optInt("id",-1)
            if(slot !in 0..39){invalidSlot++;continue}
            if(row.optJSONArray("nameParts")==null)unreadableNames++
            if(CruiseTeamBinding.writableDefault(row))verifiedDefaults++
            if(CruiseTeamBinding.unused(row)){emptySlot++;continue}
            val code=row.optString("code")
            if(code.isBlank()){missingCode++;continue}
            val formation=(FormationCode.read(code) as? FormationRead.Known)?.formation
            if(formation==null){unrecognizedCode++;continue}
            if(!formation.usable){inactiveRoster++;continue}
            eligible++
            if(!slots.add(slot))duplicateEligible++
        }
        return out.put("directConfirmed",confirmed).put("directFilled",filled).put("directConflict",conflicts)
            .put("malformedRows",malformed).put("invalidSlots",invalidSlot).put("emptySlots",emptySlot)
            .put("missingCodes",missingCode).put("unrecognizedCodes",unrecognizedCode)
            .put("readableDefaults",verifiedDefaults).put("unknownNameLists",unreadableNames)
            .put("inactiveRosters",inactiveRoster).put("eligible",eligible).put("duplicateEligible",duplicateEligible)
    }

    fun snapshot(task:JSONObject?,frame:JSONObject?,window:JSONObject?,receipt:JSONObject?,now:Long):JSONObject {
        val out=JSONObject().put("schema",2).put("collectedElapsed",now)
            .put("task",select(task,"startedAt updatedAt planStep completedInStep mirrorFloor mirrorFloors turns",
                "takeoverRequested verifyOpeningHand checkAfterBattle checkTeamChange prepareTeams teamSyncOnly smartOnly","status"))
        if(task!=null) {
            val mode=out.getJSONObject("task")
            val steps=task.optJSONObject("plan")?.optJSONArray("steps")
            val job=steps?.optJSONObject(task.optInt("planStep"))?.optString("job")
            AutomationJob.entries.firstOrNull{it.name==job}?.let{mode.put("job",it.name)}
            mode.put("battleOnly",CruisePlanRunner.battleOnly(task))
        }
        task?.optJSONObject("shopTransaction")?.takeIf{it.optString("kind") in setOf("refresh","keywordRefresh")}?.let { tx ->
            val models=frame?.optJSONArray("models")
            val rows=(0 until minOf(models?.length()?:0,512)).mapNotNull{models?.optJSONObject(it)}
            val shop=rows.singleOrNull{it.optString("type")==CruiseShopPayment.SHOP}
            val items=rows.filter{it.optString("type")==CruiseShopPayment.ITEM}
            val entry=items.singleOrNull{it.optString("kind")==tx.optString("kind")}
            val fields="refreshCount freeRefreshCount freeKeywordRefreshCount"
            val info=select(tx,"before price generation $fields","","kind phase")
                .put("current",select(shop,"cost $fields","shopMode itemsVisible"))
                .put("offer",select(entry,"price","clickable sold usesCost priceVerified"))
                .put("window",select(tx.optJSONObject("feeWindow"),"first last generation"))
                .put("confirmation",shop?.has("confirm")==true)
            CruiseShopPayment.stock(items)?.let{if(tx.has("stock"))info.put("sameStock",it==tx.opt("stock"))}
            out.put("shopRefresh",info)
        }
        exportPauseDisplay(task)?.let{out.put(BACKGROUND_PAUSE,it)}
        val capture=select(frame,"pid generation receivedElapsed capturedElapsed capturedMs width height totalControls visited queryMs walkBudgetMs walkMs hitTestMs captureMs handMs helmFlags controlsMs inventoryMs formationsMs modelsMs objectQueries objectQueryHits displayEpoch displayFrames displayLastFrameElapsed backgroundFrameLimit backgroundCpuPercent",
            "truncated focused privateDisplay multiWindowReady displayTransition touchActive battleRosterDeferred audioMuteAvailable audioMuteRequested audioMuteKnown audioMuted unityAudioKnown unityAudioMuted " +
                "masterMuteKnown masterMuted masterMuteOwned masterLevelKnown masterSilent","status truncatedReason displayState ioError")
        capture.put("present",frame!=null)
        if(frame?.has("receivedElapsed")==true)capture.put("ageMs",now-frame.optLong("receivedElapsed"))
        capture.put("usable",CruiseFrame.current(frame,now))
        frame?.optJSONObject("battle")?.let { battle ->
            val summary=select(battle,"slotCount controllerId controllerCount liveControllers barRead round outro guardFloorIndex enemyCoreHp enemyCoreMax listedSlots unusableSlots inactiveSlots staggeredSlots",
                "supported active selectedAll endEnabled turnKnown tactics defenseComplete guardDrawing focused outroPlaying outroTouch")
            when(battle.optString("stageType")) {
                "MIRROR_DUNGEON"->summary.put("mirror",true)
                "THREAD_DUNGEON"->summary.put("daily","thread")
                "EXP_DUNGEON"->summary.put("daily","experience")
            }
            summary.put("venueKnown",battle.optString("stageType").isNotBlank())
            val hand=battle.optJSONArray("defenseSlots")
            summary.put("identifiedSlots",(0 until minOf(64,hand?.length()?:0)).count {
                (hand?.optJSONObject(it)?.optInt("identity")?:0)>0
            })
            if(battle.optBoolean("tactics")) {
                val slots=SmartPlanner.rows(battle.optJSONArray("defenseSlots"))
                summary.put("readSlots",slots.size)
                    .put("forcedSlots",slots.count{com.lody.virtual.client.automation.LimbusBattleSlots.forcedAction(it)})
                    .put("unpickedSlots",slots.count{it.optInt("picked")==0})
                    .put("linkedLayout",com.lody.virtual.client.automation.LimbusBattleSlots.layout(battle)!=null)
                    .put("uniqueSlots",slots.map{it.optInt("action")}.filter{it!=0}.distinct().size)
                    .put("equipped",slots.count{it.optBoolean("equipped")})
                    .put("guarded",slots.count{it.optBoolean("selectedDefense")})
                    .put("aimingGuard",FocusedGuard.missing(slots)!=null)
                    .put("enemySlots",battle.optJSONArray("defenseTargets")?.length()?:0)
                    .put("stageKnown",battle.optString("stageType").isNotBlank())
                    .put("giftsKnown",battle.optJSONArray("guardGifts")!=null)
                if (battle.optBoolean("focused")) {
                    val unlinked = slots.filter { it.optBoolean("playable") && !it.optBoolean("selectedDefense") &&
                        it.optInt("targetAction", -1) == 0 && it.has("picked") }
                    summary.put("drawingSourceKnown",battle.optJSONObject("drawingFrom")!=null)
                        .put("openAttackCount",unlinked.count { !it.optBoolean("equipped") && it.optInt("picked")==0 })
                        .put("unlinkedEquipped", unlinked.count { it.optBoolean("equipped") && it.optInt("picked") == 0 })
                        .put("pickedWithoutTarget", unlinked.count { it.optInt("picked") != 0 })
                }
            }
            capture.put("battle",summary)
        }
        task?.optJSONObject("smartHand")?.let { hand ->
            out.put("helm", select(hand,"at preparing verified skipped confirmed linkAt linkRetries orders orderWait pairRepairs pairedSwaps","logged partial repaired boardReady usedAlternate pickerRetried")
                .put("planned",hand.optJSONArray("moves")?.length()?:0)
                .put("orderedAttempts",SmartPlanner.rows(hand.optJSONArray("links")).sumOf{it.optInt("sends").coerceIn(0,2)})
                .put("orderedPreDownRejects",SmartPlanner.rows(hand.optJSONArray("links")).sumOf{it.optInt("preDownRejects").coerceIn(0,4)})
                .put("orderCardRecheck",hand.has("orderCardRetry"))
                .put("pairedTarget",task.optJSONObject("smartInput")?.optInt("slotEnd")?.let{it!=0}==true)
                .put("pickerPhase",task.optJSONObject("smartInput")?.optBoolean("pairPicker")==true)
                .put("drawingReceipt",hand.has("openPair"))
                .put("reopenedVacancy",hand.optJSONObject("openPair")?.optBoolean("reopenedVacancy"))
                .put("pickerTaps",hand.optJSONObject("openPair")?.optInt("attempts")?.coerceIn(0,2)))
            hand.optJSONObject("ordinaryLink")?.let { link ->
                out.put("linkRepair",select(link,
                    "action identity unit control skill generation sent deliveredAt corrections targetAtSend readGeneration readPicked readSkill readTarget",
                    "quick blocked privateDisplay","readback blockReason"))
            }
        }
        task?.optJSONObject("slotRecoveryEvent")?.let{
            out.put("slotRecovery",select(it,"round before after at",identifiers="cause"))
        }
        guardEvidence(task,frame)?.let{out.put("smartGuardEvidence",it)}
        task?.optJSONObject(ThrillTempo.KEY)?.let {
            out.put("thrill",select(it,"round since through","lure"))
        }
        task?.optJSONObject("rabbitLineup")?.let {
            out.put("rabbitLineup",select(it,"stage verified generation","ordinary elite"))
        }
        task?.optJSONObject("themeDecision")?.let {
            val summary=select(it,"floor selected remaining used preferredCount commonCount availableBudget","observationEnabled")
            when(val reason=it.optString("reason")) {
                "refresh","preferred","common","score","wait_input","wait_panel","wait_button","wait_balance",
                "opening","no_budget","no_stars","fallback"->summary.put("reason",reason)
            }
            val cards=it.optJSONArray("offered")
            if(cards!=null&&cards.length() in 1..16) {
                val ids=(0 until cards.length()).mapNotNull{index->cards.optInt(index).takeIf{id->id in 1..1_000_000}}
                if(ids.size==cards.length())summary.put("offered",org.json.JSONArray(ids))
            }
            out.put("themeChoice",summary)
        }
        task?.optJSONObject("themeRefreshTx")?.let {
            out.put("themeRefresh",select(it,"before generation at interruptedAt unchangedAt","modelCounter"))
        }
        task?.optJSONObject("themeSelection")?.let {
            out.put("themeGesture",select(it,"pid control generation theme at receiptAt attempts"))
        }
        val controls=frame?.optJSONArray("controls")
        capture.put("controlCount",controls?.length()?:0)
        var enabled=0;var located=0;var centered=0;var startRows=0;var startGeometryReady=0
        for(i in 0 until minOf(controls?.length()?:0,512)) {
            val c=controls?.optJSONObject(i)?:continue
            if(c.optBoolean("enabled"))enabled++
            if(c.optBoolean("located"))located++
            if(c.optBoolean("centered"))centered++
            if(c.optString("role")=="battle_start") {
                startRows++
                if(c.optBoolean("enabled")&&c.optBoolean("located")&&c.optBoolean("centered"))startGeometryReady++
            }
        }
        capture.put("enabledControls",enabled).put("locatedControls",located).put("centeredControls",centered)
        if(controls!=null)capture.optJSONObject("battle")
            ?.put("startRows",startRows)?.put("startGeometryReady",startGeometryReady)
        out.put("capture",capture)
        val directoryModels=frame?.optJSONArray("models")
        val directory=(0 until (directoryModels?.length()?:0)).mapNotNull{directoryModels?.optJSONObject(it)}
            .singleOrNull{it.optString("type")=="MainUI.MirrorDungeonEntranceScrollUIPanel"}
        if(directory!=null)out.put("mirrorEntranceEvidence",select(directory,"instance dungeon enter resumeConfirm",
            "running ended cleared directoryModelRunning").put("directory",select(
                directory.optJSONObject("existingDirectory"),"schema panel item dungeon floor clearedFloor theme review confirm",
                "running ended cleared hard infinity")))
        out.put("window",select(window,"pid observedElapsed","foreground focused"))
        out.put("input",select(receipt,"pid at generation frames touchMillis gameFrames","attempted delivered","reason"))
        val battleOcclusion=com.lody.virtual.client.automation.LimbusSmartOcclusionEvidence.sanitized(receipt?.optJSONObject("occlusionEvidence"))
            ?:com.lody.virtual.client.automation.LimbusSmartOcclusionEvidence.sanitized(task?.optJSONObject("battleCardOcclusion"))
        battleOcclusion?.let{out.put("battleCardOcclusion",it)}
        task?.optJSONObject("lastEgoFailure")?.let {
            out.put("lastEgoFailure",select(it,"round action identity ego sentAt chainSent linkRetries",
                "open confirmDelivered selectedAll endEnabled targetSent","reason phase"))
        }
        task?.optJSONObject("failedMirror")?.let {
            out.put("restart",select(it,"pid floor step at").put("used",task.optInt("failedRestarts")))
        }
        task?.optJSONObject("mirrorRejected")?.let { out.put("mirrorRecheck",select(it,"count","","purpose previous")) }
        out.put("lastInput",select(task?.optJSONObject("lastInput"),"pid at generation",
            "attempted delivered","purpose reason"))
        task?.optJSONObject("planTransaction")?.takeIf { it.optString("kind")=="module" }?.let { tx ->
            val pending=task.optJSONObject("pending")?.takeIf { it.optString("purpose")=="plan_module" }
            val check=JSONObject().put("awaitingInput",pending!=null)
                .put("awaitingCancellation",pending?.has("cancelRequestedAt")==true)
                .put("expired",CruiseWaitClock.expired(task,tx.optLong("at",now),now))
            val models=frame?.optJSONArray("models")
            val resources=(0 until (models?.length()?:0)).mapNotNull { models?.optJSONObject(it) }
                .singleOrNull { it.optString("type")=="Cruise.UserResources" }
            if(resources!=null && resources.has("modules") && tx.has("before"))
                check.put("stockMatched",resources.optInt("modules")==tx.optInt("before")+1)
            if(resources!=null && resources.has("energy") && tx.has("energy") && tx.has("cost"))
                check.put("costMatched",resources.optInt("energy",-1) in 0..(tx.optInt("energy")-tx.optInt("cost")))
            check.put("resumeChecking",tx.has(CruiseModuleRecovery.CHECK))
                .put("replanned",tx.optBoolean("replanned"))
            out.put("moduleCheck",check)
        }
        task?.optJSONObject(CruiseBattleReceipt.KEY)?.let {
            out.put("battleStartCheck",select(it,"pid battleController battleRound generation checkedAt receiptAt","","reason")
                .put("readyFrameSeen",it.has("readyFrame")))
        }
        task?.optJSONObject(CruiseBattleWait.KEY)?.let { check ->
            val response = select(check, "pid generation samples observedMs maxGapMs round epoch draws", "start guardStart mixedStart")
            if (check.optString("limit") in setOf("stalled", "unchanged", "manual_animation")) response.put("limit", check.getString("limit"))
            check.optJSONObject(CruiseSelectAnimation.KEY)?.let {
                response.put("manualAnimation", if (it.optBoolean("confirmed")) "observing" else "candidate")
            }
            response.put("linkedStartWitness", check.has("linkedStart"))
            out.put("battleResponse", response)
        }
        task?.optJSONObject("battleStartEvidence")?.let {
            out.put("battleStartEvidence",select(it,"pid generation","","result"))
        }
        out.put("observation",select(task?.optJSONObject("observationCheck"),
            "selectedCount wantedCount maximum cost remaining quotedBalance inventoryBalance availableBalance tableCost",
            "fresh canObserve starlightReadable costReadable remainingReadable"))
        out.put("observationTransaction",select(task?.optJSONObject("observationTx"),"pid at cost before ledgerBefore","acquired","phase"))
        val checkpoint=task?.optJSONObject("checkpoint")
        val origin=checkpoint?.optJSONObject("defeatOrigin")
        val retryOrigin=task?.optJSONObject("battleRetry")?.optJSONObject("retryOrigin")
        if(task?.optBoolean("seenBattle")==true)out.put("battleLink",
            select(checkpoint,"pid battle battleRound capturedAt mirrorDungeon","battleActive bridgeGap")
                .put("outroSent",task.optBoolean("outroSent"))
                .put("prior",select(origin,"battle round at step iteration dungeon"))
                .put("retry",select(retryOrigin,"controller generation confirmedAt step completed dungeon"))
                .put("attempts",task.optInt("battleRetries"))
                .put("waitSince",task.optJSONObject("planWait")?.optLong("since"))
                .put("userInputChanged",checkpoint!=null && frame!=null &&
                    (frame.optJSONObject("lastUserInput")?.optLong("at")?:0L)!=checkpoint.optLong("lastInputAt")))
        out.put("entryCheck",select(task?.optJSONObject("expectedBattleEntry"),
            "pid at retryAt retries freeStage generation seenGeneration seenAt originFloor dungeon","delivered recheck",""))
        task?.optJSONObject("smartHand")?.let { hand ->
            val current=hand.optJSONArray("moves")?.optJSONObject(hand.optInt("at",-1))
            out.put("aimCheck",select(current,"retargets","rearmed guard")
                .put("sharedOrigin",current?.has("sharedGuardTarget")==true)
                .put("hadOriginal",(current?.optInt("original")?:0)!=0)
                .put("pinned",(current?.optInt("aimedGuardTarget")?:0)!=0)
                .put("hadPreferred",(current?.optInt("preferred")?:0)!=0))
            out.put("handCheck",select(hand,"at preparing generation linkAt linkRetries waitingSince guardTapReopens guardTapLinks",
                "retry retryLink repaired prepared").put("step",when(hand.optString("stage")) {
                    "open" -> 1
                    "card" -> 2
                    "target" -> 3
                    else -> 0
                }))
        }
        out.put("formation",select(task?.optJSONObject("formationCheck"),"maximum panelMaximum activeMaximum selected dataSelected displaySelected frontSelected blocked visible wanted","dailyBatonPass","dailyKind"))
        out.put("existingExploration",select(task?.optJSONObject("existingMirrorTx"),"pid at sentAt modulesBefore","hard","mode phase"))
        out.put("existingExplorationChecked",task?.optBoolean("existingMirrorChecked")==true)
        val transfer=select(task?.optJSONObject("teamTransferCheck"),"slot nameParts",
            "namesReadable originalCodeMatches requestedCodeMatches")
        task?.optJSONObject("teamTransfer")?.let { tx ->
            transfer.put("substitutionAccepted",tx.has("fallbackApproved")).put("confirmSampleSeen",tx.has("afterConfirm"))
            for (k in listOf("missingIdentities","missingEgos")) {
                if (tx.opt(k) is Number) transfer.put(k,tx.optInt(k).coerceIn(0,if(k=="missingEgos")60 else 12))
            }
        }
        out.put("teamTransfer",transfer)
        out.put("openingDecision",select(task?.optJSONObject("openingCheck"),"maximum modelMaximum selected wanted","","action"))
        task?.optJSONObject("startBuffObservation")?.let {
            out.put("openingGrace",select(it,"points spent quotePoints quoteSpent starlightCost quoteStarlightCost configuredCount selectedCount configuredCost expectedExtra",
                "charged purchasable spendInventory","decision"))
        }
        out.put("network",select(task?.optJSONObject("popupNetwork"),"attempts failures since sentAt deliveredAt","halted leftError","phase"))
        val recovery=select(task,"recoverySteps resumeStartedAt popupAckAttempts","takeoverRequested","status")
        task?.let { state ->
            val gesture=state.optJSONObject(CruiseTouch.KEY)
            val anchor=state.optJSONObject("battleRejoin")
            val lastManual=frame?.optJSONObject("lastUserInput")?.optLong("at")?:0L
            recovery.put("touchPending",gesture!=null).put("postTouchSample",gesture?.has("sample")==true)
                .put("touchVerified",lastManual>0 && lastManual==state.optLong("resumeTouchAt") &&
                    state.optInt("touchPid")==frame?.optInt("pid"))
                .put("battleRejoin",anchor!=null).put("rejoinSameProcess",anchor!=null &&
                    anchor.optInt("pid")>0 && anchor.optInt("pid")==frame?.optInt("pid"))
                .put("coldBrowse",anchor?.has("directoryRefresh")==true)
                .put("startCheck",state.has(CruiseBattleReceipt.KEY)||anchor?.has("startCheck")==true)
                .put("inputUnconfirmed",state.has("unconfirmedInput"))
            if(anchor!=null){
                val input=state.optJSONObject("unconfirmedInput")
                val op=input?.optString("purpose")
                recovery.put("inputStage",when {
                    op==null -> "none"
                    op=="battle_ego_speed" -> "animation"
                    op=="start" -> "start"
                    op=="battle_outro" -> "outro"
                    op=="battle_description" -> "description"
                    op.startsWith("battle_ego_") -> "ego"
                    op in setOf("select","battle_defense",SmartBattle.PURPOSE) -> "hand"
                    else -> "other"
                }).put("sameBattleInput",input!=null&&input.optInt("battleController")!=0&&
                    input.optInt("battleController")==anchor.optInt("battle"))
                    .put("runKnown",anchor.optString("mirrorRun").isNotBlank())
                    .put("battleSeen",state.optBoolean("seenBattle"))
                    .put("afterDraw",anchor.has("sample"))
            }
            val step=state.optJSONObject("plan")?.optJSONArray("steps")?.optJSONObject(state.optInt("planStep"))
            if (step?.optString("job")=="Mirror") {
                recovery.put("settlementCap",select(step.optJSONObject("options"),CruiseSettlementConsent.LIMIT))
                    .put("settlementUsed",select(state,CruiseSettlementConsent.SPENT))
            }
        }
        out.put("recovery",recovery)
        val models=frame?.optJSONArray("models")
        val rows=(0 until minOf(models?.length()?:0,512)).mapNotNull{models?.optJSONObject(it)}
        if(recovery.optBoolean("battleRejoin")) {
            // Keep typed counts only. Do not export paths, text or item identities.
            val kinds=rows.groupingBy{it.optString("type")}.eachCount()
            recovery.put("rewardPanels",kinds["MirrorDungeonBattleRewardPopup"]?:0)
                .put("rewardCards",kinds["MirrorDungeonBattleRewardCardUI"]?:0)
                .put("floorPanels",kinds["MainUI.SelectEgoGiftWithEnemyBuffPanel"]?:0)
                .put("floorCards",kinds["MainUI.SelectEgoGiftWithEnemyBuffScrollViewItem"]?:0)
        }
        CruiseMailDiagnostics.capture(task,rows,controls)?.let{out.put("mailbox",it)}
        out.put("dungeonStarlight",select(rows.singleOrNull{it.optString("type")=="Cruise.MirrorSave"},
            "totalStarlight ownedStarlight reservedStarlight observationConsumed","running"))
        val reward=rows.singleOrNull{it.optString("type")=="MainUI.MirrorDungeonRewardPopup_Season4"}
        // A rejected-before-DOWN review clears mirrorRewardTx, but its bounded
        // retry intent survives. Report that distinction without exporting UI
        // text, balances, control signatures or treating the intent as consent.
        task?.optJSONObject("mirrorRewardReviewIntent")?.let {
            out.put("settlementReviewIntent",select(it,
                "pid at reviewPanel reviewGeneration reviewIntentAt reviewAttempts planStep completedInStep"))
        }
        task?.optJSONObject("mirrorRewardTx")?.let { tx->
            val roots=linkedSetOf<String>()
            val technicalRoot=Regex("[A-Za-z][A-Za-z0-9_]{0,69}Popup[A-Za-z0-9_]{0,12}(?:\\(Clone\\))?")
            for(i in 0 until minOf(controls?.length()?:0,512)) {
                val path=controls?.optJSONObject(i)?.optJSONArray("path")?:continue
                if(path.optString(0)!="[Canvas]RatioMainUI"||path.optString(1)!="[Rect]PopupRoot")continue
                val root=path.optString(2)
                if(root.isNotEmpty())roots.add(root.takeIf(technicalRoot::matches)?:"other")
                if(roots.size==4)break
            }
            out.put("settlementJournal",select(tx,"pid at clearGeneration","observed","phase")
                .put("popupRoots",org.json.JSONArray(roots.toList())))
        }
        if(reward!=null)out.put("settlement",select(reward,
            "moduleCost selectedBonus rewardBonus remainingBonus starlightCost observationConsumed packStarlightConsumed skillStarlightConsumed refreshStarlightConsumed","hard confirmable")
            .put("authorizedOpening",select(task?.optJSONObject("openingStarlightReceipt"),"extra"))
            .put("review",select(task?.optJSONObject("mirrorRewardTx"),"pid at reviewPanel reviewGeneration","observed","phase"))
            .put("expectedTextReadable",reward.optString("receiveExpectedText").isNotBlank())
            .put("directReceiveBound",reward.optInt("receive")!=0)
            .put("confirmation",org.json.JSONArray(rows.filter{it.optString("type")=="MainUI.TextOkUIPopup"}.take(4).map{
                val expected=reward.optString("receiveExpectedText")
                JSONObject().put("textMatches",expected.isNotBlank()&&it.optString("description")==expected)
                    .put("ownerMatches",it.optInt("confirmationOwner")!=0&&it.optInt("confirmationOwner")==reward.optInt("instance"))
                    .put("ownerReadable",it.optInt("confirmationOwner")!=0)
                    .put("descriptionReadable",it.optString("description").isNotBlank())
                    .put("receiveBound",it.optInt("receive")!=0)
            })))
        task?.optJSONObject("shopTransaction")?.optJSONObject("saleWindow")?.let {
            out.put("saleWindow",select(it,"first last generation gift price"))
        }
        task?.optJSONObject(CruiseShopServices.LAST_ENHANCEMENT_READBACK)?.let {
            out.put(CruiseShopServices.LAST_ENHANCEMENT_READBACK,select(it,
                "gift target beforeCost afterCost pid at requestGeneration observedGeneration","inventoryTarget slotTarget"))
        }
        task?.optJSONObject("shopTransaction")?.takeIf{it.optString("kind") in setOf("enhance","sell")}?.let { tx ->
            // Record only the pending gift's receipt, never the player's inventory,
            // UI captions, account data or a serialized input command.
            val enhancing=tx.optString("kind")=="enhance"
            val panel=rows.singleOrNull{it.optString("type")==if(enhancing)CruiseShopServices.UPGRADE else CruiseShopServices.SELL}
            val confirmation=rows.singleOrNull{it.optString("type")==if(enhancing)CruiseShopServices.UPGRADE_CONFIRM else CruiseShopServices.SELL_CONFIRM}
            val shop=rows.singleOrNull{it.optString("type")=="Dungeon.Shop.MirrorDungeonShopUIController"}
            val inventory=shop?.optJSONArray("inventory")
            val matching=(0 until minOf(inventory?.length()?:0,512)).mapNotNull{inventory?.optJSONObject(it)}
                .filter{tx.optInt("gift")>0&&it.optInt("gift")==tx.optInt("gift")}
            val slot=rows.singleOrNull{it.optString("type")==CruiseShopServices.UPGRADE_SLOT&&
                tx.optInt("gift")>0&&it.optInt("gift")==tx.optInt("gift")}
            val evidence=select(shop,"cost").put("panelPresent",panel!=null).put("confirmationPresent",confirmation!=null)
                .put("inventoryPresent",inventory!=null).put("inventoryComplete",inventory!=null&&inventory.length()<=512)
                .put("matchingInventoryRows",matching.size)
                .put("selectedGiftMatches",tx.optInt("gift")>0&&panel?.optInt("gift")==tx.optInt("gift"))
                .put("quote",select(confirmation,"instance gift upgrade target beforeCost afterCost confirm"))
                .put("slot",select(slot,"upgrade maximum"))
                .put("window",select(tx.optJSONObject(if(enhancing)"enhancementWindow" else "saleWindow"),"first last generation gift price upgrade target before after"))
            if(matching.size==1)evidence.put("owned",select(matching.single(),"upgrade"))
            out.put("shopPayment",evidence)
        }
        out.put("shopTransaction",select(task?.optJSONObject("shopTransaction"),"at generation gift price before from to currencySwitchAt fusionGoal targetTier target",
            "","kind phase"))
        task?.optJSONObject(CruiseFusionReceipt.DEPARTED)?.let { old ->
            out.put("departedFusion",select(old,"generation observedGeneration fromFloor floor reserved materials","shop"))
        }
        task?.optJSONObject("lastBough")?.let{ability->
            val id=ability.optInt("key")
            val count=ability.optInt("remaining",-1)
            val turn=ability.optInt("turn")
            val phase=ability.optString("stage")
            if(Bough.find(id)!=null&&turn in 1..99&&count in -1..99&&phase in setOf("open","pick","confirm","back",
                "unit","target","face","apply","decline","cancel","unavailable","transition","used","skipped",
                "closed","stale","different_menu","different_picker","no_ego","no_unit","no_equipment","other_order","no_control"))
                out.put("lastBough",JSONObject().put("key",id).put("turn",turn).put("remaining",count).put("stage",phase))
        }
        out.put("shopProgress",select(task?.optJSONObject("shopProgress"),"spent sold enhanced exchanged bought fused prepared rabbitFund blockedSaleGift fusionTarget fusionPool fusionScores fusionTiers fusionSlots fusionAllowed refresh keywordRefresh refreshRefund enhanceRefund","sellDone enhanceDone fusionDone fusionInPool searchDebitOnly"))
        if(frame!=null) {
            val models=SmartPlanner.rows(frame.optJSONArray("models"))
            models.singleOrNull{it.optString("type")=="ChoiceEvent.ChoiceEventController" && it.optBoolean("active")}?.let { event ->
                // No captions, scenario text, role labels or UI paths leave the device.
                val detail=select(event,"event mirrorPack selectedPeople",
                    "resultVisible judgementVisible judgementReady participantsVisible canSelectPersonality")
                    .put("coin",event.optString("eventType")=="COIN_EVENT")
                    .put("choices",models.count{it.optString("type")=="ActionChoiceButton"})
                    .put("confirms",models.count{it.optString("type")=="ChoiceEvent.ChoiceConfirmButton" && it.optBoolean("opened")})
                    .put("navigation",select(task?.optJSONObject("planNavigation"),"repeats generation"))
                val section=models.singleOrNull{it.optString("type")=="ChoiceEvent.ResultSectionUI"}
                if(section!=null)detail.put("result",select(section,"","blocked"))
                task?.optJSONObject("packEventChoiceTx")?.let{tx->
                    val phase=tx.optString("phase")
                    if(phase in setOf("select","selected","confirm","confirmed","retry"))detail.put("phase",phase)
                    detail.put("retries",tx.optInt("retries").coerceIn(0,2))
                }
                out.put("choiceEvent",detail)
            }
            if(task?.has("mirrorGuide")==true) {
                task.optJSONObject("guideChoice")?.let{out.put("guideChoice",select(it,"floor event pack index"))}
                task.optJSONObject("guideRoute")?.let{out.put("guideRoute",select(it,"floor theme choices encounter pressure","planned"))}
                task.optJSONObject("guideReward")?.let{choice->
                    val safe=select(choice,"floor index selected supplyIndex kinds gain azure indigo violet")
                    val type=choice.optString("kind")
                    if(CruiseTeamChoices.rewardRank(type,3)!=99)safe.put("kind",type)
                    out.put("guideReward",safe)
                }
                task.optJSONObject("floorRewardChoice")?.let{out.put("floorChoice",select(it,"floor gift tier enemyBuff enemyLevels"))}
                val shop=models.singleOrNull{it.optString("type")=="Dungeon.Shop.MirrorDungeonShopUIController"}
                val stock=shop?.optJSONArray("inventory")
                if(stock!=null&&stock.length() in 1..180) {
                    val list=org.json.JSONArray()
                    for(i in 0 until stock.length()) {
                        val row=stock.optJSONObject(i)?:continue
                        if(row.optInt("gift")>0)list.put(select(row,"gift tier upgrade","noCombine constraint hardship"))
                    }
                    out.put("guideStock",select(shop,"cost").put("items",list))
                }
            }
            task?.optJSONObject(CruisePackObservation.KEY)?.let { tx->
                val list=models.singleOrNull{it.optString("type")==CruisePackObservation.LIST&&it.optBoolean("change")}
                val review=models.singleOrNull{it.optString("type")==CruisePackObservation.REVIEW}
                val selected=list!=null&&CruisePackObservation.selected(list,tx.optInt("target"))
                val detail=select(tx,"floor target cost before openingBalance generation scrolls shownBefore shownAfter shownDebit quoteBudget quoteBalance",
                    "reopened reselected paid","phase quoteState")
                    .put("list",list!=null).put("review",review!=null).put("selected",selected)
                    .put("rowBound",list?.has("selectedInstance")==true).put("reviewButton",list?.has("review")==true)
                    .put("confirmButton",review?.has("confirm")==true)
                out.put("packObservation",detail)
            }
            val sale=models.filter{it.optString("type")==CruiseShopServices.SELL_SLOT}
            val enhance=models.singleOrNull{it.optString("type")==CruiseShopServices.UPGRADE_CONFIRM}
            if(sale.isNotEmpty()||enhance!=null)out.put("shopReadback",JSONObject()
                .put("saleReview",models.any{it.optString("type")==CruiseShopServices.SELL_CONFIRM})
                .put("saleSlots",sale.size).put("allowed",sale.count{it.optBoolean("allowed")})
                .put("priced",sale.count{it.has("price")}).put("selected",sale.count{it.optBoolean("selected")})
                .put("upgradeQuote",select(enhance,"gift target upgrade beforeCost afterCost")))
        }
        out.put("shopWatchdog",select(task?.optJSONObject(CruiseShopWatchdog.KEY),"since pausedAt idleMs"))
        task?.optJSONObject(CruiseShopOcclusion.KEY)?.let { guard ->
            val event=guard.optJSONObject("evidence")
            val evidence=select(event,"generation displayEpoch hitSamples","hittableKnown hittable")
            evidence.put("centreComponents",com.lody.virtual.client.automation.LimbusShopOcclusionEvidence
                .componentTypes(event?.optJSONArray("centreComponents")))
            evidence.put("centreAncestors",com.lody.virtual.client.automation.LimbusShopOcclusionEvidence
                .instanceIds(event?.optJSONArray("centreAncestors")))
            val categories=setOf("none","other","shop","popup","notice","network","skill_exchange",
                "shop_personality","gift_purchase","gift_fusion","gift_upgrade","gift_sell")
            val role=event?.optString("targetRole")
            if(role in setOf("none","other","shop_personality","shop_scroll","shop_upgrade_scroll","network_retry"))
                evidence.put("targetRole",role)
            val parts=setOf("none","other","close","cancel","back","confirm","blocker")
            for(prefix in listOf("target","hit","centre")) {
                val category=event?.optString(prefix+"Category")
                val part=event?.optString(prefix+"Part")
                if(category in categories)evidence.put(prefix+"Category",category)
                if(part in parts)evidence.put(prefix+"Part",part)
            }
            out.put("shopOcclusion",select(guard,"pid displayEpoch generation at attempts","skippedEntry")
                .put("evidence",evidence))
        }
        task?.optJSONObject("shopProgress")?.optJSONObject("skillScroll")?.let { scroll ->
            out.put("skillScroll",select(scroll,"attempts stalled at"))
        }
        if(task?.optJSONObject("shopTransaction")?.optString("kind")=="skillSearch") {
            rows.singleOrNull{it.optString("type")=="Dungeon.Shop.MirrorDungeonShopUIController"}?.let { shop ->
                out.put("skillBalance",select(shop,"cost refreshCount skillStarlightConsumed","itemsVisible")
                    .put("savedPools",shop.optJSONArray("savedSkills")?.length()?:0))
            }
        }
        rows.singleOrNull{it.optString("type")==CruiseShopServices.SKILL}?.let { panel ->
            out.put("skillExchange",select(panel,"selected cost","usesCost confirming purchased")
                .put("choiceCount",panel.optJSONArray("choices")?.length()?:0)
                .put("tiers",org.json.JSONArray((0 until minOf(12,panel.optJSONArray("choices")?.length()?:0)).map {index->
                    select(panel.optJSONArray("choices")?.optJSONObject(index),"index price from to searchCost searchStars","allowed")
                }))
                .put("poolSize",panel.optJSONArray("skillPool")?.length()?:0)
                .put("targetMatches",task?.optJSONObject("shopTransaction")?.optInt("personality",-1)==panel.optInt("personality",-2)))
        }
        val portraits=rows.filter{it.optString("type")=="MainUI.DungeonShopPersonalityChoiceButtonUI"}
        if(portraits.isNotEmpty())out.put("shopPersonalities",JSONObject().put("count",portraits.size)
            .put("identified",portraits.count{it.optInt("personality")>0})
            .put("blocked",portraits.count{it.optBoolean("blocked")})
            .put("controlMatches",portraits.count{p->(0 until minOf(controls?.length()?:0,512)).any{
                controls?.optJSONObject(it)?.optInt("id",0)==p.optInt("select",-1)}}))
        out.put("localization",select(rows.singleOrNull{it.optString("type")=="Cruise.Localization"},
            "_loginUIList _errorCodeMsgList _uiList _gachaTitle _gachaNotice","remoteReady"))
        val formations=frame?.optJSONArray("formations")
        out.put("formationCatalogue",formationCatalogue(formations).also { catalogue ->
            val sampled=frame?.optLong("formationsAt")?:0
            if(sampled>0)catalogue.put("sampleAgeMs",(System.currentTimeMillis()-sampled).coerceAtLeast(0))
        })
        out.put("dialogs",org.json.JSONArray(rows.filter{it.optString("type") in setOf("NetworkingUI","MainUI.TextOkUIPopup",
            "MainUI.MinimalTextOkUIPopup","MainUI.AlarmUIPopup","GlobalPopupUI","MainUI.BattleResult.PlayerLevelUpUIPopup","MainUI.BattlePassLevelExpPopup")}
            .take(8).map{select(it,"instance confirm cancel retry update","errorActive connecting reportActive autoQuit retryEnabled retryTimer quitVisible retryReachable updateReachable confirmReachable cancelReachable hasConfirmAction","type")}))
        if(rows.any{it.optString("type")=="NetworkingUI"&&it.optBoolean("errorActive")}) {
            val retry=org.json.JSONArray()
            for(i in 0 until minOf(controls?.length()?:0,512)) {
                val control=controls?.optJSONObject(i)?:continue
                if(control.optString("role")!="network_retry")continue
                if(retry.length()==4)break
                retry.put(select(control,"id hitSamples","enabled located centered navigationReachable hittable","role"))
            }
            out.put("networkRetryControls",retry)
        }
        rows.singleOrNull{it.optString("type")=="MainUI.FormationUIPanel"}?.let {
            out.put("liveFormation",select(it,"maximum activeMaximum selectedCount frontSelectedCount dataSelectedCount cachedSelectedCount waveCount rabbitHp rabbitSp","canStart battle mirrorFormation hasBoss ordinaryNode showDeck dailyBatonPass","dailyKind"))
        }
        val opening=(0 until minOf(models?.length()?:0,512)).mapNotNull{models?.optJSONObject(it)}
            .singleOrNull{it.optString("type")=="MainUI.SelectEgoGiftCategorySetUIPanel"}
        opening?.let { panel ->
            val gifts=panel.optJSONArray("gifts")
            val rows=(0 until minOf(gifts?.length()?:0,12)).mapNotNull{gifts?.optJSONObject(it)}
            out.put("opening",select(panel,"instance maximum displayMaximum selectedCount dismissDescription","observationEnabled")
                .put("selected",rows.count{it.optBoolean("selected")})
                .put("descriptions",rows.count{it.optBoolean("descriptionVisible")}))
        }
        CruiseGiftRegistryDiagnostics.capture(frame)?.let{out.put("rawGiftRegistry",it)}
        return out
    }

    // The rolling logs can turn over within one floor. Retain only transitions
    // and interrupted inputs in the task, not frame history or arbitrary strings.
    private const val MAX_SWITCHES=12
    private const val SWITCHES="displayHistory"
    private const val BACKGROUND_PAUSE="lastBackgroundPauseDisplay"
    private const val PAUSE_FRAME_NUMBERS="pid displayEpoch generation capturedElapsed receivedElapsed displayLastFrameElapsed displayFrames"
    private fun pauseFrame(raw:JSONObject,now:Long):JSONObject? {
        val out=JSONObject().put("at",now)
        for(key in PAUSE_FRAME_NUMBERS.split(' ')) {
            val value=raw.opt(key)
            if(value !is Int&&value !is Long)return null
            out.put(key,value)
        }
        return out
    }
    // Keep one observed background pause outside the rolling display history.
    // A later parked envelope can carry the same capture; it is not a live draw.
    private fun notePauseDisplay(task:JSONObject,raw:JSONObject?,now:Long,last:JSONObject?,status:String) {
        val prior=task.optJSONObject(BACKGROUND_PAUSE)
        if(status!="paused") {prior?.remove("awaitingPark");return}
        val from=last?.optString("status")
        if(from=="running"||from=="recovering") {
            prior?.remove("awaitingPark")
            if(raw==null||!CruiseFrame.current(raw,now)||raw.opt("privateDisplay")!=true||
                raw.opt("displayTransition")!=false||raw.optString("displayState")!="background"||
                !CruiseFrameLoss.rendering(raw,now)||last.optInt("pid")!=raw.optInt("pid")||
                last.optLong("displayEpoch")!=raw.optLong("displayEpoch")||
                raw.optLong("displayFrames")<=last.optLong("displayFrames")||
                raw.optLong("displayLastFrameElapsed")<=last.optLong("displayLastFrameElapsed"))return
            val pause=pauseFrame(raw,now)?:return
            task.put(BACKGROUND_PAUSE,JSONObject().put("pause",pause).put("awaitingPark",true))
        } else if(from=="paused"&&prior?.opt("awaitingPark")==true) {
            val pause=prior.optJSONObject("pause")?:return
            val at=pause.optLong("at")
            if(now-at !in 1..5_000L) {if(now!=at)prior.remove("awaitingPark");return}
            if(raw==null||raw.optString("status")!="game_not_foreground"||raw.optString("displayState")!="parked"||
                raw.opt("privateDisplay")!=false||raw.opt("displayTransition")!=false||raw.optInt("pid")!=pause.optInt("pid")||
                raw.optLong("displayEpoch")<=pause.optLong("displayEpoch")||raw.optLong("generation")<pause.optLong("generation")||
                raw.optLong("receivedElapsed")<=at||raw.optLong("receivedElapsed")>now)return
            val parked=pauseFrame(raw,now)?:return
            prior.put("parked",parked).remove("awaitingPark")
        }
    }
    private fun exportPauseDisplay(task:JSONObject?):JSONObject? {
        val evidence=task?.optJSONObject(BACKGROUND_PAUSE)?:return null
        val pause=evidence.optJSONObject("pause")?:return null
        return JSONObject().put("pause",select(pause,"at $PAUSE_FRAME_NUMBERS")).apply {
            evidence.optJSONObject("parked")?.let{put("parked",select(it,"at $PAUSE_FRAME_NUMBERS"))}
        }
    }
    internal fun noteTransition(task:JSONObject,raw:JSONObject?,now:Long) {
        runCatching{CruiseDecisionTrail.note(task,raw,now)}
        val status=task.optString("status")
        val history=task.optJSONArray(SWITCHES)
        val last=history?.optJSONObject(history.length()-1)
        notePauseDisplay(task,raw,now,last,status)
        val display=raw?.optLong("displayEpoch")?:0L
        val pid=raw?.optInt("pid")?:0
        val receipt=task.optJSONObject("lastInput")
        val at=receipt?.optLong("at")?:0L
        val cancelled=at>0L&&at>(last?.optLong("inputAt")?:0L)&&receipt!=null&&
            receipt.optString("reason") in setOf("touch_cancelled","game_frames_stalled","display_changed")
        if(!cancelled&&last?.optString("status")==status&&
            (raw==null||last.optLong("displayEpoch")==display&&last.optInt("pid")==pid&&
                last.optBoolean("privateDisplay")==raw.optBoolean("privateDisplay")&&
                last.optBoolean("focused")==raw.optBoolean("focused")&&
                last.optBoolean("displayTransition")==raw.optBoolean("displayTransition")))return
        if(status!="running"&&status!="recovering"&&(last==null||last.optString("status")==status)&&!cancelled)return
        val tx=task.optJSONObject("themeRefreshTx")
        val row=select(raw,"pid displayEpoch generation capturedElapsed displayLastFrameElapsed displayFrames",
            "privateDisplay focused displayTransition touchActive")
            .put("at",now).put("inputAt",at).put("status",status)
            .put("floorIndex",task.optInt("mirrorFloor",-1)).put("themeRefresh",tx!=null)
            .put("interruptedRefresh",tx?.has("interruptedAt")==true)
            .put("pending",task.has("pending")).put("egoPending",task.has("egoIntent"))
            .put("receipt",select(receipt,"pid generation","attempted delivered","purpose reason"))
        val kept=history?:org.json.JSONArray().also{task.put(SWITCHES,it)}
        if(kept.length()>=MAX_SWITCHES)kept.remove(0)
        kept.put(row)
    }

    private fun exportSwitches(task:JSONObject?):org.json.JSONArray {
        val out=org.json.JSONArray()
        val rows=task?.optJSONArray(SWITCHES)?:return out
        for(i in maxOf(0,rows.length()-MAX_SWITCHES) until rows.length()){
            val item=rows.optJSONObject(i)?:continue
            out.put(select(item,"pid displayEpoch generation capturedElapsed displayLastFrameElapsed displayFrames at inputAt floorIndex",
                "privateDisplay focused displayTransition touchActive themeRefresh interruptedRefresh pending egoPending","status")
                .put("receipt",select(item.optJSONObject("receipt"),"pid generation","attempted delivered","purpose reason")))
        }
        return out
    }

    fun collect(root:File,now:Long,installedAt:Long=0L):String {
        fun read(name:String):JSONObject?=runCatching {
            val file=File(root,name)
            if(!Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS))return@runCatching null
            file.inputStream().use { stream ->
                val bytes=ByteArray(512*1024+1);var size=0
                while(size<bytes.size) {
                    val count=stream.read(bytes,size,bytes.size-size)
                    if(count<0)break
                    if(count==0)return@use null
                    size+=count
                }
                if(size>512*1024)null else JSONObject(String(bytes,0,size,Charsets.UTF_8))
            }
        }.getOrNull()
        val frame=read("snapshot.json")
        val observer=read("observer.json")
        val task=read("cruise.json")
        return snapshot(task,frame,read("window.json"),read("input-result.json"),now)
            .put(SWITCHES,exportSwitches(task))
            .apply {
                val current=CruiseDecisionTrail.export(task?.optJSONArray(CruiseDecisionTrail.KEY))
                if(current.length()>0)put("decisions",current)
                val previous=CruiseDecisionTrail.export(read(CruiseDecisionTrail.FILE)?.optJSONArray(CruiseDecisionTrail.KEY))
                if(previous.length()>0 && previous.toString()!=current.toString())put("lastPausedDecisions",previous)
            }
            .put("backgroundFrameEvidence",CruiseBackgroundEvidence.classify(
                frame,File(root,"snapshot.json").lastModified(),installedAt,now).name.lowercase(java.util.Locale.ROOT))
            .apply { CruiseGiftRegistryDiagnostics.export(frame,read(CruiseGiftRegistryDiagnostics.CACHE_FILE),observer,now)?.let{put("rawGiftRegistry",it)} }
            .put("gate",select(read("enabled.json"),"","enabled"))
            .put("observer",select(observer,"pid at","nativeEnabled gatePresent gateEnabled gamePackage","event activity"))
            .put("processBinding",select(read("process-binding.json"),"pid hostPid at boundAt importance","","state errorClass"))
            .toString(2)
    }

    // Never persist a throwable message: JSON errors can include the entire input.
    internal fun fault(stage:String,failure:Throwable,retrying:Boolean):JSONObject {
        val where=failure.stackTrace.firstOrNull {
            it.className.startsWith("com.example.limbuszhcn.automation.")||
                it.className.startsWith("com.lody.virtual.client.automation.")
        }
        val cause=when(failure) {
            is org.json.JSONException->"json"
            is java.io.IOException->"io"
            is IllegalArgumentException->"argument"
            is IllegalStateException->"state"
            is NullPointerException->"null"
            is IndexOutOfBoundsException->"index"
            is LinkageError->"api"
            else->"other"
        }
        return JSONObject().put("stage",stage.takeIf{it in setOf("task","frame","decision","input","persist")} ?: "unknown")
            .put("kind",cause).put("retrying",retrying).put("line",where?.lineNumber?:-1)
            .put("source",where?.className?.substringAfterLast('.')?.takeIf(identifier::matches))
            .put("method",where?.methodName?.takeIf(identifier::matches))
    }
    fun recordFault(stage:String,failure:Throwable,retrying:Boolean) {
        runCatching { PersistentDiagnosticLog.info("BybusCruiseFault",fault(stage,failure,retrying).toString()) }
    }

    @Synchronized fun record(task:JSONObject,frame:JSONObject?,window:JSONObject?,now:Long,binding:JSONObject?=null) {
        val event=listOf(task.optString("status"),task.optInt("planStep"),task.optInt("mirrorFloor"),
            frame?.optInt("pid"),frame?.optString("status"),frame?.optBoolean("truncated"),
            frame?.optJSONObject("battle")?.optBoolean("active"),frame?.optJSONObject("battle")?.optInt("barRead"),
            task.optJSONObject("smartHand")?.has("waitingSince"),
            task.optJSONObject("lastInput")?.optLong("at"),binding?.optString("state"),binding?.optInt("pid"),
            binding?.optInt("importance"),frame?.optString("displayState"),frame?.optJSONObject("battle")?.optBoolean("outroTouch"),frame?.optBoolean("audioMuteRequested"),
            frame?.optBoolean("audioMuteKnown"),frame?.optBoolean("audioMuted"),
            frame?.optBoolean("masterMuteKnown"),frame?.optBoolean("masterMuted"),frame?.optBoolean("masterSilent")).joinToString(":")
        if(now-lastAt<1500 || event==lastEvent && now-lastAt<30_000)return
        lastEvent=event;lastAt=now
        val evidence=snapshot(task,frame,window,null,now)
            .put("processBinding",select(binding,"pid hostPid at boundAt importance","","state errorClass"))
        PersistentDiagnosticLog.info("BybusCruise",evidence.toString())
    }
}
