package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusMirrorSavedBattleEntry
import com.lody.virtual.client.automation.LimbusParkedMirrorDirectory as Guard
import com.lody.virtual.client.automation.LimbusConsentedMirrorTrial as TrialGuard
import org.json.JSONArray
import org.json.JSONObject

/** A separate, one-opening-turn, zero-charge acceptance lane for a save the
 * user selected when legacy data could not prove its old identity. Never run
 * the general job or popup dispatcher on it. */
internal object CruiseConsentedMirrorTrial {
    const val KEY="consentedTrial"
    private const val MAP="Dungeon.Mirror.MirrorDungeonUIManager"
    private const val NODE="Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI"
    private const val FORM="MainUI.FormationUIPanel"
    private const val PERSON="MainUI.FormationPersonalityUI"
    private const val STAGE="[Script]UIFrontCanvas/[UIPanel]StageInfoUI/"

    private fun trial(s:JSONObject)=s.optJSONObject(CruiseMirrorMapRecovery.SCOPE)?.optJSONObject(KEY)
    fun owns(s:JSONObject)=trial(s)!=null

    fun prepare(m:JSONObject,at:Long):JSONObject=JSONObject().apply {
        for(k in listOf("nonce","pid","display","private","width","height","manual","modules","stars","session","slot","slotCode","cost","dungeon","run"))
            put(k,m.get(k))
        put("deadline",at+120_000L).put("phase","map").put("afterAt",at)
    }

    private fun stop(s:JSONObject,t:JSONObject,label:String):CruiseBattle.Action? {
        if(t.optString("phase")!="closed")t.put("stoppedAtPhase",t.optString("phase"))
        t.put("phase","closed").put("outcome",label)
        return CruisePlanRunner.stop(s,label)
    }
    private fun wait(s:JSONObject,label:String):CruiseBattle.Action? {
        s.put("label",label);return null
    }
    private fun captured(f:CruiseFrame)=f.raw.optLong("capturedElapsed")
    private fun nextNode(f:CruiseFrame):Pair<JSONObject,CruiseControl>? {
        val n=TrialGuard.ordinaryNode(f.raw)?:return null
        val c=CruisePlanRunner.button(f,n,"enter")?.takeIf{it.path.startsWith("Map Canvas/MirrorDungeonFloorUI_ScrollRect/")&&
            it.path.contains("/MirrorDungeonNodeUI")&&CruiseNavigation.rejoinControl(f,it)}?:return null
        return n to c
    }

    private fun freeFormation(s:JSONObject,f:CruiseFrame):JSONObject? =
        f.models(FORM).singleOrNull()?.takeIf{it.opt("battle")==true&&it.opt("mirrorFormation")==true&&
            it.opt("ordinaryNode")==true&&it.opt("showDeck")==false&&!it.has("dailyKind")&&it.optInt("stage")>0&&
            it.opt("cost") is Number&&it.optDouble("cost")==0.0&&CruiseTeamApply.matches(s,f)}

    private fun stage(t:JSONObject,f:CruiseFrame):CruiseControl? {
        if(t.optString("nodeReceipt").isEmpty()||f.models(FORM).isNotEmpty()||f.models(MAP).size!=1||
            f.raw.optJSONObject("battle")?.opt("active")!=false)return null
        val chosen=f.models(NODE).singleOrNull{it.optInt("node",-1)==t.optInt("node",-2)&&
            it.optInt("nodeFloor",-1)==t.optInt("nodeFloor",-2)&&it.opt("shown")==true&&it.optString("encounterName")=="BATTLE"}
            ?:return null
        if(chosen.optInt("enter")==0)return null
        return f.controls.singleOrNull{it.path.startsWith(STAGE)&&it.path.endsWith("/[Button]EnterButton")&&
            CruiseNavigation.rejoinControl(f,it)}
    }

    /** Do not change the deck or even its locked deployment in this short trial. */
    private fun frozenLineup(s:JSONObject,f:CruiseFrame,m:JSONObject):List<Int>? {
        val team=s.optJSONObject("teamSnapshot")?:return null
        val loaded=CruiseTeamChanges.known(team.optString("team_code"))?:return null
        val all=f.models(PERSON).filter{it.opt("hasData")==true}
        val selected=all.filter{it.opt("selected")==true}.sortedBy{it.optInt("order")}
        if(all.size!=12||all.any{it.opt("selected") !is Boolean||it.opt("blocked") !is Boolean}||
            all.map{it.optInt("identity")}.toSet().size!=12||selected.isEmpty()||m.opt("canStart")!=true||
            selected.any{it.opt("blocked")!=false}||selected.map{it.optInt("order")}!=(1..selected.size).toList()||
            CruiseFormation.verifiedCount(m,all)!=selected.size)return null
        val ids=selected.map{it.optInt("identity")}
        val available=all.filter{it.opt("blocked")==false}.map{it.optInt("identity")}.toSet()
        val cap=m.optInt("maximum",-1).takeIf{it in 1..12}?:return null
        val expected=loaded.deployment.map{it.identity}.filter{it in available}.take(cap)
        return ids.takeIf{it==expected}
    }

    private fun conflictingSurface(s:JSONObject,f:CruiseFrame,passiveWait:Boolean=false):Boolean =
        (!passiveWait&&CruisePopups.present(f))||CruiseShop.present(f)||
        CruiseMirrorScenes.eventPresent(f)||CruiseMirrorRewards.present(s,f)||CruiseMirrorSummary.present(f)||
        CruiseMirrorScenes.rewardPresent(f)||CruiseMirrorScenes.floorRewardPresent(f)||
        listOf("planTransaction","existingMirrorTx","mirrorRewardTx","mirrorEarlyExit","supplyTransaction","dailySkipTx",
            "shopTransaction","observationTx","startBuffConfirm","themeRefreshTx",CruisePackObservation.KEY).any(s::has)||
        listOf(Guard.DIRECTORY,"MainUI.BattleResultUIPanel","MainUI.MirrorDungeonRewardPopup_Season4","MainUI.ChargeEnkephalinByLunacyPanel",
            "MainUI.PurchaseEnkephalinModulePanel","MainUI.SelectEgoGiftCategorySetUIPanel",
            "MirrorDungeonStartBuffCardUIPanel","MirrorDungeonExitPopup","MirrorDungeonProgressPopup",
            CruiseObservation.PANEL,PossibilityGifts.PANEL).any{f.models(it).isNotEmpty()}||
        f.controls.any{CruiseEntranceSafety.protectedNavigationPath(it.path)||it.path.contains("OptionPopUp")}

    private fun live(s:JSONObject,f:CruiseFrame,t:JSONObject,now:Long):Boolean {
        if(CruiseMirrorMapRecovery.manualCutoff(s,f)==null)return false
        val full=Guard.sameIdentity(f.raw,t)
        if(!full&&!TrialGuard.deferredBattle(f.raw,t,now))return false
        val save=f.models(Guard.SAVE).singleOrNull()?:return false
        if(Guard.run(save)!=t.optString("run")||save.optInt("dungeon")!=t.optInt("dungeon")||
            save.opt("cost") !is Number||save.optLong("cost",-1)!=t.optLong("cost",-2))return false
        if(full&&t.optString("entryReceipt").isNotBlank()&&t.optString("phase") in setOf("battle","advancement")) {
            f.raw.optJSONObject("battle")?.takeIf{it.opt("active")==true&&it.optInt("controllerId")!=0}?.let {
                if(captured(f)>t.optLong("afterAt"))t.put("battleIdentityAt",captured(f)).put("identityController",it.optInt("controllerId"))
            }
        }
        return true
    }

    private fun contradictory(f:CruiseFrame,t:JSONObject):Boolean {
        val r=f.raw
        val i=r.optJSONObject("inventory")?.takeIf{it.opt("ready")==true}
        val touch=r.optJSONObject("lastUserInput")?.optLong("at",-1)
        val b=r.optJSONObject("battle")
        if(f.pid!=t.optInt("pid")||f.width!=t.optInt("width")||f.height!=t.optInt("height")||
            r.optLong("displayEpoch",-1)!=t.optLong("display",-2)||r.opt("privateDisplay")!=t.opt("private")||
            touch?.let{it!=t.optLong("manual")}==true||
            i?.let{it.optString("session").let{session->session.isNotBlank()&&session!=t.optString("session")}||
                it.has("modules")&&it.optLong("modules",-1)!=t.optLong("modules")||
                it.has("starlight")&&it.optLong("starlight",-1)!=t.optLong("stars")}==true||
            f.models("Cruise.UserResources").singleOrNull()?.let{it.has("modules")&&it.optLong("modules",-1)!=t.optLong("modules")}==true||
            b?.let{it.opt("active")==true&&t.optInt("controller")!=0&&it.optInt("controllerId")!=t.optInt("controller")}==true)
            return true
        val roster=r.optJSONArray("formations")
        val active=(0 until (roster?.length()?:0)).mapNotNull{roster?.optJSONObject(it)}.filter{it.opt("current")==true}
        return active.size>1||active.singleOrNull()?.let{
            it.optInt("id",-1)!=t.optInt("slot",-2)||it.optString("code").let{code->code.isNotBlank()&&code!=t.optString("slotCode")}
        }==true||f.models(Guard.SAVE).singleOrNull()?.let{
            it.opt("running")==true&&(it.optInt("dungeon")!=t.optInt("dungeon")||Guard.run(it)!=t.optString("run")||
                it.has("cost")&&it.optLong("cost",-1)!=t.optLong("cost"))
        }==true
    }

    private fun loseReadback(t:JSONObject) {
        for(k in listOf("battleIdentityAt","identityController","progress","battleSample","stageSample","stageStableAt","stageStableGen"))t.remove(k)
    }

    fun continuity(s:JSONObject,f:CruiseFrame?,now:Long) {
        val t=trial(s)?:return
        if(s.optString("status")!="running")return
        if(now>=t.optLong("deadline")||f?.let{contradictory(it,t)}==true) {
            loseReadback(t);stop(s,t,"探索状态已变化")
        } else if(f==null)loseReadback(t)
        else if(t.optString("phase")=="stage"&&stage(t,f)==null)t.remove("stageSample")
    }
    private fun clearedEvidence(t:JSONObject,f:CruiseFrame,b:JSONObject,now:Long):Boolean {
        val sent=t.optJSONObject("start")?:return false
        val received=sent.optLong("deliveredAt")
        if(received<=0||captured(f)<=received||now-captured(f) !in 0..2000||
            f.generation<=sent.optLong("generation")||b.opt("active")!=true||b.opt("turnKnown")!=true||
            b.optInt("controllerId")!=sent.optInt("controller")||b.optInt("round")<=sent.optInt("round")||
            f.raw.opt("touchActive")!=false||f.raw.opt("displayTransition")!=false)return false
        val first=t.optJSONObject("progress")
        if(first==null||first.optInt("round")!=b.optInt("round")||
            captured(f)-first.optLong("at") !in 0..2000) {
            t.put("progress",JSONObject().put("round",b.getInt("round")).put("at",captured(f)).put("generation",f.generation))
            return false
        }
        return f.generation>first.optLong("generation")&&captured(f)-first.optLong("at")>=350
    }

    fun next(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        val t=trial(s)?:return null
        if(s.optString("status")!="running")return null
        if(t.optString("phase")=="closed"||now>=t.optLong("deadline"))
            return stop(s,t,"等待战斗超时")
        val connecting=CruisePopups.onlyConnecting(f)
        if(conflictingSurface(s,f,connecting))return stop(s,t,"请先处理当前弹窗")
        if(contradictory(f,t)){loseReadback(t);return stop(s,t,"队伍或资源已变化")}
        if(connecting) {
            loseReadback(t)
            return wait(s,"等待网络连接")
        }
        if(!live(s,f,t,now)){loseReadback(t);return wait(s,"正在读取探索进度")}
        if(t.has("issued")||captured(f)<=t.optLong("afterAt")||f.generation<=t.optLong("afterGen"))return null
        val b=f.raw.optJSONObject("battle")?:return null
        return when(t.optString("phase")) {
            "map" -> {
                if(b.opt("active")!=false||f.models(MAP).size!=1||f.models(FORM).isNotEmpty())
                    return stop(s,t,"请返回探索地图")
                val n=nextNode(f)?:return stop(s,t,"请确认战斗路线")
                CruiseBattle.Action(n.second,"plan_navigate")
            }
            "stage" -> {
                val c=stage(t,f)?:run {
                    t.remove("stageSample")
                    return wait(s,"等待关卡详情")
                }
                val prior=t.optJSONObject("stageSample")
                val key="${c.id}:${c.path}:${c.x}:${c.y}"
                if(prior?.optString("key")!=key||captured(f)-prior.optLong("at") !in 0..2000) {
                    t.put("stageSample",JSONObject().put("key",key).put("at",captured(f)).put("gen",f.generation))
                    return null
                }
                if(f.generation<=prior.optLong("gen")||captured(f)-prior.optLong("at")<350)return null
                t.put("stageStableAt",captured(f)).put("stageStableGen",f.generation)
                CruiseBattle.Action(c,"plan_navigate")
            }
            "formation" -> {
                if(b.opt("active")!=false)return stop(s,t,"战斗已变化")
                val m=freeFormation(s,f)?:return wait(s,"正在读取出战队伍")
                if(frozenLineup(s,f,m)==null)
                    return stop(s,t,"请核对出战顺序")
                val c=CruisePlanRunner.button(f,m,"start")?:return wait(s,"准备进入战斗")
                CruiseMirrorEntry.begin(s,f,m,c,now)
            }
            "battle" -> {
                if(b.opt("active")!=true||b.opt("turnKnown")!=true)return wait(s,"等待战斗加载")
                val controller=b.optInt("controllerId")
                val round=b.optInt("round")
                if(round!=1||controller==0||!CruisePlanRunner.ownsNavigationBattle(s,f))
                    return stop(s,t,"战斗进度已变化")
                val already=t.optInt("controller")
                if(already!=0&&already!=controller)return stop(s,t,"战斗已变化")
                val sample=t.optJSONObject("battleSample")
                if(sample?.optInt("controller")!=controller||captured(f)-sample.optLong("at") !in 0..2000) {
                    t.put("battleSample",JSONObject().put("controller",controller).put("at",captured(f)).put("gen",f.generation))
                    return wait(s,"准备第 1 回合")
                }
                if(already==0&&(f.generation<=sample.optLong("gen")||captured(f)-sample.optLong("at")<350))
                    return wait(s,"准备第 1 回合")
                t.put("controller",controller).put("round",round)
                CruiseBattle.next(s,f,now)
            }
            "advancement" -> {
                if(clearedEvidence(t,f,b,now)) {
                    t.put("testPassed",true).put("advancedRound",b.getInt("round"))
                        .put("advanceGeneration",f.generation).put("advanceAt",captured(f))
                    stop(s,t,"第 1 回合已结束")
                } else wait(s,"战斗进行中")
            }
            else -> stop(s,t,"请返回战斗")
        }
    }

    /** Called before every dispatch. No generic ack, customer menu action or
     * same-purpose control on a different surface inherits the trial. */
    fun dispatch(s:JSONObject,f:CruiseFrame,c:CruiseControl,request:JSONObject,now:Long):Boolean {
        val t=trial(s)?:return true
        if(s.optString("status")!="running"||t.has("issued")||conflictingSurface(s,f)||!live(s,f,t,now)||
            now+2500L>=t.optLong("deadline")||request.has("holdMs")||request.has("dragX")||request.has("dragY"))
            return false
        val purpose=request.optString("purpose")
        var lineup:List<Int>?=null
        var stageId=0
        val kind=when(t.optString("phase")) {
            "map" -> if(purpose=="plan_navigate"&&nextNode(f)?.second==c) "node" else return false
            "stage" -> if(purpose=="plan_navigate"&&stage(t,f)==c&&t.has("stageSample")&&
                t.optLong("stageStableAt")==captured(f)&&t.optLong("stageStableGen")==f.generation) "stage" else return false
            "formation" -> {
                val form=freeFormation(s,f)?:return false
                if(purpose!="plan_battle_entry"||CruisePlanRunner.button(f,form,"start")!=c||
                    LimbusMirrorSavedBattleEntry.proof(s,f.raw,c.id,c.path)==null)return false
                lineup=frozenLineup(s,f,form)?:return false
                stageId=form.getInt("stage")
                "entry"
            }
            "battle" -> {
                val b=f.raw.optJSONObject("battle")?:return false
                if(!CruisePlanRunner.ownsNavigationBattle(s,f)||b.opt("turnKnown")!=true||b.optInt("round")!=1||
                    b.optInt("controllerId")!=t.optInt("controller")||b.optJSONObject("ego")?.opt("open")==true||
                    b.optInt("egoAnimation")!=0)return false
                when(purpose) {
                    "select" -> if(c.role in setOf("battle_winrate","battle_damage"))"select" else return false
                    "start" -> if(c.role=="battle_start"&&b.opt("selectedAll")==true&&b.opt("endEnabled")==true)"start" else return false
                    "battle_defense" -> if(c.path.startsWith("[Script]BattleUIRoot/"))"defense" else return false
                    SmartBattle.PURPOSE -> if(c.path.startsWith("[Script]BattleUIRoot/")&&!s.has("egoIntent"))"smart" else return false
                    else ->return false
                }
            }
            else ->return false
        }
        request.put("parkedTrial",t.getString("nonce")).put("parkedTrialType",kind)
        val issued=JSONObject().put("id",request.getString("id")).put("at",now).put("kind",kind).put("purpose",purpose)
            .put("control",c.id).put("path",c.path).put("generation",f.generation)
        if(kind=="node") {
            val node=nextNode(f)?.first?:return false
            issued.put("node",node.getInt("node")).put("nodeFloor",node.getInt("nodeFloor"))
                .put("visited",node.getBoolean("visited"))
        }
        if(lineup!=null)issued.put("fighters",JSONArray(lineup)).put("stage",stageId)
        if(kind=="start")issued.put("controller",t.getInt("controller")).put("round",1)
        t.put("issued",issued)
        return true
    }

    /** A single request is never reconstructed from an apparent page advance. */
    fun receipt(s:JSONObject,p:JSONObject,r:JSONObject,now:Long):Boolean {
        val t=trial(s)?:return false
        if(p.optString("parkedTrial")!=t.optString("nonce"))return false
        val issued=t.optJSONObject("issued")
        val at=r.optLong("at",-1)
        if(s.optString("status")!="running"||issued==null||issued.optString("id")!=p.optString("id")||
            r.optString("id")!=p.optString("id")||issued.optString("purpose")!=p.optString("purpose")||
            issued.optInt("control")!=p.optInt("control")||issued.optString("path")!=p.optString("path")||
            issued.optLong("generation")!=p.optLong("generation")||at !in issued.optLong("at")..minOf(now,t.optLong("deadline"))||
            r.opt("attempted")!=true||r.opt("delivered")!=true) {
            stop(s,t,"操作未生效，请重试")
            return true
        }
        when(issued.optString("kind")) {
            "node" -> t.put("phase","stage").put("nodeReceipt",issued.getString("id"))
                .put("node",issued.getInt("node")).put("nodeFloor",issued.getInt("nodeFloor"))
            "stage" -> t.put("phase","formation").put("stageReceipt",issued.getString("id")).remove("stageSample")
            "entry" -> t.put("phase","battle").put("entryReceipt",issued.getString("id")).put("stage",issued.getInt("stage"))
            "start" -> {
                t.put("start",JSONObject(issued.toString()).put("deliveredAt",at)).put("phase","advancement")
                s.put("turns",1) // Count only this separately recorded, delivered Start.
            }
        }
        t.put("afterAt",at).put("afterGen",issued.getLong("generation"));t.remove("issued")
        return true
    }

    fun completeReceipt(s:JSONObject,f:CruiseFrame,p:JSONObject,r:JSONObject,now:Long):Boolean {
        if(s.optJSONObject("pending")?.optString("id")!=p.optString("id")||r.optString("id")!=p.optString("id")||
            !receipt(s,p,r,now))return false
        // The normal ordinary select/link path still owns those receipts. Start
        // is counted only by the trial; it must never pass the generic settle.
        val purpose=p.optString("purpose")
        if(s.optString("status")=="running"&&purpose in setOf("select",SmartBattle.PURPOSE,"battle_defense","plan_battle_entry")) {
            if(purpose=="select")CruiseBattleReceipt.begin(s,f,r,now)
            CruiseReceipts.settle(s,r)
        } else s.remove("pending")
        return true
    }

    fun interrupt(s:JSONObject) {
        trial(s)?.let{stop(s,it,"战斗已中断")}
    }
}
