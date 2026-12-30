package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/**
 * A bounded, read-only trail of formation decisions and skill-slot links.
 * Do not serialize game rosters, account data, strings from the UI or commands.
 * Enemy and unit numbers are local to a hand. Revalidate on export as the
 * on-disk task is not a trusted input.
 */
internal object CruiseDecisionTrail {
    const val FILE = "last-cruise-decision.json"
    const val KEY = "decisionTrail"
    private const val CAPACITY = 8
    private val phases = setOf("roster","name","confirm","pick","open","card","target","readback","complete")
    private val flags = listOf("paused","touched","truncated","transition","all","drawing","complete",
        "popup","same","attempted","delivered","bound","matching","portable","assigned","missingTeam","ruleHand")
    private val metrics = listOf("ms","generation","round","cursor","attempt","clock","sample","total")
    private val refs = listOf("slot","owner","from","wanted","aim","linked","source","tip")
    private val groups = listOf("available","reserved","current","unknownNames","customNames","conflicts",
        "defaultRoster","unreadable","matches","enemySlots","visibleTargets",
        "hasTemplate","hasLabel","unchanged","hasTerms","fallback","noDeployment","stockEquipment")
    private fun number(value:Any?,max:Long):Long? =
        (value as? Number)?.takeIf{it.toDouble().isFinite() && it.toLong() in 0..max && it.toDouble()==it.toLong().toDouble()}?.toLong()

    private fun clean(row:JSONObject):JSONObject? {
        val phase=row.optString("phase").takeIf{it in phases}?:return null
        val safe=JSONObject().put("phase",phase)
        for(k in flags)(row.opt(k) as? Boolean)?.let{safe.put(k,it)}
        for(k in metrics)number(row.opt(k),if(k=="ms"||k=="sample")Long.MAX_VALUE else Int.MAX_VALUE.toLong())?.let{safe.put(k,it)}
        for(k in listOf("priorTier","ruleTier"))number(row.opt(k),3)?.let{safe.put(k,it)}
        for(k in refs)number(row.opt(k),64)?.let{safe.put(k,it)}
        for(k in groups){
            val a=row.optJSONArray(k)?:continue
            val limit=if(k=="enemySlots"||k=="visibleTargets")64 else 40
            val values=(0 until minOf(a.length(),limit)).mapNotNull{
                number(a.opt(it),limit.toLong())?.takeIf{v->v>0}
            }.distinct()
            safe.put(k,JSONArray(values))
        }
        row.optJSONArray("slots")?.let{ slots->
            val out=JSONArray()
            for(i in 0 until minOf(64,slots.length())){
                val slot=slots.optJSONObject(i)?:continue
                val id=number(slot.opt("slot"),64)?.takeIf{it>0}?:continue
                val item=JSONObject().put("slot",id)
                for(k in listOf("unit","target"))number(slot.opt(k),64)?.let{item.put(k,it)}
                number(slot.opt("tier"),3)?.let{item.put("tier",it)}
                slot.optJSONArray("tiers")?.let { cards->
                    // Preserve order and duplicates, but never emit card IDs or names.
                    val tiers=JSONArray()
                    for(j in 0 until minOf(8,cards.length()))
                        number(cards.opt(j),3)?.takeIf{it>0}?.let(tiers::put)
                    item.put("tiers",tiers)
                }
                for(k in listOf("enabled","equipped","guard","picked"))(slot.opt(k) as? Boolean)?.let{item.put(k,it)}
                out.put(item)
            }
            safe.put("slots",out)
        }
        return safe
    }

    fun export(rows:JSONArray?):JSONArray {
        val result=JSONArray()
        if(rows==null)return result
        for(i in (rows.length()-CAPACITY).coerceAtLeast(0) until rows.length()){
            rows.optJSONObject(i)?.let(::clean)?.let(result::put)
        }
        return result
    }

    private fun add(s:JSONObject,raw:JSONObject?,now:Long,item:JSONObject) {
        val row=item.put("paused",s.optString("status")=="paused")
        val input=s.optJSONObject("lastInput")
        input?.let {
            row.put("attempted",it.optBoolean("attempted")).put("delivered",it.optBoolean("delivered"))
        }
        if(raw!=null){
            row.put("touched",raw.optBoolean("touchActive")).put("truncated",raw.optBoolean("truncated"))
                .put("transition",raw.optBoolean("displayTransition"))
        }
        val tail=s.optJSONArray(KEY)?:JSONArray()
        val last=tail.optJSONObject(tail.length()-1)
        val safe=clean(row)?:return
        if(last!=null) {
            // Compare semantics only: polling the same hand is not a new event.
            val prev=clean(last)
            prev?.remove("ms");prev?.remove("generation")
            if(prev?.toString()==safe.toString())return
        }
        safe.put("ms",now).put("generation",raw?.optLong("generation")?:0L)
        if(tail.length()>=CAPACITY)tail.remove(0)
        tail.put(safe)
        s.put(KEY,tail)
    }

    fun roster(s:JSONObject,frame:JSONObject,rows:List<JSONObject>,reserved:Set<Int>,
               free:Int?,matches:List<JSONObject>,now:Long) {
        val item=JSONObject().put("phase","roster").put("total",rows.size)
        fun ids(key:String,values:Collection<Int>) {
            item.put(key,JSONArray(values.filter{it in 0..39}.distinct().sorted().map{it+1}))
        }
        fun filter(key:String,ok:(JSONObject)->Boolean)=ids(key,rows.filter(ok).map{it.optInt("id",-1)})
        ids("reserved",reserved)
        ids("matches",matches.map{it.optInt("id",-1)})
        filter("current"){it.optBoolean("current")}
        filter("unknownNames"){it.optJSONArray("nameParts")==null}
        filter("customNames"){(it.optJSONArray("nameParts")?.length()?:0)>0}
        filter("available"){it.optBoolean("empty") && it.optInt("id") !in reserved}
        filter("defaultRoster"){CruiseTeamBinding.unused(it)}
        filter("unreadable"){it.optString("code").isBlank()}
        filter("hasTemplate"){it.optString("defaultCode").isNotBlank()}
        filter("hasLabel"){FormationNames.usable(it.optString("name"))}
        filter("unchanged"){it.optString("code").isNotBlank() && it.optString("code")==it.optString("defaultCode")}
        filter("hasTerms"){(it.optJSONArray("nameParts")?.length()?:0)>0}
        filter("fallback"){CruiseTeamBinding.stockWithoutTemplate(it)}
        filter("noDeployment"){(FormationCode.read(it.optString("code")) as? FormationRead.Known)?.formation?.active?.isEmpty()==true}
        filter("stockEquipment"){row->row.optJSONArray("equippedIds")?.let{ids->
            ids.length()==12 && (0 until 12).all{ids.optInt(it)==10101+it*100}}==true}
        val source=frame.optJSONArray("formations")
        ids("conflicts",(0 until minOf(40,source?.length()?:0)).mapNotNull{i->
            source?.optJSONObject(i)?.takeIf{it.optString("rosterCheck")=="conflict"}?.optInt("id",-1)})
        if(free!=null)item.put("slot",free+1)
        add(s,frame,now,item)
    }

    fun note(s:JSONObject,raw:JSONObject?,now:Long) {
        val tx=s.optJSONObject("teamTransfer")
        val hand=s.optJSONObject("smartHand")
        val phase=hand?.optString("stage")
        val pending=s.optString("status")=="paused"
        val last=s.optJSONArray(KEY)?.let{it.optJSONObject(it.length()-1)}
        if(pending && last?.optBoolean("paused")==true)return
        if(tx!=null && tx.has("slot")){
            val slot=tx.optInt("slot",-1)
            val rows=raw?.optJSONArray("formations")
            val row=(0 until minOf(40,rows?.length()?:0)).mapNotNull{rows?.optJSONObject(it)}
                .singleOrNull{it.optInt("id",-2)==slot}
            val check=s.optJSONObject("teamTransferCheck")
            val data=JSONObject().put("phase",if(tx.has("nameConfirmed"))"confirm" else "name")
                .put("slot",slot+1).put("matching",check?.optBoolean("originalCodeMatches")==true)
                .put("missingTeam",row==null).put("bound",tx.has("beforeCode"))
                .put("same",tx.optBoolean("rosterMatched")).put("portable",tx.optBoolean("portableLabel"))
                .put("popup",tx.optBoolean("editorVisible"))
            if(row!=null){
                val names=row.optJSONArray("nameParts")
                if(names==null)data.put("unknownNames",JSONArray().put(slot+1))
                else if(names.length()>0)data.put("customNames",JSONArray().put(slot+1))
            }
            add(s,raw,now,data)
            return
        }
        val battle=raw?.optJSONObject("battle")
        val rows=battle?.optJSONArray("defenseSlots")
        if(hand==null || rows==null || rows.length() !in 1..64 || !battle.optBoolean("tactics")){
            if(pending && last!=null)add(s,raw,now,JSONObject().put("phase","readback"))
            return
        }
        val moves=hand.optJSONArray("moves")
        val cursor=hand.optInt("at",-1)
        val step=moves?.optJSONObject(cursor)
        if(step==null && !pending && (last?.optJSONArray("slots")==null||last.optString("phase")=="complete"))return
        // Do not sample the compositor or enumerate controls at render cadence.
        // A stage change or interruption is still captured immediately.
        if(!pending && last!=null && last.optString("phase")==phase && last.optInt("cursor")==cursor &&
            last.optInt("round")==battle.optInt("round") && now-last.optLong("ms") in 0..149L)return
        if(!pending && raw.optLong("generation")>0 && last?.optLong("generation")==raw.optLong("generation") &&
            last.optString("phase")==phase)return
        val all=(0 until rows.length()).mapNotNull(rows::optJSONObject)
        val enemy=battle.optJSONArray("defenseTargets")
        val enemyRows=(0 until minOf(64,enemy?.length()?:0)).mapNotNull{enemy?.optJSONObject(it)}
        val planned=(0 until minOf(64,moves?.length()?:0)).mapNotNull{moves?.optJSONObject(it)}
        val order=all.map{it.optInt("action")}.filter{it!=0}.distinct().sorted()
        val units=all.map{it.optInt("unit")}.filter{it!=0}.distinct().sorted()
        val keys=linkedSetOf<Int>()
        // Use the original plan as the stable prefix, even when a target vanishes.
        for(m in planned){keys.add(m.optInt("original"));keys.add(m.optInt("preferred"))}
        enemyRows.map{it.optInt("action")}.sorted().forEach(keys::add)
        all.map{it.optInt("targetAction")}.sorted().forEach(keys::add)
        keys.remove(0)
        fun ref(action:Int?)=if(action==null||action==0)0 else keys.indexOf(action)+1
        fun owner(id:Int?)=if(id==null||id==0)0 else order.indexOf(id)+1
        val focus=all.singleOrNull{it.optInt("action")==step?.optInt("action")}
        val aim=battle.optJSONObject("drawingFrom")
        val controls=raw.optJSONArray("controls")
        val touchable=(0 until minOf(512,controls?.length()?:0)).mapNotNull{controls?.optJSONObject(it)}
            .filter{it.optString("role")=="battle_defense_target" && it.optBoolean("enabled")&&it.optBoolean("located")}
            .groupingBy{it.optInt("id")}.eachCount()
        val data=JSONObject().put("phase",phase?.takeIf{it=="open"||it=="card"||it=="target"}
            ?:if(step==null)"complete" else "pick")
            .put("round",battle.optInt("round")).put("cursor",cursor).put("total",rows.length())
            .put("all",battle.optBoolean("selectedAll")).put("drawing",battle.optBoolean("guardDrawing"))
            .put("complete",battle.optBoolean("defenseComplete")).put("owner",owner(step?.optInt("action")))
            .put("source",owner(aim?.optInt("action"))).put("from",ref(step?.optInt("original")))
            .put("wanted",ref(step?.optInt("preferred"))).put("aim",ref(step?.optInt("aimedGuardTarget")))
            .put("linked",ref(focus?.optInt("targetAction"))).put("assigned",step?.optBoolean("guard")==true)
            .put("attempt",step?.optInt("retargets")?:0)
            .put("enemySlots",JSONArray(enemyRows.map{ref(it.optInt("action"))}))
            .put("visibleTargets",JSONArray(enemyRows.filter{touchable[it.optInt("control")]==1}.map{ref(it.optInt("action"))}))
        if(step?.has("ruleTier")==true) {
            data.put("ruleTier",step.optInt("ruleTier")).put("ruleHand",step.optBoolean("ruleHand"))
                .put("priorTier",step.optInt("priorTier"))
        }
        val details=JSONArray()
        for(slot in all){
            val pick=slot.optInt("picked")
            val cards=slot.optJSONArray("hand")
            val choices=(0 until minOf(cards?.length()?:0,8)).mapNotNull{cards?.optJSONObject(it)}
            val selected=choices.singleOrNull{pick!=0 && it.optInt("id")==pick}
            // Defensive moves replace the picked card. Keep the hand tiers so
            // conditional guard rules can still be audited when tier is zero.
            val tiers=choices.mapNotNull{number(it.opt("tier"),3)?.takeIf{n->n>0}}
            details.put(JSONObject().put("slot",owner(slot.optInt("action"))).put("unit",units.indexOf(slot.optInt("unit"))+1)
                .put("target",ref(slot.optInt("targetAction"))).put("tier",selected?.optInt("tier")?:0)
                .put("tiers",JSONArray(tiers))
                .put("enabled",slot.optBoolean("playable")).put("picked",pick!=0)
                .put("guard",slot.optBoolean("selectedDefense")).put("equipped",slot.optBoolean("equipped")))
        }
        add(s,raw,now,data.put("slots",details))
    }
}
