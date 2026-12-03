package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseFusionKeywordTest {
    private val root="Shop/Combine/KeywordPopup"
    private val strategy=MirrorStrategy(system=MirrorSystem.Rupture,fusion=FusionPolicy.System)
    private fun panel()=JSONObject().put("instance",10).put("keywordRequired",true)
        .put("keyword","None").put("selectedCount",0).put("keywordCover",1)
    private fun dialog(keyword:String)=JSONObject().put("type","EGOGift.EgoGiftCombineKeywordSelectUI")
        .put("instance",20).put("keyword",keyword).put("root",JSONArray(root.split('/'))).put("confirm",3)
    private fun frame(vararg models:JSONObject):CruiseFrame = CruiseFrame(5,4,3000,1200,800,listOf(
        CruiseControl(1,"Shop/Combine/Cover",emptyList(),50.0,50.0),
        CruiseControl(2,"$root/Burst",emptyList(),100.0,50.0),
        CruiseControl(3,"$root/Confirm",emptyList(),150.0,50.0)),"shop",JSONObject().put("models",JSONArray(models.toList())))

    @Test fun requiredKeywordIsChosenBeforeAnyIngredientAndReadBackBeforeContinuing() {
        val s=JSONObject();val p=panel()
        assertEquals(1,CruiseFusionKeyword.next(s,frame(),p,strategy,3000)?.action?.control?.id)
        val choice=JSONObject().put("type","MirrorDungeonKeywordButton").put("keyword","Burst").put("select",2)
        assertEquals(2,CruiseFusionKeyword.next(s,frame(dialog("None"),choice),p,strategy,4000)?.action?.control?.id)
        assertEquals(3,CruiseFusionKeyword.next(s,frame(dialog("Burst"),choice),p,strategy,5000)?.action?.control?.id)
        assertNotNull(CruiseFusionKeyword.next(s,frame(),p,strategy,6000))
        p.put("keyword","Burst")
        assertNull(CruiseFusionKeyword.next(s,frame(),p,strategy,7000))
        assertFalse(s.has("planNavigation"))
    }
    @Test fun keywordCannotBeChangedWhileMaterialsAreOnTheTable() {
        val s=JSONObject().put("status","running")
        assertNull(CruiseFusionKeyword.next(s,frame(),panel().put("selectedCount",1),strategy,3000)?.action)
        assertEquals("paused",s.getString("status"))
    }
    @Test fun keywordButtonsMustBelongToTheCurrentFusionDialog() {
        val s=JSONObject().put("status","running")
        val choice=JSONObject().put("type","MirrorDungeonKeywordButton").put("keyword","Burst").put("select",2)
        val f=frame(dialog("None"),choice)
        val foreign=f.copy(controls=f.controls.map{if(it.id==2)it.copy(path="OtherPopup/Burst")else it})
        assertNull(CruiseFusionKeyword.next(s,foreign,panel(),strategy,3000)?.action)
        assertEquals("paused",s.getString("status"))
    }
    @Test fun legacyPanelAndAlreadySelectedKeywordDoNotOpenAnotherMenu() {
        assertNull(CruiseFusionKeyword.next(JSONObject(),frame(),JSONObject(),strategy,3000))
        assertNull(CruiseFusionKeyword.next(JSONObject(),frame(),panel().put("keyword","Burst"),strategy,3000))
        assertEquals("Random",CruiseFusionKeyword.expected(strategy.copy(system=MirrorSystem.Any)))
    }
}
