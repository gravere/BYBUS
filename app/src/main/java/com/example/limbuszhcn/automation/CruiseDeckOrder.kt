package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import kotlin.math.abs

/**
 * A game formation id is a binding, never its visual position. Reorder live
 * deck toggles without copying team codes, editing equipment or opening a stage.
 */
internal object CruiseDeckOrder {
    const val KEY="teamOrder"
    const val RANK="_gameDisplayRank"
    const val PURPOSE="plan_order_formation"
    const val TOGGLE="MainUI.FormationUIDeckToggle"
    const val PANEL="MainUI.FormationUIPanel"
    const val DECK="MainUI.FormationUIDeckPanel"
    private const val READ="read"
    private const val SWAP="swap"
    private const val ALIGN="align"

    fun slot(p:AutomationProfile)=p.configuration.optInt("_gameFormationId",-1).takeIf {
        it in 0..39 && !p.configuration.optBoolean("_gameCreatePending")
    }
    fun rank(p:AutomationProfile)=p.configuration.optInt(RANK,-1).takeIf{it in 0..39}
    private fun key(p:AutomationProfile)=slot(p)?.let{"game:$it"}?:"local:${p.id}"
    fun choices(all:List<AutomationProfile>)=all.filter(CruiseTeamBinding::real).distinctBy(::key)

    /** Group related task variants and preserve the relative order inside each group.
     * Weight files and unbound imports do not slide into game slots. */
    fun sorted(all:List<AutomationProfile>,order:List<Int>):List<AutomationProfile>{
        require(order.distinct().size==order.size && order.all{it in 0..39})
        val ranks=order.withIndex().associate{it.value to it.index}
        fun tracked(p:AutomationProfile)=p.kind!=AalcImportKind.ThemeWeights && slot(p) in ranks
        val queue=all.filter(::tracked).sortedBy{ranks[slot(it)]}.iterator()
        return all.map{p->if(!tracked(p))p else queue.next().let { moved->
            val pos=ranks.getValue(requireNotNull(slot(moved)))
            if(rank(moved)==pos)moved else moved.copy(configuration=JSONObject(moved.configuration.toString()).put(RANK,pos))
        }}
    }
    fun local(all:List<AutomationProfile>,from:String,to:String):List<AutomationProfile>{
        val real=all.filter(CruiseTeamBinding::real)
        val groups=real.groupBy(::key)
        val x=key(real.single{it.id==from})
        val y=key(real.single{it.id==to})
        require(x!=y){"两份任务共用同一支队伍"}
        val queue=groups.keys.flatMap{groups.getValue(when(it){x->y;y->x;else->it})}.iterator()
        val ids=real.mapTo(hashSetOf()){it.id}
        return all.map{if(it.id in ids)queue.next() else it}
    }
    /** A draft is only an ordering of trusted local ids, never a snapshot of user settings. */
    fun arrange(all:List<AutomationProfile>,ids:List<String>):List<AutomationProfile> {
        val original=choices(all)
        val source=original.associateBy{it.id}
        require(ids.size==original.size && ids.toSet()==source.keys){"队伍已变动，请重新打开排序"}
        val teams=all.filter(CruiseTeamBinding::real)
        val groups=teams.groupBy(::key)
        val wanted=ids.flatMap{groups.getValue(key(source.getValue(it)))}.iterator()
        val active=teams.mapTo(hashSetOf()){it.id}
        return all.map{if(it.id in active)wanted.next()else it}
    }
    fun publish(arranged:List<AutomationProfile>):JSONObject {
        val bound=arranged.filter{slot(it)!=null}
        val targets=if(bound.any{rank(it)==null})bound else {
            val basis=bound.sortedBy{rank(it)}
            bound.filterIndexed{i,p->slot(basis[i])!=slot(p)}
        }
        require(targets.size in 2..40){"游戏里的顺序已经一致"}
        return align(targets).put("layout",JSONArray(arranged.map{it.id}))
    }

    private fun hash(data:String)=MessageDigest.getInstance("SHA-256").digest(data.toByteArray())
        .joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
    private fun expected(p:AutomationProfile):JSONObject {
        val c=p.configuration
        val id=requireNotNull(slot(p)){"请先同步到游戏"}
        val code=c.optString("_gameCode")
        require(CruiseTeamChanges.known(code)!=null && !c.has(CruiseTeamChanges.SAVED) && !CruiseTeamBinding.pending(p)){
            "请先处理队伍变更，再调整顺序"
        }
        return JSONObject().put("id",id).put("profile",p.id).put("code",hash(code)).put("rank",rank(p))
    }
    fun read()=JSONObject().put("mode",READ)
    fun swap(a:AutomationProfile,b:AutomationProfile):JSONObject {
        require(slot(a)!=null && slot(b)!=null && slot(a)!=slot(b)){"请选择两个不同的游戏栏位"}
        return JSONObject().put("mode",SWAP).put("targets",JSONArray().put(expected(a)).put(expected(b)))
    }
    fun align(all:List<AutomationProfile>):JSONObject {
        val bound=choices(all).filter{slot(it)!=null}
        require(bound.size>=2){"至少需要两支已同步的队伍"}
        return JSONObject().put("mode",ALIGN).put("targets",JSONArray(bound.map(::expected)))
    }
    fun checkLocal(plan:JSONObject,all:List<AutomationProfile>) {
        val targets=plan.getJSONArray("targets")
        require(targets.length() in 2..40)
        layout(plan)?.let { arrange(all,it) }
        val byId=all.associateBy{it.id}
        for(i in 0 until targets.length()) {
            val old=targets.getJSONObject(i)
            val p=requireNotNull(byId[old.getString("profile")]){"队伍已删除"}
            val current=expected(p)
            require(current.getInt("id")==old.getInt("id") && current.getString("code")==old.getString("code")
                && current.optInt("rank",-1)==old.optInt("rank",-1)){"队伍在编辑时发生变化，请重新读取"}
        }
    }
    fun layout(plan:JSONObject):List<String>?=plan.optJSONArray("layout")?.let { a->
        List(a.length()){a.getString(it)}
    }
    private fun list(a:JSONArray)=List(a.length()){a.getInt(it)}
    fun goal(plan:JSONObject,order:List<Int>):List<Int> {
        val rows=plan.getJSONArray("targets")
        val wanted=List(rows.length()){rows.getJSONObject(it).getInt("id")}
        require(wanted.distinct().size==wanted.size && order.containsAll(wanted))
        if(plan.optString("mode")==SWAP){
            require(wanted.size==2)
            return order.map{when(it){wanted[0]->wanted[1];wanted[1]->wanted[0];else->it}}
        }
        require(plan.getString("mode")==ALIGN)
        val sequence=wanted.iterator()
        return order.map{if(it in wanted)sequence.next()else it}
    }
    /** An adjacent move has identical meaning for insert and swap style clients. */
    fun edge(order:List<Int>,target:List<Int>):Pair<Int,Int>? {
        require(order.size==target.size && order.toSet()==target.toSet() && order.distinct().size==order.size)
        val i=order.indices.firstOrNull{order[it]!=target[it]}?:return null
        val from=order.indexOf(target[i])
        return order[from] to order[from-1]
    }

    fun visual(f:CruiseFrame,rows:JSONArray):List<Int>? {
        val panel=f.models(PANEL).singleOrNull()?:return null
        if(panel.opt("battle")!=false || panel.has("start") || f.models(DECK).size!=1 ||
            f.raw.optBoolean("truncated") || f.raw.optBoolean("displayTransition") || f.raw.optBoolean("touchActive") ||
            f.raw.optJSONObject("battle")?.optBoolean("active")==true)return null
        val raw=f.models(TOGGLE)
        if(raw.size !in 2..40 || raw.size!=rows.length() || raw.any{ !it.optDouble("centerY").isFinite() ||
                it.optInt("select")==0 || it.optInt("formationId",-1) !in 0..39})return null
        val deck=raw.sortedBy{it.getDouble("centerY")}
        if(deck.zipWithNext().any{(x,y)->y.getDouble("centerY")-x.getDouble("centerY")<2.0})return null
        val order=deck.map{it.getInt("formationId")}
        if(order.distinct().size!=order.size || order.toSet()!=(0 until rows.length()).map{rows.optJSONObject(it)?.optInt("id",-1)}.toSet())return null
        return order
    }
    private fun wait(s:JSONObject,tx:JSONObject,now:Long,reason:String):CruiseBattle.Action? {
        if(!tx.has("waiting"))tx.put("waiting",now)
        if(now-tx.optLong("waiting")>=15_000) return stop(s,reason+"，请重新读取游戏编队")
        s.put("label",reason)
        return null
    }
    private fun stop(s:JSONObject,reason:String):CruiseBattle.Action? {
        s.put("status","ended").put("orderInterrupted",true).put("label",reason)
        s.remove(KEY);s.remove("planNavigation");s.remove("teamReveal")
        return null
    }

    fun next(s:JSONObject,f:CruiseFrame,now:Long,library:AutomationStore):CruiseBattle.Action? {
        val tx=s.optJSONObject(KEY)?:return null
        val reading=tx.optString("mode")==READ
        val rows=CruiseTeamSync.freshRows(s,f.raw)
        if(!s.optBoolean("syncOnly") || s.has("plan"))return stop(s,"同步任务已变动，未触碰游戏队伍")
        // Unity briefly builds a stage-like formation panel underneath the login
        // cover. A transient panel is neither authority to start a battle nor proof
        // that the player entered one. Do not navigate, tap, or cache its roster.
        val battle=f.raw.optJSONObject("battle")
        val gate=f.models(PANEL).any{it.opt("battle")==true || it.has("start")}
        if(gate || battle?.optBoolean("active")==true) {
            tx.remove("sample");tx.remove("viewAt")
            if(tx.has("expected") || battle?.optBoolean("active")==true && battle.optInt("controllerId")!=0 &&
                battle.optBoolean("turnKnown") && battle.optInt("round")>0)
                return stop(s,"请在非战斗的编队页调整顺序")
            if(!tx.has("stageAt"))tx.put("stageAt",now)
            if(now-tx.optLong("stageAt")>=15_000L)return stop(s,"等待非战斗编队页超时，未移动队伍")
            s.put("label","等待大厅和编队页就绪")
            return null
        }
        tx.remove("stageAt")
        fun sync(ranks:List<Int>?):CruiseBattle.Action? {
            if(CruiseTeamSync.update(s,rows,f.pid,now) { incoming->
                library.syncOrderedTeams(incoming,ranks){skipped->s.put("incompleteTeams",JSONArray(skipped))}
            }) {
                s.put("syncedSampleAt",f.raw.optLong("formationsAt"))
                if(ranks==null)s.put("label","已读取游戏编队，未读到完整顺序，保留原排序")
                s.remove(KEY)
            }
            return null
        }
        if(f.models(PANEL).isEmpty()) {
            if(tx.has("expected"))return stop(s,"游戏已离开编队页，已停止移动")
            // Formations arrive during login, often well before the lower menu.
            // Do not spend the opening budget on loading screens or pre-login UI.
            val menu=f.models("MainUI.LowerMenuButtonSlot").singleOrNull{it.has("formation")}
            val entry=CruisePlanRunner.button(f,menu,"formation")
            // The first background login can include a warm-looking menu under
            // the loading veil. Only a delivered menu tap starts its response clock.
            if(!tx.has("finding"))tx.put("finding",now)
            val receipt=s.optJSONObject("lastInput")
            if(entry!=null && receipt?.opt("delivered")==true && receipt.optString("purpose")=="plan_navigate" &&
                receipt.optInt("pid")==f.pid && receipt.optLong("at")>=tx.optLong("finding") &&
                s.optJSONObject("planNavigation")?.optInt("id")==entry.id && !tx.has("openAt"))tx.put("openAt",now)
            if(tx.has("openAt") && now-tx.optLong("openAt")>30_000L ||
                CruiseWaitClock.elapsed(s,tx.optLong("finding"),now)>CruiseWaitClock.RESPONSE_LIMIT) {
                return if(reading && rows!=null)sync(null) else stop(s,"未打开游戏编队页，请打开后重试")
            }
            return CruiseTeamSync.navigate(s,f,now)
        }
        if(rows==null)return wait(s,tx,now,"等待本次编队数据")
        val order=visual(f,rows)
        if(order==null){
            if(!tx.has("viewAt"))tx.put("viewAt",now)
            if(reading && now-tx.optLong("viewAt")>4500L)return sync(null)
            return wait(s,tx,now,"等待游戏编队顺序")
        }
        val captured=f.raw.optLong("capturedElapsed",f.elapsed)
        if(captured<=0 || now-captured !in 0..2000 || f.pid<=0)return null
        val snapshot=order.joinToString(",")
        val manual=f.raw.optJSONObject("lastUserInput")?.optLong("at")?:0L
        if(tx.has("pid") && (f.pid!=tx.getInt("pid") || manual>tx.optLong("manual") ||
                f.raw.optLong("displayEpoch")!=tx.optLong("display")))
            return stop(s,"游戏窗口或手动操作发生变化，已停止移动")
        if(tx.optString("sample")!=snapshot || captured-tx.optLong("sampleAt")>2500L) {
            tx.put("sample",snapshot).put("sampleAt",captured)
            s.put("label","核对游戏编队顺序")
            return null
        }
        if(captured-tx.optLong("sampleAt")<220L)return null
        if(reading)return sync(order)
        val indexed=(0 until rows.length()).associate{rows.getJSONObject(it).let { row->row.getInt("id") to row }}
        val selected=CruiseTeamSelection.selected(f)?:return wait(s,tx,now,"等待当前队伍")
        val proof=hash(indexed.toSortedMap().values.joinToString("\n"){row->
            "${row.optInt("id")} ${row.optString("code")} ${row.optJSONArray("nameParts")}"
        })
        if(!tx.has("expected")){
            val targets=tx.getJSONArray("targets")
            for(i in 0 until targets.length()){
                val t=targets.getJSONObject(i)
                val row=indexed[t.optInt("id")]?:return stop(s,"游戏栏位已变化，请重新同步")
                if(row.optString("rosterCheck")=="conflict" || hash(row.optString("code"))!=t.optString("code") ||
                    t.has("rank")&&order.indexOf(t.optInt("id"))!=t.optInt("rank"))
                    return stop(s,"游戏编队已变化，请先从游戏读取")
            }
            tx.put("before",JSONArray(order)).put("expected",JSONArray(order)).put("goal",JSONArray(goal(tx,order)))
                .put("proof",proof).put("pid",f.pid).put("display",f.raw.optLong("displayEpoch"))
                .put("manual",manual).put("selected",selected)
        }
        val original=tx.getInt("selected")
        val last=tx.optInt("current",original)
        val source=tx.optJSONObject("move")?.optInt("source",-1)
        // Long-pressing a preset can also select it. Accept exactly this change
        // from our own request, then return to the original deck at the end.
        if(tx.optString("proof")!=proof || selected!=last && selected!=source &&
            !(tx.has("restoreAt") && selected==original))
            return stop(s,"队伍内容或当前编队已变动，已停止移动")
        val expected=list(tx.getJSONArray("expected"))
        if(order!=expected) {
            val old=tx.optJSONArray("from")
            if(old==null || order!=list(old))return stop(s,"游戏顺序已变化，请重新读取")
            if(now-tx.optLong("issuedAt")<6_000)return wait(s,tx,now,"等待游戏保存换位")
            // No movement: restore the user's selection but never replay the drag.
            tx.put("unchanged",true).put("expected",old)
        }
        if(tx.has("from")){
            if(captured<tx.optLong("issuedAt")+950L)return null
            tx.put("current",selected)
            tx.remove("from");tx.remove("move");tx.remove("waiting");s.remove("planNavigation")
        }
        val edge=if(tx.optBoolean("unchanged"))null else edge(order,list(tx.getJSONArray("goal")))
        if(edge==null) {
            if(selected!=original) {
                if(tx.has("restoreAt"))return wait(s,tx,now,"等待选回原编队")
                val button=CruiseTeamSelection.control(f,original)
                    ?: return CruiseTeamSelection.reveal(s,f,original,now)
                val restore=CruisePlanRunner.send(s,f,button,"正在选回原编队",now,"plan_team_select")?:return null
                tx.put("restoreAt",captured).remove("sample")
                return restore
            }
            if(tx.optBoolean("unchanged"))return stop(s,"游戏未保存本次换位，原编队已选回")
            return try {
                library.applyGameOrder(tx,order)
                s.put("status","done").put("completionPid",f.pid).put("syncedSampleAt",f.raw.optLong("formationsAt"))
                    .put("label","已同步队伍顺序，编队内容已核对")
                s.remove(KEY);s.remove("planNavigation")
                null
            } catch(_:IllegalArgumentException) {stop(s,"本机队伍有变动，请重新同步")}
        }
        val first=CruiseTeamSelection.control(f,edge.first)
        val second=CruiseTeamSelection.control(f,edge.second)
        if(first==null || second==null) {
            val missing=if(first==null)edge.first else edge.second
            return CruiseTeamSelection.reveal(s,f,missing,now)
        }
        // Unity changes the insertion index only after crossing the target
        // centre. Finishing at the centre itself snaps back to the old rank.
        // Release a quarter pitch beyond, still inside that same adjacent row.
        val drop=second.y+(second.y-first.y)*.25
        val view=f.models(DECK).single()
        if(drop<=view.optDouble("scrollTop")+2 || drop>=view.optDouble("scrollBottom")-2)
            return CruiseTeamSelection.reveal(s,f,edge.second,now,margin=abs(first.y-second.y)*.27+2)
        val delta=(drop-first.y)/f.height
        if(!delta.isFinite()||abs(delta) !in .015..0.34 || abs(first.x-second.x)>f.width*.035 ||
            f.controls.any{it.path.contains("Popup",true) && !it.path.contains("FormationUIDeckToggle",true)})
            return wait(s,tx,now,"等待两个编队栏位就绪")
        val revision="$snapshot:${first.id}:${second.id}:${first.y.toInt()}:${second.y.toInt()}"
        if(tx.optString("revision")!=revision) {
            tx.put("revision",revision).put("revealAt",captured)
            return null
        }
        if(captured<=tx.optLong("revealAt"))return null
        val action=CruisePlanRunner.send(s,f,first,"调换队伍位置",now,PURPOSE)?:return null
        tx.put("from",JSONArray(order)).put("expected",JSONArray(order.map{when(it){edge.first->edge.second;edge.second->edge.first;else->it}}))
            .put("move",JSONObject().put("source",edge.first).put("destination",edge.second)
                .put("origin",first.id).put("target",second.id).put("epoch",f.raw.optLong("displayEpoch")))
            .put("issuedAt",now).put("waiting",now)
        tx.remove("sample");tx.remove("revision")
        s.remove("teamReveal")
        return action.copy(dragY=delta)
    }
}
