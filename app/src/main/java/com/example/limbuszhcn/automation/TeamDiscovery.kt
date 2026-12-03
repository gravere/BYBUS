package com.example.limbuszhcn.automation

import java.net.URLEncoder

/** Public website navigation only. Community popularity is not an automation success rating. */
internal object TeamDiscovery {
    enum class Order(val title:String,val parameter:String) {
        Active("近期热门","active"), Top("累计热门","top"), New("最新发布","new")
    }
    val systems=linkedMapOf("全部" to "", "烧伤" to "Burn", "流血" to "Bleed",
        "震颤" to "Tremor", "破裂" to "Rupture", "沉沦" to "Sinking", "呼吸" to "Poise", "充能" to "Charge")
    fun builds(query:String,system:String,order:Order):String {
        require(system in systems.values)
        val params=linkedMapOf("sortBy" to order.parameter)
        query.trim().take(200).takeIf(String::isNotEmpty)?.let {params["search"]=it}
        if(system.isNotEmpty())params["keywords"]=system
        return "https://limbus.eldritchtools.com/builds/search?"+params.entries.joinToString("&") {
            "${it.key}=${URLEncoder.encode(it.value,"UTF-8")}" }
    }
    const val RECOMMENDATIONS="https://limbusdeck.com/en/recommended-parties"
    const val MIRROR_PLANS="https://limbus.eldritchtools.com/md-plans"
}
