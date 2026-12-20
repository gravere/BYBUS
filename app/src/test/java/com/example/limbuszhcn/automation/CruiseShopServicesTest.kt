package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseShopServicesTest {
    @Test fun exchangePrecedesEachRefreshIncludingReusedEntryButKeepsTheVisitLimit() {
        val strategy=MirrorStrategy(shop=CruiseShopOptions(refreshLimit=2,skillExchange=SkillExchange.OneToThree,
            maxExchanges=2,skillPersonalities=listOf(10103)))
        val skill=JSONObject().put("kind","skill").put("clickable",true).put("instance",8).put("select",8).put("personality",10103)
        val refresh=JSONObject().put("kind","refresh").put("clickable",true).put("usesCost",true)
            .put("price",30).put("instance",7).put("select",7)
        val items=listOf(refresh,skill)
        val s=JSONObject();val p=JSONObject()
        fun stock(i:Int)=shop(1000-30*i).put("refreshCount",i+1)
        fun check(i:Int)=CruiseShopServices.begin(s,frame(generation=3L+i),strategy,p,stock(i),items,1000L+2000*i,
            CruiseShopServices.Stage.Restock)?.action?.control?.id
        assertEquals(8,check(0))
        s.remove("shopTransaction");s.remove("planNavigation")
        p.put("skillDone_8",true).put("exchanged",1)
        assertEquals(7,check(0))
        val tx=s.getJSONObject("shopTransaction")
        CruiseShopServices.pending(s,frame(generation=4),strategy,p,stock(0),tx,1600)
        assertTrue(p.optBoolean("skillDone_8"))
        CruiseShopServices.pending(s,frame(generation=5),strategy,p,stock(1),tx,2100)
        assertEquals(8,check(1));assertEquals(1,p.getInt("exchanged"))
        s.remove("shopTransaction");s.remove("planNavigation")
        p.put("exchanged",2)
        assertEquals(7,check(1))
        assertNull(CruiseShopServices.begin(JSONObject(),frame(),strategy,JSONObject(),stock(0),items,1000,
            CruiseShopServices.Stage.Finish))
    }
    private fun model(type:String)=JSONObject().put("type",type)
    private fun frame(vararg models:JSONObject,generation:Long=3)=CruiseFrame(17,generation,5000,1200,800,
        (1..8).map{CruiseControl(it,"Shop/Button$it",emptyList(),it*100.0,200.0)},
        "shop",JSONObject().put("models",JSONArray(models.toList())))
    private fun shop(balance:Int,level:Int=0)=model("Dungeon.Shop.MirrorDungeonShopUIController")
        .put("cost",balance).put("inventory",JSONArray().put(JSONObject().put("gift",10).put("upgrade",level)))
    private fun enhancement()=JSONObject().put("kind","enhance").put("phase","selected").put("gift",10).put("at",1000)
    private fun slot()=model(CruiseShopServices.UPGRADE_SLOT).put("gift",10).put("upgrade",0).put("maximum",2)
    private fun panel()=model(CruiseShopServices.UPGRADE).put("gift",10).put("close",5).put("upgrade",2)
    private fun confirm(target:Int=1)=model(CruiseShopServices.UPGRADE_CONFIRM).put("instance",44).put("gift",10).put("upgrade",0)
        .put("target",target).put("beforeCost",1000).put("afterCost",950).put("confirm",3).put("close",6)
    private fun stableConfirm(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy,p:JSONObject,shop:JSONObject,tx:JSONObject,now:Long):CruiseShopServices.Step {
        assertNull(CruiseShopServices.pending(s,f.copy(generation=f.generation-1,elapsed=now-400),strategy,p,shop,tx,now-400).action)
        assertEquals("selected",tx.getString("phase"))
        return CruiseShopServices.pending(s,f.copy(elapsed=now),strategy,p,shop,tx,now)
    }

    @Test fun exhaustedBudgetAndDisabledQuotesDoNotLoopOrCommit() {
        val rule=MirrorStrategy(reserve=100,shop=CruiseShopOptions(enhance=true,targetLevel=1))
        val entry=JSONObject().put("kind","enhance").put("clickable",true).put("instance",8).put("select",8)
        assertNull(CruiseShopServices.begin(JSONObject(),frame(),rule,JSONObject(),shop(37),listOf(entry),1000,CruiseShopServices.Stage.Finish))
        val tx=enhancement().put("before",37)
        val low=confirm().put("beforeCost",37).put("afterCost",-13)
        val p=JSONObject();val s=JSONObject()
        assertEquals(6,CruiseShopServices.pending(s,frame(panel(),slot(),low),rule,p,shop(37),tx,2000).action?.control?.id)
        assertEquals("cancel",tx.getString("phase"))
        val blocked=confirm().apply{remove("afterCost");remove("confirm")}
        val waiting=enhancement()
        assertNull(CruiseShopServices.pending(s,frame(panel(),slot(),blocked),rule,p,shop(1000),waiting,1500).action)
        assertEquals(6,CruiseShopServices.pending(s,frame(panel(),slot(),blocked),rule,p,shop(1000),waiting,5000).action?.control?.id)
        val disabled=panel().apply{remove("upgrade")}
        val selection=enhancement().put("before",1000)
        assertNull(CruiseShopServices.pending(s,frame(disabled,slot()),rule,p,shop(1000),selection,4000).action)
        assertFalse(selection.has("gift"))
        assertEquals(10,selection.getJSONArray("skippedEnhancements").getInt(0))
        assertEquals(0,p.optInt("spent"))
    }

    @Test fun discardOnlyUnsentTransactionsWhenBackOnTheMap() {
        for(phase in listOf("select","sent","selected","enter")) {
            val tx=enhancement().put("phase",phase).put("gift",9010).put("before",37)
            val state=JSONObject().put("shopTransaction",tx)
            if(phase=="selected")tx.put("generation",23)
            CruiseShopServices.discardOnMap(state)
            assertEquals(phase=="sent"||phase=="selected",state.has("shopTransaction"))
        }
    }

    @Test fun selectedSaleUsesMatchingPreviewAndRequiresActualInventoryAndBalance() {
        val rule=MirrorStrategy(system=MirrorSystem.Burn,shop=CruiseShopOptions(sellSpare=true,maxSales=1))
        val panel=model(CruiseShopServices.SELL).put("sell",4).put("close",5).put("gift",10).put("price",40)
        val item=model(CruiseShopServices.SELL_SLOT).put("gift",10).put("tier",1).put("allowed",true).put("selected",true)
            .put("upgrade",0).put("stack",1).put("keyword","Charge").put("constraint",false).put("hardship",false)
        val modal=model(CruiseShopServices.SELL_CONFIRM).put("instance",44).put("gift",10).put("confirm",3).put("close",6)
        val tx=JSONObject().put("kind","sell").put("phase","enter").put("at",1)
        val s=JSONObject().put("shopTransaction",tx);val p=JSONObject()
        assertEquals(4,CruiseShopServices.pending(s,frame(panel,item),rule,p,shop(37),tx,3000).action?.control?.id)
        val selection=JSONObject(tx.toString())
        fun tick(f:CruiseFrame,elapsed:Long)=CruiseShopServices.pending(s,f.copy(elapsed=elapsed),rule,p,shop(37),tx,elapsed).action
        val first=frame(panel,item,modal)
        assertNull(tick(first,4000))
        assertNull(tick(first,4500)) // polling the same sample is not a second observation
        assertNull(tick(first.copy(generation=4),4200))
        val moving=first.copy(controls=first.controls.map{if(it.id==3)it.copy(y=205.0) else it})
        assertNull(tick(moving.copy(generation=5),4450))
        assertNull(tick(frame(panel,item,generation=6),4600))
        assertNull(tick(first.copy(generation=7),5000))
        modal.put("instance",45)
        assertNull(tick(first.copy(generation=8),5500))
        assertEquals(3,tick(first.copy(generation=9),5900)?.control?.id)
        assertNull(tick(first.copy(generation=10),6500))
        assertEquals("sent",tx.getString("phase"))
        assertNull(CruiseShopServices.pending(s,frame(panel,generation=11),rule,p,shop(77),tx,6800).action)
        assertFalse(p.has("sold"))
        val receipt=shop(77).put("inventory",JSONArray())
        assertNull(CruiseShopServices.pending(s,frame(panel,generation=12),rule,p,receipt,tx,6900).action)
        assertEquals(1,p.getInt("sold"))
        item.put("price",30)
        assertEquals(6,CruiseShopServices.pending(JSONObject(),frame(panel,item,modal),rule,JSONObject(),shop(37),selection,7000).action?.control?.id)
    }

    private fun rabbitStock()=JSONArray().apply {
        for(id in listOf(9070,9131,9126,9065,9086))put(JSONObject().put("slot",length())
            .put("gift",id).put("tier",if(id==9086)2 else 4).put("upgrade",when(id){9070->1;9065->2;else->0})
            .put("constraint",false).put("hardship",false))
    }
    @Test fun surplusDoesNotFundAnotherPurchaseBeforeTheKnight(){
        val guide=MirrorStrategy.parse(MirrorGuide.Rabbit.strategy(160).json())
        val state=JSONObject().put("mirrorFloor",3).put("mirrorGuide","Rabbit")
        val inventory=rabbitStock()
        val progress=JSONObject()
        val lighter=JSONObject().put("gift",9021).put("tier",2).put("kind","gift").put("price",180)
            .put("sold",false).put("clickable",true)
        assertEquals(200,RabbitWorkbench.reserve(guide,inventory))
        assertNull(CruiseShop.purchase(listOf(lighter),guide,363,0,inventory))
        assertSame(lighter,CruiseShop.purchase(listOf(lighter),guide,380,0,inventory))
        fun gap(cost:Int=140,strategy:MirrorStrategy=guide)=RabbitWorkbench.shortfall(state,strategy,progress,shop(cost).put("inventory",inventory))
        assertNull(gap(363));assertNull(gap(200))
        assertEquals(60,gap()?.need)
        for(i in listOf(-1,0,1,2,4)){state.put("mirrorFloor",i);assertNull(gap())}
        state.put("mirrorFloor",3)
        assertNull(gap(strategy=guide.copy(protectedGifts=guide.protectedGifts+9086)))
        assertNull(gap(strategy=guide.copy(shop=guide.shop.copy(sellSpare=false))))
        assertNull(gap(strategy=guide.copy(spendLimit=199)))
        progress.put("sold",1);assertNull(gap());progress.remove("sold")
        inventory.getJSONObject(4).put("upgrade",1);assertNull(gap())
        inventory.getJSONObject(4).put("upgrade",0)
        inventory.getJSONObject(2).put("gift",1234)
        assertNull(gap());assertNull(RabbitWorkbench.reserve(guide,inventory))
    }

    @Test fun rabbitRequiresFullCraftAndASingleUnchangedSaleCoveringTheUpgradeGap(){
        val rule=MirrorGuide.Rabbit.strategy(160)
        val panel=model(CruiseShopServices.SELL).put("sell",4).put("close",5).put("gift",9086).put("price",108)
        val item=model(CruiseShopServices.SELL_SLOT).put("gift",9086).put("tier",2).put("allowed",true).put("selected",true)
            .put("upgrade",0).put("stack",1).put("keyword","Vibration").put("constraint",false).put("hardship",false)
        val modal=model(CruiseShopServices.SELL_CONFIRM).put("instance",44).put("gift",9086).put("confirm",3).put("close",6)
        val s=JSONObject().put("mirrorFloor",3).put("mirrorGuide","Rabbit")
        val tx=JSONObject().put("kind","sell").put("phase","enter").put("at",1)
        val p=JSONObject()
        val shop=shop(130).put("inventory",rabbitStock())
        val short=RabbitWorkbench.shortfall(s,rule,p,shop)
        fun offer(id:Int,price:Int)=JSONObject(item.toString()).put("gift",id).put("price",price)
        assertNull(RabbitWorkbench.sale(listOf(offer(9086,69),offer(9037,180)),short))
        assertNull(RabbitWorkbench.sale(listOf(offer(9086,108).put("stack",2)),short))
        assertEquals(4,CruiseShopServices.pending(s,frame(panel,item),rule,p,shop,tx,3000).action?.control?.id)
        val old=tx.toString()
        fun confirm():Int? {
            val copy=JSONObject(old)
            val live=frame(panel,item,modal)
            val first=CruiseShopServices.pending(s,live,rule,p,shop,copy,5000).action
            return first?.control?.id?:CruiseShopServices.pending(s,live.copy(generation=4,elapsed=5500),rule,p,shop,copy,5500).action?.control?.id
        }
        assertEquals(3,confirm())
        panel.put("price",100);assertEquals(6,confirm())
        panel.put("price",108);shop.getJSONArray("inventory").getJSONObject(0).put("upgrade",2)
        assertEquals(6,confirm())
    }

    @Test fun rabbitFinancesMissingCoreWithTwoSalesAndRevalidatesEveryQuoteAndReceipt(){
        val rule=MirrorGuide.Rabbit.strategy(160)
        val s=JSONObject().put("mirrorFloor",3).put("mirrorGuide","Rabbit")
        val tx=JSONObject().put("kind","sell").put("phase","enter").put("at",1)
        val p=JSONObject()
        val inv=JSONArray()
        fun entry(id:Int,t:Int)=JSONObject().put("gift",id).put("tier",t).put("upgrade",0)
            .put("hardship",false).put("constraint",false).put("noCombine",false).put("keyword","Vibration")
        for(id in listOf(9070,9126,9991,882))inv.put(entry(id,if(id>9000&&id<9900)4 else 1).put("slot",inv.length()))
        val shop=shop(6).put("inventory",inv)
        val core=entry(9065,4).put("kind","gift").put("sold",false).put("clickable",true).put("price",259)
        RabbitWorkbench.funding(rule,p,shop,listOf(core))
        fun offer(id:Int,price:Int,select:Int)=entry(id,1).put("type",CruiseShopServices.SELL_SLOT)
            .put("stack",1).put("allowed",true).put("price",price).put("select",select)
        val a=offer(9991,125,7);val b=offer(882,130,8)
        val panel=model(CruiseShopServices.SELL).put("sell",4).put("close",5).put("gift",9070)
        val confirm=model(CruiseShopServices.SELL_CONFIRM).put("instance",44).put("gift",9991).put("confirm",3).put("close",6)
        fun run(g:Long,vararg ui:JSONObject)=CruiseShopServices.pending(s,frame(panel,*ui,generation=g).copy(elapsed=g*1000),
            rule,p,shop,tx,g*1000).action?.control?.id
        assertEquals(7,run(1,a,b))
        assertNull(run(2,a,b)) // the first, protected preview has not changed yet
        assertFalse(s.optString("status")=="paused")
        panel.put("gift",9991).put("price",125)
        assertEquals(4,run(3,a,b))
        b.remove("select") // the modal disables the other menu buttons
        val snap=JSONObject(tx.toString())
        val changed=CruiseShopServices.pending(s,frame(panel,a,b.put("price",100),confirm,generation=4),
            rule,p,shop,snap,4000).action
        assertEquals(6,changed?.control?.id)
        b.put("price",130)
        assertNull(run(4,a,b,confirm))
        assertEquals(3,run(5,a,b,confirm))
        assertEquals(0,p.optInt("sold"))
        inv.remove(2);inv.getJSONObject(2).put("slot",2);shop.put("cost",131)
        assertNull(run(6,b));assertEquals(1,p.getInt("sold"))
        panel.put("gift",882).put("price",130)
        b.put("selected",true)
        assertEquals(4,run(7,b))
        assertNull(run(8,b,confirm.put("gift",882)))
        assertEquals(3,run(9,b,confirm))
        shop.put("cost",261);inv.remove(2)
        assertNull(run(10));assertEquals(2,p.getInt("sold"))
        assertNull(run(11));assertEquals(5,run(12));assertNull(RabbitWorkbench.shortfall(s,rule,p,shop))
        assertSame(core,CruiseShop.purchase(listOf(core),rule,shop.getInt("cost"),0,inv))
    }

    @Test fun verifiesTwoDistinctEnhancementsInOneShopBeforeClosing() {
        val strategy=MirrorStrategy(shop=CruiseShopOptions(enhance=true,maxEnhancements=2,
            enhancements=listOf(CruiseGiftEnhancement(10,1),CruiseGiftEnhancement(9045,1)),onlySelectedEnhancements=true))
        val tx=enhancement();val s=JSONObject().put("shopTransaction",tx);val p=JSONObject()
        val first=slot().put("allowed",true).put("select",7)
        val second=slot().put("gift",9045).put("allowed",true).put("select",8)
        val pane=panel()
        fun step(g:Long,balance:Int,quote:JSONObject?=null):Int? {
            val ui=listOfNotNull(pane,first,second,quote)
            val inventory=shop(balance).put("inventory",JSONArray().put(first).put(second))
            val f=frame(*ui.toTypedArray(),generation=g)
            return (if(quote!=null)stableConfirm(s,f,strategy,p,inventory,tx,g*1000)
                else CruiseShopServices.pending(s,f,strategy,p,inventory,tx,g*1000)).action?.control?.id
        }
        assertEquals(3,step(3,1000,confirm()))
        first.put("upgrade",1)
        assertNull(step(4,950))
        assertEquals(1,p.getInt("enhanced"))
        assertEquals(8,step(5,950))
        assertEquals(9045,tx.getInt("gift"))
        pane.put("gift",9045)
        assertEquals(2,step(6,950))
        val quote=confirm().put("gift",9045).put("beforeCost",950).put("afterCost",875)
        assertEquals(3,step(7,950,quote))
        assertEquals(1,p.getInt("enhanced"))
        second.put("upgrade",1)
        assertNull(step(8,875))
        assertEquals(2,p.getInt("enhanced"))
        assertEquals(125,p.getInt("spent"))
        assertEquals(5,step(9,875))
        assertTrue(p.getBoolean("enhanceDone"))
    }

    @Test fun choosesRequestedUpgradeLevelThenConfirmsOnlyTheMatchingReceipt() {
        val strategy=MirrorStrategy(shop=CruiseShopOptions(enhance=true,targetLevel=1,maxEnhancements=1))
        val tx=enhancement();val s=JSONObject().put("shopTransaction",tx);val p=JSONObject()
        val secondLevel=confirm(2).put("levels",JSONArray().put(JSONObject().put("level",1).put("select",4)))
        assertEquals(4,CruiseShopServices.pending(s,frame(panel(),slot(),secondLevel),strategy,p,shop(1000),tx,2000).action?.control?.id)
        assertEquals("selected",tx.getString("phase"));assertFalse(tx.has("price"))
        val action=stableConfirm(s,frame(panel(),slot(),confirm(),generation=4),strategy,p,shop(1000),tx,3000).action
        assertEquals(3,action?.control?.id);assertEquals("sent",tx.getString("phase"))
        // Restoring a paused task retains the receipt, so another confirm is never emitted.
        val restored=JSONObject(s.toString());val receipt=restored.getJSONObject("shopTransaction")
        assertNull(CruiseShopServices.pending(restored,frame(panel(),slot(),confirm(),generation=5),strategy,p,shop(1000),receipt,4000).action)
        assertEquals(0,p.optInt("spent"))
        CruiseShopServices.pending(restored,frame(panel(),slot(),generation=6),strategy,p,shop(950,1),receipt,5000)
        assertEquals(1,p.getInt("enhanced"));assertEquals(50,p.getInt("spent"))
        assertEquals(5,CruiseShopServices.pending(restored,frame(panel(),slot(),generation=7),strategy,p,shop(950,1),receipt,6000).action?.control?.id)
        assertEquals(1,p.getInt("enhanced"));assertEquals("closing",receipt.getString("phase"))
    }
    @Test fun explicitlySelectedTierFourIsRevealedBeforeAnyVisibleFallback() {
        val tierFour=slot().put("instance",22).put("gift",9045).put("tier",4).put("allowed",true).put("select",8)
            .put("centerX",400).put("centerY",950)
        val fallback=slot().put("tier",2).put("allowed",true).put("select",7).put("centerX",300).put("centerY",250)
        val upgrade=panel().put("upgradeViewportRequired",true).put("scroll",1)
            .put("scrollLeft",40).put("scrollRight",900).put("scrollTop",100).put("scrollBottom",650).put("scrollPosition",1.0)
        val strategy=MirrorStrategy(preferredGifts=setOf(10),shop=CruiseShopOptions(enhance=true,
            enhancements=listOf(CruiseGiftEnhancement(9045,2))))
        val tx=enhancement().put("phase","enter").apply{remove("gift")};val s=JSONObject();val p=JSONObject()
        fun frameHere(visible:Boolean,generation:Long,vararg modals:JSONObject):CruiseFrame {
            val f=frame(upgrade,fallback,tierFour,*modals,generation=generation)
            return f.copy(controls=f.controls.filter{visible||it.id!=8}.map{
                if(it.id==1)it.copy(y=375.0,role="shop_upgrade_scroll") else it
            })
        }
        val swipe=CruiseShopServices.pending(s,frameHere(false,3),strategy,p,shop(1000),tx,2000).action
        assertEquals(1,swipe?.control?.id);assertEquals("plan_scroll_shop",swipe?.purpose)
        assertTrue(swipe!!.dragY<0);assertFalse(tx.has("gift"))
        tierFour.put("centerY",380);upgrade.put("scrollPosition",0.65)
        val select=CruiseShopServices.pending(s,frameHere(true,4),strategy,p,shop(1000),tx,3000).action
        assertEquals(8,select?.control?.id);assertEquals(9045,tx.getInt("gift"))
        assertEquals("selected",tx.getString("phase"))
        val quote=confirm(2).put("gift",9045).put("afterCost",820)
        assertEquals(3,stableConfirm(s,frameHere(true,5,quote),strategy,p,shop(1000),tx,4000).action?.control?.id)
        assertEquals("sent",tx.getString("phase"));assertEquals(2,tx.getInt("target"))
        assertEquals(0,p.optInt("enhanced"))
        tierFour.put("upgrade",2)
        assertNull(CruiseShopServices.pending(s,frameHere(true,6),strategy,p,shop(820).apply{remove("inventory")},tx,5000).action)
        assertEquals(1,p.getInt("enhanced"));assertEquals(180,p.getInt("spent"))
    }

    @Test fun alreadySelectedTierFourDoesNotWaitForASecondSlotTap() {
        val item=slot().put("gift",9045).put("tier",4).put("allowed",true)
            .put("select",90).put("centerX",400).put("centerY",250)
        val upgrade=panel().put("gift",9045).put("upgradeLevel",0)
            .put("upgradeViewportRequired",true).put("scroll",1)
            .put("scrollLeft",40).put("scrollRight",900).put("scrollTop",100).put("scrollBottom",650).put("scrollPosition",1.0)
        val strategy=MirrorStrategy(reserve=100,shop=CruiseShopOptions(enhance=true,
            enhancements=listOf(CruiseGiftEnhancement(9045,2)),onlySelectedEnhancements=true))
        val tx=enhancement().put("phase","enter").apply{remove("gift")}
        val s=JSONObject().put("shopTransaction",tx);val p=JSONObject()
        fun actual(vararg modals:JSONObject,generation:Long=3):CruiseFrame {
            val f=frame(upgrade,item,*modals,generation=generation)
            return f.copy(controls=f.controls.map{if(it.id==1)it.copy(y=375.0,role="shop_upgrade_scroll") else it})
        }
        upgrade.put("upgradeLevel",1)
        assertNull(CruiseShopServices.pending(s,actual(),strategy,p,shop(747),tx,2000).action)
        assertEquals("enter",tx.getString("phase"))
        upgrade.put("upgradeLevel",0)
        assertEquals(2,CruiseShopServices.pending(s,actual(generation=4),strategy,p,shop(747),tx,3000).action?.control?.id)
        assertEquals(9045,tx.getInt("gift"));assertEquals("selected",tx.getString("phase"))
        val quote=confirm().put("gift",9045).put("beforeCost",747).put("afterCost",647)
            .put("levels",JSONArray().put(JSONObject().put("level",2).put("select",4)))
        assertEquals(4,CruiseShopServices.pending(s,actual(quote,generation=5),strategy,p,shop(747),tx,4000).action?.control?.id)
        quote.put("target",2).put("afterCost",447)
        assertEquals(3,stableConfirm(s,actual(quote,generation=6),strategy,p,shop(747),tx,5000).action?.control?.id)
        item.put("upgrade",2)
        assertNull(CruiseShopServices.pending(s,actual(generation=7),strategy,p,shop(447),tx,6000).action)
        assertEquals(1,p.getInt("enhanced"));assertEquals(300,p.getInt("spent"))
    }

    @Test fun cancelsUnaffordableFirstGiftThenConsidersLaterExplicitTargetsInSameShop() {
        val strategy=MirrorStrategy(reserve=980,shop=CruiseShopOptions(enhance=true,
            enhancements=listOf(CruiseGiftEnhancement(10,2),CruiseGiftEnhancement(9045,1)),onlySelectedEnhancements=true))
        val high=slot().put("allowed",true).put("select",7)
        val next=slot().put("gift",9045).put("tier",4).put("allowed",true).put("select",8)
        val tx=enhancement();val s=JSONObject();val p=JSONObject()
        assertEquals(6,CruiseShopServices.pending(s,frame(panel(),high,next,confirm()),strategy,p,shop(1000),tx,2000).action?.control?.id)
        assertEquals("cancel",tx.getString("phase"))
        assertNull(CruiseShopServices.pending(s,frame(panel(),high,next,generation=4),strategy,p,shop(1000),tx,3000).action)
        assertEquals("select",tx.getString("phase"));assertFalse(p.optBoolean("enhanceDone"))
        assertEquals(8,CruiseShopServices.pending(s,frame(panel(),high,next,generation=5),strategy,p,shop(1000),tx,4000).action?.control?.id)
        assertEquals(9045,tx.getInt("gift"));assertEquals(0,p.optInt("spent"))
    }

    @Test fun explicitLevelOverridesGlobalTargetAtActualPaymentConfirmation() {
        val strategy=MirrorStrategy(shop=CruiseShopOptions(enhance=true,targetLevel=2,
            enhancements=listOf(CruiseGiftEnhancement(10,1)),onlySelectedEnhancements=true))
        val tx=enhancement();val s=JSONObject().put("shopTransaction",tx)
        val wrongLevel=confirm(2).put("levels",JSONArray().put(JSONObject().put("level",1).put("select",4)))
        assertEquals(4,CruiseShopServices.pending(s,frame(panel(),slot(),wrongLevel),strategy,JSONObject(),shop(1000),tx,2000).action?.control?.id)
        assertEquals("selected",tx.getString("phase"));assertFalse(tx.has("price"))
        assertEquals(3,stableConfirm(s,frame(panel(),slot(),confirm(),generation=4),strategy,JSONObject(),shop(1000),tx,3000).action?.control?.id)
        assertEquals(1,tx.getInt("target"));assertEquals(50,tx.getInt("price"))
    }

    @Test fun freeOnlyRefreshSkipsPaidOrUnknownPricesAndStillRequiresAReceipt() {
        val strategy=MirrorStrategy(system=MirrorSystem.Burn,shop=CruiseShopOptions(refreshLimit=2,keywordRefreshLimit=2,freeRefreshOnly=true))
        for(kind in listOf("refresh","keywordRefresh")) {
            val entry=JSONObject().put("kind",kind).put("clickable",true).put("usesCost",true).put("instance",7).put("select",7)
            val s=JSONObject();val p=JSONObject();val before=shop(1000).put("refreshCount",0)
            assertNull(CruiseShopServices.begin(s,frame(),strategy,p,before,listOf(entry),1000,CruiseShopServices.Stage.Restock))
            entry.put("price",30)
            assertNull(CruiseShopServices.begin(s,frame(),strategy,p,before,listOf(entry),1000,CruiseShopServices.Stage.Restock));assertFalse(s.has("shopTransaction"))
            entry.put("price",0)
            assertEquals(7,CruiseShopServices.begin(s,frame(),strategy,p,before,listOf(entry),1000,CruiseShopServices.Stage.Restock)?.action?.control?.id)
            val tx=s.getJSONObject("shopTransaction")
            assertNull(CruiseShopServices.pending(s,frame(generation=4),strategy,p,before,tx,2000).action)
            assertEquals(0,p.optInt(kind))
            if(kind=="keywordRefresh") {assertEquals("open",tx.getString("phase"));continue}
            CruiseShopServices.pending(s,frame(generation=5),strategy,p,shop(1000).put("refreshCount",1),tx,3000)
            assertFalse(s.has("shopTransaction"));assertEquals(1,p.getInt(kind));assertEquals(0,p.getInt("spent"))
        }
    }
    @Test fun budgetOrConflictingResultsNeverApproveAnotherCharge() {
        val strategy=MirrorStrategy(reserve=980,shop=CruiseShopOptions(enhance=true))
        val tx=enhancement();val s=JSONObject().put("shopTransaction",tx)
        assertEquals(6,CruiseShopServices.pending(s,frame(panel(),slot(),confirm(2)),strategy,JSONObject(),shop(1000),tx,2000).action?.control?.id)
        assertEquals("cancel",tx.getString("phase"))
        val uncertain=enhancement().put("phase","sent").put("target",1).put("price",50).put("before",1000).put("generation",2)
        val saved=JSONObject().put("shopTransaction",uncertain);val p=JSONObject()
        assertNull(CruiseShopServices.pending(saved,frame(panel(),slot()),strategy,p,shop(900,1),uncertain,122_000).action)
        assertEquals("paused",saved.getString("status"));assertEquals(0,p.optInt("spent"))
        assertEquals("sent",saved.getJSONObject("shopTransaction").getString("phase"))
    }
    @Test fun rabbitPaidRerollsNeedLiveMaterialsAndMoneyForAPurchase(){
        val guide=MirrorStrategy.parse(MirrorGuide.Rabbit.strategy(160).json())
        assertFalse(guide.shop.freeRefreshOnly)
        assertTrue(MirrorGuide.Thrill.strategy(0).shop.freeRefreshOnly)
        val entry=JSONObject().put("kind","refresh").put("clickable",true).put("usesCost",true)
            .put("price",30).put("instance",7).put("select",7)
        val stock=JSONArray()
        fun add(id:Int,tier:Int,level:Int=0){stock.put(JSONObject().put("slot",stock.length())
            .put("gift",id).put("tier",tier).put("upgrade",level)
            .put("hardship",false).put("constraint",false).put("noCombine",false))}
        fun check(cost:Int=1173,plan:MirrorStrategy=guide,p:JSONObject=JSONObject())=
            CruiseShopServices.begin(JSONObject(),frame(),plan,p,shop(cost).put("refreshCount",1).put("inventory",stock),
                listOf(entry),1000,CruiseShopServices.Stage.Restock)?.action?.control?.id
        assertNull(check())
        add(9145,2,2)
        assertEquals(7,check())
        assertNull(check(329))
        assertEquals(7,check(330))
        assertNull(check(plan=guide.copy(shop=guide.shop.copy(freeRefreshOnly=true))))
        assertNull(check(p=JSONObject().put("bought",guide.maxPurchases)))
        assertNull(check(p=JSONObject().put("refresh",guide.shop.refreshLimit)))
        assertNull(check(p=JSONObject().put("fusionDone",true)))
        assertNull(check(plan=guide.copy(spendLimit=229)))
        entry.put("usesCost",false)
        assertNull(check())
        entry.put("usesCost",true)
        add(9070,4);add(9065,4);add(9126,4);add(9131,4)
        assertNull(check())
        stock.remove(4)
        assertEquals(7,check())
        add(9051,3);add(9053,3);add(9055,2)
        assertNull(check())
    }
    @Test fun refreshUsesBalanceAndCounterTogetherAndCannotDoubleCount() {
        val strategy=MirrorStrategy(shop=CruiseShopOptions(refreshLimit=1))
        val entry=JSONObject().put("kind","refresh").put("clickable",true).put("usesCost",true)
            .put("price",30).put("instance",7).put("select",7)
        val before=shop(1000).put("refreshCount",1);val s=JSONObject();val p=JSONObject()
        assertEquals(7,CruiseShopServices.begin(s,frame(),strategy,p,before,listOf(entry),1000,CruiseShopServices.Stage.Restock)?.action?.control?.id)
        val tx=s.getJSONObject("shopTransaction")
        assertNull(CruiseShopServices.pending(s,frame(generation=4),strategy,p,shop(970).put("refreshCount",1),tx,2000).action)
        assertEquals(0,p.optInt("spent"))
        CruiseShopServices.pending(s,frame(generation=5),strategy,p,shop(970).put("refreshCount",2),tx,3000)
        assertFalse(s.has("shopTransaction"));assertEquals(30,p.getInt("spent"));assertEquals(1,p.getInt("refresh"))
        assertNull(CruiseShopServices.begin(s,frame(generation=6),strategy,p,shop(970).put("refreshCount",2),listOf(entry),4000,CruiseShopServices.Stage.Restock))
    }
    @Test fun skillConfirmationMustBeVisibleAndPoolMustChangeBeforeCounting() {
        val strategy=MirrorStrategy(shop=CruiseShopOptions(skillExchange=SkillExchange.OneToThree,skillSinnerCount=1))
        val tx=JSONObject().put("kind","skill").put("phase","enter").put("entry",7).put("at",1000)
        val s=JSONObject().put("teamSnapshot",CruiseSinners.set(JSONObject(),listOf(0))).put("shopTransaction",tx);val p=JSONObject()
        val panel=model(CruiseShopServices.SKILL).put("personality",10101).put("usesCost",true).put("selected",0)
            .put("confirm",3).put("close",5).put("confirming",false).put("skillPool",JSONArray(listOf(3,2,1)))
            .put("choices",JSONArray().put(JSONObject().put("index",0).put("allowed",true).put("from",1).put("to",3).put("price",100)))
        assertEquals(3,CruiseShopServices.pending(s,frame(panel),strategy,p,shop(1000),tx,2000).action?.control?.id)
        assertEquals("review",tx.getString("phase"));assertFalse(tx.has("price"))
        panel.put("confirming",true)
        assertEquals(3,CruiseShopServices.pending(s,frame(panel,generation=4),strategy,p,shop(1000),tx,3000).action?.control?.id)
        assertEquals("sent",tx.getString("phase"))
        assertNull(CruiseShopServices.pending(s,frame(panel,generation=5),strategy,p,shop(900),tx,4000).action)
        assertEquals(0,p.optInt("exchanged"))
        panel.put("skillPool",JSONArray(listOf(2,2,2)))
        assertEquals(5,CruiseShopServices.pending(s,frame(panel,generation=6),strategy,p,shop(900),tx,5000).action?.control?.id)
        assertEquals(1,p.getInt("exchanged"));assertEquals(100,p.getInt("spent"));assertTrue(p.getBoolean("skillDone_7"))
    }
    @Test fun skillSearchSelectsBoundEventTriggerOfRequestedPersonality() {
        val strategy=MirrorStrategy(shop=CruiseShopOptions(skillExchange=SkillExchange.OneToThree,skillPersonalities=listOf(10103)))
        val tx=JSONObject().put("kind","skillSearch").put("phase","enter").put("at",1000)
        val s=JSONObject().put("shopTransaction",tx)
        val requested=model("MainUI.DungeonShopPersonalityChoiceButtonUI").put("instance",99)
            .put("personality",10103).put("select",2).put("blocked",false)
        val other=JSONObject(requested.toString()).put("personality",10101).put("select",3)
        assertEquals(2,CruiseShopServices.pending(s,frame(requested,other),strategy,JSONObject(),shop(1000),tx,2000).action?.control?.id)
        assertEquals(10103,tx.getInt("personality"))
        requested.put("blocked",true)
        assertNull(CruiseShopServices.pending(JSONObject(),frame(requested,other),strategy,JSONObject(),shop(1000),tx,3000).action)
    }
    @Test fun skillTierWithStockAndBudgetWinsAndReviewPriceCannotDrift() {
        val rules=MirrorStrategy(shop=CruiseShopOptions(skillExchange=SkillExchange.TwoThenOne,skillPersonalities=listOf(10103)))
        fun option(index:Int,from:Int,price:Int)=JSONObject().put("index",index).put("allowed",true)
            .put("from",from).put("to",3).put("price",price)
        for(noSkill in listOf(true,false)) {
            val tx=JSONObject().put("kind","skill").put("phase","enter").put("entry",10).put("at",1000)
            val s=JSONObject().put("shopTransaction",tx)
            val progress=JSONObject()
            val chosen=option(0,1,45)
            val panel=model(CruiseShopServices.SKILL).put("personality",10103).put("usesCost",true).put("selected",0)
                .put("confirm",3).put("close",5).put("confirming",false)
                .put("skillPool",JSONArray(listOf(3,if(noSkill)0 else 2,1)))
                .put("choices",JSONArray().put(chosen).put(option(1,2,if(noSkill)75 else 1500)))
            assertEquals(3,CruiseShopServices.pending(s,frame(panel),rules,progress,shop(1000),tx,2000).action?.control?.id)
            assertEquals("review",tx.getString("phase"))
            chosen.put("price",60);panel.put("confirming",true)
            assertEquals(5,CruiseShopServices.pending(s,frame(panel,generation=4),rules,progress,shop(1000),tx,3000).action?.control?.id)
            assertFalse(tx.has("price"));assertEquals(0,progress.optInt("spent"))
        }
    }
    @Test fun skillCurrencySwitchRequiresReadbackAndNeverSpendsStarlight() {
        val strategy=MirrorStrategy(shop=CruiseShopOptions(skillExchange=SkillExchange.OneToThree,skillPersonalities=listOf(10103)))
        val tx=JSONObject().put("kind","skillSearch").put("phase","enter").put("at",1000)
        val s=JSONObject().put("shopTransaction",tx);val progress=JSONObject()
        val panel=model(CruiseShopServices.SKILL).put("personality",10103).put("usesCost",false)
            .put("selected",0).put("currencyToggle",4).put("confirm",3).put("close",5).put("confirming",false)
            .put("skillPool",JSONArray(listOf(3,2,1)))
            .put("choices",JSONArray().put(JSONObject().put("index",0).put("allowed",true).put("from",1).put("to",3).put("price",100)))
        assertEquals(4,CruiseShopServices.pending(s,frame(panel),strategy,progress,shop(1000),tx,2000).action?.control?.id)
        assertNull(CruiseShopServices.pending(s,frame(panel,generation=4),strategy,progress,shop(1000),tx,3000).action)
        assertFalse(tx.has("price"));assertEquals("enter",tx.getString("phase"))
        panel.put("usesCost",true).put("cost",1000).put("instance",34)
        panel.getJSONArray("choices").getJSONObject(0).put("price",240).put("searchCost",240).put("searchStars",75)
        val store=shop(1000).put("instance",31).put("skillStarlightConsumed",0).put("refreshCount",0)
        assertEquals(3,CruiseShopServices.pending(s,frame(panel,generation=5),strategy,progress,store,tx,4000).action?.control?.id)
        assertEquals("review",tx.getString("phase"));assertFalse(tx.has("currencySwitchAt"))
    }
    @Test fun searchReceiptSurvivesPopupClosingButNotCurrencyChangeOrUnrelatedDebit() {
        for(case in listOf("receipt","missing","unchanged","other","starlight","debit","refresh","manual","stock","button")) {
            val strat=MirrorStrategy(shop=CruiseShopOptions(skillExchange=SkillExchange.OneToThree,skillPersonalities=listOf(10103)))
            val tx=JSONObject().put("kind","skillSearch").put("phase","enter").put("at",1000).put("personality",10103)
            val state=JSONObject().put("shopTransaction",tx)
            val progress=JSONObject()
            val unit=JSONObject().put("personality",10103).put("values",JSONArray(listOf(3,2,1)))
            val store=shop(1034).put("instance",31).put("skillStarlightConsumed",0).put("refreshCount",0)
                .put("savedSkills",JSONArray().put(unit)).put("main",6).put("itemsVisible",false).put("mainText","返回")
            val option=JSONObject().put("index",0).put("allowed",true).put("from",1).put("to",3)
                .put("price",240).put("searchCost",240).put("searchStars",75)
            val panel=model(CruiseShopServices.SKILL).put("personality",10103).put("usesCost",true)
                .put("selected",0).put("confirm",3).put("close",5).put("confirming",false).put("instance",34)
                .put("skillPool",JSONArray(listOf(3,2,1))).put("cost",1034).put("choices",JSONArray().put(option))
            val person=model("MainUI.DungeonShopPersonalityChoiceButtonUI").put("personality",10103).put("select",2)
            fun step(gen:Long,now:Long,visible:Boolean=false):Int? {
                val f=if(visible)frame(store,panel,generation=gen) else frame(store,person,generation=gen)
                if(!visible&&case=="manual")f.raw.put("lastUserInput",JSONObject().put("at",5001))
                return CruiseShopServices.pending(state,f,strat,progress,store,tx,now).action?.control?.id
            }
            assertEquals(case,3,step(3,2000,true))
            panel.put("confirming",true)
            if(case=="refresh")store.put("refreshCount",1)
            if(case=="button")option.put("price",75)
            if(case in setOf("refresh","button")) {
                assertEquals(5,step(4,3000,true));assertFalse(tx.has("before"));continue
            }
            assertEquals(3,step(4,3000,true))
            val verifier=com.lody.virtual.client.automation.LimbusSkillQuote::matches
            val live=frame(store,panel).raw
            assertTrue(verifier(tx,live,3))
            assertFalse(verifier(tx,live,5))
            for((obj,key,value) in listOf(Triple(option,"searchCost",75),Triple(option,"searchStars",240),
                Triple(panel,"usesCost",false),Triple(store,"skillStarlightConsumed",75),Triple(panel,"selected",1),
                Triple(panel,"personality",10102),Triple(store,"cost",1024),Triple(panel,"confirming",false))) {
                val old=obj.get(key);obj.put(key,value);assertFalse(key,verifier(tx,live,3));obj.put(key,old)
            }
            store.put("cost",if(case=="debit")795 else 794)
            if(case!="unchanged")unit.put("values",JSONArray(listOf(2,2,2)))
            when(case) {
                "other"->unit.put("personality",10104)
                "missing"->store.remove("savedSkills")
                "stock"->store.put("refreshCount",1)
                "starlight"->store.put("skillStarlightConsumed",75)
            }
            assertNull(step(5,4000))
            if(case=="starlight"){assertEquals("paused",state.getString("status"));continue}
            if(case!="receipt")assertNull(step(6,5100))
            if(case in setOf("manual","stock","debit")){
                assertEquals("sent",tx.getString("phase"));assertFalse(progress.has("spent"));continue
            }
            assertEquals(case,240,progress.optInt("spent"))
            assertEquals(case,case=="receipt",progress.optInt("exchanged")==1)
            assertEquals(case,case!="receipt",progress.optBoolean("recoverLeaveOnly"))
            assertEquals("closing",tx.getString("phase"))
            assertEquals(6,step(7,5900))
            store.put("itemsVisible",true).put("mainText","离开商店")
            assertNull(step(8,6200));assertFalse(state.has("shopTransaction"));assertEquals(240,progress.optInt("spent"))
        }
    }

    @Test fun explicitlyRejectedShopNavigationDoesNotLeaveAnUnrecoverableTransaction() {
        val s=JSONObject().put("shopTransaction",JSONObject().put("kind","enhance").put("phase","enter"))
            .put("pending",JSONObject().put("id","touch").put("purpose","plan_navigate"))
        CruiseReceipts.settle(s,JSONObject().put("id","touch").put("delivered",false).put("attempted",false))
        assertFalse(s.has("shopTransaction"))
    }

    @Test fun upgradedVisibleSlotSettlesOnlyWithTheMatchingBalance() {
        val strategy=MirrorStrategy(shop=CruiseShopOptions(enhance=true))
        val tx=enhancement().put("phase","sent").put("target",2).put("before",1000).put("price",180).put("generation",2)
        val s=JSONObject().put("shopTransaction",tx);val p=JSONObject()
        val currentShop=shop(821).apply{remove("inventory")}
        val currentSlot=slot().put("upgrade",2)
        assertNull(CruiseShopServices.pending(s,frame(panel(),currentSlot),strategy,p,currentShop,tx,3000).action)
        assertFalse(p.has("enhanced"));assertEquals("sent",tx.getString("phase"))
        currentShop.put("cost",820)
        CruiseShopServices.pending(s,frame(panel(),currentSlot,generation=4),strategy,p,currentShop,tx,4000)
        assertEquals(1,p.getInt("enhanced"));assertEquals(180,p.getInt("spent"));assertEquals("select",tx.getString("phase"))
    }

    @Test fun restartedShopReopensOnlyTheReadPageToVerifyAnAlreadySentUpgrade() {
        val strategy=MirrorStrategy(shop=CruiseShopOptions(enhance=true,targetLevel=1,maxEnhancements=1))
        val tx=enhancement().put("phase","sent").put("target",1).put("before",1000).put("price",50).put("generation",900)
        val p=JSONObject().put("key","12:0:5:1:0:80").put("instance",80).put("spent",20)
        val s=JSONObject().put("shopTransaction",tx).put("shopProgress",p).put("shopVisit","0:5:1:0")
        val currentShop=shop(950).put("instance",90).put("shopMode",true).apply{remove("inventory")}
        val run=model("Dungeon.Mirror.MirrorDungeonUIManager").put("running",true).put("floor",0)
        val node=model("Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI").put("sector",5).put("room",1)
            .put("visited",true).put("next",true).put("encounterName","MIRROR_SHOP")
        val entry=model("Dungeon.Shop.MirrorDungeonShopItemSlot").put("kind","enhance").put("clickable",true).put("select",7)
        val f=frame(currentShop,run,node,entry)
        assertTrue(CruiseShop.canInspectUpgrade(s,f,p,currentShop,tx))
        node.put("room",2);assertFalse(CruiseShop.canInspectUpgrade(s,f,p,currentShop,tx));node.put("room",1)
        currentShop.put("cost",1000);assertFalse(CruiseShop.canInspectUpgrade(s,f,p,currentShop,tx));currentShop.put("cost",950)
        val action=CruiseShop.next(s,f,strategy,3000)
        assertEquals(7,action?.control?.id);assertEquals("plan_navigate",action?.purpose)
        assertEquals("sent",tx.getString("phase"));assertEquals(20,p.getInt("spent"))
        assertNull(CruiseShop.next(s,frame(currentShop,run,node,panel(),slot().put("upgrade",1),generation=4),strategy,4000))
        assertEquals(1,p.getInt("enhanced"));assertEquals(70,p.getInt("spent"));assertEquals("select",tx.getString("phase"))
    }
}
