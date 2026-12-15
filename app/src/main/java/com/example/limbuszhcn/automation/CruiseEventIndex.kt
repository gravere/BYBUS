package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Mirror Dungeon 8. Only follow the generator instructions belonging to the selected floor. */
internal object CruiseEventIndex {
    private fun JSONArray.entries(limit:Int):List<JSONObject> {
        require(length()<=limit)
        return List(length()){getJSONObject(it)}
    }
    private fun JSONObject.ids(key:String):List<Int> {
        val array=getJSONArray(key)
        require(array.length()<=128)
        return List(array.length()){ (array.get(it) as Int).also { id->require(id>0) } }
    }
    private fun JSONObject.special():List<Int> {
        if(!has("specialEventProb"))return emptyList()
        val probability=getDouble("specialEventProb")
        require(probability in 0.0..1.0)
        return if(probability>0) ids("specialEventPool") else emptyList()
    }

    fun compile(tables:List<JSONObject>,previous:JSONObject):JSONObject {
        val rows=tables.flatMap{it.getJSONArray("list").entries(500)}
        val byId=rows.associateBy{it.getInt("id")}
        require(byId.size==rows.size)
        val packs=JSONObject()
        val dedicated=JSONObject()
        for((id,row) in byId) {
            val events=linkedSetOf<Int>()
            val special=linkedSetOf<Int>()
            val steps=row.getJSONArray("mapGenSequence").entries(32)
            require(steps.isNotEmpty())
            var fixed=false
            var filled=false
            for(step in steps) {
                when(step.getString("type")) {
                    "FILL_MAP_BY_THEMEFLOOR_MAPGENOPTION" -> {
                        val pool=byId.getValue(step.getInt("numberValue")).getJSONObject("mapGenOption")
                        events.addAll(pool.ids("eventPool"))
                        special.addAll(pool.special())
                        filled=true
                    }
                    "CREATE_FIXED_FLOOR" -> {
                        val nodes=step.getJSONArray("nodeList").entries(160)
                        require(nodes.isNotEmpty())
                        for(node in nodes) if(node.getInt("encounterType")==3) {
                            val event=node.getInt("encounterId")
                            if(event>0)events.add(event)
                        }
                        fixed=true
                    }
                    "FILL_EMPTY_EVENT","OVERRIDE_RANDOM_EVENT_BY_CURSE_EVENT" -> events.addAll(step.ids("numberList"))
                    "FILL_EMPTY_BOSS","CREATE_EMPTY_MD4_FLOOR" -> Unit
                    else -> error("Unsupported floor operation")
                }
            }
            require(filled || fixed)
            if(fixed)special.addAll(row.getJSONObject("mapGenOption").special().filter{it in events})
            events.addAll(special)
            packs.put(id.toString(),JSONArray(events.toList()))
            if(special.isNotEmpty())dedicated.put(id.toString(),JSONArray(special.sorted()))
        }
        val data=JSONObject().put("schema",1).put("dungeon",8).put("packs",packs).put("special",dedicated)
        val members=CruisePackEventCatalog.parseMembership(data)
        val old=CruisePackEventCatalog.parseMembership(previous)
        // Preserve the last complete mapping on truncated tables. User choices have separate storage.
        require(members.keys.containsAll(old.keys))
        require(old.all { (id,events)->events.isEmpty() || members.getValue(id).isNotEmpty() })
        require(members.values.flatten().toSet().containsAll(old.values.flatten()))
        val typed=CruisePackEventCatalog.special(data,members)
        require(typed.values.flatten().toSet().containsAll(CruisePackEventCatalog.special(previous,old).values.flatten()))
        return data
    }

    fun stages(previous:JSONObject,fetch:(String)->JSONObject):JSONObject {
        val source=fetch("https://raw.githubusercontent.com/gravere/BYBUS/main/app/src/main/assets/automation/pack-event-stages.json")
        val update=CruisePackEventCatalog.parseStageLinks(source)
        val local=CruisePackEventCatalog.parseStageLinks(previous)
        require(update.isNotEmpty())
        // The bundled table can be newer than the public release during rollout.
        if(update.all { (id,children)->local[id]?.containsAll(children)==true })return previous
        require(local.all { (id,children)->update[id]?.containsAll(children)==true })
        return JSONObject().put("schema",1).put("dungeon",8).put("links",source.getJSONObject("links"))
    }
}
