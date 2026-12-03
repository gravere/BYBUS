package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

internal data class CruiseDailyChoice(val number:Int,val stage:Int,val name:String,val level:Int,val unlocked:Boolean,val maximum:Int) {
    val title get()=if(level>0)"$name · Lv.$level" else name
    fun json()=JSONObject().put("number",number).put("stage",stage).put("name",name).put("level",level).put("unlocked",unlocked).put("maximum",maximum)
}

/** Saved display catalogue only. Each battle still verifies today's live stage and charge. */
internal object CruiseDailyCatalog {
    fun choices(source:JSONObject?,exp:Boolean):List<CruiseDailyChoice> {
        val a=source?.optJSONArray(if(exp)"experience" else "thread")?:return emptyList()
        return (0 until a.length()).mapNotNull {i->a.optJSONObject(i)?.let {
            val number=it.optInt("number");val stage=it.optInt("stage");val name=it.optString("name")
            if(number<=0||stage<=0||name.isBlank())null else CruiseDailyChoice(number,stage,name,it.optInt("level"),it.optBoolean("unlocked"),it.optInt("maximum"))
        }}.sortedBy{it.number}
    }
    fun capture(previous:JSONObject?,f:CruiseFrame,at:Long):JSONObject? {
        val out=JSONObject(previous?.toString()?:"{\"schema\":1}");var changed=false
        for(exp in listOf(true,false)) {
            val values=CruiseDaily.stages(f,exp).mapNotNull {stage->
                val n=CruiseDaily.number(stage,exp)?:return@mapNotNull null
                val name=stage.optString("name").replace(Regex("<[^>]*>"),"").trim()
                if(name.isBlank()||!stage.has("unlocked"))return@mapNotNull null
                val max=CruiseDaily.counter(f,stage)?.optInt("maxCount")?.takeIf{it>0}?:stage.optInt("maxCount")
                CruiseDailyChoice(n,stage.getInt("stage"),name,stage.optInt("level"),stage.getBoolean("unlocked"),max)
            }.groupBy{it.number}.values.mapNotNull { matches ->
                matches.distinct().singleOrNull()
            }
            if(values.isEmpty())continue
            val key=if(exp)"experience" else "thread"
            val serialized=JSONArray(values.sortedBy{it.number}.map{it.json()})
            // Avoid writing the same catalogue every observation tick; refresh once per game session.
            if(out.optJSONArray(key)?.toString()!=serialized.toString()||out.optInt(key+"Pid")!=f.pid) {
                out.put(key,serialized).put(key+"At",at).put(key+"Pid",f.pid);changed=true
            }
        }
        return out.takeIf{changed}
    }
    fun next(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        if(!s.has("jobSceneSince"))s.put("jobSceneSince",now)
        if(now-s.optLong("jobSceneSince")>60_000)return CruisePlanRunner.stop(s,"关卡读取未完成，请返回采光页面后继续")
        if(s.optString("catalogScene")!=f.scene) {
            s.put("catalogScene",f.scene).put("catalogSceneSince",now).put("catalogSceneGeneration",f.generation)
                .put("label","等待关卡页面加载")
            return null
        }
        if(f.generation<=s.optLong("catalogSceneGeneration")||now-s.optLong("catalogSceneSince")<1200)return null
        val phase=s.optInt("catalogPhase")
        val exp=phase==0
        val choices=capture(null,f,System.currentTimeMillis())?.let{choices(it,exp)}.orEmpty()
        if(choices.isNotEmpty()&&choices.any{it.unlocked}&&choices.filter{it.unlocked}.all{it.maximum>0}) {
            s.remove("planNavigation");s.remove("jobSceneSince")
            if(exp)s.put("catalogPhase",1).put("label","读取今日纺锤采光")
            else s.put("status","done").put("label","采光关卡已更新")
            return null
        }
        return CruiseDaily.open(s,f,exp,now)
    }
}
