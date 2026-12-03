package com.example.limbuszhcn.automation

import org.json.JSONObject

/** One-based user floors; zero-based saved floor is converted only at the runtime boundary. */
internal object CruiseFloorThemes {
    fun maximum(hard:Boolean)=if(hard)15 else 5
    fun key(hard:Boolean,floor:Int):String {require(floor in 1..maximum(hard));return "${if(hard)"hard" else "normal"}:$floor"}
    fun validate(rules:Map<String,List<Int>>) {
        require(rules.size<=20&&rules.all{(k,ids)->k.matches(Regex("(normal:[1-5]|hard:([1-9]|1[0-5]))"))&&
            ids.size<=100&&ids.distinct().size==ids.size&&ids.all{it in 1..1_000_000}}){"逐层卡包配置无效"}
    }
    fun parse(o:JSONObject?):Map<String,List<Int>> = o?.let{root->
        require(root.length()<=20)
        root.keys().asSequence().associateWith{k->root.getJSONArray(k).let{a->
            require(a.length()<=100);(0 until a.length()).map{a.getInt(it)}}}.also(::validate)
    }.orEmpty()
    fun choices(strategy:MirrorStrategy,hard:Boolean,floor:Int?):List<Int> =
        if(floor in 1..maximum(hard))strategy.floorThemes[key(hard,floor!!)].orEmpty() else emptyList()
    fun rank(id:Int,choices:List<Int>):Int=choices.indexOf(id).let{if(it<0)Int.MAX_VALUE else it}
}
