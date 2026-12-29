package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Only the five manually selectable powers. The story-only remote command
 * has no battle action and must never be treated as a selectable daily skill. */
internal enum class Bough(
    val key:Int,val title:String,val inscription:String,val benefit:String,val note:String,
    val target:Boolean=false
){
    Speed(90101,"敌方减速","PIGRITIA","本回合敌方全体速度减半，向下取整。",
        "重置双方目标，适合先手拦截。回合开始时的效果不会重算。"),
    Free(80101,"免耗 E.G.O","SUPERBIA","本回合可生成一次无需罪孽资源的 E.G.O 技能。",
        "可指定一件已装备的 E.G.O，或沿用本回合的规则。仍检查理智与友伤。使用后重新连线。"),
    Level(70101,"平均攻防","MOROSITAS","持续三回合，将所有单位的攻击与防御等级调至全场平均值。",
        "双方都会受影响。己方等级较高时，可能会削弱己方的优势。"),
    Power(60101,"强化罪人","IRA","强化一名罪人的基础攻击和反击，提升威力与伤害，硬币变为不可摧毁。",
        "本回合受击时不会混乱，体力最低保留 10 点。按基础技能造成的伤害回复体力。",true),
    Side(50101,"固定硬币","LUXURIA","使一名罪人本回合的技能硬币全部朝向指定一面。",
        "正面适合加算硬币，反面适合减算硬币。效果优先于其他判定并重置目标。",true);

    companion object {
        fun find(key:Int)=entries.singleOrNull{it.key==key}
    }
}

internal data class BoughRule(
    val power:Bough,
    val turn:Int=1,
    val sinner:Int=0,
    val tails:Boolean=false,
    val freeEgo:Int=0
) {
    init {
        require(turn in 1..99)
        require(if(power.target)sinner in 1..12 else sinner==0)
        require(!tails||power==Bough.Side)
        require(freeEgo==0||power==Bough.Free&&freeEgo/100 in 201..212&&freeEgo%100 in 1..99)
    }
    val summary:String get()=listOfNotNull("第 $turn 回合",if(sinner>0)CruiseSinners.names[sinner-1] else null,
        if(power==Bough.Side)if(tails)"反面" else "正面" else null).joinToString(" · ")
    fun json()=JSONObject().put("power",power.key).put("turn",turn).apply {
        if(power.target)put("sinner",sinner)
        if(power==Bough.Side)put("tails",tails)
        if(freeEgo!=0)put("ego",freeEgo)
    }
    companion object {
        fun decode(o:JSONObject):List<BoughRule>{
            if(!o.has("boughs"))return emptyList()
            val list=o.getJSONArray("boughs")
            require(list.length() in 1..Bough.entries.size)
            return List(list.length()){n->
                val row=list.getJSONObject(n)
                fun value(k:String):Int{
                    val v=row.get(k)
                    require(v is Int || v is Long && v in 0..Int.MAX_VALUE.toLong())
                    return (v as Number).toInt()
                }
                val power=requireNotNull(Bough.find(value("power"))){"不认识的金枝能力"}
                val tails=if(power==Bough.Side)row.get("tails") as Boolean else false
                val r=BoughRule(power,value("turn"),if(power.target)value("sinner") else 0,tails,if(row.has("ego"))value("ego") else 0)
                require(row.length()==r.json().length())
                r
            }.also{valid(it)}
        }
        fun valid(list:List<BoughRule>){
            require(list.size==list.distinctBy{it.power}.size){"同一种金枝只设置一次"}
            require(list.size==list.distinctBy{it.turn}.size){"每回合只选择一种金枝"}
        }
    }
}
