package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Per-sinner support pools. A selected combatant, including a late reserve, is never a candidate. */
internal object CruiseBench {
    const val KEY="mirrorBench"
    const val ROUND="mirrorBenchRound"

    fun ids(team:JSONObject):List<Int> {
        if(!team.has(KEY))return emptyList()
        val rows=requireNotNull(team.optJSONArray(KEY)){"星光替补格式错误"}
        require(rows.length()<=12*99){"星光替补数量异常"}
        val seen=mutableSetOf<Int>()
        return List(rows.length()){i->
            val value=rows.opt(i)
            val id=rows.optInt(i)
            require((value is Int||value is Long&&value==id.toLong())&&CruiseSinners.index(id)!=null&&
                id%100>0&&seen.add(id)){"星光替补人格错误或重复"}
            id
        }
    }
    fun active(team:JSONObject):Set<Int> = CruiseSinners.order(team)?.toSet()
        ?:CruiseTeamChanges.known(CruiseTeams.displayCode(team))?.deployment?.map{it.sinner-1}?.toSet()
        ?:(0..11).toSet()

    fun validate(team:JSONObject):List<Int> {
        val ids=ids(team)
        if(ids.isEmpty())return ids
        val active=active(team)
        require(active.isNotEmpty()&&ids.none{CruiseSinners.index(it) in active}){"参战罪人不能同时参加星光替补轮换"}
        require(CruiseTeamChanges.known(CruiseTeams.displayCode(team))!=null){"请先同步完整编队"}
        return ids
    }

    fun withPool(source:JSONObject,pool:List<Int>):JSONObject=JSONObject(source.toString()).apply {
        if(pool.isEmpty())remove(KEY) else put(KEY,JSONArray(pool))
        validate(this)
    }

    // Other slots and equipment must match exactly. A manually changed main
    // identity or a candidate outside this team is still an external edit.
    fun variant(team:JSONObject,base:Formation,seen:Formation):Boolean {
        if(!team.has(KEY))return false
        val allowed=runCatching{validate(team).toSet()}.getOrNull()?:return false
        if(allowed.isEmpty())return false
        val actual=seen.active.sortedBy{it.order}.map{it.sinner-1}
        val order=CruiseSinners.order(team)?:base.deployment.map{it.sinner-1}
        if(seen.members.map{it.order}!=base.members.map{it.order} &&
            (actual.isEmpty()||actual!=order.take(actual.size)))return false
        return base.members.zip(seen.members).all{(a,b)->
            a.sinner==b.sinner&&a.egos==b.egos&&(a.identity==b.identity||b.identity in allowed)
        }
    }

    /** Use the game's total, then rested charges, then cycle through the user's order on ties. */
    fun choose(pool:List<Int>,current:Int,inventory:JSONObject):Int? {
        val candidates=pool.filter{CruiseInventory.owned(inventory,it)==true}
        if(candidates.size<=1)return candidates.singleOrNull()
        val start=(candidates.indexOf(current)+1)%candidates.size
        val ordered=candidates.drop(start)+candidates.take(start)
        val points=ordered.associateWith {
            CruiseStarlight.points(inventory,it)?.takeIf{p->p.optInt("rest",-1)>=0}?:return null
        }
        return ordered.maxWithOrNull(compareBy<Int>{points.getValue(it).getInt("starlight")}
            .thenBy{points.getValue(it).getInt("rest")})
    }

    // Called only on the unlocked roster of a new Mirror. Freeze before the first
    // input so a changed highlight, app restart or a fresh rest sample cannot re-roll it.
    fun prepare(s:JSONObject,f:CruiseFrame,now:Long):Boolean {
        val team=s.optJSONObject("teamSnapshot")?:return true
        if(!team.has(KEY))return true
        fun waitFor(label:String):Boolean {CruisePlanRunner.waitOrPause(s,now,label);return false}
        fun stop(label:String):Boolean {CruisePlanRunner.stop(s,label);return false}
        val slot=team.optInt("_gameFormationId",-1)
        if(slot !in 0..39)return stop("请先同步这支队伍，再使用星光替补")
        val row=CruiseTeamChanges.row(f.raw.optJSONArray("formations"),slot)
            ?:return waitFor("正在核对星光替补所在的编队")
        val current=row.getString("code")
        val frozen=s.optJSONObject(ROUND)
        if(frozen!=null) {
            if(frozen.optInt("slot",-1)!=slot || team.optString("team_code")!=frozen.optString("code"))
                return stop("本轮替补编队已变化，请重新核对队伍")
            if(!CruiseTeamBinding.sameCode(current,frozen.optString("before"))&&
                !CruiseTeamBinding.sameCode(current,frozen.optString("code"))&&
                !CruiseTeamChanges.deploymentOnly(team,current))return stop("游戏编队已被修改，未覆盖")
            return true
        }
        val choices=runCatching{validate(team)}.getOrElse{return stop(it.message?:"请重新配置星光替补")}
        if(choices.isEmpty())return true
        if(!CruiseStarlight.fresh(f))return waitFor("正在读取本局人格星光")
        val inventory=f.raw.getJSONObject("inventory")
        val owned=CruiseInventory.portraits(inventory).owned?:return waitFor("正在核对已拥有人格")
        val code=team.optString("team_code")
        val base=CruiseTeamChanges.known(code.ifEmpty{team.optString("_gameCode")})
            ?:return stop("请同步完整编队后重新设置星光替补")
        val before=CruiseTeamChanges.known(current)?:return waitFor("正在读取当前编队")
        if(!CruiseTeamBinding.sameCode(current,team.optString("_gameCode"))&&
            !variant(team,base,before))return stop("游戏编队已被修改，未覆盖")
        val pools=choices.groupBy{it/100-100}
        val members=base.members.map{m->
            val pool=pools[m.sinner]?:return@map m
            if(pool.none{it in owned})return stop(CruiseSinners.names[m.sinner-1]+"没有已拥有的星光替补，请更换或取消")
            val pick=choose(pool,before.members[m.sinner-1].identity,inventory)
                ?:return waitFor("正在核对替补人格的休息加成")
            m.copy(identity=pick)
        }
        // The game records its last (possibly stage-limited) deployment in the
        // code. Preserve that ordering for an already compatible deck. A change
        // of deployment alone must not open the keyboard at the start of a run.
        val source=if(variant(team,base,before))before else base
        val target=source.members.zip(members).map { (old,picked)->old.copy(identity=picked.identity) }
        val next=if(target==before.members)current else FormationCode.write(source.copy(members=target))
        s.put(ROUND,JSONObject().put("slot",slot).put("before",current).put("base",code).put("code",next))
        team.put("team_code",next)
        s.remove("appliedTeamCode");s.remove("teamApplyWait");s.remove("teamCodeInput")
        return true
    }

    fun clear(s:JSONObject) {
        val round=s.remove(ROUND) as? JSONObject?:return
        val team=s.optJSONObject("teamSnapshot")?:return
        if(team.optInt("_gameFormationId",-1)==round.optInt("slot",-2)&&team.optString("team_code")==round.optString("code"))
            team.put("team_code",round.getString("base"))
        s.remove("executionSession")
    }
}
