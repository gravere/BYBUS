package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusBoughInput
import com.lody.virtual.client.automation.LimbusHelmCapture
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HelmBoughTest {
    private class Screen(val power:Bough=Bough.Speed) {
        val rule=BoughRule(power,1,if(power.target)2 else 0,power==Bough.Side)
        val policy=SmartPolicy(enabled=true,boughs=listOf(rule))
        val s=JSONObject().put("battleOptions",CruiseBattleOptions(smart=policy).json())
        val hero=JSONObject().put("unit",33).put("identity",10212).put("playable",true).put("hp",100)
        val slot=JSONObject().put("key",power.key).put("active",true).put("allowed",true).put("pick",3)
        val ui=JSONObject().put("turn",1).put("open",2).put("owner",123).put("menu",false)
            .put("slots",JSONArray().put(slot)).put("confirm",4).put("cancel",5).put("remaining",1)
            .put("canUse",true).put("book",JSONArray().put(slot))
        val b=JSONObject().put("controllerId",-77).put("active",true).put("slotCount",1)
            .put("turnKnown",true).put("round",1).put("defenseComplete",true)
            .put("defenseSlots",JSONArray().put(hero)).put("sapling",ui)
        val raw=JSONObject().put("displayEpoch",21).put("pid",11).put("battle",b)
        var gen=40L
        var now=1000L
        val tx get()=s.getJSONObject(HelmBough.INTENT)
        val controls=(1..11).map{CruiseControl(it,"scope/$it",emptyList(),300.0,205.0,if(it==1)"battle_winrate" else "")}
        fun frame()=CruiseFrame(11,gen,now,1200,750,controls,"battle",raw)
        fun start()=HelmBough.begin(s,frame(),b,now)?.control?.id
        fun see(action:Int, ok:Boolean=true){
            val request=JSONObject().put("control",action).put("generation",gen).put("pid",11)
                .put("purpose",LimbusBoughInput.PURPOSE).put("attempted",ok).put("delivered",ok).put("at",now+40)
            val target=JSONObject().put("id",action)
            if(ok)assertTrue("live $action",LimbusBoughInput.matches(s,raw,request,target))
            assertFalse("wrong id",LimbusBoughInput.matches(s,raw,request,JSONObject().put("id",99)))
            s.put("lastInput",request)
        }
        fun next(ms:Long=270):Int?{
            gen++;now+=ms
            return HelmBough.pending(s,frame(),now)?.control?.id
        }
        fun menu(){
            assertEquals(2,start());see(2);ui.put("menu",true)
            assertNull(next());assertEquals(3,next(350));see(3)
            ui.put("selected",power.key);slot.put("selected",true)
            assertEquals(4,next());see(4)
        }
    }
    @Test fun noCountNoEntryAndNoSuppressionOfNextRound(){
        listOf<Screen.()->Unit>({ui.put("remaining",0)},{ui.put("canUse",false)},
            {slot.put("usedToday",1)},{slot.put("allowed",false)},{ui.put("book",JSONArray())},
            {ui.put("open",0)},{ui.put("menu",true)},{ui.put("ambiguous",true)},
            {ui.put("active",false)},{b.put("selectedAll",true)},{hero.put("picked",7)},
            {s.put("smartNext",JSONObject())},{b.put("round",2)}
        ).forEachIndexed{i,change->with(Screen()){
            change()
            assertNull("test $i",start())
            assertFalse(s.has(HelmBough.INTENT));assertFalse(s.has("pending"));assertFalse(s.has("status"))
        }}
        with(Screen(Bough.Free)){assertNull(start())}
        with(Screen(Bough.Power)){hero.put("playable",false);assertNull(start())}
    }
    @Test fun dailyChargeNeedsReadbackAndCannotReplayEvenAfterABackgroundHop(){
        for(power in listOf(Bough.Speed,Bough.Level))with(Screen(power)){
            menu();assertNull(next(450));assertNull(next(510))
            ui.put("remaining",0).put("menu",false)
            assertNull(next());assertEquals("used",s.getJSONObject("lastBough").getString("stage"))
            ui.put("remaining",1)
            assertNull(start());assertFalse(s.has(HelmBough.INTENT))
        }
    }
    @Test fun swallowedPickCanRecoverButAChargedConfirmationNeverRepeats(){
        with(Screen(Bough.Level)){
            assertEquals(2,start());see(2)
            ui.put("menu",true)
            assertNull(next(220));assertEquals(3,next(470));see(3)
            assertNull(next(480));assertEquals(3,next(460));see(3)
            ui.put("selected",power.key);slot.put("selected",true)
            assertEquals(4,next());see(4)
            ui.put("menu",false).put("remaining",0).put("animating",true)
            assertNull(next());assertFalse(s.has(HelmBough.INTENT))
            assertEquals("used",s.getJSONObject("lastBough").getString("stage"))
        }
        with(Screen(Bough.Power)){
            assertEquals(2,start());see(2)
            ui.put("menu",true)
            assertNull(next(200));assertEquals(3,next(480));see(3,false)
            s.getJSONObject("lastInput").put("reason","occluded")
            assertNull(next(550));assertEquals(3,next(400))
        }
    }
    @Test fun freeOnlyForMatchingEquippedExplicitEgo(){
        with(Screen(Bough.Free)){
            s.put("battleOptions",CruiseBattleOptions(smart=policy,egoRules=listOf(CruiseEgoRule(10212,20202))).json())
            assertNull(start())
            s.remove("boughTurn")
            val card=JSONObject().put("id",20202)
            b.put("ego",JSONObject().put("encounterKnown",true).put("focused",true)
                .put("slots",JSONArray().put(JSONObject().put("action",6).put("identity",10212)
                    .put("candidates",JSONArray().put(card)))))
            menu()
        }
    }
    @Test fun useTheExactTreeIconInsteadOfTheClippedListAndAvoidAnAmbiguousIcon(){
        with(Screen(Bough.Power)){
            slot.put("icon",11)
            assertEquals(2,start());see(2);ui.put("menu",true)
            assertNull(next());assertEquals(11,next(360));see(11)
            val other=JSONObject().put("key",90101).put("icon",11)
            ui.getJSONArray("slots").put(other)
            assertEquals(0,LimbusBoughInput.control(b,tx,"pick"))
            ui.getJSONArray("slots").remove(1)
            ui.put("selected",60101);slot.put("selected",true)
            assertEquals(4,next());see(4)
        }
    }
    @Test fun explicitFreeEgoIsTemporaryAndRequiresALiveWaiver(){
        for(free in listOf(false,true))with(Screen(Bough.Free)){
            val one=policy.copy(boughs=listOf(rule.copy(freeEgo=20202)))
            s.put("battleOptions",CruiseBattleOptions(smart=one).json())
            hero.put("egos",JSONArray().put(20202))
            menu()
            ui.put("remaining",0).put("menu",false).put("free",free)
            assertNull(next(2100))
            val current=CruiseBattleOptions.parse(s.getJSONObject("battleOptions"))
            assertEquals(if(free)listOf(20202)else emptyList<Int>(),current.egoRules.map{it.ego})
            assertEquals(if(free)1 else 0,s.optInt("smartGenerated"))
            assertTrue(SmartBattle.explicit(s).egoRules.isEmpty())
            ui.put("free",false)
            assertNull(HelmBough.freePick(s,frame(),b,current,0))
            SmartBattle.finished(s)
            assertFalse(s.has("boughFreePick"))
        }
    }

    @Test fun pickerAndCoinMustReferToOneLiveRecipient(){
        for(power in listOf(Bough.Power,Bough.Side))with(Screen(power)){
            menu()
            val unit=JSONObject().put("unit",33).put("pick",6)
            val picker=JSONObject().put("instance",136).put("key",power.key).put("units",JSONArray().put(unit))
                .put("cancel",9).put("confirm",7)
            ui.put("target",picker).put("menu",false)
            assertEquals(6,next());see(6)
            picker.put("unit",33).put("selected",true)
            if(power==Bough.Side){
                picker.put("options",true).put("faces",JSONArray().put(JSONObject().put("face",1).put("pick",8)))
                assertEquals(8,next());see(8)
                picker.put("face",1).put("optionSet",true)
            }
            assertEquals(7,next());see(7)
            picker.put("asked",true).put("ask",900).put("apply",10)
            assertEquals(10,next());see(10)
            hero.put("unit",52)
            assertEquals(0,LimbusBoughInput.control(b,tx,"apply"))
            ui.remove("target");ui.put("remaining",0)
            assertNull(next());assertFalse(s.has(HelmBough.INTENT))
        }
    }
    @Test fun aLostCloseOrStalePopupCannotBeRetriedAsPayment(){
        with(Screen()){
            assertEquals(2,start());see(2);ui.put("menu",true).put("remaining",0)
            assertEquals(5,next());see(5)
            assertNull(next(2200));assertFalse(s.has(HelmBough.INTENT))
        }
        with(Screen()){
            menu()
            raw.put("displayEpoch",99);assertNull(next());assertFalse(s.has(HelmBough.INTENT))
            assertNull(start())
        }
        with(Screen()){
            menu();assertEquals(5,next(2600));see(5)
            assertNull(next(2800))
            assertFalse(s.has(HelmBough.INTENT))
        }
        with(Screen()){
            assertEquals(2,start());see(2,false);ui.put("menu",true)
            assertNull(next());assertFalse(s.has(HelmBough.INTENT))
        }
    }
    @Test fun fivePowersSurviveSceneAndRuleSharingAndCostNothingWhenDisabled(){
        val rules=Bough.entries.mapIndexed{i,p->BoughRule(p,i+1,if(p.target)i+1 else 0)}
        val plan=SmartPolicy(enabled=true,boughs=rules)
        val nested=SmartPolicy(enabled=true,scenes=mapOf(SmartVenue.Mapping to plan))
        for(p in listOf(plan,nested,SmartPolicy(enabled=true,floors=mapOf(3 to plan)))){
            assertEquals(p,SmartPolicy.parse(JSONObject(p.json().toString())))
            assertEquals(p,SmartRuleShare.preview(SmartRuleShare.export(p),SmartPolicy(enabled=true)))
        }
        assertEquals(1024,LimbusHelmCapture.flags(JSONObject(),plan.json()) and 1024)
        for(p in listOf(SmartPolicy(),SmartPolicy(true),plan.copy(enabled=false))){
            assertEquals(0,LimbusHelmCapture.flags(JSONObject(),p.json()) and 1024)
        }
        assertTrue(runCatching{plan.copy(boughs=listOf(rules.first(),rules.last().copy(turn=1)))}.isFailure)
        assertTrue(runCatching{BoughRule(Bough.Side,1,0)}.isFailure)
        assertTrue(runCatching{BoughRule(Bough.Speed,1,2)}.isFailure)
    }
}
