package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseOpeningCategoryTest {
    private val swipe="plan_scroll_opening_category"
    private val hit=MirrorSystem.Blunt.keyword
    private fun model(y:Double,id:Int=7,keyword:String=hit)=JSONObject().put("select",id).put("keyword",keyword)
        .put("centerX",200).put("centerY",y)
    private fun panel(position:Double,vararg rows:JSONObject)=JSONObject().put("instance",61).put("keyword","Combustion")
        .put("categories",JSONArray(rows.toList())).put("scroll",4).put("scrollTop",100).put("scrollBottom",500)
        .put("scrollLeft",100).put("scrollRight",300).put("scrollPosition",position)
    private fun frame(sequence:Long,y:Double=550.0,role:String="opening_category_scroll")=CruiseFrame(80,sequence,sequence*2000,1200,800,
        listOf(CruiseControl(4,"Opening/Scroll",emptyList(),200.0,300.0,role),
            CruiseControl(7,"Opening/Scroll/Hit",emptyList(),200.0,y),
            CruiseControl(8,"Opening/Scroll/Burn",emptyList(),200.0,340.0)), "opening",JSONObject())
    private fun state()=JSONObject().put("status","running")
    private fun ack(s:JSONObject,sequence:Long=1,delivered:Boolean=true) {
        s.put("lastInput",JSONObject().put("purpose",swipe).put("delivered",delivered)
            .put("pid",80).put("generation",sequence).put("at",sequence*2000+50))
    }

    @Test fun clippedStrikeScrollsThenSelectsOnlyTheExactRowAfterFreshDelivery() {
        val s=state().put("teamSnapshot",JSONObject().put("opening_items",true).put("opening_items_system",MirrorSystem.Blunt.aalc))
        val panel=panel(.9,model(550.0),model(340.0,8,"Combustion"))
        val first=CruiseTeamChoices.opening(s,frame(1),panel,MirrorStrategy(),2000)
        assertEquals(swipe,first?.purpose)
        assertEquals(4,first?.control?.id)
        assertTrue((first?.dragY?:0.0)<0)
        val visible=panel(.5,model(400.0),model(340.0,8,"Combustion"))
        assertNull(CruiseTeamChoices.opening(s,frame(2,400.0),visible,MirrorStrategy(),4000))
        ack(s)
        assertNull(CruiseTeamChoices.opening(s,frame(1,400.0),visible,MirrorStrategy(),4000))
        val next=CruiseTeamChoices.opening(s,frame(2,400.0),visible,MirrorStrategy(),4000)
        assertEquals(7,next?.control?.id)
        assertEquals("plan_navigate",next?.purpose)
        assertFalse(s.has("openingCategoryScroll"))
    }

    @Test fun absentRecycledStrikeSearchesOwnedListThenReversesAtBottom() {
        val s=state()
        val other=model(350.0,8,"Combustion")
        val a=CruiseOpeningCategory.select(s,frame(1),panel(.4,other),hit,"打击",2000)
        assertEquals(swipe,a?.purpose);assertTrue((a?.dragY?:0.0)<0)
        ack(s)
        val b=CruiseOpeningCategory.select(s,frame(2),panel(0.0,other),hit,"打击",4000)
        assertEquals(swipe,b?.purpose);assertTrue((b?.dragY?:0.0)>0)
        ack(s,2)
        assertNull(CruiseOpeningCategory.select(s,frame(3),panel(1.0,other),hit,"打击",6000))
        assertEquals("paused",s.optString("status"))
    }

    @Test fun ambiguousOrForeignViewportDoesNotTriggerScrollOrWrongSelection() {
        val other=model(350.0,8,"Combustion")
        val s=state()
        assertNull(CruiseOpeningCategory.select(s,frame(1,role="shop_scroll"),panel(.8,other),hit,"打击",2000))
        assertNull(CruiseOpeningCategory.select(s,frame(1),panel(.8,model(550.0),model(535.0,8)),hit,"打击",2000))
        assertFalse(s.has("openingCategoryScroll"))
    }

    @Test fun untouchedOrStagnantScrollCannotBeMistakenForSuccess() {
        val s=state()
        val p=panel(.6,model(540.0))
        assertNotNull(CruiseOpeningCategory.select(s,frame(1),p,hit,"打击",2000))
        ack(s,delivered=false)
        assertNull(CruiseOpeningCategory.select(s,frame(2),p,hit,"打击",4000))
        for(i in 2L..3L) {
            ack(s,i-1)
            assertEquals(swipe,CruiseOpeningCategory.select(s,frame(i),p,hit,"打击",i*2000)?.purpose)
        }
        ack(s,3)
        assertNull(CruiseOpeningCategory.select(s,frame(4),p,hit,"打击",8000))
        assertEquals("paused",s.optString("status"))
    }
}
