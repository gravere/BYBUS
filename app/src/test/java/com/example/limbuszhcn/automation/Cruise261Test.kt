package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise261Test {
    @Test fun openingHonoursEveryPriorityAndConfirmsAtOneTwoOrThreeGifts() {
        for(limit in 1..3) for((preference,order) in CruiseTeamChoices.openingOrders.withIndex()) {
            val gifts=JSONArray((0..2).map{JSONObject().put("index",it).put("gift",901+it).put("selected",false).put("select",it+1)})
            val panel=JSONObject().put("instance",10).put("keyword","Combustion").put("maximum",limit).put("gifts",gifts).put("confirm",5)
            val state=JSONObject().put("status","running").put("teamSnapshot",JSONObject()
                .put("opening_items",true).put("opening_items_select",preference).put("opening_items_system",MirrorSystem.Burn.aalc))
            val frame=CruiseFrame(7,1,3000,1200,800,(1..5).map{CruiseControl(it,"UI/$it",emptyList(),100.0,100.0)},"opening",JSONObject())
            for(step in 0 until limit) {
                val action=CruiseTeamChoices.opening(state,frame.copy(generation=step+1L),panel,MirrorStrategy(),3000+step*2000L)
                assertEquals("limit=$limit preference=$preference step=$step",order[step]+1,action?.control?.id)
                gifts.getJSONObject(order[step]).put("selected",true)
            }
            assertEquals("Must confirm without attempting another gift",5,
                CruiseTeamChoices.opening(state,frame.copy(generation=10),panel,MirrorStrategy(),15000)?.control?.id)
        }
    }
    @Test fun openingUsesLiveLimitAndWaitsForSelectionCounterToCatchUp() {
        val gifts=JSONArray((0..2).map{JSONObject().put("index",it).put("selected",it<2).put("select",it+1)})
        val panel=JSONObject().put("instance",10).put("keyword","Combustion").put("maximum",3)
            .put("displayMaximum",2).put("selectedCount",2).put("gifts",gifts).put("confirm",5)
        val state=JSONObject().put("status","running").put("teamSnapshot",JSONObject()
            .put("opening_items",true).put("opening_items_select",0).put("opening_items_system",MirrorSystem.Burn.aalc))
        val frame=CruiseFrame(7,1,3000,1200,800,(1..5).map{CruiseControl(it,"UI/$it",emptyList(),100.0,100.0)},"opening",JSONObject())
        assertEquals(5,CruiseTeamChoices.opening(state,frame,panel,MirrorStrategy(),3000)?.control?.id)
        panel.put("selectedCount",1)
        assertNull(CruiseTeamChoices.opening(state,frame.copy(generation=2),panel,MirrorStrategy(),5000))
        panel.put("selectedCount",2).put("displayMaximum",3)
        assertEquals(3,CruiseTeamChoices.opening(state,frame.copy(generation=3),panel,MirrorStrategy(),7000)?.control?.id)
    }
    @Test fun processBindingEvidenceRoundTripsThroughTheRealStoreAndExporter() {
        val root=java.nio.file.Files.createTempDirectory("bybus-binding-test").toFile()
        try {
            val store=AutomationStore(root)
            assertNull(store.read("process-binding.json"))
            store.write("process-binding.json",JSONObject().put("schema",1).put("pid",123)
                .put("importance",125).put("state","bound"))
            assertEquals(123,store.read("process-binding.json")!!.getInt("pid"))
            val result=JSONObject(CruiseDiagnostics.collect(root,100)).getJSONObject("processBinding")
            assertEquals("bound",result.getString("state"))
            assertEquals(125,result.getInt("importance"))
        } finally { root.deleteRecursively() }
    }
    @Test fun openingClosesBlockingDescriptionBeforeNextGiftAndBeforeConfirming() {
        val gifts=JSONArray((0..2).map{JSONObject().put("index",it).put("gift",901+it).put("selected",it==0).put("select",it+1)})
        gifts.getJSONObject(0).put("descriptionVisible",true)
        val panel=JSONObject().put("keyword","Combustion").put("maximum",3).put("gifts",gifts).put("dismissDescription",4).put("confirm",5)
        val controls=(1..5).map{CruiseControl(it,"UI/$it",emptyList(),100.0,100.0,role=if(it==4)"opening_dismiss" else "")}
        val frame=CruiseFrame(7,4,3000,1200,800,controls,"opening",JSONObject())
        val state=JSONObject().put("status","running")
        val strategy=MirrorStrategy(system=MirrorSystem.Burn)
        assertEquals("plan_opening_dismiss",CruiseTeamChoices.opening(state,frame,panel,strategy,3000)?.purpose)
        assertNull(CruiseTeamChoices.opening(state,frame,panel,strategy,3500))
        gifts.getJSONObject(0).put("descriptionVisible",false)
        assertEquals(2,CruiseTeamChoices.opening(state,frame.copy(generation=5),panel,strategy,4000)?.control?.id)
        gifts.getJSONObject(1).put("selected",true).put("descriptionVisible",true)
        assertEquals(4,CruiseTeamChoices.opening(state,frame.copy(generation=6),panel,strategy,5000)?.control?.id)
        gifts.getJSONObject(1).put("descriptionVisible",false)
        gifts.getJSONObject(2).put("selected",true)
        assertEquals(5,CruiseTeamChoices.opening(state,frame.copy(generation=7),panel,strategy,6000)?.control?.id)
    }
    @Test fun bindingTargetsOnlyHostGuestSlots() {
        assertEquals(0,CruiseProcessTarget.slot("host","host:p0"))
        assertEquals(99,CruiseProcessTarget.slot("host","host:p99"))
        for(name in listOf("host","host:x","host:p100","host:p-1","host:p01","other:p1","host:p1:helper"))
            assertNull(CruiseProcessTarget.slot("host",name))
    }
    @Test fun quoteDiagnosticsExposeMismatchWithoutAccountOrTeamContents() {
        val state=JSONObject().put("observationCheck",JSONObject().put("cost",150).put("tableCost",150)
            .put("quotedBalance",300).put("inventoryBalance",350).put("costReadable",true).put("private","PRIVATE"))
            .put("observationTx",JSONObject().put("phase","sent").put("cost",150).put("ids",JSONArray(listOf(999))))
        val evidence=CruiseDiagnostics.snapshot(state,null,null,null,10)
        assertEquals(300,evidence.getJSONObject("observation").getInt("quotedBalance"))
        assertEquals(350,evidence.getJSONObject("observation").getInt("inventoryBalance"))
        assertFalse(evidence.toString().contains("PRIVATE"));assertFalse(evidence.toString().contains("999"))
    }
}
