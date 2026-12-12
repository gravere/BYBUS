package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

internal enum class SmartMove(val title:String) {
    Keep("原选招"), First("一技能"), Second("二技能"), Third("三技能"), Defense("守备"),
    Affinity("指定罪孽"), Weight("攻击容量"), Power("预估威力"), Coins("硬币数量")
}
internal enum class SmartTarget(val title:String) { Game("沿用目标"), Mark("指令目标"), Weak("低生命"), Fast("高速敌人") }
internal enum class SmartStyle(val title:String) {
    Auto("自动识别"), Middle("中指共鸣"), Rabbit("兔子洞"), Solo("小指良单通"), Custom("只用自定义")
}
internal val smartColors=listOf("不限","暴怒","色欲","怠惰","暴食","忧郁","傲慢","嫉妒")
internal data class SmartRule(
    val identity:Int=0, val move:SmartMove=SmartMove.Third, val target:SmartTarget=SmartTarget.Game,
    val from:Int=1,val to:Int=99,val slot:Int=0,val minSanity:Int=-45,val maxSanity:Int=45,
    val hpAtMost:Int=100,val color:Int=0,val need:Int=0,val missing:Int=0,val solo:Boolean=false,
    val encounter:CruiseEgoEncounter=CruiseEgoEncounter.Any,
    val effect:String="",val minStacks:Int=0,val minCount:Int=0, val every:Int=1
) {
    init {
        require(identity==0||CruiseSinners.index(identity)!=null&&identity%100>0)
        require(from in 1..99&&to in from..99&&every in 1..99&&slot in 0..12)
        require(minSanity in -45..45&&maxSanity in minSanity..45&&hpAtMost in 1..100)
        require(color in 0..7&&need in 0..12&&missing in 0..3)
        require(effect.matches(Regex("[A-Za-z0-9_]{0,72}"))&&minStacks in 0..999&&minCount in 0..999)
        require(color>0||move!=SmartMove.Affinity&&need==0)
    }
    fun json()=JSONObject().apply {
        put("identity",identity);put("move",move.name);put("target",target.name)
        put("from",from);put("to",to);put("every",every);put("slot",slot);put("solo",solo)
        put("minSanity",minSanity);put("maxSanity",maxSanity);put("hpAtMost",hpAtMost)
        put("color",color);put("need",need);put("missing",missing);put("encounter",encounter.name)
        put("effect",effect);put("minStacks",minStacks);put("minCount",minCount)
    }
    companion object {
        fun parse(o:JSONObject)=SmartRule(o.getInt("identity"),SmartMove.valueOf(o.getString("move")),
            SmartTarget.valueOf(o.getString("target")),o.getInt("from"),o.getInt("to"),o.getInt("slot"),
            o.getInt("minSanity"),o.getInt("maxSanity"),o.getInt("hpAtMost"),o.getInt("color"),
            o.getInt("need"),o.getInt("missing"),o.getBoolean("solo"),CruiseEgoEncounter.valueOf(o.getString("encounter")),
            o.getString("effect"),o.getInt("minStacks"),o.getInt("minCount"),o.getInt("every"))
    }
}
internal data class SmartPolicy(
    val enabled:Boolean=false,val style:SmartStyle=SmartStyle.Auto,
    val rules:List<SmartRule> = emptyList(),val resonance:Int=0,val minimum:Int=3,
    val index:Boolean=true,val hunt:Boolean=true,val reload:Boolean=true,val soloTurns:Int=1,
    val power:Boolean=false,val prioritizeRelease:Boolean=false
) {
    init {require(rules.size<=48&&resonance in 0..7&&minimum in 1..12&&soloTurns in 0..12)}
    fun json()=JSONObject().put("enabled",enabled).put("style",style.name).put("rules",JSONArray(rules.map{it.json()}))
        .put("resonance",resonance).put("minimum",minimum).put("index",index).put("hunt",hunt)
        .put("reload",reload).put("soloTurns",soloTurns).put("power",power).put("prioritizeRelease",prioritizeRelease)
    companion object {
        fun parse(o:JSONObject?):SmartPolicy {
            if(o==null)return SmartPolicy()
            val rows=o.optJSONArray("rules")
            require((rows?.length()?:0)<=48)
            return SmartPolicy(o.optBoolean("enabled"),SmartStyle.valueOf(o.optString("style","Auto")),
                (0 until (rows?.length()?:0)).map{SmartRule.parse(rows!!.getJSONObject(it))},o.optInt("resonance"),
                o.optInt("minimum",3),o.optBoolean("index",true),o.optBoolean("hunt",true),o.optBoolean("reload",true),
                o.optInt("soloTurns",1),o.optBoolean("power"),o.optBoolean("prioritizeRelease"))
        }
    }
}
