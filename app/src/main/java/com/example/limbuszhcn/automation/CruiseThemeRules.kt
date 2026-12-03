package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal data class CruiseThemeRule(val group:String,val text:String,val weight:Int) {
    init {require(group in CruiseThemeRules.groups&&text.isNotBlank()&&text.length<=160&&weight in -1000000..1000000)}
    fun json()=JSONObject().put("group",group).put("text",text).put("weight",weight)
}
internal object CruiseThemeRules {
    const val ORDER="_bybus_theme_rules"
    val groups=listOf("theme_pack_list","theme_pack_list_hard","theme_pack_list_cn","theme_pack_list_hard_cn")
    // SnakeYAML supplies insertion-ordered maps. Record ordering before platform JSON implementations
    // can reorder keys; first-match precedence matters for overlapping fragments.
    fun preserve(raw:Any?,value:Any?) {
        if(raw !is Map<*,*>||value !is JSONObject)return
        val rules=mutableListOf<JSONObject>()
        groups.forEach {g->(raw[g] as? Map<*,*>)?.forEach {(k,v)->
            require(k is String&&v is Number&&v.toDouble().isFinite()&&v.toDouble() in -1000000.0..1000000.0)
            rules+=JSONObject().put("group",g).put("text",k).put("weight",v)
        }}
        if(rules.isNotEmpty()){require(rules.size<=3000);value.put(ORDER,JSONArray(rules))}
        raw.forEach {(k,v)->preserve(v,value.opt(k.toString()))}
    }
    fun read(o:JSONObject):List<CruiseThemeRule> {
        o.optJSONArray(ORDER)?.let {return parse(it)}
        return groups.flatMap {g->o.optJSONObject(g)?.let {v->v.keys().asSequence().map{k->
            CruiseThemeRule(g,k,integerWeight(v,k))}.toList()}.orEmpty()}.also{require(it.size<=3000)}
    }
    fun parse(a:JSONArray):List<CruiseThemeRule> {
        require(a.length()<=3000)
        return (0 until a.length()).map {i->a.getJSONObject(i).let{CruiseThemeRule(it.getString("group"),it.getString("text"),integerWeight(it,"weight"))}}
            .also{require(it.map{r->r.group to r.text}.distinct().size==it.size)}
    }
    private fun integerWeight(o:JSONObject,key:String):Int {
        val n=o.getDouble(key)
        require(n.isFinite()&&n%1==0.0&&n in -1000000.0..1000000.0){"卡包优先级含小数，请改为整数后应用；原配置已保留"}
        return n.toInt()
    }
    private fun normalize(s:String)=s.replace(Regex("<[^>]*>"),"").replace(Regex("\\s+"),"").lowercase(Locale.ROOT)
    fun score(rules:List<CruiseThemeRule>,labels:List<String>,hard:Boolean):Int {
        if(rules.isEmpty())return 0
        val text=normalize(labels.joinToString(" "))
        fun effective(cn:Boolean):Map<String,Int> {
            val suffix=if(cn)"_cn" else ""
            val selected=listOf("theme_pack_list$suffix")+if(hard)listOf("theme_pack_list_hard$suffix")else emptyList()
            return linkedMapOf<String,Int>().apply {selected.forEach {g->rules.filter{it.group==g}.forEach{put(normalize(it.text),it.weight)}}}
        }
        val cn=effective(true);val en=effective(false)
        return sequenceOf(cn,en).flatMap{it.asSequence()}.firstOrNull {(key,_)->key !in setOf("未知","unknown")&&text.contains(key)}?.value
            ?:cn["未知"]?:en["unknown"]?:-5
    }
    fun export(rules:List<CruiseThemeRule>):Map<String,Any> = linkedMapOf<String,Any>().apply {
        groups.forEach {g->val entries=rules.filter{it.group==g};if(entries.isNotEmpty())put(g,linkedMapOf<String,Int>().apply{entries.forEach{put(it.text,it.weight)}})}
    }
}
