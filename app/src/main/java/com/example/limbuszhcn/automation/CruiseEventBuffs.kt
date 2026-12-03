package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Event rewards can outlive ChoiceEventController while the map is still reachable beneath them. */
internal object CruiseEventBuffs {
    private const val panelType="Dungeon.Mirror.MirrorDungeonSelectBuffsPopup"
    private const val itemType="Dungeon.Mirror.MirrorDungeonSelectBuffsButton"
    fun present(f:CruiseFrame)=CruisePlanRunner.data(f,panelType).isNotEmpty()||
        f.controls.any{it.path.contains("/MirrorDungeonSelectBuffsPopup")}

    fun next(s:JSONObject,f:CruiseFrame,now:Long):CruiseBattle.Action? {
        val panel=CruisePlanRunner.data(f,panelType).singleOrNull()
        val root=panel?.optJSONArray("root")?.let{p->(0 until p.length()).joinToString("/"){p.optString(it)}}.orEmpty()
        if(panel==null||root.isBlank()||!panel.has("notSelected")||!panel.has("selectedGift"))
            return CruisePlanRunner.waitOrPause(s,now,"读取事件效果")
        val items=CruisePlanRunner.data(f,itemType).mapNotNull { item ->
            val button=CruisePlanRunner.button(f,item,"select")?.takeIf{it.path.startsWith("$root/")}?:return@mapNotNull null
            item.takeIf{it.optInt("gift")>0}?.let{it to button}
        }
        if(items.size !in 1..12||items.map{it.first.getInt("gift")}.distinct().size!=items.size)
            return CruisePlanRunner.waitOrPause(s,now,"等待事件效果选项")
        if(!panel.getBoolean("notSelected")) {
            val selected=items.singleOrNull{it.first.getInt("gift")==panel.getInt("selectedGift")}
                ?:return CruisePlanRunner.waitOrPause(s,now,"核对已选事件效果")
            val confirm=CruisePlanRunner.button(f,panel,"confirm")?.takeIf{it.path.startsWith("$root/")}
            s.put("eventBuffChoice",JSONObject().put("gift",selected.first.getInt("gift"))
                .put("title",selected.first.optString("title")).put("pid",f.pid).put("generation",f.generation))
            return CruisePlanRunner.send(s,f,confirm,"确认事件效果",now)
        }
        // A stable visible order is the fallback for equal, unconfigured event rewards.
        // Do not infer a hidden effect or acknowledge a selection until the game reports it.
        val choice=items.minWithOrNull(compareBy<Pair<JSONObject,CruiseControl>>{it.second.x}.thenBy{it.second.y})!!
        return CruisePlanRunner.send(s,f,choice.second,"选择事件效果",now)
    }
}
