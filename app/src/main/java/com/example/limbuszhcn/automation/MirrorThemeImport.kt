package com.example.limbuszhcn.automation

import org.json.JSONObject

internal object MirrorThemeImport {
    fun apply(strategy:MirrorStrategy,value:JSONObject):MirrorStrategy {
        if(value.optString("format")=="bybus-themes") {
            val checked=CruiseThemeExport.read(value).data.getJSONObject("themes")
            val theme=MirrorStrategy.parse(checked)
            return strategy.copy(themeWeights=theme.themeWeights,themeRules=theme.themeRules,themeThreshold=theme.themeThreshold,
                themeRefreshLimit=theme.themeRefreshLimit,floorThemes=theme.floorThemes,
                picks=strategy.picks.copy(common=MirrorPicks.parse(checked).common,packBudget=0,line2Only=false,packPerFloor=0))
        }
        val rules=CruiseThemeRules.read(value)
        if(rules.isNotEmpty())return strategy.copy(themeWeights=emptyMap(),themeRules=rules,
            themeThreshold=value.optInt("preferred_thresholds"),themeRefreshLimit=3)
        val result=linkedMapOf<Int,Int>()
        fun read(o:JSONObject,depth:Int) {
            require(depth<=8)
            o.keys().forEach {key->
                val v=o.get(key)
                if(v is JSONObject)read(v,depth+1) else {
                    val id=key.toIntOrNull()
                    require(id!=null&&id>0&&v is Number){"这份主题权重没有游戏主题编号，暂不能自动应用"}
                    val weight=(v as Number).toDouble()
                    require(weight.isFinite()&&weight in -1000.0..1000.0&&weight%1.0==0.0){"主题权重需为 -1000 到 1000 的整数"}
                    val previous=result.put(id,weight.toInt())
                    require(previous==null||previous==weight.toInt()){ "同一主题在不同分组中的权重不同，请分别导入" }
                }
            }
        }
        read(value,0);require(result.size in 1..500)
        return strategy.copy(themeWeights=result,themeRules=emptyList())
    }
}
