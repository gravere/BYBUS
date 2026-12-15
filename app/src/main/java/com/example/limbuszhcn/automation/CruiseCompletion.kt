package com.example.limbuszhcn.automation

import org.json.JSONObject

internal object CruiseCompletion {
    fun returnTab(s:JSONObject)=if(s.optBoolean("syncOnly"))1 else 0
    fun shouldReturn(s:JSONObject,session:String)=s.optString("status")=="done" &&
        s.optString("hostSession")==session && !s.optBoolean("returnClaimed") &&
        (s.optBoolean("syncOnly")||s.optBoolean("catalogOnly")||s.optBoolean("inventoryOnly"))
}
