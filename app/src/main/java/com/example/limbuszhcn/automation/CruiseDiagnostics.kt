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

    private fun formationCatalogue(rows:org.json.JSONArray?):JSONObject {
        val count=rows?.length()?:0
        val out=JSONObject().put("present",rows!=null).put("count",count)
            .put("namesReady",(0 until minOf(count,40)).count{rows?.optJSONObject(it)?.optBoolean("namesReady")==true})
        if(count !in 1..40)return out
        var malformed=0;var invalidSlot=0;var emptySlot=0;var missingCode=0
        var unrecognizedCode=0;var inactiveRoster=0;var eligible=0;var duplicateEligible=0
        var confirmed=0;var filled=0;var conflicts=0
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
            if(row.optBoolean("empty")&&!row.optBoolean("current")){emptySlot++;continue}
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
            .put("inactiveRosters",inactiveRoster).put("eligible",eligible).put("duplicateEligible",duplicateEligible)
    }

    fun snapshot(task:JSONObject?,frame:JSONObject?,window:JSONObject?,receipt:JSONObject?,now:Long):JSONObject {
        val out=JSONObject().put("schema",2).put("collectedElapsed",now)
            .put("task",select(task,"startedAt updatedAt planStep completedInStep mirrorFloor mirrorFloors turns",
                "takeoverRequested","status"))
        val capture=select(frame,"pid generation receivedElapsed capturedElapsed capturedMs width height totalControls visited queryMs walkBudgetMs walkMs hitTestMs captureMs handMs helmFlags controlsMs inventoryMs formationsMs modelsMs objectQueries objectQueryHits displayEpoch displayFrames displayLastFrameElapsed backgroundFrameLimit backgroundCpuPercent",
            "truncated focused privateDisplay displayTransition touchActive battleRosterDeferred audioMuteAvailable audioMuteRequested audioMuteKnown audioMuted unityAudioKnown unityAudioMuted","status truncatedReason displayState ioError")
        capture.put("present",frame!=null)
        if(frame?.has("receivedElapsed")==true)capture.put("ageMs",now-frame.optLong("receivedElapsed"))
        capture.put("usable",CruiseFrame.current(frame,now))
        frame?.optJSONObject("battle")?.let { battle ->
            val summary=select(battle,"slotCount controllerId controllerCount liveControllers barRead round outro guardFloorIndex enemyCoreHp enemyCoreMax listedSlots unusableSlots inactiveSlots staggeredSlots",
                "supported active selectedAll endEnabled turnKnown tactics defenseComplete guardDrawing focused outroPlaying outroTouch")
            if(battle.optBoolean("tactics")) {
                val slots=SmartPlanner.rows(battle.optJSONArray("defenseSlots"))
                summary.put("readSlots",slots.size)
                    .put("uniqueSlots",slots.map{it.optInt("action")}.filter{it!=0}.distinct().size)
                    .put("equipped",slots.count{it.optBoolean("equipped")})
                    .put("guarded",slots.count{it.optBoolean("selectedDefense")})
                    .put("aimingGuard",FocusedGuard.missing(slots)!=null)
                    .put("enemySlots",battle.optJSONArray("defenseTargets")?.length()?:0)
                    .put("stageKnown",battle.optString("stageType").isNotBlank())
                    .put("giftsKnown",battle.optJSONArray("guardGifts")!=null)
            }
            capture.put("battle",summary)
        }
        task?.optJSONObject("smartHand")?.let { hand ->
            out.put("helm", select(hand,"at preparing verified skipped confirmed linkAt linkRetries orders orderWait","logged partial repaired boardReady usedAlternate")
                .put("planned",hand.optJSONArray("moves")?.length()?:0)
                .put("orderedAttempts",SmartPlanner.rows(hand.optJSONArray("links")).sumOf{it.optInt("sends").coerceIn(0,2)})
                .put("pairedTarget",task.optJSONObject("smartInput")?.optInt("slotEnd")?.let{it!=0}==true))
        }
        task?.optJSONObject(ThrillTempo.KEY)?.let {
            out.put("thrill",select(it,"round since through","lure"))
        }
        task?.optJSONObject("rabbitLineup")?.let {
            out.put("rabbitLineup",select(it,"stage verified generation","ordinary elite"))
        }
        task?.optJSONObject("themeDecision")?.let {
            val summary=select(it,"floor selected remaining used")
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
        var enabled=0;var located=0;var centered=0
        for(i in 0 until minOf(controls?.length()?:0,512)) {
            val c=controls?.optJSONObject(i)?:continue
            if(c.optBoolean("enabled"))enabled++
            if(c.optBoolean("located"))located++
            if(c.optBoolean("centered"))centered++
        }
        capture.put("enabledControls",enabled).put("locatedControls",located).put("centeredControls",centered)
        out.put("capture",capture)
        out.put("window",select(window,"pid observedElapsed","foreground focused"))
        out.put("input",select(receipt,"pid at generation frames touchMillis gameFrames","attempted delivered","reason"))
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
            val response = select(check, "pid generation samples observedMs maxGapMs round", "start")
            if (check.optString("limit") in setOf("stalled", "unchanged")) response.put("limit", check.getString("limit"))
            out.put("battleResponse", response)
        }
        task?.optJSONObject("battleStartEvidence")?.let {
            out.put("battleStartEvidence",select(it,"pid generation","","result"))
        }
        out.put("observation",select(task?.optJSONObject("observationCheck"),
            "selectedCount wantedCount maximum cost remaining quotedBalance inventoryBalance availableBalance tableCost",
            "fresh canObserve starlightReadable costReadable remainingReadable"))
        out.put("observationTransaction",select(task?.optJSONObject("observationTx"),"pid at cost before ledgerBefore","acquired","phase"))
        out.put("entryCheck",select(task?.optJSONObject("expectedBattleEntry"),
            "at retryAt retries freeStage generation seenGeneration seenAt","delivered recheck",""))
        task?.optJSONObject("smartHand")?.let { hand ->
            val current=hand.optJSONArray("moves")?.optJSONObject(hand.optInt("at",-1))
            out.put("aimCheck",select(current,"retargets","rearmed guard"))
            out.put("handCheck",select(hand,"at preparing generation linkAt linkRetries waitingSince",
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
        out.put("teamTransfer",select(task?.optJSONObject("teamTransferCheck"),"slot nameParts","namesReadable originalCodeMatches requestedCodeMatches"))
        out.put("openingDecision",select(task?.optJSONObject("openingCheck"),"maximum modelMaximum selected wanted","","action"))
        task?.optJSONObject("startBuffObservation")?.let {
            out.put("openingGrace",select(it,"points spent quotePoints quoteSpent starlightCost quoteStarlightCost configuredCount selectedCount configuredCost expectedExtra",
                "charged purchasable spendInventory","decision"))
        }
        out.put("network",select(task?.optJSONObject("popupNetwork"),"attempts failures since sentAt deliveredAt","halted leftError","phase"))
        out.put("recovery",select(task,"recoverySteps resumeStartedAt popupAckAttempts","takeoverRequested","status"))
        val models=frame?.optJSONArray("models")
        val rows=(0 until minOf(models?.length()?:0,512)).mapNotNull{models?.optJSONObject(it)}
        CruiseMailDiagnostics.capture(task,rows,controls)?.let{out.put("mailbox",it)}
        out.put("dungeonStarlight",select(rows.singleOrNull{it.optString("type")=="Cruise.MirrorSave"},
            "totalStarlight ownedStarlight reservedStarlight observationConsumed","running"))
        val reward=rows.singleOrNull{it.optString("type")=="MainUI.MirrorDungeonRewardPopup_Season4"}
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
        out.put("shopTransaction",select(task?.optJSONObject("shopTransaction"),"at generation gift price before from to currencySwitchAt fusionGoal targetTier target",
            "","kind phase"))
        out.put("shopProgress",select(task?.optJSONObject("shopProgress"),"spent sold enhanced exchanged bought fused prepared rabbitFund blockedSaleGift fusionTarget fusionPool fusionScores fusionTiers fusionSlots fusionAllowed","sellDone enhanceDone fusionDone fusionInPool searchDebitOnly"))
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
    internal fun noteTransition(task:JSONObject,raw:JSONObject?,now:Long) {
        val status=task.optString("status")
        val history=task.optJSONArray(SWITCHES)
        val last=history?.optJSONObject(history.length()-1)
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

    fun collect(root:File,now:Long):String {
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
            .apply { CruiseGiftRegistryDiagnostics.export(frame,read(CruiseGiftRegistryDiagnostics.CACHE_FILE),observer,now)?.let{put("rawGiftRegistry",it)} }
            .put("gate",select(read("enabled.json"),"","enabled"))
            .put("observer",select(observer,"pid at","nativeEnabled gatePresent gateEnabled gamePackage","event activity"))
            .put("processBinding",select(read("process-binding.json"),"pid hostPid at boundAt importance","","state errorClass"))
            .toString(2)
    }

    @Synchronized fun record(task:JSONObject,frame:JSONObject?,window:JSONObject?,now:Long,binding:JSONObject?=null) {
        val event=listOf(task.optString("status"),task.optInt("planStep"),task.optInt("mirrorFloor"),
            frame?.optInt("pid"),frame?.optString("status"),frame?.optBoolean("truncated"),
            frame?.optJSONObject("battle")?.optBoolean("active"),frame?.optJSONObject("battle")?.optInt("barRead"),
            task.optJSONObject("smartHand")?.has("waitingSince"),
            task.optJSONObject("lastInput")?.optLong("at"),binding?.optString("state"),binding?.optInt("pid"),
            binding?.optInt("importance"),frame?.optString("displayState"),frame?.optJSONObject("battle")?.optBoolean("outroTouch"),frame?.optBoolean("audioMuteRequested"),
            frame?.optBoolean("audioMuteKnown"),frame?.optBoolean("audioMuted")).joinToString(":")
        if(now-lastAt<1500 || event==lastEvent && now-lastAt<30_000)return
        lastEvent=event;lastAt=now
        val evidence=snapshot(task,frame,window,null,now)
            .put("processBinding",select(binding,"pid hostPid at boundAt importance","","state errorClass"))
        PersistentDiagnosticLog.info("BybusCruise",evidence.toString())
    }
}
