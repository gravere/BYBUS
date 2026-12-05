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

    fun snapshot(task:JSONObject?,frame:JSONObject?,window:JSONObject?,receipt:JSONObject?,now:Long):JSONObject {
        val out=JSONObject().put("schema",2).put("collectedElapsed",now)
            .put("task",select(task,"startedAt updatedAt planStep completedInStep mirrorFloor mirrorFloors turns",
                "takeoverRequested","status"))
        val capture=select(frame,"pid generation receivedElapsed capturedMs width height totalControls visited queryMs walkBudgetMs walkMs hitTestMs captureMs controlsMs inventoryMs formationsMs modelsMs objectQueries objectQueryHits displayEpoch displayFrames displayLastFrameElapsed",
            "truncated focused privateDisplay displayTransition touchActive","status truncatedReason displayState ioError")
        capture.put("present",frame!=null)
        if(frame?.has("receivedElapsed")==true)capture.put("ageMs",now-frame.optLong("receivedElapsed"))
        capture.put("usable",CruiseFrame.current(frame,now))
        frame?.optJSONObject("battle")?.let { capture.put("battle",select(it,"slotCount controllerId","supported active selectedAll endEnabled")) }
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
        out.put("input",select(receipt,"pid at generation frames","attempted delivered","reason"))
        out.put("lastInput",select(task?.optJSONObject("lastInput"),"pid at generation",
            "attempted delivered","purpose reason"))
        out.put("observation",select(task?.optJSONObject("observationCheck"),
            "selectedCount wantedCount maximum cost remaining quotedBalance inventoryBalance availableBalance tableCost",
            "fresh canObserve starlightReadable costReadable remainingReadable"))
        out.put("observationTransaction",select(task?.optJSONObject("observationTx"),"pid at cost before ledgerBefore","acquired","phase"))
        out.put("formation",select(task?.optJSONObject("formationCheck"),"maximum activeMaximum selected dataSelected displaySelected","","dailyKind"))
        out.put("teamTransfer",select(task?.optJSONObject("teamTransferCheck"),"slot nameParts","namesReadable originalCodeMatches requestedCodeMatches"))
        out.put("openingDecision",select(task?.optJSONObject("openingCheck"),"maximum modelMaximum selected wanted","","action"))
        out.put("network",select(task?.optJSONObject("popupNetwork"),"attempts failures since sentAt deliveredAt","halted leftError","phase"))
        out.put("recovery",select(task,"recoverySteps resumeStartedAt popupAckAttempts","takeoverRequested","status"))
        val models=frame?.optJSONArray("models")
        val rows=(0 until minOf(models?.length()?:0,512)).mapNotNull{models?.optJSONObject(it)}
        out.put("dungeonStarlight",select(rows.singleOrNull{it.optString("type")=="Cruise.MirrorSave"},
            "totalStarlight ownedStarlight reservedStarlight observationConsumed","running"))
        out.put("shopTransaction",select(task?.optJSONObject("shopTransaction"),"at generation price before from to currencySwitchAt",
            "","kind phase"))
        rows.singleOrNull{it.optString("type")==CruiseShopServices.SKILL}?.let { panel ->
            out.put("skillExchange",select(panel,"selected cost","usesCost confirming purchased")
                .put("choiceCount",panel.optJSONArray("choices")?.length()?:0)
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
        out.put("formationCatalogue",JSONObject().put("present",formations!=null).put("count",formations?.length()?:0)
            .put("namesReady",(0 until (formations?.length()?:0)).count{formations?.optJSONObject(it)?.optBoolean("namesReady")==true}))
        out.put("dialogs",org.json.JSONArray(rows.filter{it.optString("type") in setOf("NetworkingUI","MainUI.TextOkUIPopup",
            "MainUI.MinimalTextOkUIPopup","MainUI.AlarmUIPopup","GlobalPopupUI","MainUI.BattleResult.PlayerLevelUpUIPopup","MainUI.BattlePassLevelExpPopup")}
            .take(8).map{select(it,"instance confirm cancel retry update","errorActive connecting reportActive autoQuit retryEnabled retryReachable updateReachable confirmReachable cancelReachable hasConfirmAction","type")}))
        rows.singleOrNull{it.optString("type")=="MainUI.FormationUIPanel"}?.let {
            out.put("liveFormation",select(it,"maximum activeMaximum selectedCount dataSelectedCount cachedSelectedCount","canStart battle mirrorFormation","dailyKind"))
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
        return snapshot(read("cruise.json"),read("snapshot.json"),read("window.json"),read("input-result.json"),now)
            .put("gate",select(read("enabled.json"),"","enabled"))
            .put("observer",select(read("observer.json"),"pid at","nativeEnabled gatePresent gateEnabled gamePackage","event activity"))
            .put("processBinding",select(read("process-binding.json"),"pid hostPid at boundAt importance","","state errorClass"))
            .toString(2)
    }

    @Synchronized fun record(task:JSONObject,frame:JSONObject?,window:JSONObject?,now:Long) {
        val event=listOf(task.optString("status"),task.optInt("planStep"),task.optInt("mirrorFloor"),
            frame?.optInt("pid"),frame?.optString("status"),frame?.optBoolean("truncated"),
            task.optJSONObject("lastInput")?.optLong("at")).joinToString(":")
        if(now-lastAt<1500 || event==lastEvent && now-lastAt<30_000)return
        lastEvent=event;lastAt=now
        PersistentDiagnosticLog.info("BybusCruise",snapshot(task,frame,window,null,now).toString())
    }
}
