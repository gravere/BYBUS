package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Replanning preserves the job and every outstanding resource journal. */
internal object CruiseTakeover {
    fun request(state:JSONObject,label:String) {
        if(state.optString("status")=="paused")return
        state.put("takeoverRequested",true).put("status","recovering").put("label",label)
    }
}
