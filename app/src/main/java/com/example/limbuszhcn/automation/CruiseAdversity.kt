package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.json.JSONArray
import java.text.Normalizer
import java.util.Locale

internal data class CruiseAdversityChoice(val floor:Int,val id:String,val name:String,val description:String,
    val score:Int,val aliases:Set<String>)
internal data class CruiseAdversityMatch(val floor:Int,val selected:Set<Int>)

/** MD8: choices appear after F10–14 and apply to the following floor, F11–15.
 * These bounds describe a new run; the runner still verifies actual game choices and receipts.
 */
internal object CruiseAdversity {
    private val scores = listOf(
        listOf(1, 1, 2, 2, 2, 1),
        listOf(1, 1, 2, 2, 3, 2),
        listOf(1, 1, 2, 3, 3, 3),
        listOf(1, 1, 2, 3, 3, 3),
        listOf(1, 1, 3, 3, 5, 1)
    )
    fun available(hard: Boolean, endFloor: Int) = hard && endFloor in 11..15
    fun maximum(hard: Boolean, endFloor: Int): Int =
        if (available(hard, endFloor)) scores.take(endFloor - 10).sumOf { it.sum() } else 0

    fun target(hard: Boolean, endFloor: Int, requested: Int) =
        if (available(hard, endFloor)) requested else 0

    fun target(options: JSONObject):Int {
        val floor=options.optInt("endFloor",5)
        val custom=read(options)
        return target(options.optBoolean("hard"),floor,custom?.let{total(it,floor)}?:options.optInt("constraints"))
    }
    fun read(options:JSONObject)=parse(if(options.has("floorConstraints"))options.getJSONObject("floorConstraints") else null)

    fun choices(floor:Int) = cruiseAdversityChoices.filter{it.floor==floor}
    fun validate(floors:Map<Int,List<String>>) {
        require(floors.size<=5&&floors.all{(f,ids)->f in 11..15&&ids.size<=6&&ids.distinct()==ids&&
            ids.all{id->choices(f).any{it.id==id}}}){"逐层制约配置无效，请重新选择"}
    }
    fun json(floors:Map<Int,List<String>>) = JSONObject().apply {
        validate(floors);floors.toSortedMap().forEach{(f,ids)->put(f.toString(),JSONArray(ids))}
    }
    fun parse(o:JSONObject?):Map<Int,List<String>>?=o?.let {
        require(it.length()<=5)
        it.keys().asSequence().associate {k->
            val f=k.toIntOrNull()?:throw IllegalArgumentException("制约层数无效")
            require(k==f.toString());val a=it.getJSONArray(k);require(a.length()<=6)
            f to (0 until a.length()).map(a::getString)
        }.also(::validate)
    }
    fun total(floors:Map<Int,List<String>>,endFloor:Int):Int {
        validate(floors)
        return floors.filterKeys{it<=endFloor}.entries.sumOf{(f,ids)->choices(f).filter{it.id in ids}.sumOf{it.score}}
    }
    private val markup=Regex("<[^>]*>")
    private fun normalized(text:String)=Normalizer.normalize(text.replace(markup,""),Normalizer.Form.NFKC)
        .filterNot(Char::isWhitespace).lowercase(Locale.ROOT)
    private val aliases by lazy{cruiseAdversityChoices.associate{it.id to it.aliases.map(::normalized).toSet()}}

    /** Match the whole floor, never a screen position or a same-score substitute. */
    fun match(candidates:List<JSONObject>,floors:Map<Int,List<String>>):CruiseAdversityMatch? {
        validate(floors)
        if(candidates.size!=6)return null
        val names=candidates.map{normalized(it.optString("name"))}
        return (11..15).mapNotNull {floor->
            val choices=choices(floor)
            val matched=candidates.mapIndexed{index,row->choices.singleOrNull {choice->
                row.has("score")&&row.optInt("score",-1)==choice.score&& names[index] in aliases.getValue(choice.id)
            }}
            if(matched.any{it==null}||matched.map{it!!.id}.distinct().size!=6)null
            else CruiseAdversityMatch(floor,matched.indices.filter{matched[it]!!.id in floors[floor].orEmpty()}.toSet())
        }.singleOrNull()
    }

    fun label(hard: Boolean, endFloor: Int, requested: Int): String =
        "${if (hard) "困难" else "普通"} · $endFloor 层" +
            if (available(hard, endFloor)) " · 制约 $requested" else ""
}
