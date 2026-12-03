package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise235Test {
    private val root="[Canvas]MirrorDungeonPanels/MirrorDungeonSelectBuffsPopup Variant"
    private fun frame(selected:Int=0,models:Boolean=true):CruiseFrame {
        val controls=listOf(CruiseControl(1,"Map/Node",emptyList(),60.0,60.0),
            CruiseControl(2,"$root/Panel/Choice",emptyList(),300.0,300.0),
            CruiseControl(3,"$root/Panel/Choice (1)",emptyList(),800.0,300.0))+
            if(selected>0)listOf(CruiseControl(4,"$root/Panel/Confirm",emptyList(),600.0,500.0)) else emptyList()
        val rows=JSONArray()
        if(models) {
            rows.put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonSelectBuffsPopup")
                .put("root",JSONArray(root.split('/'))).put("notSelected",selected==0).put("selectedGift",selected).put("confirm",4))
            for((id,gift) in listOf(2 to 100,3 to 101)) rows.put(JSONObject()
                .put("type","Dungeon.Mirror.MirrorDungeonSelectBuffsButton").put("select",id).put("gift",gift))
        }
        return CruiseFrame(7,4,3000,1200,800,controls,"event-effect",JSONObject().put("models",rows))
    }
    @Test fun eventEffectsPreemptMapAndWaitForGameSelectionBeforeConfirming() {
        val s=JSONObject()
        assertTrue(CruiseEventBuffs.present(frame()))
        assertEquals(2,CruiseEventBuffs.next(s,frame(),3000)?.control?.id)
        assertEquals(4,CruiseEventBuffs.next(JSONObject(),frame(100),4000)?.control?.id)
        assertNull(CruiseEventBuffs.next(JSONObject(),frame(999),4000))
    }
    @Test fun visiblePopupWithoutTypedStateNeverFallsThroughToMap() {
        val f=frame(models=false)
        assertTrue(CruiseEventBuffs.present(f))
        val s=JSONObject()
        assertNull(CruiseEventBuffs.next(s,f,3000))
        assertEquals("读取事件效果",s.getString("label"))
    }
}
