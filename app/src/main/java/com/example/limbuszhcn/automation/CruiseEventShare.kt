package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject

/** Share just the pack, event stage and exact option. Task and team data stay local. */
internal object CruiseEventShare {
    const val MAX_LENGTH=256*1024
    private fun document(rows:List<CruisePackEventChoice>):String {
        CruisePackEventChoices.validate(rows)
        require(rows.isNotEmpty())
        return JSONObject().put("type","bybus.pack.events").put("choices",JSONArray(rows.map{it.json()})).toString()
    }
    fun export(rows:List<CruisePackEventChoice>)=CruiseShareCode.encodeEvents(document(rows)).also{require(it.length<=MAX_LENGTH)}
    fun preview(text:String):List<CruisePackEventChoice> {
        require(text.length in 1..MAX_LENGTH)
        val raw=CruiseShareCode.decodeEvents(text)
        val root=JSONObject(raw)
        require(root.getString("type")=="bybus.pack.events")
        val rows=CruisePackEventChoices.parse(root.getJSONArray("choices"))
        require(CruiseJsonImport(document(rows)).read()==CruiseJsonImport(raw).read())
        return rows
    }
}
