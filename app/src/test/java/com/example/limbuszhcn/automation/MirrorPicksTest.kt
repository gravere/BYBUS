package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MirrorPicksTest {
    private val example=mapOf(1 to MirrorPicks.BUY,2 to MirrorPicks.BUY,
        3 to (MirrorPicks.FUSE or MirrorPicks.ENHANCE),4 to (MirrorPicks.FUSE or MirrorPicks.ENHANCE))
    @Test fun perFloorRestrictsEveryActionAndDoesNotMutateBase(){
        val rules=MirrorPicks(shops=example)
        val plan=MirrorGuide.Rabbit.strategy().copy(fusion=FusionPolicy.System)
        for(i in 0..1) {
            val actual=rules.restrict(plan,i,false)
            assertTrue(actual.buy);assertEquals(FusionPolicy.Off,actual.fusion)
            assertTrue(actual.fusionGoals.isEmpty());assertFalse(actual.shop.enhance);assertFalse(actual.shop.heal)
        }
        for(i in 2..3){
            val actual=rules.restrict(plan,i,false)
            assertFalse(actual.buy);assertEquals(0,actual.shop.refreshLimit)
            assertTrue(actual.fusionGoals.isNotEmpty());assertTrue(actual.shop.enhance)
        }
        assertEquals(plan,rules.restrict(plan,4,false))
        assertTrue(CruiseTeamChoices.skipShop(JSONObject().put("ignore_shop",JSONArray(listOf(0,0,0,0,1))),4))
        val skip=rules.restrict(plan,4,true)
        assertFalse(skip.buy);assertFalse(skip.shop.heal);assertTrue(skip.fusionGoals.isEmpty())
        assertFalse(rules.restrict(plan.copy(buy=false),0,false).buy)
        assertFalse(rules.restrict(plan,-1,false).buy)
    }
    @Test fun floorRankIsOptionalAndOnlyBreaksKnownTierDifferences() {
        val manual=MirrorPicks(hardships=listOf(Hardship.Power,Hardship.Hp))
        val hi=manual.copy(highTierAtFloorEnd=true)
        assertFalse(MirrorPicks.parse(manual.json()).highTierAtFloorEnd)
        assertEquals(hi,MirrorPicks.parse(hi.json()))
        fun best(p:MirrorPicks,vararg rows:JSONObject)=rows.minWith(CruiseEnemyBuffRisk.rewardOrder(MirrorStrategy(picks=p)))
        val high=JSONObject().put("enemyBuff",992016).put("tier",4)
        val low=JSONObject().put("enemyBuff",992036).put("tier",2)
        val unknown=JSONObject().put("enemyBuff",992036)
        assertSame(low,best(manual,high,low))
        assertSame(high,best(hi,unknown,low,high))
        assertSame(high,best(hi,unknown.put("tier",99),high))
        assertSame(low,best(hi,high,low.put("tier",4)))
        high.remove("tier")
        assertSame(unknown,best(hi,high,unknown))
    }
    @Test fun orderedGiftsAndCompoundHardships(){
        val p=MirrorPicks(opening=listOf(MirrorSystem.Rupture,MirrorSystem.Poise),gifts=listOf(MirrorSystem.Poise,MirrorSystem.Tremor),hardships=listOf(Hardship.Power,Hardship.Hp))
        val a=JSONObject().put("enemyBuff",992016).put("keyword","Poise")
        val b=JSONObject().put("enemyBuff",992036).put("keyword","Vibration")
        val c=JSONObject().put("enemyBuff",992034).put("keyword","Breath")
        assertTrue(Hardship.Hp.matches(992036));assertFalse(Hardship.Hp.matches(992034))
        assertTrue(Hardship.Power.matches(992036));assertTrue(Hardship.Coin.matches(992043))
        val strategy=MirrorStrategy(picks=p)
        assertEquals(b,listOf(c,a,b).minWith(CruiseEnemyBuffRisk.rewardOrder(strategy)))
        assertEquals(a,listOf(c,a,b).minWith(CruiseEnemyBuffRisk.rewardOrder(strategy.copy(picks=p.copy(hardships=p.hardships.reversed())))))
        assertEquals(a,listOf(b,a).minWith(CruiseEnemyBuffRisk.giftOrder(strategy)))
        assertEquals(MirrorSystem.Poise,p.firstCategory(JSONObject().put("categories",JSONArray().put(JSONObject().put("keyword","Breath")))))
    }
    @Test fun configurationCarriesRulesWhileThemeOnlyImportNeverGrantsSpending(){
        val p=MirrorPicks(shops=example,opening=listOf(MirrorSystem.Poise),gifts=listOf(MirrorSystem.Slash),
            hardships=listOf(Hardship.Coin,Hardship.Defense),common=listOf(1113,1109),packBudget=100,restartLimit=2)
        val plan=MirrorStrategy(picks=p)
        assertEquals(plan,MirrorStrategy.parse(plan.json()))
        val exported=JSONObject(CruiseThemeExport.build("a",plan,false).text)
        assertFalse(exported.toString().contains("packBudget"))
        val result=MirrorThemeImport.apply(MirrorStrategy(),exported)
        assertEquals(p.common,result.picks.common)
        assertEquals(0,result.picks.packBudget);assertEquals(0,result.picks.restartLimit)
        assertEquals(MirrorPicks(),MirrorStrategy.parse(JSONObject()).picks)
        assertThrows(IllegalArgumentException::class.java){p.copy(shops=mapOf(16 to 2))}
        assertThrows(IllegalArgumentException::class.java){p.copy(restartLimit=11)}
        assertThrows(IllegalArgumentException::class.java){p.copy(common=listOf(1,1))}
    }
    private fun control(n:Int,role:String="")=CruiseControl(n,"Theme/Item$n",emptyList(),200.0,300.0,role)
    private fun card(id:Int,theme:Int)=JSONObject().put("type","MirrorDungeonSelectThemeItemUI").put("normal",true)
        .put("theme",theme).put("select",id).put("changePack",4).put("cardHeight",110)
    private fun frame(g:Long=1,stars:Int=200,detect:Boolean=false,extra:JSONObject?=null,target:Int=10):CruiseFrame {
        val panel=JSONObject().put("type","MirrorDungeonSelectThemeUIPanel").put("instance",45).put("detecting",detect)
            .put("detect",3).put("refresh",5).put("refreshCount","1/1")
        val models=JSONArray().put(panel).put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("floor",0))
            .put(card(1,target)).put(card(2,20)).put(JSONObject().put("type","Cruise.MirrorSave").put("running",true).put("totalStarlight",stars))
        if(extra!=null)models.put(extra)
        return CruiseFrame(17,g,3000+g*100,1200,800,(1..9).map{control(it,if(it<3)"mirror_theme" else "")},"theme",JSONObject().put("models",models))
    }
    private fun next(s:JSONObject,f:CruiseFrame,strategy:MirrorStrategy)=CruiseThemes.next(s,f,
        CruisePlanRunner.data(f,"MirrorDungeonSelectThemeItemUI"),strategy,false,f.elapsed)
    private fun delivered(s:JSONObject,g:Long) {
        s.put("lastInput",JSONObject().put("purpose","plan_navigate").put("pid",17).put("generation",g)
            .put("at",frame(g).elapsed+40).put("attempted",true).put("delivered",true))
    }
    private val observe=MirrorStrategy(themeRefreshLimit=0,floorThemes=mapOf("normal:1" to listOf(30)),
        picks=MirrorPicks(packBudget=20))
    @Test fun lastFreeRefreshNeverConvertsMissingObservationDataIntoARandomPick() {
        val plan=observe.copy(themeRefreshLimit=3,floorThemes=mapOf("normal:5" to listOf(1109)))
        fun lastFloor(g:Long):CruiseFrame {
            val f=frame(g,5390,target=1412)
            val models=f.raw.getJSONArray("models")
            models.getJSONObject(0).put("refreshCount","0/3")
            models.getJSONObject(1).put("floor",4)
            models.getJSONObject(3).put("theme",1130)
            models.getJSONObject(4).put("ownedStarlight",5388).put("reservedStarlight",2)
            models.put(card(6,1129)).put(card(7,1018)).put(card(8,1410))
            return f.copy(controls=f.controls.map{if(it.id in 6..8)control(it.id,"mirror_theme") else it})
        }
        for(gap in listOf("button","mode","balance","unknown","open","review","transition","touch")) {
            val s=JSONObject().put("themeRefreshUsed",3).put("themeRefreshVisit","17:0:5")
            val first=lastFloor(1)
            val models=first.raw.getJSONArray("models")
            val panel=models.getJSONObject(0)
            when(gap) {
                "button"->panel.remove("detect")
                "mode"->panel.remove("detecting")
                "balance"->models.getJSONObject(4).remove("totalStarlight")
                "unknown"->models.getJSONObject(4).put("totalStarlight",-1)
                "open"->panel.put("detecting",true)
                "review"->models.put(JSONObject().put("type",CruisePackObservation.REVIEW))
                "transition"->first.raw.put("displayTransition",true)
                "touch"->first.raw.put("touchActive",true)
            }
            assertNull(gap,next(s,first,plan))
            for(key in listOf("packDraw","themeSelection","packFallback","packSpent",CruisePackObservation.KEY))
                assertFalse("$gap $key",s.has(key))
            val detail=CruiseDiagnostics.snapshot(s,first.raw,null,null,first.elapsed).getJSONObject("themeChoice")
            assertFalse(detail.has("selected"))
            assertEquals(20,detail.getInt("availableBudget"))
            assertTrue(detail.getString("reason").startsWith("wait_"))
            assertEquals(gap,3,next(s,lastFloor(2),plan)?.control?.id)
            assertTrue(s.has(CruisePackObservation.KEY))
            assertFalse(s.has("packDraw"))
            assertFalse(s.has("packSpent"))
        }
    }

    @Test fun exhaustedObservationBudgetDoesNotWaitForButtonOrCharge() {
        val s=JSONObject().put("packSpent",20)
        val f=frame()
        f.raw.getJSONArray("models").getJSONObject(0).remove("detect")
        assertTrue(next(s,f,observe)?.control?.id in 1..2)
        assertFalse(s.has(CruisePackObservation.KEY))
        assertEquals(20,s.optInt("packSpent"))
    }

    @Test fun ignoredOpeningRequiresAReceiptAndTwoFreshFramesThenFallsBackOnce(){
        val s=JSONObject()
        assertEquals(3,next(s,frame(),observe)?.control?.id)
        assertNull(next(s,frame(40),observe))
        delivered(s,1)
        assertNull(next(s,frame(41),observe))
        assertEquals(3,next(s,frame(58),observe)?.control?.id)
        delivered(s,58)
        assertNull(next(s,frame(60),observe))
        assertNull(next(s,frame(89),observe))
        assertFalse(s.has(CruisePackObservation.KEY))
        assertEquals("17:0:1",s.optString("packFallback"))
        assertTrue(next(s,frame(90),observe)?.control?.id in 1..2)
        assertFalse(s.has("packSpent"))
    }
    @Test fun ignoredOpenListCannotRepeatOnChangedBalanceAndNeverRepeatsPayment(){
        val s=JSONObject()
        assertEquals(3,next(s,frame(),observe)?.control?.id)
        assertEquals(4,next(s,frame(2,detect=true),observe)?.control?.id)
        delivered(s,2)
        for(g in listOf(6L,40L,65L))assertNull(next(s,frame(g,stars=180,detect=true),observe))
        assertNull(next(s,frame(66,detect=true),observe))
        assertEquals(4,next(s,frame(85,detect=true),observe)?.control?.id)
        delivered(s,85)
        assertNull(next(s,frame(90,detect=true),observe))
        assertEquals(3,next(s,frame(121,detect=true),observe)?.control?.id)
        assertNull(next(s,frame(122),observe))
        assertFalse(s.has(CruisePackObservation.KEY))
        assertFalse(s.has("packSpent"))
    }

    @Test fun freeThenCommonThenObserveThenStableDraw(){
        val p=MirrorStrategy(themeRefreshLimit=1,floorThemes=mapOf("normal:1" to listOf(30)),
            picks=MirrorPicks(common=listOf(20,10),packBudget=200))
        assertEquals(5,next(JSONObject(),frame(),p)?.control?.id)
        val done=p.copy(themeRefreshLimit=0)
        assertEquals(2,next(JSONObject(),frame(),done)?.control?.id)
        assertEquals(1,next(JSONObject(),frame(target=30),done)?.control?.id)
        val none=done.copy(picks=done.picks.copy(common=listOf(40,50)))
        assertEquals(3,next(JSONObject(),frame(),none)?.control?.id)
        val s=JSONObject()
        val id=next(s,frame(stars=0),none)?.control?.id
        assertTrue(id in 1..2);assertEquals(id!!*10,s.getJSONObject("packDraw").getInt("theme"))
        assertNull(next(s,frame(2,stars=0),none))
        assertEquals(id*10,s.getJSONObject("themeDecision").getInt("selected"))
        assertFalse(s.has(CruisePackObservation.KEY))
    }
    @Test fun rabbitFloorOrderRefreshCommonObserveAndNoDuplicateCharges(){
        val p=MirrorStrategy.parse(MirrorGuide.Rabbit.task(160,true).strategy.json())
        assertFalse(p.picks.line2Only)
        assertEquals(100,p.picks.packBudget)
        assertEquals(20,p.picks.packPerFloor)
        assertEquals(20,p.picks.packLimit(0));assertEquals(40,p.picks.packLimit(20))
        assertEquals(100,p.picks.packLimit(96));assertEquals(0,p.picks.packLimit(100))
        assertEquals(0,p.picks.packLimit(-1))
        assertEquals(5,p.floorThemes.size)
        for((key,ids) in p.floorThemes){
            if (key=="normal:4") {
                assertEquals(listOf(1017,1313),ids)
                assertFalse(1119 in p.picks.common)
            } else assertEquals(3,ids.distinct().size)
            assertFalse((ids+p.picks.common).any(RabbitThemes::avoid))
            val floor=key.last().digitToInt()
            fun pick(s:JSONObject,a:Int,b:Int,left:Int=0,stars:Int=400):Int? {
                val f=frame(stars=stars,target=a)
                val models=f.raw.getJSONArray("models")
                models.getJSONObject(0).put("refreshCount","$left/3")
                models.getJSONObject(1).put("floor",floor-1)
                models.getJSONObject(3).put("theme",b)
                for(i in 2..3)models.getJSONObject(i).put("hard",floor==5).put("normal",floor!=5)
                return CruiseThemes.next(s,f,CruisePlanRunner.data(f,"MirrorDungeonSelectThemeItemUI"),
                    p,false,3000,5)?.control?.id
            }
            val first=p.picks.common.first()
            assertEquals(2,pick(JSONObject(),ids.last(),ids.first(),3))
            assertEquals(1,pick(JSONObject(),ids.last(),first,2))
            assertEquals(5,pick(JSONObject(),first,1319,2))
            assertEquals(2,pick(JSONObject(),p.picks.common.last(),first))
            val s=JSONObject().put("packSpent",(floor-1)*20)
            assertEquals(3,pick(s,1319,1106))
            assertEquals(JSONArray((ids+p.picks.common).distinct()).toString(),
                s.getJSONObject(CruisePackObservation.KEY).getJSONArray("order").toString())
            assertEquals(2,pick(JSONObject().put("packSpent",100),1319,1106))
            assertEquals(2,pick(JSONObject().put("packPaidThrough",floor),1319,1106))
            assertEquals(2,pick(JSONObject(),1319,1106,stars=0))
        }
        val state=JSONObject().put("packPaidThrough",5).put("packSpent",100)
        CruisePlanRunner.clearRound(state)
        assertFalse(state.has("packPaidThrough"));assertFalse(state.has("packSpent"))
        for(id in listOf(1319,1301,1404,1116,1128,1031))assertTrue(RabbitThemes.avoid(id))
    }

    @Test fun aPartiallyMountedObservationListCannotSpendOnTheSecondChoice(){
        val strategy=observe.copy(picks=observe.picks.copy(common=listOf(40)))
        val backup=JSONObject().put("theme",40).put("available",true).put("choose",7)
        val list=JSONObject().put("type",CruisePackObservation.LIST).put("change",true)
            .put("scrollTop",100).put("scrollBottom",650).put("cancel",9)
            .put("offers",JSONArray().put(backup))
        val s=JSONObject()
        assertEquals(3,next(s,frame(),strategy)?.control?.id)
        assertEquals(4,next(s,frame(2,detect=true),strategy)?.control?.id)
        assertNull(next(s,frame(3,detect=true,extra=list),strategy))
        val noPreferred=JSONObject(s.toString())
        assertEquals(7,next(noPreferred,frame(16,detect=true,extra=list),strategy)?.control?.id)
        val target=JSONObject().put("theme",30)
        list.getJSONArray("offers").put(target)
        assertNull(next(s,frame(4,detect=true,extra=list),strategy))
        target.put("available",true)
        assertNull(next(s,frame(5,detect=true,extra=list),strategy))
        target.put("choose",6)
        assertEquals(6,next(s,frame(6,detect=true,extra=list),strategy)?.control?.id)
        assertFalse(s.has("packFallback"))
        assertFalse(s.has("packSpent"))
    }

    @Test fun invalidListIsRereadWithoutTouchThenClosedWithoutPayment(){
        val s=JSONObject()
        val list=JSONObject().put("type",CruisePackObservation.LIST).put("change",true)
            .put("cancel",9).put("offers",JSONArray().put(JSONObject().put("theme",0)))
        assertEquals(3,next(s,frame(),observe)?.control?.id)
        assertEquals(4,next(s,frame(2,detect=true),observe)?.control?.id)
        assertNull(next(s,frame(3,detect=true,extra=list),observe))
        assertFalse(s.has("packFallback"))
        assertEquals(9,next(s,frame(30,detect=true,extra=list),observe)?.control?.id)
        assertFalse(s.has("packSpent"))
        assertEquals("17:0:1",s.optString("packFallback"))
    }

    @Test fun confirmationUsesExactLivePriceAndSingleReceipt(){
        val p=MirrorStrategy(floorThemes=mapOf("normal:1" to listOf(30)),picks=MirrorPicks(common=listOf(40),packBudget=80))
        fun list(cost:Int)=JSONObject().put("type",CruisePackObservation.LIST).put("change",true)
            .put("before","200").put("after",(200-cost).toString()).put("cancel",9).put("review",7)
            .put("offers",JSONArray().put(JSONObject().put("theme",40).put("available",true)).put(
                JSONObject().put("theme",30).put("available",true).put("chosen",true))).put("selected",30)
        fun begin():JSONObject {
            val s=JSONObject()
            assertEquals(3,next(s,frame(),p)?.control?.id)
            assertEquals(4,next(s,frame(2,detect=true),p)?.control?.id)
            return s
        }
        val low=begin()
        assertEquals(9,next(low,frame(3,detect=true,extra=list(81)),p)?.control?.id)
        val s=begin()
        assertNull(next(s,frame(3,detect=true,extra=list(80)),p))
        assertEquals(7,next(s,frame(4,detect=true,extra=list(80)),p)?.control?.id)
        val review=JSONObject().put("type",CruisePackObservation.REVIEW).put("before","200").put("after","120").put("confirm",8).put("cancel",9)
        val drift=JSONObject(s.toString())
        assertEquals(9,next(drift,frame(5,stars=199,detect=true,extra=review),p)?.control?.id)
        assertEquals(8,next(s,frame(5,detect=true,extra=review),p)?.control?.id)
        assertNull(next(s,frame(6,detect=true,extra=review),p))
        assertNull(next(s,frame(7,stars=120,target=30),p));assertEquals(80,s.optInt("packSpent"));assertEquals(1,s.optInt("packPaidThrough"))
        assertNull(next(s,frame(8,stars=120,target=30),p));assertFalse(s.has(CruisePackObservation.KEY))
        assertEquals(1,next(s,frame(9,stars=120,target=30),p)?.control?.id)
    }
    @Test fun selectedRowHasIndependentEvidenceAndAmbiguityIsNotAPurchase(){
        val row=JSONObject().put("instance",35).put("theme",1109)
        val other=JSONObject().put("theme",1130).put("instance",36)
        val list=JSONObject().put("offers",JSONArray().put(row).put(other))
        fun ok()=CruisePackObservation.selected(list,1109)
        assertFalse(ok())
        list.put("selected",1109);assertTrue(ok())
        list.remove("selected");row.put("chosen",true);assertTrue(ok())
        list.put("selected",1130);assertFalse(ok())
        list.put("selected",1109).put("selectedInstance",36);assertFalse(ok())
        list.put("selectedInstance",35);assertTrue(ok())
        other.put("chosen",true);assertFalse(ok())
        other.remove("chosen");other.put("theme",1109);assertFalse(ok())
    }

    @Test fun inlineDebitRequiresExactArithmeticAndFullAmounts(){
        fun cost(left:String,right:String="3,167",limit:Int=20)=CruisePackObservation.quote(
            JSONObject().put("before",left).put("after",right),3187,limit)
        assertEquals(20,cost("3,187<color=#FA3322>-20</color>"))
        assertEquals(20,cost("<sprite=0>3187\u00a0−\u00a020","<b>3167</b>"))
        assertEquals(20,cost("3187-20","3167"))
        assertEquals(20,cost("3187"))
        for(left in listOf("3187-19","3187-0","3187 +20","3187 --20","3187 -20 -5","3188-21","3,18,7","20","3187-","")) {
            assertNull(left,cost(left))
        }
        assertNull(cost("3187-20","3167",19))
        assertNull(cost("3187-20","3167-20"))
        assertNull(cost("3187-20","3187"))
        assertNull(cost("3187-20","3168"))
    }

    @Test fun missingPriceOnlyRetriesReadsAndNeverConfirmsAnUnmatchedOrStaleQuote(){
        val p=MirrorStrategy(floorThemes=mapOf("normal:1" to listOf(1109)),picks=MirrorPicks(packBudget=20))
        val row=JSONObject().put("theme",1109).put("available",true).put("chosen",true)
        val list=JSONObject().put("type",CruisePackObservation.LIST).put("change",true)
            .put("offers",JSONArray().put(row)).put("review",7).put("cancel",9).put("selected",1109)
        val s=JSONObject()
        assertEquals(3,next(s,frame(1,3044),p)?.control?.id)
        assertEquals(4,next(s,frame(2,3044,true),p)?.control?.id)
        assertNull(next(s,frame(3,3044,true,list),p))
        val stale=JSONObject(s.toString())
        assertEquals(9,next(stale,frame(30,3044,true,list),p)?.control?.id)
        assertFalse(stale.has("packSpent"))
        list.put("before","3044<color=red>-20</color>").put("after","3024")
        assertNull(next(s,frame(4,3044,true,list),p))
        assertNull(next(s,frame(4,3044,true,list),p))
        assertEquals(7,next(s,frame(5,3044,true,list),p)?.control?.id)
        val review=JSONObject().put("type",CruisePackObservation.REVIEW).put("confirm",8).put("cancel",9)
        assertNull(next(s,frame(6,3044,true,review),p))
        review.put("before","3044-19").put("after","3024")
        assertEquals(9,next(JSONObject(s.toString()),frame(7,3044,true,review),p)?.control?.id)
        review.put("before","3044-20")
        assertEquals(8,next(s,frame(7,3044,true,review),p)?.control?.id)
        assertNull(next(s,frame(8,3044,true,review),p))
        assertNull(next(s,frame(9,3024,target=1109),p))
        assertEquals(20,s.getInt("packSpent"))
    }

    @Test fun typedPriceIsNotCancelledByGenericPopupAndOnlyOnePaymentIsSent(){
        val p=MirrorStrategy(floorThemes=mapOf("normal:1" to listOf(1109)),picks=MirrorPicks(packBudget=20))
        val row=JSONObject().put("theme",1109).put("available",true).put("choose",6).put("instance",15)
        val list=JSONObject().put("type",CruisePackObservation.LIST).put("change",true)
            .put("offers",JSONArray().put(row)).put("review",7).put("cancel",9).put("scrollTop",100).put("scrollBottom",650)
            .put("before","3,187").put("after","3,167")
        val s=JSONObject()
        assertEquals(3,next(s,frame(1,3187),p)?.control?.id)
        assertEquals(4,next(s,frame(2,3187,true),p)?.control?.id)
        assertEquals(6,next(s,frame(3,3187,true,list),p)?.control?.id)
        row.put("available",false)
        list.put("selected",1109).put("selectedInstance",15)
        assertNull(next(s,frame(4,3187,true,list),p))
        assertEquals(7,next(s,frame(5,3187,true,list),p)?.control?.id)
        val q=JSONObject().put("type",CruisePackObservation.REVIEW).put("before","3187").put("after","3167")
            .put("confirm",8).put("cancel",9).put("instance",88)
        val generic=JSONObject().put("type","MainUI.TextOkUIPopup").put("confirm",8).put("cancel",9)
        val review=frame(6,3187,true,q)
        review.raw.getJSONArray("models").put(generic)
        assertFalse(CruisePopups.next(s,review,review.elapsed).handled)
        assertEquals(8,next(s,review,p)?.control?.id)
        assertNull(next(s,frame(7,3187,true,q),p))
        generic.put("confirm",6).put("cancel",7)
        assertEquals(7,CruisePopups.next(s,review,review.elapsed).action?.control?.id)
        assertNull(next(s,frame(8,3167,target=1109),p))
        assertEquals(20,s.getInt("packSpent"))
        assertNull(next(s,frame(9,3167,target=1109),p))
        assertFalse(s.has(CruisePackObservation.KEY))
        assertEquals(20,s.getInt("packSpent"))
    }

    @Test fun resumedMapNeedsExactFloorPackAndDebitAndDoesNotReplayReview(){
        fun run(theme:Int=1109,stars:Int=3167,floor:Int=4,phase:String="review"):JSONObject {
            val s=JSONObject().put(CruisePackObservation.KEY,JSONObject().put("phase",phase).put("pid",17)
                .put("visit","17:0:5").put("target",1109).put("before",3187).put("cost",20).put("floor",5))
            val save=JSONObject().put("type","Cruise.MirrorSave").put("running",true)
                .put("theme",theme).put("totalStarlight",stars).put("floor",floor)
            val f=frame(8).copy(raw=JSONObject().put("models",JSONArray().put(save)))
            assertNull(CruisePackObservation.next(s,f,null,emptyList(),"17:0:5",20,f.elapsed))
            return s
        }
        for(phase in listOf("review","sent","selecting")){
            val done=run(phase=phase)
            assertEquals(20,done.getInt("packSpent"));assertFalse(done.has(CruisePackObservation.KEY))
            assertEquals(20L,done.getLong("packObservationTotal"))
            CruisePlanRunner.clearRound(done)
            assertFalse(done.has("packSpent"))
            assertEquals(20L,done.getLong("packObservationTotal"))
        }
        for(s in listOf(run(theme=1120),run(stars=3187),run(stars=3177),run(floor=3))){
            assertTrue(s.has(CruisePackObservation.KEY));assertFalse(s.has("packSpent"))
        }
    }

    @Test fun failedRunRestartsOnlyAfterUnclaimedReceipt(){
        val plan=MirrorGuide.Rabbit.task(160).copy(strategy=MirrorGuide.Rabbit.strategy(160).copy(picks=MirrorPicks(restartLimit=1)))
        val s=JSONObject().put("plan",plan.plan().json()).put("planStep",0).put("battleRetries",1)
            .put("mirrorFloor",4).put("packSpent",80).put("existingMirrorChecked",true)
        val defeat=JSONObject().put("type","AskAfterDefeatBattlePopup").put("selection","None").put("exit",1).put("confirm",2)
        val prefix="[Script]BattleUIRoot/[Canvas]BattleFrontUI/AskAfterDefeatBattlePopup(Clone)/"
        fun fail(at:Long)=CruiseFrame(7,at,at,1200,800,(1..2).map{CruiseControl(it,prefix+"b$it",emptyList(),75.0,50.0)},
            "defeat",JSONObject().put("models",JSONArray().put(defeat)).put("battle",JSONObject().put("active",true).put("controllerId",31)))
        assertNull(CruiseDefeat.next(s,fail(1000),1000))
        assertEquals(1,CruiseDefeat.next(s,fail(2200),2200)?.control?.id)
        defeat.put("selection","Exit")
        assertEquals(2,CruiseDefeat.next(s,fail(3400),3400)?.control?.id)
        assertTrue(CruiseExistingMirror.pending(s))
        val saved=JSONObject().put("type","Cruise.MirrorSave").put("running",false)
        val resources=JSONObject().put("type","Cruise.UserResources").put("modules",127)
        val result=fail(4000).copy(controls=emptyList(),scene="entrance",raw=JSONObject().put("models",JSONArray().put(saved).put(resources)))
        s.put("existingMirrorTx",JSONObject().put("mode","Discard").put("pid",7).put("phase","discardSent").put("modulesBefore",127))
        val bad=JSONObject(s.toString())
        resources.put("modules",126)
        assertNull(CruiseExistingMirror.next(bad,result,4000));assertEquals("paused",bad.getString("status"))
        resources.put("modules",127)
        assertNull(CruiseExistingMirror.next(s,result,4000));assertFalse(CruiseExistingMirror.pending(s))
        assertEquals(1,s.optInt("failedRestarts"));assertEquals(0,s.optInt("packSpent"));assertEquals(0,s.optInt("completedInStep"))
        assertEquals(160,MirrorStrategy.parse(plan.plan().steps.first().options.getJSONObject("strategy")).observationBudget)
        s.put("battleRetries",1).put("mirrorFloor",0)
        assertNull(CruiseDefeat.next(s,fail(7000),7000));assertEquals("paused",s.getString("status"))
    }
}
