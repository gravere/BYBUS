package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.Yaml

/** Theme-only documents never contain a formation, resource limits, or an executable plan. */
internal object CruiseThemeExport {
    private val keys=listOf("themeWeights","themeRules","themeThreshold","themeRefreshLimit","floorThemes")
    fun build(name:String,strategy:MirrorStrategy,aalc:Boolean):CruiseExport {
        if(!aalc) {
            val all=strategy.json();val themes=JSONObject().apply{
                keys.forEach{put(it,all.get(it))}
                if(strategy.picks.common.isNotEmpty())put("common",org.json.JSONArray(strategy.picks.common))
            }
            return CruiseExport("BYBUS-主题权重.json",JSONObject().put("format","bybus-themes").put("version",if(strategy.picks.common.isEmpty())1 else 2)
                .put("name",name.take(160)).put("themes",themes).toString(2),emptyList())
        }
        require(strategy.themeRules.isNotEmpty()){"当前使用卡包编号或逐层选择，请导出 BYBUS 主题权重"}
        val data=CruiseThemeRules.export(strategy.themeRules)+("preferred_thresholds" to strategy.themeThreshold)
        val options=DumperOptions().apply{defaultFlowStyle=DumperOptions.FlowStyle.BLOCK;isAllowUnicode=true;indent=2}
        val warnings=buildList {
            if(strategy.themeWeights.isNotEmpty())add("编号权重仅保存在 BYBUS 格式中。")
            if(strategy.picks.common.isNotEmpty())add("通用备选仅保存在 BYBUS 格式中。")
            if(strategy.floorThemes.isNotEmpty())add("逐层卡包仅保存在 BYBUS 格式中。")
        }
        return CruiseExport("BYBUS-AALC主题权重.yaml",Yaml(options).dump(data),warnings)
    }
    fun read(root:JSONObject):AalcImportResult {
        require(root.optString("format")=="bybus-themes"&&root.optInt("version") in 1..2){"主题权重版本不支持"}
        val raw=root.getJSONObject("themes")
        raw.optJSONObject("themeWeights")?.let {weights->
            require(weights.length()<=500)
            weights.keys().forEach {key->val n=weights.getDouble(key)
                require((key.toIntOrNull()?:0)>0&&n.isFinite()&&n%1==0.0&&n in -1000.0..1000.0){"主题编号或权重无效"}}
        }
        val data=JSONObject().apply{keys.forEach{if(raw.has(it))put(it,raw.get(it))}}
        if(raw.has("common"))data.put("picks",JSONObject().put("common",raw.getJSONArray("common")))
        val strategy=MirrorStrategy.parse(data)
        val normalized=JSONObject(build(root.optString("name","主题权重"),strategy,false).text)
            .put("remark_name",root.optString("name","主题权重").take(160))
        return AalcImportResult(AalcImportKind.ThemeWeights,normalized,emptyList())
    }
}
