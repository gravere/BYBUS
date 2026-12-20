package com.example.limbuszhcn.automation

import org.json.JSONObject

/** No input here. A fleeting settlement model on a resumed run is not proof
 * that the run ended, but it must stop every dispatcher until ownership is clear. */
internal object CruiseRecoveredRunRewards {
    private const val GUARD="rewardSurfaceGuard"
    private const val PAYOUT="MainUI.MirrorDungeonRewardPopup_Season4"
    private const val LOOT="MirrorDungeonBattleRewardPopup"
    private const val CARD="MirrorDungeonBattleRewardCardUI"
    private const val ROOT="[Canvas]MirrorDungeonPanels/MirrorDungeonBattleRewardCardPopup/PanelGroup/PopupBase/"
    private val payoutRoots=setOf("MirrorDungeonRewardPopup","MirrorDungeonRewardPopup_Season4",
        "MirrorDungeonRewardPopup_Season7_MD7")
    private val cardLeaf=Regex("\\[Script\\]MirrorDungeonBattleRewardCardUI(?: \\([0-9]+\\))?")
    private const val LIMIT=8_000L

    private fun payoutPath(path:String)=path.split('/').any{
        it.substringAfterLast(']').removeSuffix("(Clone)") in payoutRoots
    }

    private fun path(row:JSONObject):String? {
        val a=row.optJSONArray("path")?:return null
        return (0 until a.length()).joinToString("/"){a.optString(it)}
    }

    private fun rawControl(f:CruiseFrame,id:Int):JSONObject? {
        if(id==0)return null
        val a=f.raw.optJSONArray("controls")?:return null
        return (0 until a.length()).mapNotNull(a::optJSONObject).filter{it.optInt("id")==id}.singleOrNull()
    }

    private data class SavedFloor(val floor:Int,val cleared:Int,val theme:Int,val hard:Boolean,val infinity:Boolean)
    private fun floor(key:String):SavedFloor? {
        val parts=key.split(':')
        if(parts.size!=5)return null
        val floor=parts[0].toIntOrNull()?.takeIf{it in 0..14}?:return null
        val cleared=parts[1].toIntOrNull()?.takeIf{it in floor-1..floor}?:return null
        val theme=parts[2].toIntOrNull()?.takeIf{it>0}?:return null
        return SavedFloor(floor,cleared,theme,parts[3].toBooleanStrictOrNull()?:return null,
            parts[4].toBooleanStrictOrNull()?:return null)
    }

    private fun ownedMap(s:JSONObject,scope:JSONObject,f:CruiseFrame):Pair<JSONObject,String>? {
        val map=f.models("Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull()?:return null
        val save=f.models("Cruise.MirrorSave").singleOrNull()?:return null
        val run=CruiseNavigation.mirrorRun(map)?:return null
        val original=floor(scope.optString("run"))?:return null
        val current=floor(run)?:return null
        val options=s.optJSONObject("plan")?.optJSONArray("steps")?.optJSONObject(0)?.optJSONObject("options")?:return null
        if(map.optInt("instance")==0||map.opt("dungeon")!=scope.optInt("dungeon")||
            save.opt("dungeon")!=scope.optInt("dungeon")||CruiseNavigation.mirrorRun(save)!=run||
            original.floor!=scope.optInt("floor",-1)||current.floor!=original.floor||
            current.theme!=original.theme||current.hard!=original.hard||current.infinity!=original.infinity||
            current.cleared<original.cleared||options.opt("hard") !is Boolean||
            runCatching{CruiseDifficulty.matches(options,map)}.getOrDefault(false)!=true)return null
        // A completed encounter can advance clearedFloor on this same floor.
        // A bare same-dungeon save on a new floor has no linked theme delivery
        // witness here. Do not release an unresolved payout on that evidence.
        return map to run
    }

    private fun lootKey(s:JSONObject,scope:JSONObject,f:CruiseFrame,now:Long,loot:JSONObject):String? {
        val raw=f.raw
        if(!CruiseFrame.current(raw,now)||raw.optInt("pid")!=f.pid||raw.optLong("generation")!=f.generation||
            f.pid!=scope.optInt("pid")||raw.optLong("displayEpoch",-1)!=scope.optLong("display",-2)||
            !(raw.optBoolean("focused")||raw.optBoolean("privateDisplay"))||
            raw.optBoolean("touchActive")||raw.optBoolean("displayTransition")||s.has("pending")||
            raw.optLong("capturedElapsed")<=0L||CruiseEntranceSafety.protectedSurface(f))
            return null
        val (map,run)=ownedMap(s,scope,f)?:return null
        if(loot.optInt("instance")==0)return null
        val types=loot.optJSONArray("rewardTypes")?:return null
        val maximum=loot.opt("maximum") as? Int?:return null
        val selected=loot.opt("selectedCount") as? Int?:return null
        val cards=f.models(CARD).sortedBy{it.optInt("index",-1)}
        if(types.length() !in 1..16||cards.size!=types.length()||
            maximum !in 1..cards.size||selected !in 0..maximum||
            cards.map{it.opt("index")}!=cards.indices.toList()||
            cards.any{it.optInt("instance")==0||it.opt("selected") !is Boolean}||
            cards.count{it.opt("selected")==true}!=selected||
            cards.map{it.optInt("instance")}.distinct().size!=cards.size||
            cards.map{it.optInt("select")}.distinct().size!=cards.size||
            (0 until types.length()).any{types.optString(it).isBlank()})
            return null

        val confirm=loot.optInt("confirm")
        val confirmPath=path(rawControl(f,confirm)?:return null)
        if(confirmPath!=ROOT+"Button_Confirm"||cards.any{it.optInt("select")==confirm})return null
        for(card in cards) {
            val target=path(rawControl(f,card.optInt("select"))?:return null)?:return null
            if(!target.startsWith(ROOT)||!cardLeaf.matches(target.substringAfterLast('/')))return null
        }
        val inputIds=if(selected==maximum)listOf(confirm)
            else cards.filter{it.opt("selected")==false}.map{it.optInt("select")}
        if(inputIds.none{id->f.controls.count{it.id==id}==1})return null
        // Card order and semantic owner, not screen coordinates or translated labels.
        return listOf(run,map.optInt("instance"),loot.optInt("instance"),confirm,maximum,types.toString(),
            cards.joinToString(","){it.optInt("instance").toString()+":"+it.optInt("select")+":"+it.optBoolean("selected")}).joinToString("|")
    }

    fun block(s:JSONObject,scope:JSONObject,f:CruiseFrame,now:Long,manualOK:Boolean):Boolean {
        val status=s.optString("status")
        if(status!="running"&&status!="recovering")return false
        val terminal=f.models(PAYOUT)
        val possiblePayoutPath=f.controls.any{payoutPath(it.path)} ||
            f.raw.optJSONArray("controls")?.let { a ->
                (0 until a.length()).mapNotNull(a::optJSONObject).any{path(it)?.let(::payoutPath)==true}
            }==true
        // Only the native payout-owner typed lookup (callback target or
        // closure owner) emits this marker. It is not a generic TextOk owner.
        // A marker alone, including an unreadable value, is ambiguity only:
        // it cannot prove a payout surface or tell receive apart from discard.
        val payoutCallback=f.models("MainUI.TextOkUIPopup").any{it.has("confirmationOwner")}
        val payoutSignal=terminal.isNotEmpty()||possiblePayoutPath||payoutCallback
        val loot=f.models(LOOT)
        val rawLootRoot=f.raw.optJSONArray("controls")?.let{a->
            (0 until a.length()).mapNotNull(a::optJSONObject).any{
                path(it)?.startsWith("[Canvas]MirrorDungeonPanels/MirrorDungeonBattleRewardCardPopup/")==true
            }
        }==true
        val previous=scope.optJSONObject(GUARD)
        // Only open a new fence on positive settlement evidence. Ordinary loot
        // from later floors and ordinary recovery keep their existing router.
        if(!payoutSignal&&previous==null)return false
        if(!payoutSignal&&!rawLootRoot&&loot.isEmpty()&&f.models(CARD).isEmpty()&&
            previous?.optBoolean("sawProvenLoot")==true&&ownedMap(s,scope,f)!=null&&
            CruiseFrame.current(f.raw,now)&&manualOK&&
            (f.raw.optBoolean("focused")||f.raw.optBoolean("privateDisplay"))&&
            !f.raw.optBoolean("touchActive")&&!f.raw.optBoolean("displayTransition")&&
            f.raw.optLong("displayEpoch",-1)==scope.optLong("display",-2)&&
            !CruiseEntranceSafety.protectedSurface(f)) {
            scope.remove(GUARD);return false
        }
        fun hold(label:String):Boolean {CruisePlanRunner.stop(s,label);return true}
        if(f.pid!=scope.optInt("pid")||s.optString("id")!=scope.optString("task"))
            return hold("原探索状态已变化，未使用资源或重开")
        if(!manualOK)return hold("检测到新的手动操作，已保留原探索")

        val panel=terminal.singleOrNull()
        val ownedPayout=panel?.takeIf{it.optInt("instance")!=0}?.let{model->
            listOf("confirm","close","cancel").map(model::optInt).any{id->
                id!=0&&f.controls.singleOrNull{it.id==id}?.let{payoutPath(it.path)}==true
            }
        }==true
        if(ownedPayout)return hold("已到奖励页，保留原探索奖励，未领取")

        val guard=previous?:JSONObject().put("since",now).also{scope.put(GUARD,it)}
        fun clearProof() {
            for(k in listOf("owner","generation","captured","samples","proven","acceptedGeneration","acceptedCapture"))
                guard.remove(k)
        }
        fun wait(label:String):Boolean {
            val since=guard.optLong("since",now)
            if(now<since||now-since>=LIMIT)
                return hold("无法核对结算或局内奖励，保留原探索，未领取")
            s.put("label",label);return true
        }
        if(payoutSignal) {
            // A different owner can appear during a post-battle blend. Never
            // dispatch from this frame, even when valid loot overlaps it.
            clearProof()
            guard.remove("sawProvenLoot")
            return wait("等待核对奖励页归属，未领取")
        }
        val owner=loot.singleOrNull()?.let{lootKey(s,scope,f,now,it)}
        if(owner==null) {
            clearProof();return wait("等待核对局内战利品，未领取")
        }
        val captured=f.raw.optLong("capturedElapsed")
        if(guard.optString("owner")!=owner) {
            clearProof()
            guard.put("owner",owner).put("generation",f.generation).put("captured",captured).put("samples",1)
            return wait("等待复核同一局战利品")
        }
        val lastGeneration=guard.optLong("generation")
        val lastCapture=guard.optLong("captured")
        if(f.generation<lastGeneration||captured<lastCapture) {
            clearProof();return wait("等待更新的局内战利品画面")
        }
        if(f.generation>lastGeneration&&captured>lastCapture) {
            guard.put("generation",f.generation).put("captured",captured)
            guard.put("samples",minOf(2,1+guard.optInt("samples")))
            if(guard.optInt("samples")<2)return wait("等待复核同一局战利品")
            if(!guard.optBoolean("proven")&&now-guard.optLong("since",now)>=LIMIT)
                return hold("无法核对结算或局内奖励，保留原探索，未领取")
            guard.put("proven",true).put("sawProvenLoot",true)
                .put("acceptedGeneration",f.generation).put("acceptedCapture",captured)
            return false
        }
        if(f.generation>lastGeneration||captured>lastCapture) {
            // Advance the observation watermark, not the proof. Two half
            // frames cannot later be combined into one qualifying capture.
            guard.put("generation",f.generation).put("captured",captured)
            if(guard.optBoolean("proven"))guard.put("samples",0)
            guard.remove("proven");guard.remove("acceptedGeneration");guard.remove("acceptedCapture")
        }
        if(guard.optBoolean("proven")&&guard.optLong("acceptedGeneration")==f.generation&&
            guard.optLong("acceptedCapture")==captured)return false
        return wait("等待复核同一局战利品")
    }
}
