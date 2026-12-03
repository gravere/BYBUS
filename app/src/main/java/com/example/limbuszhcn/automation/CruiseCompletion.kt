package com.example.limbuszhcn.automation

import org.json.JSONObject

internal object CruiseCompletion {
    fun shouldReturn(s:JSONObject,session:String)=s.optString("status")=="done" &&
        s.optString("hostSession")==session && !s.optBoolean("returnClaimed") &&
        (s.optBoolean("syncOnly")||s.optBoolean("catalogOnly")||s.optBoolean("inventoryOnly"))
}
