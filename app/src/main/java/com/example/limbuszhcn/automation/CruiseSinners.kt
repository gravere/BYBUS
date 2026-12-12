package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** AALC uses 12 selection flags and one-based ranks, not identity IDs or screen order. */
internal object CruiseSinners {
    val names=listOf("李箱","浮士德","堂吉诃德","良秀","默尔索","鸿璐","希斯克利夫","以实玛利","罗佳","辛克莱","奥提斯","格里高尔")
    fun index(identity:Int):Int? = (identity / 100 - 101).takeIf{it in 0..11}
    fun order(team:JSONObject):List<Int>? {
        val chosen=team.optJSONArray("chosen_sinners")?:return null
        require(chosen.length()==12){"罪人选择需包含 12 人"}
        val indices=(0..11).filter { val v=chosen.optInt(it,-1);require(v in 0..1){"罪人选择状态无效"};v==1 }
        if(indices.isEmpty())return null
        val ranks=team.optJSONArray("sinner_order")
        if(ranks==null)return indices
        require(ranks.length()==12){"罪人顺序不完整"}
        val selectedRanks=indices.map{ranks.optInt(it,-1)}
        require(selectedRanks.sorted()==(1..indices.size).toList()) { "罪人顺序必须从 1 连续排列" }
        return indices.sortedBy{ranks.getInt(it)}
    }
    fun set(team:JSONObject,order:List<Int>):JSONObject {
        require(order.size<=12&&order.distinct().size==order.size&&order.all{it in 0..11})
        return JSONObject(team.toString()).put("chosen_sinners",JSONArray((0..11).map{if(it in order)1 else 0}))
            .put("sinner_order",JSONArray((0..11).map{order.indexOf(it)+1})).put("sinners_be_select",order.size)
    }
    fun identities(team:JSONObject,visible:List<JSONObject>,maximum:Int):List<Int>? {
        val selected=order(team)
        if(selected!=null)return selected.take(maximum).map { sinner ->
            val matches=visible.filter{index(it.optInt("identity"))==sinner}
            require(matches.size==1){"当前编队未找到${names[sinner]}，没有替换队员"};matches.single().getInt("identity")
        }
        val code=team.optString("team_code")
        if(code.isBlank())return null
        return (FormationCode.read(code) as? FormationRead.Known)?.formation?.active?.sortedBy{it.order}?.take(maximum)?.map{it.identity}
    }
    fun withAvailableSubstitutes(wanted:List<Int>,visible:List<JSONObject>):List<Int> {
        require(visible.size==12&&visible.mapNotNull{index(it.optInt("identity"))}.toSet()==(0..11).toSet()&&
            visible.all{it.has("blocked")&&it.optInt("identity")>0}) { "队内替补信息不完整，未替换队员" }
        require(wanted.isNotEmpty()&&wanted.distinct().size==wanted.size&&wanted.all{id->visible.any{it.getInt("identity")==id}}) {
            "原参战队员尚未核对，未替换队员"
        }
        val available=visible.filter{!it.getBoolean("blocked")}.map{it.getInt("identity")}
        val ordered=wanted.filter{it in available}+available.filter{it !in wanted}.sortedBy{index(it)}
        // The formation's actual canStart gate decides its minimum, independently
        // of the maximum/reserve count. Never select a blocked member to fill it.
        return ordered.take(wanted.size)
    }
}
