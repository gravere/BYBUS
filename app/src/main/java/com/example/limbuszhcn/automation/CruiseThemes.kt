package com.example.limbuszhcn.automation

import org.json.JSONObject

internal object CruiseThemes {
    // Keep the exact gesture receipt with its visit. A network popup can
    // replace lastInput before we see the picker again.
    fun receipt(s:JSONObject,pending:JSONObject,result:JSONObject):Boolean {
        if(pending.optString("purpose")!="plan_theme"||!pending.has("id")||
            pending.optString("id")!=result.optString("id")||!pending.has("dragY"))return false
        val selection=s.optJSONObject("themeSelection")?:return false
        if(selection.optInt("pid")!=pending.optInt("pid")||selection.optInt("control")!=pending.optInt("control")||
            selection.optLong("generation")!=pending.optLong("generation")||
            result.optLong("at")<selection.optLong("at"))return false
        val retryable=result.has("attempted")&&(!result.optBoolean("attempted")||
            result.optString("reason") in setOf("game_frames_stalled","touch_cancelled"))
        if(!result.optBoolean("delivered")&&!retryable)return false
        selection.put("receiptAt",result.getLong("at"))
        return true
    }

    internal fun dragDistance(card:JSONObject,control:CruiseControl,height:Int):Double? {
        val cardHeight=card.optDouble("cardHeight",Double.NaN)
        if(height<=0||control.role!="mirror_theme"||!cardHeight.isFinite()||cardHeight<=0)return null
        val requested=card.optDouble("dragDistance",cardHeight*1.05)
        if(!requested.isFinite()||requested<=0)return null
        val available=minOf(height*.70,height*.96-control.y)
        // Never squeeze a long card gesture into a short tap near the bottom edge.
        if(available<cardHeight*.70)return null
        return minOf(maxOf(requested,cardHeight*.85),available)/height
    }
    internal fun refreshCount(text:String):Pair<Int,Int>? {
        val plain=text.replace(Regex("<[^>]+>"),"").trim()
        val match=Regex("(\\d{1,3})\\s*/\\s*(\\d{1,3})").matchEntire(plain)?:return null
        val left=match.groupValues[1].toInt();val maximum=match.groupValues[2].toInt()
        return (left to maximum).takeIf {maximum in 1..999&&left in 0..maximum}
    }
    internal fun remaining(panel:JSONObject?):Int? {
        panel?:return null
        val shown=refreshCount(panel.optString("refreshCount"))
        val bound=refreshCount(panel.optString("refreshDataText"))
        if(shown!=null&&bound!=null&&shown!=bound)return null
        val count=(shown?:bound)?.first
        if(panel.has("refreshAvailable")&&!panel.getBoolean("refreshAvailable"))
            return if(count==null||count==0)0 else null
        if(count!=null)return count
        if(panel.optBoolean("refreshAvailable")&&panel.has("refreshCurrent")&&panel.has("refreshTotal")) {
            val current=panel.optInt("refreshCurrent",-1);val total=panel.optInt("refreshTotal",-1)
            return current.takeIf{total in 1..999&&current in 0..total}
        }
        return null
    }
    private fun modelCounter(panel:JSONObject?)=panel!=null&&refreshCount(panel.optString("refreshCount"))==null&&
        refreshCount(panel.optString("refreshDataText"))==null&&panel.has("refreshCurrent")&&panel.has("refreshTotal")
    private fun balances(f:CruiseFrame):JSONObject? {
        val game=CruisePlanRunner.data(f,"Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull()?:return null
        val resources=CruisePlanRunner.data(f,"Cruise.UserResources").singleOrNull()?:return null
        if(!game.has("cost")||!resources.has("modules")||!resources.has("lunacy"))return null
        return JSONObject().put("cost",game.getInt("cost")).put("modules",resources.getInt("modules")).put("lunacy",resources.getInt("lunacy"))
    }
    private fun sameBalances(before:JSONObject?,after:JSONObject?)=before!=null&&after!=null&&
        listOf("cost","modules","lunacy").all{before.has(it)&&after.has(it)&&before.getInt(it)==after.getInt(it)}
    private fun ids(themes:List<JSONObject>,hard:Boolean)=themes.filter{it.optBoolean(if(hard)"hard" else "normal")}
        .map{it.optInt("theme")}.filter{it>0}.distinct().sorted()
    internal fun modelRefreshReceived(tx:JSONObject,panel:JSONObject?,offered:List<Int>,after:JSONObject?):Boolean {
        if(!modelCounter(panel)||!sameBalances(tx.optJSONObject("balances"),after))return false
        val old=tx.optJSONArray("offered")?:return false
        val previous=(0 until old.length()).map{old.optInt(it)}.sorted()
        return offered.isNotEmpty()&&offered.size==previous.size&&offered!=previous&&remaining(panel)==tx.optInt("before")
    }
    // If Android detached the surface between DOWN and UP, the counter may never
    // change. Never assume the refresh was free and never buy another on this visit.
    // Two complete post-handoff reads must agree before we accept the visible hand.
    private fun unchangedAfterCancel(s:JSONObject,tx:JSONObject,f:CruiseFrame,visit:String?,
                                     panel:JSONObject?,themes:List<JSONObject>,hard:Boolean,now:Long):Boolean {
        val at=tx.optLong("interruptedAt")
        if(at<=0)return false
        val captured=f.raw.optLong("capturedElapsed",f.elapsed)
        fun reset():Boolean { tx.remove("unchangedAt");return false }
        if(visit==null||visit!=tx.optString("visit")||s.optString("themeRefreshVisit")!=visit||
            panel==null||s.has("pending")||s.has(CruisePackObservation.KEY)||
            f.generation<=tx.optLong("generation")||captured<=at||captured>now||
            f.raw.optBoolean("displayTransition")||f.raw.optBoolean("touchActive")||f.raw.optBoolean("truncated")||
            !CruiseFrameLoss.playable(f.raw)||
            remaining(panel)!=tx.optInt("before")||modelCounter(panel)!=tx.optBoolean("modelCounter")||
            (tx.has("balances")&&!sameBalances(tx.optJSONObject("balances"),balances(f))))return reset()
        val old=tx.optJSONArray("offered")?:return reset()
        val cards=themes.filter{it.optBoolean(if(hard)"hard" else "normal")}
        if(cards.isEmpty()||cards.size!=old.length()||cards.any{
                it.optBoolean("pinOn")||CruisePlanRunner.button(f,it,"select")?.role!="mirror_theme"
            }||ids(themes,hard)!=(0 until old.length()).map{old.optInt(it)})return reset()
        val first=tx.optLong("unchangedAt")
        if(first<=at){tx.put("unchangedAt",captured);return false}
        return captured>first&&CruiseWaitClock.elapsed(s,first,captured)>=1200
    }
    // A receipt and its generation are local to the old game process. Don't wait for
    // it in the lobby or issue the refresh a second time after a game/app restart.
    // Carry over confirmed usage and explicitly close this floor if the debit is unknown.
    internal fun resumeVisit(s:JSONObject,pid:Int) {
        if(pid<=0)return
        val pending=s.optJSONObject("themeRefreshTx")
        val previous=s.optString("themeRefreshVisit")
        if(pending!=null&&pending.optString("visit")!=previous)return
        val parts=previous.split(':')
        if(parts.size!=3)return
        val old=parts[0].toIntOrNull()?:return
        val step=parts[1].toIntOrNull()?:return
        val floor=parts[2].toIntOrNull()?:return
        if(old<=0||old==pid||step<0||step!=s.optInt("completedInStep")||floor !in 1..15)return
        s.put("themeRefreshVisit","$pid:$step:$floor")
        if(pending!=null) {
            s.remove("themeRefreshTx")
            s.remove("planNavigation")
            s.put("themeRefreshClosed",true)
        }
    }
    fun next(s:JSONObject,f:CruiseFrame,themes:List<JSONObject>,strategy:MirrorStrategy,hard:Boolean,now:Long,hardFromFloor:Int=0):CruiseBattle.Action? {
        return choose(s,f,themes,strategy,hard,now,hardFromFloor)
    }
    private fun choose(s:JSONObject,f:CruiseFrame,themes:List<JSONObject>,strategy:MirrorStrategy,allHard:Boolean,now:Long,hardFromFloor:Int):CruiseBattle.Action? {
        val panel=CruisePlanRunner.data(f,"MirrorDungeonSelectThemeUIPanel").singleOrNull()
        val saved=CruisePlanRunner.data(f,"Dungeon.Mirror.MirrorDungeonUIManager").singleOrNull()
        // The picker can retain the cleared floor until a card is chosen.
        val floor=saved?.optInt("floor",-1)?.takeIf{it in 0..99}
        val selectingFloor=floor?.let{maxOf(it,(saved?.optInt("clearedFloor",-1)?:-1)+1)+1}
        if(s.has(CruisePackObservation.KEY)) {
            val key=selectingFloor?.let{"${f.pid}:${s.optInt("completedInStep")}:$it"}
            val authorizedFloor=selectingFloor?:s.optJSONObject(CruisePackObservation.KEY)?.optInt("floor")
            val limit=strategy.picks.packLimitFor(s.optInt("packSpent"),authorizedFloor)
            return CruisePackObservation.next(s,f,panel,themes,key,limit,now)
        }
        if(hardFromFloor>0 && (selectingFloor==null || selectingFloor !in 1..5))
            return CruisePlanRunner.waitOrPause(s,now,"正在核对转困难楼层")
        val hard=CruiseDifficulty.hardAt(allHard,hardFromFloor,selectingFloor?:0)
        val preferred=CruiseFloorThemes.choices(strategy,hard,selectingFloor)
        if((strategy.floorThemes.isNotEmpty()||strategy.picks.common.isNotEmpty())&&selectingFloor==null)
            return CruisePlanRunner.waitOrPause(s,now,"正在核对选包楼层")
        val visit=selectingFloor?.let{"${f.pid}:${s.optInt("completedInStep")}:$it"}
        val gestureVisit=visit?:"${f.pid}:${s.optInt("completedInStep")}:${panel?.optInt("instance")?:0}"
        val left=remaining(panel)
        val tx=s.optJSONObject("themeRefreshTx")
        if(tx!=null) {
            if(visit!=null && visit!=tx.optString("visit"))return CruisePlanRunner.stop(s,"楼层已变化，未重复刷新卡包")
            val receipt=if(tx.optBoolean("modelCounter"))sameBalances(tx.optJSONObject("balances"),balances(f))&&
                (left==tx.optInt("before")-1||modelRefreshReceived(tx,panel,ids(themes,hard),balances(f)))
                else left==tx.optInt("before")-1
            if(visit!=null&&receipt&&f.generation>tx.optLong("generation")) {
                s.put("themeRefreshUsed",s.optInt("themeRefreshUsed")+1);s.remove("themeRefreshTx");s.remove("planNavigation")
            } else if(unchangedAfterCancel(s,tx,f,visit,panel,themes,hard,now)) {
                s.remove("themeRefreshTx");s.remove("planNavigation")
                s.put("themeRefreshClosed",true).put("label","刷新中断，沿用当前卡包")
            } else return if(CruiseWaitClock.expired(s,tx.optLong("at"),now))CruisePlanRunner.stop(s,"主题包刷新结果未确认，已暂停")
                else {s.put("label","等待卡包刷新");null}
        }
        if(visit!=null&&s.optString("themeRefreshVisit")!=visit) {
            s.put("themeRefreshVisit",visit).put("themeRefreshUsed",0)
            s.remove("themeRefreshClosed")
        }
        if(panel==null||themes.isEmpty())return CruisePlanRunner.waitOrPause(s,now,"等待主题包就绪")
        val wanted=themes.filter{it.optBoolean(if(hard)"hard" else "normal")}
        if(wanted.isEmpty()) {
            if(themes.none{it.optBoolean(if(hard)"normal" else "hard")})
                return CruisePlanRunner.waitOrPause(s,now,"等待卡包难度")
            val button=CruisePlanRunner.button(f,panel,"difficultyToggle")
                ?:return CruisePlanRunner.waitOrPause(s,now,"等待可切换的主题包难度")
            if(hardFromFloor>0) {
                if(s.optString("difficultyVisit")==gestureVisit&&now-s.optLong("difficultySent")<2500)
                    return CruisePlanRunner.waitOrPause(s,now,"确认主题包难度")
                if(s.optString("difficultyVisit")!=gestureVisit)s.put("difficultyAttempts",0)
                if(s.optInt("difficultyAttempts")>=3)return CruisePlanRunner.stop(s,"卡包难度切换未生效，已保留本层")
                s.put("difficultyVisit",gestureVisit).put("difficultySent",now).put("difficultyAttempts",s.optInt("difficultyAttempts")+1)
            }
            return CruisePlanRunner.send(s,f,button,"切换主题包难度",now)
        }
        val cards=wanted.mapNotNull {m->CruisePlanRunner.button(f,m,"select")?.let{m to it}}
        // A candidate can be visible before its button is ready. Never reroll or pay
        // while any card on the chosen difficulty is still loading.
        if(cards.isEmpty()||cards.size!=wanted.size||f.raw.optBoolean("truncated")||
            wanted.any{it.optInt("theme")<=0})return CruisePlanRunner.waitOrPause(s,now,"等待主题包就绪")
        // This encounter used to win all risk ties. Keep it available only
        // as a last resort on F4, unless the player has explicitly ranked it.
        val avoidKnight=strategy.guide==MirrorGuide.Rabbit && selectingFloor==4 &&
            1119 !in preferred && 1119 !in strategy.picks.common && 1119 !in strategy.themeWeights
        val candidates=if(avoidKnight)cards.filterNot {it.first.optInt("theme")==1119}.ifEmpty {cards} else cards
        var best=candidates.minWith(compareBy<Pair<JSONObject,CruiseControl>>{(m,_)->CruiseFloorThemes.rank(m.optInt("theme"),preferred)}
            .thenByDescending{(m,c)->strategy.themeScore(m.optInt("theme"),c.labels,hard)}
            .thenBy{(m,_)->if(strategy.guide==MirrorGuide.Rabbit)RabbitThemes.risk(m.optInt("theme")) else 0})
        val score=strategy.themeScore(best.first.optInt("theme"),best.second.labels,hard)
        val missingPreferred=preferred.isNotEmpty()&&best.first.optInt("theme") !in preferred
        val picks=strategy.picks
        val spent=s.optInt("packSpent")
        val limit=picks.packLimitFor(spent,selectingFloor)
        val decision=JSONObject().put("floor",selectingFloor).put("offered",org.json.JSONArray(cards.map{it.first.optInt("theme")}))
            .put("preferred",org.json.JSONArray(preferred)).put("countText",panel.optString("refreshCount"))
            .put("dataCountText",panel.optString("refreshDataText")).put("remaining",left)
            .put("used",s.optInt("themeRefreshUsed")).put("preferredCount",preferred.size).put("commonCount",picks.common.size)
            .put("availableBudget",(limit-spent).coerceIn(0,100000)).put("observationEnabled",picks.allowsObservation(selectingFloor))
        s.put("themeDecision",decision)
        if((missingPreferred||preferred.isEmpty()&&if(strategy.picks.common.isNotEmpty())cards.none{it.first.optInt("theme") in strategy.picks.common} else score<strategy.themeThreshold)&&
            !s.optBoolean("themeRefreshClosed")&&s.optInt("themeRefreshUsed")<strategy.themeRefreshLimit) {
            decision.put("reason","refresh")
            if(visit==null||left==null)return CruisePlanRunner.waitOrPause(s,now,"正在核对卡包刷新次数")
            if(left>0) {
                val model=modelCounter(panel);val before=balances(f)
                if(model&&before==null)return CruisePlanRunner.waitOrPause(s,now,"正在核对卡包刷新状态")
                val refresh=CruisePlanRunner.button(f,panel,"refresh")
                    ?:return CruisePlanRunner.waitOrPause(s,now,"等待卡包刷新按钮")
                val action=CruisePlanRunner.send(s,f,refresh,"刷新主题卡包",now)
                if(action!=null)s.put("themeRefreshTx",JSONObject().put("before",left).put("at",now)
                    .put("visit",visit).put("generation",f.generation).put("modelCounter",model)
                    .put("balances",before).put("offered",org.json.JSONArray(ids(themes,hard)))
                    .also{MirrorDispatch.mark(it,f,action,"begin")})
                return action
            }
        }
        val requested=(preferred+picks.common).distinct()
        if((missingPreferred||preferred.isEmpty())&&requested.isNotEmpty()) {
            val fallback=picks.common.firstNotNullOfOrNull{id->cards.firstOrNull{it.first.optInt("theme")==id}}
            if(fallback!=null) {
                decision.put("reason","common")
                best=fallback
            } else if(picks.allowsObservation(selectingFloor)&&visit!=null) {
                decision.put("reason",if(limit<=spent)"no_budget" else "fallback")
                // Old saved plans only authorize Line 2 on the last hard floor.
                val order=if(!picks.line2Only)requested else if(strategy.guide==MirrorGuide.Rabbit&&
                    selectingFloor==5&&hard&&preferred.firstOrNull()==1109&&spent==0&&left==0)
                    listOf(1109) else emptyList()
                val refreshDone=left==0||s.optInt("themeRefreshUsed")>=strategy.themeRefreshLimit
                if(order.isNotEmpty()&&refreshDone&&!s.optBoolean("themeRefreshClosed")&&
                    s.optString("packFallback")!=visit&&s.optInt("packPaidThrough")<(selectingFloor?:0)&&
                    limit>spent&&themes.none{it.optInt("theme") in order}) {
                    val action=CruisePackObservation.begin(s,f,visit,panel,order,limit,now)
                    if(action!=null||s.optString("packFallback")!=visit)return action
                }
                if(!picks.line2Only) {
                    // Draw once, not once per frame. Avoid known failed encounters
                    // when there is an alternative, without changing user priorities.
                    val keep=s.optJSONObject("packDraw")?.takeIf{it.optString("visit")==visit}?.optInt("theme")
                    val eligible=if(strategy.guide==MirrorGuide.Rabbit)candidates.filterNot{
                        RabbitThemes.avoid(it.first.optInt("theme"))
                    }.ifEmpty{candidates} else candidates
                    best=eligible.firstOrNull{it.first.optInt("theme")==keep}?:eligible.random()
                    s.put("packDraw",JSONObject().put("visit",visit).put("theme",best.first.optInt("theme")))
                }
            }
        }
        if(!decision.has("reason"))decision.put("reason",if(best.first.optInt("theme") in preferred)"preferred" else "score")
        decision.put("selected",best.first.optInt("theme"))
        val selection=s.optJSONObject("themeSelection")
        val sameSelection=selection!=null&&selection.optString("visit")==gestureVisit&&selection.optInt("theme")==best.first.optInt("theme")
        if(sameSelection) {
            if(best.first.optBoolean("pinOn"))return CruisePlanRunner.waitOrPause(s,now,"正在进入主题卡包")
            val input=s.optJSONObject("lastInput")
            val at=selection.optLong("receiptAt",0).takeIf{it>0}
                ?:input?.takeIf{it.optString("purpose")=="plan_theme"&&
                    it.optInt("pid",f.pid)==f.pid&&it.optLong("generation",selection.optLong("generation"))==selection.optLong("generation")&&
                    (it.optBoolean("delivered")||it.optString("reason")=="game_frames_stalled"||
                        it.has("attempted")&&!it.optBoolean("attempted"))}?.optLong("at")
            if(at!=null&&at>=selection.optLong("at")&&f.elapsed>at&&now-at>=1800&&
                f.generation>selection.optLong("generation")&&!f.raw.optBoolean("truncated")&&
                !f.raw.optBoolean("touchActive")&&!f.raw.optBoolean("displayTransition")&&
                !s.has("themeRefreshTx")&&!s.has("pending")) {
                // The same picker and still-unselected card prove that this reversible
                // gesture did not select anything. Retry once from fresh geometry.
                if(selection.optInt("attempts")>=2)return CruisePlanRunner.stop(s,"卡包尚未选中，已暂停")
                s.remove("planNavigation")
            } else return CruisePlanRunner.waitOrPause(s,now,"等待卡包选中")
        }
        val drag=dragDistance(best.first,best.second,f.height)
            ?:return CruisePlanRunner.waitOrPause(s,now,"等待卡包布局就绪")
        return CruisePlanRunner.send(s,f,best.second,"选择主题包",now,"plan_theme")?.copy(dragY=drag)?.also {
            s.put("themeSelection",JSONObject().put("visit",gestureVisit).put("theme",best.first.optInt("theme"))
                .put("pid",f.pid).put("control",best.second.id)
                .put("at",now).put("generation",f.generation).put("attempts",if(sameSelection)requireNotNull(selection).optInt("attempts")+1 else 1))
        }
    }
}
