package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Resolve a band only from this battle. Keep the original schedule across scene transitions. */
internal object HelmFloor {
    fun forget(state:JSONObject){
        for(key in listOf("helmBase","helmFloor","helmScene","helmSceneName","helmSceneController","helmDetectedScene","helmDetectedController","floorReadAt"))state.remove(key)
    }
    fun inFlight(state:JSONObject)=state.has("pending")||state.has("egoIntent")||
        state.has("smartInput")||state.has(CruiseBattleReceipt.KEY)

    // A venue is an observation. It must never grant control or imply a saved override.
    fun select(state:JSONObject,battle:JSONObject):Boolean {
        val scene=HelmScene.of(battle)
        val controller=battle.optInt("controllerId")
        val missing=battle.optString("stageType").isBlank()
        if(controller!=0 && scene!=null) {
            state.put("helmDetectedController",controller).put("helmDetectedScene",scene.name)
        } else if(controller==0 || !missing || controller!=state.optInt("helmDetectedController")) {
            state.remove("helmDetectedController")
            state.remove("helmDetectedScene")
        }
        val opts=state.optJSONObject("battleOptions")?:return true
        val root=state.optJSONObject("helmBase")?:opts.optJSONObject("smart")?:return true
        if(!root.optBoolean("enabled")||!root.has("floors")&&!root.has("scenes"))return true
        val same=controller!=0&&state.optInt("helmSceneController")==controller
        if(missing&&same)return true
        if(missing&&root.has("floors"))return false
        val number=if(scene==SmartVenue.Mirror&&root.has("floors"))battle.optInt("guardFloorIndex",-1)+1 else 0
        if(scene==SmartVenue.Mirror&&root.has("floors")&&number !in 1..15)return false
        // A pre-1.5 floor-only checkpoint has no scene field. Reuse the already
        // selected policy, including during background start readback.
        val key=if(root.has("scenes"))scene?.name.orEmpty() else ""
        if(state.optInt("helmFloor",-1)==number&&state.optString("helmScene")==key){
            state.put("helmSceneController",controller)
            return true
        }
        if(inFlight(state))return false
        val policy=SmartPolicy.parse(root)
        val floor=policy.floors[number]
        val preset=scene?.let{policy.scenes[it]}
        val chosen=floor?:preset?:policy.plain()
        SmartBattle.finished(state)
        state.put("helmBase",root).put("helmFloor",number).put("helmScene",key).put("helmSceneController",controller)
        state.put("helmSceneName",when{
            floor!=null->"镜牢第 $number 层"
            preset!=null->scene.title
            else->"通用"
        })
        state.getJSONObject("battleOptions").put("smart",chosen.json())
        return true
    }

    fun deployment(s:JSONObject):CruiseBattleOptions {
        val opts=SmartBattle.explicit(s)
        val base=s.optJSONObject("helmBase")?.let(SmartPolicy::parse)?:opts.smart
        if(base.floors.isEmpty()){
            if(!base.enabled||base.scenes.isEmpty())return opts
            return opts.copy(smart=base.scenes[SmartVenue.Mirror]?:base.plain())
        }
        val n=s.optInt("mirrorFloor",-1)+1
        return opts.copy(smart=if(n in 1..15&&!s.optBoolean("mirrorProgressStale")) base.onFloor(n)
            else SmartPolicy())
    }
}
