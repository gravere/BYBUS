package com.example.limbuszhcn.automation

import org.json.JSONObject

internal object CruiseDaily {
    /** Revalidate the live entry, rather than backing out just because a task was paused. */
    fun resumeEntry(s:JSONObject,f:CruiseFrame,panel:JSONObject,step:AutomationStep,now:Long):Boolean {
        if(s.has("planTransaction")||s.has("expectedBattleEntry"))return false
        val exp=step.job==AutomationJob.Experience
        val stage=selected(f,exp,step.options.optInt("stageNumber",1))?:return false
        if(panel.optString("dailyKind")!=(if(exp)"exp" else "thread") ||
            !stage.optBoolean("unlocked")||panel.optInt("stage",-1)!=stage.optInt("stage",-2))return false
        val batch=batch(step.count-s.optInt("completedInStep"),step.options.optBoolean("continuous"),
            counter(f,stage),stage,step.options.optInt("batchCount"))?:return false
        val cost=totalCost(stage,batch)?:return false
        val maximum=s.getJSONObject("plan").optInt("maxModules")
        if(cost+s.optInt("modulesUsed").toLong()>maximum)return false
        rememberEntry(s,f,stage,cost,batch,now)
        return true
    }
    fun open(s:JSONObject,f:CruiseFrame,exp:Boolean,now:Long):CruiseBattle.Action? {
        if(!exp)CruisePlanRunner.data(f,"MainUI.ThreadDungeonItem").mapNotNull{CruisePlanRunner.button(f,it,"enter")}.singleOrNull()?.let {
            return CruisePlanRunner.send(s,f,it,"查看今日纺锤采光",now)
        }
        val tab=f.controls.singleOrNull{it.path.endsWith(if(exp)"/[Button]Exp" else "/[Button]Thread")}
        if(tab!=null)return CruisePlanRunner.send(s,f,tab,"打开${if(exp)"经验" else "纺锤"}采光",now)
        return CruisePlanRunner.goDrive(s,f,"daily",now)
    }
    private const val EXP="MainUI.ExpDungeonItem"
    private const val THREAD="MainUI.ThreadDungeonSelectStageButton"
    fun hasStages(f:CruiseFrame)=f.models(EXP).isNotEmpty() || f.models(THREAD).isNotEmpty()
    fun stages(f:CruiseFrame,exp:Boolean)=CruisePlanRunner.data(f,if(exp)EXP else THREAD)
        .filter{!it.optBoolean("skip")&&it.optInt("stage")>0}.sortedBy{it.optInt("stage")}

    fun number(stage:JSONObject,exp:Boolean):Int? = if(exp)
        CruisePlanRunner.plainNumber(stage.optString("numberText"))
        else stage.optInt("index",-1).takeIf{it>=0}?.plus(1)
    fun selected(f:CruiseFrame,exp:Boolean,number:Int):JSONObject? {
        // Visible cards can be only a scrolled subset. Their list position is not
        // the game's stage number and must never authorize another stage.
        return stages(f,exp).singleOrNull{number(it,exp)==number}
    }

    fun counter(f:CruiseFrame,stage:JSONObject):JSONObject? {
        val rows=CruisePlanRunner.data(f,"MainUI.ContMineCounterUI")
        val bound=stage.optInt("counter")
        if(bound!=0)return rows.singleOrNull{it.optInt("instance")==bound}
        if(stage.optString("type")=="MainUI.ThreadDungeonSelectStageButton") {
            val popup=CruisePlanRunner.data(f,"MainUI.ThreadDungeonCheckPopup").singleOrNull {p->
                val ids=p.optJSONArray("stages")
                ids!=null&&(0 until ids.length()).any{ids.optInt(it)==stage.optInt("instance")}
            }
            popup?.optInt("counter")?.takeIf{it!=0}?.let {id->rows.singleOrNull{it.optInt("instance")==id}?.let{return it}}
        }
        val transform=stage.optInt("transform")
        return rows.singleOrNull {c->val a=c.optJSONArray("ancestors")
            transform!=0 && a!=null && (0 until a.length()).any{a.optInt(it)==transform}}
    }
    fun reveal(s:JSONObject,f:CruiseFrame,target:Int,now:Long):CruiseBattle.Action? {
        val panel=CruisePlanRunner.data(f,"MainUI.ExpDungeonUIPanel").singleOrNull()
            ?:return CruisePlanRunner.waitOrPause(s,now,"等待采光关卡列表")
        val scroll=f.controls.singleOrNull{it.role=="daily_scroll"}
            ?:return CruisePlanRunner.waitOrPause(s,now,"等待采光列表就绪")
        val visible=stages(f,true).filter{CruisePlanRunner.button(f,it,"enter")!=null}.mapNotNull{number(it,true)}
        if(visible.isEmpty())return CruisePlanRunner.waitOrPause(s,now,"等待关卡显示")
        val direction=when { target<visible.min()->.28;target>visible.max()->-.28;else->return CruisePlanRunner.waitOrPause(s,now,"等待所选关卡就绪") }
        val position=panel.optDouble("position",Double.NaN)
        if(!position.isFinite())return CruisePlanRunner.stop(s,"未读到采光列表位置")
        if(direction>0&&position<=.001 || direction<0&&position>=.999)
            return CruisePlanRunner.stop(s,"游戏中没有所选关卡，请调整后重新开始")
        val key="${f.pid}:$target:${(position*1000).toInt()}"
        if(s.optString("dailyScrollState")!=key){s.put("dailyScrollState",key);s.remove("planNavigation")}
        return CruisePlanRunner.send(s,f,scroll,"查看第 $target 关",now,"plan_scroll_daily")?.copy(dragX=direction)
    }

    fun batch(remaining:Int,continuous:Boolean,counter:JSONObject?,stage:JSONObject,requested:Int=0):Int? {
        if(remaining<=0)return null
        if(!continuous)return 1
        val max=counter?.optInt("maxCount",-1)?.takeIf{it>0}?:stage.optInt("maxCount",-1)
        val min=counter?.optInt("minCount",-1)?.takeIf{it>0}?:stage.optInt("minCount",-1)
        if(min<1||max<min||max>1000)return null
        if(requested<0)return null
        val count=minOf(remaining,max,requested.takeIf{it>0}?:max)
        return count.takeIf{it>=min}
    }

    fun totalCost(stage:JSONObject,batch:Int):Int? {
        if(batch !in 1..1000 || stage.optInt("count",-1)!=batch || !stage.optBoolean("usesModules"))return null
        val unit=stage.optInt("unitCost",-1)
        val shown=stage.optInt("cost",-1)
        val total=unit.toLong()*batch
        if(unit<=0 || total !in 1..Int.MAX_VALUE.toLong())return null
        // RequiredItemUI retains the base value while SetProgressCount changes its text.
        // Cross-check the visible numeric total for both modes when the observer supplies it.
        if(stage.has("costText")) {
            val text=stage.optString("costText").replace(Regex("<[^>]+>"),"").trim().removePrefix("-").trim()
            val displayed=CruisePlanRunner.plainNumber(text)
            return total.toInt().takeIf{displayed?.toLong()==total && (shown==unit || shown.toLong()==total)}
        }
        // Older snapshots lack the text field; only the proven Thread per-run contract applies.
        val perRun=stage.optString("type")=="MainUI.ThreadDungeonSelectStageButton" && !stage.optBoolean("skip")
        return total.toInt().takeIf{shown.toLong()==total || perRun&&shown==unit}
    }

    fun rememberEntry(s:JSONObject,f:CruiseFrame,stage:JSONObject,cost:Int,batch:Int,now:Long) {
        // The selection popup is hidden on formation. Preserve only its verified price
        // evidence for this entry, not a reusable catalogue price or an energy conversion.
        val evidence=JSONObject()
        for(key in listOf("type","stage","unlocked","skip","count","unitCost","cost","costText","usesModules"))
            if(stage.has(key))evidence.put(key,stage.get(key))
        s.put("selectedCost",cost).put("selectedStage",stage.getInt("stage")).put("selectedAt",now)
            .put("selectedPid",f.pid).put("selectedBatch",batch)
            .put("dailyEntryProof",JSONObject().put("entry",evidence).put("pid",f.pid)
                .put("capturedAt",f.elapsed).put("selectedAt",now).put("planStep",s.optInt("planStep"))
                .put("completed",s.optInt("completedInStep"))
                .put("number",number(stage,stage.optString("type")==EXP)))
    }

    fun entryStillMatches(s:JSONObject?,f:CruiseFrame,stage:Int,cost:Int,exp:Boolean,batch:Int,now:Long):Boolean {
        val proof=s?.optJSONObject("dailyEntryProof")?:return false
        val entry=proof.optJSONObject("entry")?:return false
        val captured=proof.optLong("capturedAt",-1)
        val selected=proof.optLong("selectedAt",-1)
        if(proof.optInt("pid")!=f.pid || s.optInt("selectedPid")!=f.pid ||
            proof.optInt("planStep",-1)!=s.optInt("planStep") || selected!=s.optLong("selectedAt") ||
            captured<s.optLong("inputEpochStartedAt",s.optLong("startedElapsed")) ||
            now-captured !in 0..180_000 || f.elapsed<captured || selected !in captured..now ||
            (f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0)>selected)return false
        return s.optInt("selectedStage")==stage && s.optInt("selectedCost")==cost && s.optInt("selectedBatch")==batch &&
            entry.optString("type")== (if(exp)"MainUI.ExpDungeonItem" else "MainUI.ThreadDungeonSelectStageButton") &&
            entry.optInt("stage",-1)==stage && entry.optBoolean("unlocked") && !entry.optBoolean("skip") &&
            totalCost(entry,batch)==cost
    }

    fun setCount(s:JSONObject,f:CruiseFrame,stage:JSONObject,target:Int,now:Long):CruiseBattle.Action? {
        val c=counter(f,stage)?:return CruisePlanRunner.waitOrPause(s,now,"等待连续运行选项加载")
        val current=c.optInt("count",-1)
        val open=c.optBoolean("openState")
        if(current<1 || !open && stage.optInt("count",-1)!=current)
            return CruisePlanRunner.waitOrPause(s,now,"等待连续次数同步")
        if(current==target && !open)return null
        val signature="${f.pid}:${c.optInt("instance")}:$current:${c.optBoolean("openState")}:$target"
        if(s.optString("dailyCounterState")!=signature){s.put("dailyCounterState",signature);s.remove("planNavigation")}
        val field=when {
            !open || current==target->"toggle"
            target==c.optInt("minCount")->"minimum"
            target==c.optInt("maxCount")->"maximum"
            current<target->"increase"
            else->"decrease"
        }
        val button=CruisePlanRunner.button(f,c,field)?.takeIf{field!="toggle" || it.role=="daily_counter_toggle"}
        return CruisePlanRunner.send(s,f,button,"设置连续运行 · $target 次",now,"plan_counter")
    }
}
