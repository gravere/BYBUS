package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CruisePersistentSessionTest {
    private fun frame(at:Long=5000,modules:Int=20,result:Int?=null)=CruiseFrame(10,4,at,1200,800,
        listOf(CruiseControl(1,"UI/[Script]LowerMenuButtonSlot (2)",emptyList(),300.0,200.0)),"home",
        JSONObject().put("focused",true).put("inventory",JSONObject().put("modules",modules))
            .put("models",JSONArray().apply{result?.let{put(JSONObject().put("type","MainUI.BattleResultUIPanel").put("instance",it))}}))

    @Test fun screenChangePreservesTaskAndFinancialJournalsButExplicitPauseWins() {
        val s=JSONObject().put("status","running").put("planStep",2).put("completedInStep",3).put("modulesUsed",10)
            .put("shopTransaction",JSONObject().put("kind","buy").put("beforeCost",300))
        CruiseTakeover.request(s,"定位中")
        assertEquals("recovering",s.getString("status"));assertTrue(s.getBoolean("takeoverRequested"))
        assertEquals(2,s.getInt("planStep"));assertEquals(3,s.getInt("completedInStep"));assertEquals(10,s.getInt("modulesUsed"))
        assertEquals(300,s.getJSONObject("shopTransaction").getInt("beforeCost"))
        s.put("status","paused");s.remove("takeoverRequested")
        CruiseTakeover.request(s,"定位中")
        assertEquals("paused",s.getString("status"));assertFalse(s.has("takeoverRequested"))
    }
    @Test fun unchangedUiEpochStillProcessesNewCapturedFrame() {
        val s=JSONObject().put("status","running").put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1)),AutomationBudget(18,0)).json())
        assertNull(CruisePlanRunner.next(s,frame(),5000))
        assertNotNull(CruisePlanRunner.next(s,frame(at=6500),6500))
    }
    @Test fun skipReceiptRequiresNewResultSameProcessAndExactModuleDeduction() {
        val tx=JSONObject().put("pid",10).put("at",4000).put("before",25).put("cost",5).put("oldResult",2)
        fun result(id:Int)=JSONObject().put("instance",id)
        assertTrue(CruiseDailySkip.settled(tx,frame(),result(3)))
        assertFalse(CruiseDailySkip.settled(tx,frame(modules=25),result(3)))
        assertFalse(CruiseDailySkip.settled(tx,frame(),result(2)))
        assertFalse(CruiseDailySkip.settled(tx,frame(),null))
        assertFalse(CruiseDailySkip.settled(tx,frame().copy(pid=11),result(3)))
        assertFalse(CruiseDailySkip.settled(tx,frame(at=4000),result(3)))
    }
    @Test fun skipCompletionIsCountedOnceAfterResultCloses() {
        val step=AutomationStep(AutomationJob.Experience,2,JSONObject().put("skip",true))
        val s=JSONObject().put("status","running").put("planStep",0).put("modulesUsed",10)
            .put("dailySkipTx",JSONObject().put("accounted",true).put("count",2))
        CruiseDailySkip.next(s,frame(),step,AutomationBudget(20,0),6000)
        assertEquals(1,s.getInt("planStep"));assertEquals(10,s.getInt("modulesUsed"));assertFalse(s.has("dailySkipTx"))
    }
    @Test fun skipConfirmationUsesLiveCardPriceAndPopupCurrencyNotMissingTotalField() {
        // Game 1.120.1: EXP #10 costs 3 normally, 6 to skip; popup only exposes ITEM_ID and x2.
        val source=JSONObject().put("type","MainUI.ExpDungeonItem").put("stage",18).put("unlocked",true)
            .put("count",1).put("cost",3).put("unitCost",3).put("costText","-3").put("usesModules",true)
            .put("skipData",JSONObject().put("cost",6).put("unitCost",6).put("costText","-6").put("usesModules",true))
        val review=JSONObject().put("stage",18).put("count",1).put("cost",6)
        val popup=JSONObject().put("usesModules",true).put("multiplier",2)
        assertTrue(CruiseDailySkip.confirmedQuote(review,popup,source,true))
        assertFalse(CruiseDailySkip.confirmedQuote(review,popup,null,true))
        assertFalse(CruiseDailySkip.confirmedQuote(review,popup,JSONObject(source.toString()).put("stage",17),true))
        assertFalse(CruiseDailySkip.confirmedQuote(review,popup,JSONObject(source.toString()).put("count",2),true))
        assertFalse(CruiseDailySkip.confirmedQuote(review,JSONObject(popup.toString()).put("usesModules",false),source,true))
        val changed=JSONObject(source.toString());changed.getJSONObject("skipData").put("costText","-12")
        assertFalse(CruiseDailySkip.confirmedQuote(review,popup,changed,true))
        assertEquals(10,CruisePlanSettings(daily=true,exp=0,thread=0,expSkip=1,threadSkip=1).moduleBudget())
    }
    @Test fun threadSkipSelectsTodaysEnabledButtonAmongSevenPooledDayCards() {
        val f=frame().copy(controls=listOf(CruiseControl(4,"ThreadDungeon/Today/Button_skip",emptyList(),400.0,400.0)),
            raw=JSONObject().put("models",JSONArray((1..7).map {day->JSONObject()
                .put("type","MainUI.ThreadDungeonItem").put("instance",100+day).put("skipButton",day)})))
        val action=CruiseDailySkip.next(JSONObject().put("status","running"),f,
            AutomationStep(AutomationJob.Thread,1,JSONObject().put("skip",true)),AutomationBudget(4,0),5000)
        assertEquals(4,action?.control?.id)
    }
    @Test fun threadConfirmationRetainsOnlyTheSelectedQuoteWhenStagePanelHides() {
        val quote=JSONObject().put("type","MainUI.ThreadDungeonSelectStageButton").put("stage",34)
            .put("unlocked",true).put("skip",true).put("count",1).put("cost",4).put("costText","-4")
            .put("unitCost",4).put("usesModules",true)
        val review=JSONObject().put("stage",34).put("count",1).put("cost",4).put("quote",quote)
        val popup=JSONObject().put("usesModules",true).put("multiplier",2)
        assertTrue(CruiseDailySkip.confirmedQuote(review,popup,null,false))
        assertFalse(CruiseDailySkip.confirmedQuote(JSONObject().put("stage",34).put("count",1).put("cost",4),popup,null,false))
        quote.put("costText","-8")
        assertFalse(CruiseDailySkip.confirmedQuote(review,popup,null,false))
    }
    @Test fun multipleSavedConfigurationsKeepSkipCountsAndSystemsIndependently() {
        val dir=Files.createTempDirectory("cruise-presets").toFile()
        try {
            val store=CruisePresets(AutomationStore(dir))
            val systems=MirrorStrategy().withSystem(MirrorSystem.Burn).withSystem(MirrorSystem.Bleed)
            val first=CruisePlanSettings(daily=true,exp=0,thread=0,expSkip=2,threadSkip=3,strategy=systems)
            val a=store.save("每日跳过",null,"winrate",first,1)
            val b=store.save("第二套",null,"damage",CruisePlanSettings(missions=true),2)
            assertEquals(listOf(b.id,a.id),store.list().map{it.id})
            val restored=store.list().last().plan
            assertEquals(2,restored.expSkip);assertEquals(3,restored.threadSkip)
            assertEquals(setOf(MirrorSystem.Burn,MirrorSystem.Bleed),restored.strategy.selectedSystems)
            assertEquals(listOf(2,3),restored.plan().steps.map{it.count})
            assertTrue(restored.plan().steps.all{it.options.getBoolean("skip")})
            store.delete(a.id);assertEquals(listOf(b.id),store.list().map{it.id})
            assertEquals("damage",store.list().single().policy)
        } finally { dir.deleteRecursively() }
    }
    @Test fun multipleSystemsBuyEitherAndProtectBothFromSpareFusion() {
        val strategy=MirrorStrategy(system=MirrorSystem.Burn,buy=true,reserve=0,spendLimit=1000,
            fusion=FusionPolicy.Spare,systems=setOf(MirrorSystem.Burn,MirrorSystem.Bleed))
        fun item(id:Int,keyword:String)=JSONObject().put("instance",id).put("gift",id).put("kind","gift")
            .put("keyword",keyword).put("price",20).put("sold",false).put("clickable",true).put("tier",2)
            .put("owned",true).put("allowed",true).put("empty",false).put("noCombine",false).put("constraint",false).put("hardship",false).put("upgrade",0)
        val gifts=listOf(item(1,"Combustion"),item(2,"Laceration"))
        assertNotNull(CruiseShop.purchase(listOf(gifts[0]),strategy,200,0))
        assertNotNull(CruiseShop.purchase(listOf(gifts[1]),strategy,200,0))
        assertTrue(CruiseShop.ingredients(gifts,null,strategy,3).isEmpty())
        assertEquals(strategy.selectedSystems,MirrorStrategy.parse(strategy.json()).selectedSystems)
    }
}
