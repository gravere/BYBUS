package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Apply the frozen explicit team through the normal formation UI, then verify participants. */
internal object CruiseFormation {
    private fun portraits(f:CruiseFrame)=CruisePlanRunner.data(f,"MainUI.FormationPersonalityUI")
        .filter{it.optBoolean("hasData")}

    private fun daily(m:JSONObject)=when(m.optString("dailyKind")) {
        "exp","thread"->true
        else->false
    }

    private fun hasDailyBench(m:JSONObject):Boolean {
        if(!daily(m)||m.opt("battle")!=true||m.optBoolean("mirrorFormation"))return false
        // A new stage must explicitly support chain participation. Older snapshots
        // without the getter can only authorize the larger total reported by the panel.
        return when(m.opt("dailyBatonPass")) {
            true->true
            null->m.optInt("maximum")>m.optInt("activeMaximum")
            else->false
        }
    }

    private fun maximum(m:JSONObject):Int {
        val total=m.optInt("maximum",-1)
        val active=m.optInt("activeMaximum",-1)
        if(!daily(m)||active !in 1..12||total !in 1..12)return total
        if(!hasDailyBench(m))return minOf(total,active)
        // Some versions print 7/7 even with a reserve line. A distinct total
        // (including a smaller-than-twelve limit) always wins over this fallback.
        return if(total==active && m.opt("dailyBatonPass")==true)12 else total
    }

    // A chain label can describe only the front line. Never use the cached deck
    // size for this: cross-check the typed roster, distinct slots and their order.
    internal fun verifiedCount(m:JSONObject,items:List<JSONObject>):Int? {
        val count=items.count{it.optBoolean("selected")}
        if(m.has("dataSelectedCount")&&m.optInt("dataSelectedCount",-1)!=count)return null
        val active=m.optInt("activeMaximum",-1)
        val chain=hasDailyBench(m)
        val exact=m.optInt("selectedCount",-1)==count
        if(exact && !m.has("frontSelectedCount") && !(chain&&count>active))return count
        if(m.opt("battle")!=true||m.optInt("dataSelectedCount",-1)!=count||
            active !in 1..12||count>maximum(m)||items.size!=12)return null
        if(chain) {
            if(m.has("frontSelectedCount")){
                if(m.has("selectedCount")||m.optInt("frontSelectedCount",-1)!=minOf(active,count))return null
            } else if(!exact&&(m.optInt("maximum")!=active||count<=active||m.optInt("selectedCount",-1)!=active))return null
            if(items.any{it.opt("selected") !is Boolean||it.opt("blocked") !is Boolean}||
                items.mapNotNull{CruiseSinners.index(it.optInt("identity"))}.distinct().size!=12)return null
        } else if(daily(m)||m.opt("mirrorFormation")!=true||m.opt("showDeck")!=false||
            active>=count||m.optInt("frontSelectedCount",-1)!=active||m.has("selectedCount"))return null
        val selected=ordered(items)?:return null
        if(selected.any{it.opt("blocked")!=false}||selected.map{it.optInt("order")}!=(1..count).toList()||
            selected.mapNotNull{CruiseSinners.index(it.optInt("identity"))}.distinct().size!=count)return null
        return count
    }
    // Don't let an incomplete encounter default to the entire saved deck.
    // Use the same proof before changing the lineup and before accepting Start.
    private fun awaitingGuideRoster(s:JSONObject,f:CruiseFrame,m:JSONObject,items:List<JSONObject>):Boolean {
        if(MirrorGuide.active(s)==null || m.opt("battle")==false)return false
        val step=s.optJSONObject("plan")?.optJSONArray("steps")?.optJSONObject(s.optInt("planStep"))
        if(step?.optString("job")!="Mirror")return false
        return m.opt("mirrorFormation")!=true || m.opt("battle")!=true || m.opt("showDeck")!=false ||
            CruisePlanRunner.data(f,"MainUI.FormationUIPanel").size!=1 ||
            items.size!=12 || items.any{it.opt("blocked") !is Boolean || it.opt("selected") !is Boolean} ||
            items.mapNotNull{CruiseSinners.index(it.optInt("identity"))}.toSet().size!=12
    }
    private fun target(s:JSONObject,f:CruiseFrame,m:JSONObject):Int? {
        val items=portraits(f)
        val maximum=maximum(m)
        if(maximum !in 1..12||items.isEmpty()||items.size>12||items.any{!it.has("selected")||!it.has("blocked")})return null
        if(awaitingGuideRoster(s,f,m,items))return null
        verifiedCount(m,items)?:return null
        desired(s,f,maximum)?.let {wanted->
            if(wanted.any{id->items.none{it.optInt("identity")==id}})return null
            return wanted.size
        }
        return minOf(maximum,items.count{it.optBoolean("selected")||(!it.optBoolean("blocked")&&CruisePlanRunner.button(f,it,"select")!=null)})
    }
    private fun desired(s:JSONObject,f:CruiseFrame,maximum:Int):List<Int>? {
        if(maximum !in 1..12)return null
        val team=s.optJSONObject("teamSnapshot")?:JSONObject()
        val items=portraits(f)
        // Select from the entire saved priority list before applying this encounter's
        // cap. A fallen/restricted member must not displace a later selected reserve.
        val saved=CruiseSinners.identities(team,items,12)
        val formation=CruisePlanRunner.data(f,"MainUI.FormationUIPanel").singleOrNull()
        val step=s.optJSONObject("plan")?.optJSONArray("steps")?.optJSONObject(s.optInt("planStep"))
        val guide=MirrorGuide.active(s)
        val supports=if(step?.optString("job")=="Mirror"&&team.has(CruiseBench.KEY))
            CruiseBench.ids(team).mapNotNull{CruiseSinners.index(it)}.toSet() else emptySet()
        if(guide!=null && step?.optString("job")=="Mirror" && formation?.optBoolean("mirrorFormation")==true &&
            items.size==12 && items.all{it.has("blocked")} && items.mapNotNull{CruiseSinners.index(it.optInt("identity"))}.toSet().size==12) {
            val visible=items.filterNot{it.getBoolean("blocked")||CruiseSinners.index(it.optInt("identity")) in supports}.map{it.getInt("identity")}
            if(formation.optBoolean("battle") && formation.opt("showDeck")==false)
                return guide.deployment(saved.orEmpty(),visible,maximum,formation,
                    step.optJSONObject("options")?.optJSONObject("strategy")?.opt("rabbitReserve")==true)
            if(!formation.optBoolean("battle"))return (saved.orEmpty()+visible).distinct().filter{it in visible}.take(maximum)
        }
        val wanted=saved?:return null
        if(step?.optString("job")=="Mirror"&&formation?.optBoolean("battle")==true&&
            formation.optBoolean("mirrorFormation")&&formation.has("showDeck")&&!formation.getBoolean("showDeck")&&
            items.size==12&&items.all{it.has("blocked")}) {
            val available=wanted.filter{id->items.single{it.optInt("identity")==id}.getBoolean("blocked").not()}
            if(available.firstOrNull()==10212&&formation.optBoolean("ordinaryNode")&&
                SmartCombo.singleStarter(formation,items.single{it.optInt("identity")==10212},
                    HelmFloor.deployment(s)))return listOf(10212)
            return if(step.optJSONObject("options")?.optJSONObject("strategy")?.optBoolean("useAvailableSubstitutes")==true)
                CruiseSinners.withAvailableSubstitutes(wanted,items.map{item->
                    if(CruiseSinners.index(item.optInt("identity")) in supports)JSONObject(item.toString()).put("blocked",true)
                    else item
                }).take(maximum)
            else available.take(maximum)
        }
        return wanted.take(maximum)
    }
    private fun ordered(items:List<JSONObject>):List<JSONObject>? {
        val selected=items.filter{it.optBoolean("selected")}
        if(selected.any{!it.has("order")}||selected.map{it.optInt("order")}.distinct().size!=selected.size)return null
        return selected.sortedBy{it.optInt("order")}
    }
    // In a chain battle, reserves have no opening action slots. Use the same
    // verified front-line cap and deployment order as the Start decision.
    fun dailyFront(f:CruiseFrame):List<Int>? {
        val panel=f.models("MainUI.FormationUIPanel").singleOrNull()?:return null
        if(!daily(panel)||panel.opt("battle")!=true||panel.optBoolean("mirrorFormation"))return null
        val items=portraits(f)
        val count=verifiedCount(panel,items)?.takeIf{it in 1..12}?:return null
        val active=panel.optInt("activeMaximum",-1)
        val front=if(hasDailyBench(panel))minOf(count,active) else count
        if(front<1 || active in 1 until front)return null
        val selected=items.filter{it.optBoolean("selected")}
        val first=if(front==count)selected else ordered(selected)?.take(front)?:return null
        return first.map{it.optInt("identity")}.takeIf{ids->ids.all{it>0} && ids.distinct().size==front}
    }

    fun ready(s:JSONObject,f:CruiseFrame,m:JSONObject):Boolean {
        if(s.optString("status")=="paused"||!CruiseTeamApply.matches(s,f))return false
        val target=runCatching{target(s,f,m)}.getOrNull()?:return false
        val wanted=runCatching{desired(s,f,maximum(m))}.getOrNull()
        if(wanted!=null&&ordered(portraits(f))?.map{it.optInt("identity")}!=wanted)return false
        val ready=target>0&&verifiedCount(m,portraits(f))==target&&m.optBoolean("canStart")
        if(ready){
            s.remove("teamApplyWait");s.remove("appliedTeamCode")
            if(MirrorGuide.active(s)==MirrorGuide.Rabbit&&m.opt("battle")==true&&m.opt("mirrorFormation")==true) {
                s.put("rabbitLineup",JSONObject().put("generation",f.generation)
                    .put("stage",m.optInt("stage",-1)).put("verified",target)
                    .put("ordinary",m.opt("ordinaryNode")==true).put("elite",m.opt("eliteBattle")==true))
            }
        }
        return ready
    }
    fun select(s:JSONObject,f:CruiseFrame,m:JSONObject,now:Long):CruiseBattle.Action? {
        if(!CruiseTeamApply.matches(s,f))return CruiseTeamApply.next(s,f,m,now)
        // The game can restore its party before refreshing the visible encounter formation.
        // Refresh once with a normal toggle, then let the ordinary ordered selection converge.
        val items=portraits(f)
        val dataCount=m.optInt("dataSelectedCount",-1)
        val limit=maximum(m)
        if(awaitingGuideRoster(s,f,m,items))return CruisePlanRunner.waitOrPause(s,now,"等待速刷出战名单同步")
        val selected=items.filter{it.optBoolean("selected")}
        s.put("formationCheck",JSONObject().put("maximum",limit).put("activeMaximum",m.optInt("activeMaximum",-1))
            .put("selected",selected.size).put("dataSelected",dataCount).put("displaySelected",m.optInt("selectedCount",-1))
            .put("dailyKind",m.optString("dailyKind")).put("dailyBatonPass",m.opt("dailyBatonPass"))
            .put("panelMaximum",m.optInt("maximum",-1)).put("frontSelected",m.optInt("frontSelectedCount",-1))
            .put("blocked",items.count{it.optBoolean("blocked")}).put("visible",items.size))
        // A saved mirror roster can exceed a daily stage's cap. Some game builds
        // suppress/clamp the label in this invalid state; the typed selected roster
        // still proves which surplus member to remove. Never use it to start a battle.
        if(limit in 1..12 && selected.size>limit && dataCount==selected.size && items.size<=12 &&
            items.all{it.has("selected")&&it.has("blocked")}) {
            val wanted=try{desired(s,f,limit)}catch(e:IllegalArgumentException){return CruisePlanRunner.stop(s,e.message?:"编队设置无效")}
            val tail=ordered(items)?.lastOrNull{wanted==null||it.optInt("identity") !in wanted}
                ?:return CruisePlanRunner.waitOrPause(s,now,"等待核对多余参战队员")
            val signature=selected.joinToString(","){"${it.optInt("identity")}:${it.optInt("order")}"}
            if(s.optString("formationSelection")!=signature){s.put("formationSelection",signature);s.remove("planNavigation")}
            return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,tail,"select"),"调整参战人数 · 最多 $limit 人",now)
        }
        if(m.optInt("selectedCount",-1)==0 && dataCount in 1..12 && m.has("canStart") &&
            !m.getBoolean("canStart") && m.has("instance") && m.has("stage") &&
            m.optInt("maximum",-1) in dataCount..12 && items.size in dataCount..12 &&
            items.all{it.has("selected")&&it.has("blocked")} && items.count{it.getBoolean("selected")}==dataCount) {
            val key="${f.pid}:${m.getInt("instance")}:${m.getInt("stage")}"
            if(s.optString("formationRefresh")!=key) {
                val wanted=try{desired(s,f,limit)}catch(e:IllegalArgumentException){
                    return CruisePlanRunner.stop(s,e.message?:"编队设置无效")
                }
                val last=ordered(items)?.lastOrNull{!it.getBoolean("blocked") &&
                    (wanted==null||it.getInt("identity") in wanted)}
                val control=last?.let{CruisePlanRunner.button(f,it,"select")}
                if(control!=null) {
                    s.put("formationRefresh",key)
                    return CruisePlanRunner.send(s,f,control,"刷新参战选择",now)
                }
            }
            return CruisePlanRunner.waitOrPause(s,now,"等待编队人数核对")
        }
        val target=try{target(s,f,m)}catch(e:IllegalArgumentException){return CruisePlanRunner.stop(s,e.message?:"编队设置无效")}
            ?:return CruisePlanRunner.waitOrPause(s,now,"等待编队人数核对")
        if(target<=0)return CruisePlanRunner.stop(s,"没有可参战的队员，已暂停")
        val wanted=desired(s,f,limit)
        s.getJSONObject("formationCheck").put("wanted",wanted?.size?:target)
        if(wanted!=null) {
            val current=portraits(f)
            val sequence=ordered(current)?:return CruisePlanRunner.waitOrPause(s,now,"等待核对上场顺序")
            val prefix=sequence.map{it.optInt("identity")}.zip(wanted).takeWhile{(a,b)->a==b}.size
            // Remove the tail in reverse order, preserving an already-correct prefix. This also
            // handles the same members being selected in a different order without reselect loops.
            val remove=sequence.lastOrNull()?.takeIf{sequence.size>prefix}
            val add=if(prefix<wanted.size)current.singleOrNull{it.optInt("identity")==wanted[prefix]&&!it.optBoolean("selected")} else null
            val change=remove?:add
            if(change!=null) {
                if(change.optBoolean("blocked"))return CruisePlanRunner.stop(s,"所选队员当前无法参战，未换用其他队员")
                val signature=sequence.joinToString(","){"${it.optInt("identity")}:${it.optInt("order")}"}
                if(s.optString("formationSelection")!=signature){s.put("formationSelection",signature);s.remove("planNavigation")}
                return CruisePlanRunner.send(s,f,CruisePlanRunner.button(f,change,"select"),"核对所选参战队员",now)
            }
        }
        if(selected.size>=target)return CruisePlanRunner.waitOrPause(s,now,"等待编队确认")
        val next=portraits(f).filter{!it.optBoolean("selected")&&!it.optBoolean("blocked")}
            .sortedBy{it.optInt("index")}.firstNotNullOfOrNull{CruisePlanRunner.button(f,it,"select")}
        return CruisePlanRunner.send(s,f,next,"选择参战队员 · ${selected.size+1}/$target",now)
    }
}
