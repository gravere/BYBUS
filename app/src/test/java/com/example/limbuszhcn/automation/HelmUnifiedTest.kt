package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusHelmCapture
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HelmUnifiedTest {
    private fun frame(raw:JSONObject=JSONObject())=CruiseFrame(54,1,3000,1600,720,emptyList(),"battle",raw)

    @Test fun fixedDefenseCapturesOnlyLiveLinksWithoutEnablingAdaptiveRules() {
        val s=JSONObject().put("battleOptions",CruiseBattleOptions(firstRoundDefense=true).json())
        assertEquals(68,LimbusHelmCapture.flags(s,SmartPolicy().json()))
        assertEquals(68,LimbusHelmCapture.flags(s,null))
        s.put("battleOptions",CruiseBattleOptions(soloDefenseTurns=1).json())
        assertEquals(68,LimbusHelmCapture.flags(s,SmartPolicy().json()))
        assertFalse(SmartBattle.enabled(s))
        s.put("battleOptions",CruiseBattleOptions().json())
        assertEquals(0,LimbusHelmCapture.flags(s,SmartPolicy().json()))
        s.put("battleOptions",CruiseBattleOptions(firstRoundDefense=true,smart=SmartPolicy(enabled=true,rules=emptyList())).json())
        assertEquals(68,LimbusHelmCapture.flags(s,s.getJSONObject("battleOptions").getJSONObject("smart")))
        s.put("battleOptions",CruiseBattleOptions(firstRoundDefense=true).json()).put("mirrorGuide","Rabbit")
        assertEquals(0,LimbusHelmCapture.flags(s,SmartPolicy().json()))
        s.put("egoIntent",JSONObject())
        assertEquals(68,LimbusHelmCapture.flags(s,SmartPolicy().json()))
    }

    @Test fun guideOwnsOnlyItsStepAndRespectsLiveOff() {
        val normal=CruiseBattleOptions(soloDefenseTurns=2,smart=SmartPolicy(enabled=true))
        for(guide in MirrorGuide.entries) {
            val strategy=guide.task(0)
            val s=JSONObject().put("plan",strategy.plan().json()).put("planStep",0)
                .put("battleOptions",normal.json()).put("policy","damage")
            MirrorGuide.update(s,100)
            assertTrue(SmartBattle.enabled(s))
            assertEquals(guide.battle().freeze(),SmartBattle.explicit(s))
            s.put("smartNext",guide.battle().smart.copy(enabled=false).json())
            SmartBattle.applyChange(s)
            MirrorGuide.update(s,200)
            assertFalse(SmartBattle.enabled(s))
            val f=frame(JSONObject().put("battle",JSONObject().put("active",true).put("selectedAll",true).put("supported",true).put("endEnabled",true)))
                .copy(controls=listOf(CruiseControl(55,"bar",emptyList(),55.0,50.0,"battle_start")))
            assertEquals("start",HelmBattle.turn(s,f,300,f.raw.getJSONObject("battle"),"selecting").action?.purpose)
            assertFalse(s.has("egoIntent"))
            s.put("planStep",1)
            MirrorGuide.update(s,400)
            assertEquals(normal,SmartBattle.explicit(s))
            assertEquals("damage",s.getString("policy"))
            assertFalse(s.has("mirrorGuide"))
        }
    }

    @Test fun upgradeOnlyLegacyExportsAndNeverReenableSavedOff() {
        val template=MirrorGuide.Rabbit.strategy()
        val legacy=template.json().apply{getJSONObject("guideBattle").remove("smart")}
        assertEquals(template,MirrorStrategy.parse(legacy))
        val off=template.copy(guideBattle=template.guideBattle!!.copy(smart=SmartPolicy()))
        assertEquals(off,MirrorStrategy.parse(JSONObject(off.json().toString())))
        val running=JSONObject().put("guideStep",0).put("planStep",0).put("mirrorGuide","Rabbit")
            .put("pending",JSONObject()).put("battleOptions",legacy.getJSONObject("guideBattle"))
        MirrorGuide.update(running,10)
        assertFalse(SmartBattle.enabled(running))
        running.remove("pending")
        MirrorGuide.update(running,20)
        assertTrue(SmartBattle.enabled(running))
    }

    @Test fun emptyExplicitRulesAreNotAnIncompleteAutomaticHand() {
        val opts=MirrorGuide.Rabbit.battle()
        val s=JSONObject().put("battleOptions",opts.json()).put("mirrorGuide","Rabbit")
        val b=JSONObject().put("active",true).put("turnKnown",true).put("controllerId",91)
            .put("selectedAll",true).put("round",1)
        assertFalse(SmartBattle.next(s,frame(JSONObject().put("battle",b)),3000).handled)
        assertFalse(s.has("smartReading"))
        assertFalse(s.has("smartHand"))
        // E.G.O. still needs a lightweight action census; it must not enable
        // adaptive scoring or produce an automatic hand for an empty smart policy.
        assertEquals(68,LimbusHelmCapture.flags(s,opts.smart.json()))
        assertEquals(4,LimbusHelmCapture.flags(s,SmartPolicy(enabled=true).json()))
        assertEquals(68,LimbusHelmCapture.flags(s,SmartPolicy().json()))
        val empty=JSONObject().put("battleOptions",opts.copy(egoRules=emptyList()).json())
            .put("mirrorGuide","Rabbit")
        assertEquals(0,LimbusHelmCapture.flags(empty,opts.smart.json()))
        val guard=MirrorGuide.Thrill.battle().smart
        assertEquals(4+8+64,LimbusHelmCapture.flags(s,guard.json()))
        assertEquals(4+8+16+64,LimbusHelmCapture.flags(s,guard.copy(guardFloor=3,guardLastFloor=5).json()))
        assertEquals(4+16+64,LimbusHelmCapture.flags(s,opts.smart.copy(floors=mapOf(2 to guard)).json()))
        assertEquals(4+16,LimbusHelmCapture.flags(s.put("helmBase",JSONObject()),SmartPolicy(enabled=true).json()))
    }

    @Test fun pollingChecksFreshBytesAndNeverConfusesTwoEqualLengthTasks() {
        val cache=com.lody.virtual.client.automation.LimbusPollTask()
        val task=JSONObject().put("status","running").put("id","a").put("teamSnapshot",JSONObject())
            .put("mirrorGuide","Rabbit").put("battleOptions",MirrorGuide.Rabbit.battle().json())
        val source=task.toString().toByteArray()
        val a=cache.read(source)
        assertSame(a,cache.read(source.copyOf()))
        assertFalse(a.has("teamSnapshot"))
        assertTrue(LimbusHelmCapture.usesOrders(a))
        val next=task.put("id","b").toString().toByteArray()
        assertEquals(source.size,next.size)
        assertEquals("b",cache.read(next).getString("id"))
        task.getJSONObject("battleOptions").getJSONObject("smart").put("enabled",false)
        assertFalse(LimbusHelmCapture.usesOrders(cache.read(task.toString().toByteArray())))
        task.put("egoIntent",JSONObject())
        assertTrue(LimbusHelmCapture.usesOrders(cache.read(task.toString().toByteArray())))
        assertNull(cache.read(null))
        assertNotSame(a,cache.read(source))
    }

    @Test fun adaptivePlannerNeverUsesAnEarlierGuardOnlySnapshot() {
        val s=JSONObject().put("battleOptions",CruiseBattleOptions(smart=SmartPolicy(enabled=true)).json())
        val b=JSONObject().put("active",true).put("turnKnown",true).put("controllerId",19)
            .put("selectedAll",true).put("round",1).put("tactics",true).put("tacticsDetail",false)
        val f=frame(JSONObject().put("battle",b))
        assertTrue(SmartBattle.next(s,f,3000).handled)
        assertFalse(SmartBattle.next(s,f,4700).handled)
        assertFalse(s.has("smartHand"))
    }

    @Test fun sceneKeyAndModelLookupAreLocalToLiveFrame() {
        val source=JSONObject().put("pid",43).put("generation",5).put("receivedElapsed",2000)
            .put("status","observing").put("width",100).put("height",100)
            .put("controls",JSONArray().put(JSONObject().put("path",JSONArray().put("B")))
                .put(JSONObject().put("path",JSONArray().put("A"))).put(JSONObject().put("path",JSONArray().put("B"))))
            .put("models",JSONArray().put(JSONObject().put("type","MainUI.ExpDungeonItem")))
        val a=CruiseFrame.read(source,2100)!!
        val key=java.security.MessageDigest.getInstance("SHA-256").digest("A\nB".toByteArray())
            .take(12).joinToString(""){"%02x".format(it)}
        assertEquals(key,a.scene)
        assertTrue(CruiseDaily.hasStages(a))
        val b=CruiseFrame.read(JSONObject(source.toString()).put("generation",6)
            .put("models",JSONArray().put(JSONObject().put("type",CruiseObservation.PANEL))),2200)!!
        assertFalse(CruiseDaily.hasStages(b))
        assertEquals(1,b.models(CruiseObservation.PANEL).size)
        assertTrue(a.models(CruiseObservation.PANEL).isEmpty())
    }

    @Test fun forecastCacheIsScopedToOneDecisionAndSeparatesSanityAndExcision() {
        val card=JSONObject().put("power",2).put("coins",2).put("scales",JSONArray().put(-6).put(0))
            .put("grades",JSONArray().put(2).put(1))
        val enemy=JSONObject().put("power",1).put("coins",1).put("scale",0).put("sanity",0)
        val green=JSONObject(enemy.toString()).put("grades",JSONArray().put(99))
        CruiseSmartClash.decide {
            val a=CruiseSmartClash.forecast(card,0,enemy)!!
            assertEquals(0.75,a.win,1e-10)
            assertEquals(0.0975,CruiseSmartClash.forecast(card,45,enemy)!!.win,1e-10)
            assertTrue(CruiseSmartClash.forecast(card,0,green)!!.outgoing<a.outgoing)
        }
        card.put("power",40)
        assertEquals(1.0,CruiseSmartClash.decide{CruiseSmartClash.forecast(card,0,enemy)!!.win},0.0)
    }
}
