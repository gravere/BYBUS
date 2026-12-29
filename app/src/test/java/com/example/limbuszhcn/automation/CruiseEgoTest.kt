package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusEgoInput
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseEgoTest {
    private fun handRow(n:Int)=JSONObject().put("action",30+n).put("unit",5+n)
        .put("selectedControl",100+n).put("selectedSkill",1040000+n)
        .put("choices",JSONArray().put(JSONObject().put("control",100+n).put("skill",1040000+n)
            .put("ordinaryAttack",true)))
    private fun chainFixture(length:Int,owner:Int):Pair<JSONObject,CruiseFrame> {
        val s=state()
        val f=frame().copy(controls=frame().controls+(0 until length).map {
            CruiseControl(100+it,"BattleUI/$it",emptyList(),100.0+it,100.0,"battle_ego_slot")
        })
        val ego=f.raw.getJSONObject("battle").getJSONObject("ego").put("focused",false)
        val chain=JSONArray().also{a->repeat(length){a.put(handRow(it))}}
        ego.put("chain",chain)
        val slot=ego.getJSONArray("slots").getJSONObject(0).put("action",30+owner)
        assertEquals("battle_ego_open",CruiseBattle.next(s,f,1000)?.purpose)
        slot.put("selected",20107).put("selectedSkill",2010711)
        slot.getJSONArray("candidates").getJSONObject(0).put("equippedKnown",true)
            .put("equipped",true).put("equippedSlot",500).put("equippedSkill",2010711).put("equippedMode","Awakening")
        chain.getJSONObject(owner).put("selectedControl",500).put("selectedSkill",2010711).put("choices",JSONArray())
        s.getJSONObject("egoIntent").put("phase","chaining").put("confirmDelivered",true)
        return s to f
    }
    @Test fun collapsedPrefixAndAnimatingSuffixNeverBlockTheFirstProvenGap() {
        for(length in 1..12)for(owner in 0 until length) {
            val (s,f)=chainFixture(length,owner)
            val ego=f.raw.getJSONObject("battle").getJSONObject("ego")
            val chain=ego.getJSONArray("chain")
            val intent=s.getJSONObject("egoIntent")
            val policy=rule.json()
            for(i in 0 until length) {
                val row=chain.getJSONObject(i)
                if(i>owner)row.put("selectedControl",0)
                row.put("choices",JSONArray()) // collapsed prefix or later row not yet visible
            }
            for(i in owner+1 until length) {
                val row=chain.getJSONObject(i).put("choices",handRow(i).getJSONArray("choices"))
                val link=LimbusEgoInput.nextLink(intent,ego,policy)
                assertEquals(100+i,link.control)
                assertEquals(i+1,link.row)
                assertEquals(30+i,link.action)
                assertEquals(1040000+i,link.skill)
                row.put("selectedControl",100+i).put("choices",JSONArray())
            }
            assertEquals("linked",LimbusEgoInput.nextLink(intent,ego,policy).reason)
        }
    }
    @Test fun fifthFloorEightSlotsOnlyTapFourThroughEightAndWaitForRealStart() {
        val (s,f)=chainFixture(8,1)
        val b=f.raw.getJSONObject("battle")
        val chain=b.getJSONObject("ego").getJSONArray("chain")
        chain.getJSONObject(2).put("selectedControl",480).put("choices",JSONArray())
        for(i in 3..7)chain.getJSONObject(i).put("selectedControl",0)
        val intent=s.getJSONObject("egoIntent").put("chainSent",102).put("linkRetries",2)
            .put("linkAction",32).put("linkSkill",1040002)
        fun tick(t:Long)=CruiseBattle.next(s,f.copy(generation=t,elapsed=t),t)
        for(i in 3..7) {
            val ms=2000L+300*i
            // Deliberately stale selectedAll during the first frame of reflow.
            b.put("selectedAll",i==3)
            val action=tick(ms)
            assertEquals("battle_ego_slot",action?.purpose)
            assertEquals(100+i,action?.control?.id)
            assertEquals(0,intent.optInt("linkRetries"))
            val req=JSONObject().put("purpose",action!!.purpose).put("control",action.control.id)
                .put("battleController",1).put("battleRound",1)
            assertTrue(LimbusEgoInput.allowed(s,f.raw,req))
            s.put("pending",req)
            CruiseEgo.receipt(s,JSONObject().put("attempted",true).put("delivered",true).put("at",ms+30))
            s.remove("pending")
            assertNull(tick(ms+40))
            chain.getJSONObject(i).put("selectedControl",100+i).put("choices",JSONArray())
            assertFalse(LimbusEgoInput.allowed(s,f.raw,req))
        }
        assertNull(tick(4200))
        b.put("selectedAll",true)
        assertNull(tick(4300))
        assertEquals("start",tick(4400)?.purpose)
    }
    @Test fun consecutiveChainTapsObserveTheLastUpWithoutDelayingLateFrames() {
        for(delta in listOf(70L,190L,244L,269L,270L,650L)) {
            val (s,f)=chainFixture(4,0)
            val b=f.raw.getJSONObject("battle").put("selectedAll",false)
            val row=b.getJSONObject("ego").getJSONArray("chain").getJSONObject(1).put("selectedControl",0)
            s.getJSONObject("egoIntent").put("chainSent",500).put("linkAction",30).put("linkedTap",500)
                .put("linkSkill",2010711).put("linkedAt",2000)
            fun step()=CruiseEgo.next(s,f.copy(elapsed=2000+delta),2000+delta).action?.control?.id
            row.put("pointerReady",false)
            assertNull(step())
            row.put("pointerReady",true)
            if(delta<270L)assertNull(step()) else assertEquals(101,step())
        }
    }
    @Test fun secondTapGuardOnlyRepairsAProvenDisplacedOrdinaryAttack() {
        for(k in listOf("ok","notDelivered","alreadyGuard","unready","foreign","newSkill","ownGuard","otherAction","unsafe","stale")) {
            val (s,f)=chainFixture(7,0)
            val b=f.raw.getJSONObject("battle").put("selectedAll",false)
            val row=b.getJSONObject("ego").getJSONArray("chain").getJSONObject(1)
                .put("selectedControl",0).put("guardEquipped",true).put("pointerReady",k!="unready")
            val intent=s.getJSONObject("egoIntent").put("linkAction",if(k=="otherAction")32 else 31)
                .put("linkSkill",1040001).put("chainSent",101).put("linkedTap",if(k=="notDelivered")0 else 101)
                .put("linkedAt",1880).put("sentAt",1810)
            val saved=intent.getJSONArray("chain").getJSONObject(1).put("guardEquipped",k=="alreadyGuard")
            if(k=="foreign")row.put("unit",900)
            if(k=="ownGuard")saved.getJSONArray("choices").getJSONObject(0).put("defense",true)
            val alt=JSONObject().put("control",210).put("skill",1040006).put("ordinaryAttack",true)
            saved.getJSONArray("choices").put(JSONObject(alt.toString()))
            if(k=="unsafe")alt.put("ordinaryAttack",false)
            if(k=="newSkill")alt.put("skill",1040099)
            row.put("choices",JSONArray().put(alt).put(JSONObject().put("control",77).put("skill",1040009).put("defense",true)))
            val button=CruiseControl(210,"BattleUI/210",emptyList(),100.0,100.0,"battle_ego_slot")
            val next=CruiseEgo.next(s,f.copy(elapsed=2300,controls=f.controls+button),2300).action
            if(k=="ok"||k=="stale") {
                assertEquals(210,next?.control?.id)
                if(k=="stale")row.put("guardEquipped",false)
                val req=JSONObject().put("purpose","battle_ego_slot").put("control",210)
                    .put("battleController",1).put("battleRound",1)
                assertEquals(k=="ok",LimbusEgoInput.allowed(s,f.raw,req))
            }else assertNull(k,next)
        }
    }
    @Test fun pooledCardsRequireUniqueSameSkillAndCannotTakeOverOtherActionsOrDefense() {
        val (s,f)=chainFixture(4,0)
        val ego=f.raw.getJSONObject("battle").getJSONObject("ego")
        val chain=ego.getJSONArray("chain")
        val intent=s.getJSONObject("egoIntent")
        val saved=intent.getJSONArray("chain")
        fun link()=LimbusEgoInput.nextLink(intent,ego,rule.json())
        val row=chain.getJSONObject(1).put("selectedControl",0)
        val cards=row.getJSONArray("choices")
        val card=cards.getJSONObject(0).put("control",213)
        assertEquals(213,link().control)
        assertEquals("rebind",link().reason)
        cards.put(JSONObject(card.toString()).put("control",214))
        assertEquals(0,link().control)
        cards.remove(1)
        card.put("ordinaryAttack",false).put("defense",true)
        assertEquals(0,link().control)
        saved.getJSONObject(1).getJSONArray("choices").getJSONObject(0).put("ordinaryAttack",false).put("defense",true)
        assertEquals(213,link().control)
        card.put("skill",1040002)
        assertEquals(0,link().control)
        card.put("skill",1040001)
        row.put("unit",35);assertEquals(0,link().control)
        row.put("unit",6);assertEquals(213,link().control)
        val req=JSONObject().put("purpose","battle_ego_slot").put("control",213)
            .put("battleController",1).put("battleRound",1)
        intent.put("linkAction",31).put("linkSkill",1040001)
        assertTrue(LimbusEgoInput.allowed(s,f.raw,req))
        intent.put("linkAction",32)
        assertFalse(LimbusEgoInput.allowed(s,f.raw,req))
        intent.put("linkAction",31).put("linkSkill",1040002)
        assertFalse(LimbusEgoInput.allowed(s,f.raw,req))
        row.put("action",30);assertEquals(0,link().control)
    }
    @Test fun interruptedTailWaitsForTwoDistinctFramesAndNeverReplaysACompletedLink() {
        for(committed in listOf(true,false)) {
            val (s,f)=chainFixture(3,0)
            val b=f.raw.getJSONObject("battle").put("selectedAll",false)
            val rows=b.getJSONObject("ego").getJSONArray("chain")
            rows.getJSONObject(1).put("selectedControl",0)
            rows.getJSONObject(2).put("selectedControl",0)
            fun tick(t:Long)=CruiseBattle.next(s,f.copy(generation=t,elapsed=t),t)?.control?.id
            assertEquals(101,tick(2000))
            fun cancel(t:Long){
                s.put("pending",JSONObject().put("purpose","battle_ego_slot").put("control",101).put("id","gesture"))
                CruiseEgo.receipt(s,JSONObject().put("id","gesture").put("at",t).put("reason","touch_cancelled")
                    .put("attempted",true).put("delivered",false))
                s.remove("pending")
            }
            cancel(2050)
            assertNull(tick(2049))
            assertNull(tick(2150));assertNull(tick(2150))
            if(committed)rows.getJSONObject(1).put("selectedControl",101)
            assertEquals(if(committed)102 else 101,tick(2250))
            if(!committed){
                cancel(2300)
                assertNull(tick(2400));assertNull(tick(2500))
            }
        }
    }
    @Test fun rabbitSingleEnemyFinalBossCanReceiveASecondStableCastOnlyWhileConfirmedSolo() {
        val opts=MirrorGuide.Rabbit.battle().freeze()
        val lineup=JSONObject().put("stage",2067726).put("verified",1).put("ordinary",false).put("elite",false)
        val s=state().put("mirrorGuide","Rabbit").put("mirrorFloor",4).put("rabbitLineup",lineup)
        val b=frame(round=2,theme=1116).raw.getJSONObject("battle").put("enemyCount",1)
        val slot=b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0).put("identity",10212)
        val over=JSONObject().put("confirmedSolo",true).put("stable",true).put("available",true).put("resourceAvailable",true)
        slot.getJSONArray("candidates").getJSONObject(0).put("id",20211).put("overclock",over)
        fun skip()=CruiseEgo.skipSoloRepeat(s,b,opts,1)
        assertFalse(skip())
        for(k in listOf("confirmedSolo","stable","resourceAvailable","available")){
            over.put(k,false);assertTrue(skip())
            over.remove(k);assertTrue(skip())
            over.put(k,true)
        }
        s.put("mirrorFloor",3);assertTrue(skip())
        s.put("mirrorFloor",4);b.put("round",4);assertTrue(skip())
        b.put("round",3);assertFalse(skip())
        lineup.put("verified",2);assertTrue(skip())
    }

    @Test fun finalBossPairNeedsAReadyOpenerThenTheSameCreditedFight() {
        val original=MirrorGuide.Rabbit.battle().freeze()
        val lineup=JSONObject().put("stage",2071526).put("verified",1).put("ordinary",false).put("elite",false)
        val s=state().put("mirrorGuide","Rabbit").put("mirrorFloor",4).put("rabbitLineup",lineup)
            .put("battleOptions",original.json())
        val b=frame(round=1,theme=1128).raw.getJSONObject("battle").put("enemyCount",1)
        val ego=b.getJSONObject("ego").put("encounterKnown",true).put("focused",true)
        val slot=ego.getJSONArray("slots").getJSONObject(0).put("identity",10212)
        val base=JSONObject().put("available",true).put("resourceAvailable",true).put("friendlyFire",false)
        slot.getJSONArray("candidates").getJSONObject(0).put("id",20211).put("awakening",base)
        fun mode()=CruiseEgo.activeOptions(s,b).egoRules.single().mode
        fun stable()=assertEquals(CruiseEgoMode.StableOverclock,mode())
        stable()
        base.put("sanityAfter",-11);stable()
        base.put("sanityAfter",30)
        for(key in listOf("ordinary","elite")){lineup.put(key,true);stable();lineup.put(key,false)}
        base.put("available",false);stable();base.put("available",true)
        b.put("enemyCount",2);stable();b.put("enemyCount",1)
        b.put("round",2);stable();b.put("round",1)
        assertEquals(CruiseEgoMode.Awakening,mode())
        b.put("round",2);stable()
        b.put("round",1);assertEquals(CruiseEgoMode.Awakening,mode())
        s.put("egoLedger",JSONObject().put("creditedRound",1).put("uses",JSONObject().put("0",1)))
        b.put("round",2);base.put("sanityAfter",-9)
        assertEquals(CruiseEgoMode.Awakening,mode())
        b.put("controllerId",48);stable()
        b.put("round",3);stable()
    }

    @Test fun roseSummonsCannotInterruptTheCreditedShotOrBecomeTheFleshTarget() {
        val s=state().put("mirrorGuide","Rabbit").put("mirrorFloor",4)
            .put("rabbitLineup",JSONObject().put("stage",2067035).put("verified",1).put("ordinary",false).put("elite",false))
            .put("battleOptions",MirrorGuide.Rabbit.battle().freeze().json())
        val b=frame(round=1,theme=1109).raw.getJSONObject("battle").put("enemyCount",1)
        val ego=b.getJSONObject("ego").put("encounterKnown",true).put("focused",true)
        val slot=ego.getJSONArray("slots").getJSONObject(0).put("identity",10212)
        slot.getJSONArray("candidates").getJSONObject(0).put("id",20211).put("awakening",
            JSONObject().put("available",true).put("resourceAvailable",true).put("friendlyFire",false).put("sanityAfter",25))
        fun selected()=CruiseEgo.activeOptions(s,b).egoRules.single().mode
        assertEquals(CruiseEgoMode.Awakening,selected())
        s.put("egoLedger",JSONObject().put("creditedRound",1).put("uses",JSONObject().put("0",1)))
        b.put("round",2).put("enemyCount",2)
        assertEquals(CruiseEgoMode.Awakening,selected())
        val targets=JSONArray()
        for((i,type) in listOf(102601,102602,102701).withIndex())
            targets.put(JSONObject().put("enemyUnit",type).put("control",3+i).put("action",55+i))
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.rosePair(targets))
        targets.getJSONObject(1).put("enemyUnit",102702)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.rosePair(targets))
        b.put("round",3)
        assertEquals(CruiseEgoMode.StableOverclock,selected())
    }

    // The native capture deliberately omits enemyCount while auto-select is
    // still linking. Reproduce that intervening frame through the real turn loop.
    @Test fun roseOpenerSurvivesThePartialSecondTurnHand() {
        val s=state().put("mirrorGuide","Rabbit").put("mirrorFloor",4)
            .put("rabbitLineup",JSONObject().put("stage",2067035).put("verified",1).put("ordinary",false).put("elite",false))
            .put("battleOptions",MirrorGuide.Rabbit.battle().freeze().json())
        fun rose(g:Long,round:Int,selected:Int=0,ready:Boolean=true):CruiseFrame {
            val f=frame(g,round=round,selected=selected,theme=1109)
            val battle=f.raw.getJSONObject("battle").put("selectedAll",ready)
            if(ready)battle.put("enemyCount",round)
            val slot=battle.getJSONObject("ego").getJSONArray("slots").getJSONObject(0).put("identity",10212)
            val card=slot.getJSONArray("candidates").getJSONObject(0).put("id",20211)
            card.getJSONObject("awakening").put("resourceAvailable",true).put("canEquip",true)
            card.put("overclock",JSONObject().put("known",true).put("available",false).put("unstableAvailable",true)
                .put("stable",false).put("confirmedSolo",true).put("friendlyFire",true))
            return if(ready)f else f.copy(controls=f.controls.filterNot{it.role=="battle_start"})
        }
        assertEquals("battle_ego_open",CruiseBattle.next(s,rose(1,1),1000)?.purpose)
        assertEquals("Awakening",s.getJSONObject("egoIntent").getString("mode"))
        assertNull(CruiseBattle.next(s,rose(2,1,20211),2000))
        assertEquals("start",CruiseBattle.next(s,rose(3,1,20211),3000)?.purpose)
        CruiseEgo.transitioned(s)
        assertEquals(1,s.getJSONObject("egoLedger").getJSONObject("uses").getInt("0"))
        val linking=rose(4,2,ready=false)
        assertNull(CruiseBattle.next(s,linking,4000))
        val fresh=JSONObject(s.toString())
        assertEquals("battle_ego_open",CruiseBattle.next(fresh,rose(5,2),5000)?.purpose)
        assertEquals("Awakening",fresh.getJSONObject("egoIntent").getString("mode"))
        val intent=fresh.getJSONObject("egoIntent")
        assertTrue(intent.getBoolean("guideRose"))
        val loaded=rose(6,2)
        val b=loaded.raw.getJSONObject("battle").put("selectedAll",false)
        val card=b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0)
            .getJSONArray("candidates").getJSONObject(0)
        card.put("equippedKnown",true).put("equipped",true).put("equippedMode","Awakening")
            .put("equippedSlot",13).put("equippedSkill",2021112).put("awakeId",2021111)
        intent.put("phase","chaining").put("chainSent",13).put("linkedTap",13).put("confirmDelivered",true)
        // The previous target was the summoned flower. Only the bound flesh is preferred.
        val targets=JSONArray()
        listOf(102701,102601,102602).forEachIndexed{i,type->
            targets.put(JSONObject().put("action",40+i).put("control",22+i).put("enemyUnit",type))
        }
        b.put("defenseTargets",targets)
        val controls=(22..24).map{CruiseControl(it,"Enemy/$it",emptyList(),500.0,150.0,"battle_defense_target")}
        val aim=CruiseBattle.next(fresh,loaded.copy(controls=loaded.controls+controls),6000)
        assertEquals("battle_ego_target",aim?.purpose)
        assertEquals(24,aim?.control?.id)
        val cmd=JSONObject().put("control",24).put("purpose","battle_ego_target")
            .put("battleController",1).put("battleRound",2).put("holdMs",0)
        assertTrue(LimbusEgoInput.allowed(fresh,loaded.raw,cmd))
        targets.getJSONObject(2).put("enemyUnit",102701)
        assertFalse(LimbusEgoInput.allowed(fresh,loaded.raw,cmd))
    }

    @Test fun equippedSoloCorrosionMustReplaceTheOrdinarySkillBeforeAiming() {
        val s=state(HelmHollow.cast)
        val f=frame(g=4,round=2).let{it.copy(controls=it.controls+
            CruiseControl(13,"BattleUI/13",emptyList(),100.0,100.0,"battle_ego_slot")+
            CruiseControl(22,"Enemy/22",emptyList(),500.0,150.0,"battle_defense_target"))}
        val b=f.raw.getJSONObject("battle")
        b.put("defenseTargets",JSONArray().put(JSONObject().put("action",40).put("control",22)))
        val ego=b.getJSONObject("ego")
        val slot=ego.getJSONArray("slots").getJSONObject(0).put("identity",10212)
            .put("selectedSkill",1021203).put("mode","Unknown")
        val forecast=JSONObject().put("known",true).put("available",true).put("stable",true)
            .put("resourceAvailable",true).put("confirmedSolo",true).put("friendlyFire",false).put("sanityAfter",-3)
            .put("forecastOk",true).put("predictedUnstable",false)
        val hand=handRow(0).put("selectedSkill",1021203)
        ego.put("chain",JSONArray().put(hand))
        val card=slot.getJSONArray("candidates").getJSONObject(0).put("id",20211).put("equippedKnown",true)
            .put("equipped",true).put("equippedSlot",13).put("equippedSkill",2021121).put("equippedMode","Unknown")
            .put("awakeId",2021111).put("erosionId",2021121).put("overclock",forecast)
        val intent=JSONObject().put("rule",0).put("mode","UnstableOverclock").put("action",30)
            .put("confirmedPreview","UnstableOverclock").put("confirmDelivered",true).put("target",40)
            .put("aimController",1).put("aimRound",2).put("phase","confirming").put("sentAt",3000L)
        intent.put("chain",JSONArray(ego.getJSONArray("chain").toString()))
        s.put("egoLedger",JSONObject().put("scope","0:0:1:1").put("round",2).put("uses",JSONObject()).put("done",JSONObject()))
            .put("egoIntent",intent)
        assertEquals("StableOverclock",LimbusEgoInput.resolveMode(card,HelmHollow.cast.json()))
        val wrong=JSONObject(s.toString())
        wrong.getJSONObject("egoIntent").remove("confirmedPreview")
        assertNull(CruiseBattle.next(wrong,f,4000))
        assertFalse(wrong.getJSONObject("egoIntent").has("targetSent"))
        val link=CruiseBattle.next(s,f,4000)
        assertEquals("battle_ego_slot",link?.purpose)
        assertEquals(13,link?.control?.id)
        val cmd=JSONObject().put("purpose","battle_ego_slot").put("control",13).put("battleController",1).put("battleRound",2)
        fun allowed()=LimbusEgoInput.allowed(s,f.raw,cmd)
        assertTrue(allowed())
        forecast.put("confirmedSolo",false);assertFalse(allowed());forecast.put("confirmedSolo",true)
        card.put("equippedSkill",2021111);assertFalse(allowed());card.put("equippedSkill",2021121)
        intent.put("aimController",2);assertFalse(allowed());intent.put("aimController",1)
        hand.put("selectedControl",42);assertFalse(allowed());hand.put("selectedControl",100)
        forecast.put("forecastOk",false);assertFalse(allowed());forecast.put("forecastOk",true)
        val target=JSONObject(cmd.toString()).put("purpose","battle_ego_target").put("control",22)
        assertFalse(LimbusEgoInput.allowed(s,f.raw,target))
        assertNull(CruiseBattle.next(s,f.copy(generation=5,elapsed=5000),5000))
        assertFalse(intent.has("targetSent"))
        // An ordinary selection never counted as E.G.O. Only the live linked
        // corrosion with the confirmed preview can release the Start button.
        assertFalse(s.getJSONObject("egoLedger").getJSONObject("done").has("0"))
        slot.put("selected",20211).put("selectedSkill",2021121)
        assertNull(CruiseBattle.next(s,f.copy(generation=6,elapsed=6000),6000))
        assertEquals("selected",s.getJSONObject("egoLedger").getJSONObject("done").getString("0"))
        assertEquals("start",CruiseBattle.next(s,f.copy(generation=7,elapsed=7000),7000)?.purpose)
    }

    @Test fun knightLoadsThenFiresBeforeStaggerWithoutChangingUserRules() {
        val original=MirrorGuide.Rabbit.battle().freeze()
        val lineup=JSONObject().put("stage",2068201).put("verified",1)
        val s=JSONObject().put("mirrorGuide","Rabbit").put("rabbitLineup",lineup)
            .put("battleOptions",original.json())
        val ego=JSONObject().put("theme",1119)
        val battle=JSONObject().put("ego",ego).put("active",true).put("turnKnown",true)
            .put("enemyCount",1).put("round",1)
        fun options()=CruiseEgo.activeOptions(s,battle)
        assertEquals(CruiseEgoMode.Awakening,options().egoRules.single().mode)
        battle.put("round",2)
        assertEquals(CruiseEgoMode.Awakening,options().egoRules.single().mode)
        battle.put("enemyCount",4)
        assertEquals(original,options())
        battle.put("enemyCount",1).put("round",3)
        assertEquals(original,options())
        battle.put("round",1)
        ego.put("theme",1109);assertEquals(original,options())
        ego.put("theme",1119);lineup.put("verified",2);assertEquals(original,options())
        lineup.put("verified",1);lineup.put("stage",2062733);assertEquals(original,options())
        lineup.put("stage",2068201);assertEquals(CruiseEgoMode.Awakening,options().egoRules.single().mode)
        val custom=original.copy(egoRules=listOf(original.egoRules.single().copy(maxUses=1)))
        s.put("battleOptions",custom.json());assertEquals(custom,options())
        assertFalse(s.has("rabbitLoadedShot"))
        s.put("battleOptions",original.json()).remove("mirrorGuide");assertEquals(original,options())
    }

    @Test fun loneKnightChoosesAwakeningThroughPreviewAndDispatchOnBothTurns() {
        val s=state().put("mirrorGuide","Rabbit")
            .put("rabbitLineup",JSONObject().put("stage",2068201).put("verified",1))
            .put("battleOptions",MirrorGuide.Rabbit.battle().freeze().json())
        fun knight(g:Long,round:Int,open:Boolean=false,selected:Int=0):CruiseFrame {
            val f=frame(g,open,selected,round,theme=1119)
            val ego=f.raw.getJSONObject("battle").put("enemyCount",1).getJSONObject("ego")
            val slot=ego.getJSONArray("slots").getJSONObject(0).put("identity",10212)
            fun both(c:JSONObject) {
                c.put("id",20211).put("overclock",JSONObject().put("known",true).put("stable",true)
                    .put("available",true).put("sanityAfter",0).put("friendlyFire",false))
            }
            both(slot.getJSONArray("candidates").getJSONObject(0))
            if(open)both(ego.getJSONArray("choices").getJSONObject(0).put("ego",20211))
            return f
        }
        for (round in 1..2) {
            val tick=1L+(round-1)*5L
            val open=knight(tick,round)
            assertEquals("battle_ego_open",CruiseBattle.next(s,open,tick*1000)?.purpose)
            assertEquals("Awakening",s.getJSONObject("egoIntent").getString("mode"))
            val preview=knight(tick+1,round,true)
            val tap=CruiseBattle.next(s,preview,(tick+1)*1000)
            assertEquals("battle_ego_select",tap?.purpose)
            assertEquals(0,tap?.holdMs)
            val request=JSONObject().put("purpose","battle_ego_select").put("control",11).put("holdMs",0)
                .put("battleController",1).put("battleRound",round)
            assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,request))
            assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,request.put("holdMs",700)))
            assertNull(CruiseBattle.next(s,knight(tick+2,round,selected=20211),(tick+2)*1000))
            assertEquals("start",CruiseBattle.next(s,knight(tick+3,round,selected=20211),(tick+3)*1000)?.purpose)
            CruiseEgo.transitioned(s)
            assertEquals(round,s.getJSONObject("egoLedger").getJSONObject("uses").getInt("0"))
        }
        assertEquals(MirrorGuide.Rabbit.battle().freeze(),CruiseEgo.activeOptions(s,
            knight(11,3).raw.getJSONObject("battle").put("enemyCount",4)))
    }

    @Test fun realNetworkOverlayFencesEgoSamplesAndRetainsTheOriginalIntent() {
        val intent=JSONObject().put("action",17).put("skill",20901).put("phase","chaining")
            .put("gapSample",1000).put("interruptedSample",1100)
        val s=JSONObject().put("egoIntent",intent)
        CruiseEgo.networkInterrupted(s)
        assertTrue(intent.getBoolean("verifiedInterruption"))
        assertFalse(intent.has("gapSample"));assertFalse(intent.has("interruptedSample"))
        assertEquals(17,intent.getInt("action"));assertEquals(20901,intent.getInt("skill"))
        assertEquals("chaining",intent.getString("phase"))
    }

    @Test fun delayedEgoReceiptCannotMutateTheNewPendingGesture() {
        val intent=JSONObject().put("phase","confirming").put("interruptedAt",1200L)
        val s=state().put("egoIntent",intent).put("pending",JSONObject().put("id","current")
            .put("purpose","battle_ego_confirm").put("control",11))
        val successful=JSONObject().put("attempted",true).put("delivered",true)
        val rejected=JSONObject().put("attempted",false).put("delivered",false)
        for(receipt in listOf(successful,rejected)) {
            assertFalse(CruiseEgo.receipt(s,receipt))
            assertFalse(CruiseEgo.receipt(s,receipt.put("id","beforeReconnect")))
            assertEquals("confirming",intent.getString("phase"))
            assertEquals(1200L,intent.getLong("interruptedAt"))
            assertFalse(intent.has("confirmDelivered"))
            assertFalse(intent.has("rejectedInputs"))
        }
        assertTrue(CruiseEgo.receipt(s,successful.put("id","current")))
        assertTrue(intent.getBoolean("confirmDelivered"))
    }

    @Test fun confirmationDeliveredDuringDisplaySwitchIsNotLostOrTransferredToAnotherProcess() {
        fun restore(pid:Int):Boolean {
            val s=state().put("egoIntent",JSONObject().put("phase","confirming")).put("pending",
                JSONObject().put("id","ok").put("purpose","battle_ego_confirm").put("pid",pid))
            val receipt=JSONObject().put("id","ok").put("delivered",true).put("attempted",true)
            assertTrue(CruiseResume.begin(s,frame(),receipt,2200,automatic=true))
            assertFalse(s.has("pending"))
            return s.optJSONObject("egoIntent")?.optBoolean("confirmDelivered")==true
        }
        assertTrue(restore(1));assertFalse(restore(2))
    }

    @Test fun overclockCanLinkAcrossTwoStaggeredAlliesButNeverAnUnknownHole() {
        // The phone showed a confirmed 2021121 in a different control from
        // the actually selected 1021203. Two visible rows had no usable skill.
        val policy=MirrorGuide.Rabbit.battle().freeze()
        val rule=policy.json().getJSONArray("egoRules").getJSONObject(0)
        fun row(action:Int,control:Int,skill:Int)=JSONObject().put("action",action).put("selectedControl",control)
            .put("choices",JSONArray().put(JSONObject().put("control",control).put("skill",skill)))
        fun idle(id:Int)=JSONObject().put("action",id).put("selectedControl",0).put("inactiveUnit",id+50).put("choices",JSONArray())
        val saved=JSONArray().put(row(1,38,1021203)).put(idle(2)).put(row(3,45,1030102)).put(idle(4))
        val live=JSONArray(saved.toString())
        live.getJSONObject(0).getJSONArray("choices").put(JSONObject().put("control",22).put("skill",2021121))
        val intent=JSONObject().put("rule",0).put("phase","chaining").put("action",1).put("mode","StableOverclock")
            .put("safeStablePreview",true).put("confirmedPreview","StableOverclock").put("chain",saved)
            .put("chainSent",22).put("confirmDelivered",true)
        val task=JSONObject().put("battleOptions",policy.json()).put("egoIntent",intent)
        val mode=JSONObject().put("availabilityKnown",true).put("available",true).put("friendlyFireKnown",true)
            .put("stable",true).put("sanityAfter",-35).put("friendlyFire",false).put("stableTeamKill",false).put("confirmedSolo",false)
        val card=JSONObject().put("id",20211).put("overclock",mode).put("equippedKnown",true).put("equipped",true)
            .put("equippedMode","Unknown").put("equippedSlot",22).put("equippedSkill",2021121)
            .put("awakeId",2021111).put("erosionId",2021121)
        val slot=JSONObject().put("action",1).put("identity",10212).put("selected",0).put("selectedSkill",1021203)
            .put("candidates",JSONArray().put(card))
        val ego=JSONObject().put("focused",false).put("encounterKnown",true).put("open",false)
            .put("slots",JSONArray().put(slot)).put("chain",live)
        val battle=JSONObject().put("active",true).put("turnKnown",true).put("round",2).put("controllerId",17)
            .put("ego",ego).put("selectedAll",true).put("endEnabled",true)
        val request=JSONObject().put("battleController",17).put("battleRound",2).put("control",22)
            .put("purpose","battle_ego_slot").put("holdMs",0)
        fun allowed()=com.lody.virtual.client.automation.LimbusEgoInput.allowed(task,JSONObject().put("battle",battle),request)
        fun original()=com.lody.virtual.client.automation.LimbusEgoInput.originalHand(intent,ego,rule)
        assertTrue(original());assertTrue(allowed())
        live.getJSONObject(1).remove("inactiveUnit")
        assertFalse(original());assertFalse(allowed())
        live.getJSONObject(1).put("inactiveUnit",54)
        assertFalse(allowed())
        live.getJSONObject(1).put("inactiveUnit",52).put("selectedControl",99)
        assertFalse(allowed())
        live.getJSONObject(1).put("selectedControl",0)
        slot.put("selected",20211).put("mode","StableOverclock").put("selectedSkill",2021121)
        live.getJSONObject(0).put("selectedControl",22);live.getJSONObject(2).put("selectedControl",0)
        request.put("control",45);intent.put("chainSent",45)
        assertTrue(allowed());assertFalse(original())
        live.getJSONObject(2).getJSONArray("choices").getJSONObject(0).put("skill",1030101)
        assertFalse(allowed())
    }

    @Test fun focusedSoloCorrosionLinksTwoLiveSlotsAndRetriesOnceWithoutCastingAgain()=focusedPair(false)
    @Test fun cancelledFocusDragRepairsOnlyTheDetachedPairWithoutAPhantomReceipt()=focusedPair(true)
    private fun focusedPair(cancelled:Boolean) {
        // Equipped with a generic form, resources already reserved. No enemy
        // action has been linked yet, despite a valid prediction and preview.
        val r=MirrorGuide.Rabbit.battle().egoRules.single()
        val s=state(r)
        val source=26943544
        val target=-6486940
        val controller=26943398
        val f=frame()
        val b=f.raw.getJSONObject("battle").put("controllerId",controller).put("selectedAll",false)
        val slot=b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0)
            .put("identity",10212).put("action",1).put("selectedSkill",0)
        val over=JSONObject().put("missingAction",true).put("confirmedSolo",true).put("availabilityKnown",true)
            .put("available",false).put("stable",false).put("forecastOk",true).put("predictedUnstable",true)
            .put("sanityAfter",-31).put("resourceAvailable",false)
        val card=slot.getJSONArray("candidates").getJSONObject(0).put("id",20211).put("equippedKnown",true)
            .put("equipped",true).put("equippedMode","Unknown").put("equippedSkill",2021121).put("equippedSlot",source)
            .put("awakeId",2021111).put("erosionId",2021121).put("overclock",over)
        val enemy=JSONObject().put("action",2).put("control",target)
        b.put("defenseTargets",JSONArray().put(enemy).apply {
            for(i in 3..7)put(JSONObject().put("action",i).put("control",target-i))
        })
        b.getJSONArray("defenseSlots").getJSONObject(0).put("action",1).put("targetAction",2)
        val intent=JSONObject().put("rule",0).put("phase","confirming").put("confirmDelivered",true)
            .put("confirmedPreview","UnstableOverclock").put("mode","UnstableOverclock")
            .put("action",1).put("target",2).put("aimRound",1).put("aimController",controller).put("sentAt",1000)
        s.put("egoIntent",intent).put("egoLedger",JSONObject().put("scope","0:0:1:"+controller)
            .put("round",1).put("uses",JSONObject()).put("done",JSONObject()))
        fun step(t:Long,x:Double=500.0):CruiseBattle.Action? {
            f.raw.put("capturedElapsed",t)
            val hand=CruiseControl(source,"Battle/Hand",emptyList(),420.0,680.0,"battle_ego_slot")
            val foe=CruiseControl(target,"Enemy/Slot",emptyList(),x,150.0,"battle_defense_target")
            return CruiseEgo.next(s,f.copy(elapsed=t,generation=t,controls=f.controls+hand+foe),t).action
        }
        assertEquals(source,step(1180)?.control?.id)
        assertEquals(target,intent.optInt("slotEnd"))
        val cmd=JSONObject().put("id","drag").put("purpose","battle_ego_slot").put("control",source)
            .put("slotEnd",target).put("battleController",controller).put("battleRound",1)
        fun allowed()=LimbusEgoInput.allowed(s,f.raw,cmd)
        assertTrue(allowed())
        fun changed(row:JSONObject,key:String,value:Any) {
            val old=row.get(key)
            row.put(key,value)
            assertFalse(key,allowed())
            row.put(key,old)
        }
        changed(over,"confirmedSolo",false);changed(over,"predictedUnstable",false)
        changed(b,"round",2);changed(b,"controllerId",777);changed(slot,"selectedSkill",2021111)
        changed(card,"equippedSkill",2021111);changed(enemy,"action",5)
        changed(cmd,"slotEnd",0);changed(enemy,"control",target+1)
        val delivered=JSONObject().put("id","drag").put("at",1350).put("attempted",true).put("delivered",true)
        s.put("pending",cmd)
        if(cancelled) {
            cmd.put("generation",1180L).put("createdAt",1180L).put("displayEpoch",2L)
            f.raw.put("displayEpoch",2L)
            CruiseEgo.receipt(s,JSONObject(delivered.toString()).put("delivered",false).put("reason","skill_slot_changed"))
            assertFalse(intent.has("linkedTap"));assertFalse(intent.has("targetSent"))
        }else CruiseEgo.receipt(s,delivered)
        assertNull(step(1520))
        assertNull(step(1910))
        assertNull(step(2020,575.0)) // changed position starts a new observation
        assertEquals(source,step(2140,575.0)?.control?.id)
        assertTrue(intent.optBoolean("aimRetried"))
        CruiseEgo.receipt(s,delivered.put("at",2280))
        assertNull(step(2960));assertNull(step(3110))
        assertFalse(s.getJSONObject("egoLedger").getJSONObject("done").has("0"))
        slot.put("selected",20211).put("selectedSkill",2021121).put("mode","Unknown")
        b.put("selectedAll",true)
        assertNull(step(3220))
        if(cancelled){
            // A capture with a display epoch is a modern capture. Neither a
            // physical UP nor selectedAll can substitute for the final chain.
            assertTrue(s.has("egoIntent"))
            b.put("slotCount",1).getJSONObject("ego").put("chain",JSONArray().put(
                JSONObject().put("action",1).put("unit",888).put("selectedControl",source)))
            assertNull(step(3370))
        }
        assertEquals("selected",s.getJSONObject("egoLedger").getJSONObject("done").getString("0"))
        assertFalse(s.has("egoIntent"))
    }

    private fun detachedSoloAfterSeparateTaps():Pair<JSONObject,CruiseFrame> {
        // A focused corrosion was equipped; both the card
        // and enemy tap were delivered, but the live action remained empty.
        val s=state(MirrorGuide.Rabbit.battle().egoRules.single())
        val f=frame()
        val b=f.raw.getJSONObject("battle").put("controllerId",7478188).put("selectedAll",false)
        val slot=b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0)
            .put("identity",10212).put("action",1).put("selected",0).put("selectedSkill",0)
        val over=JSONObject().put("missingAction",true).put("confirmedSolo",true).put("availabilityKnown",true)
            .put("available",false).put("stable",false).put("forecastOk",true).put("predictedUnstable",true)
            .put("sanityAfter",7).put("resourceAvailable",false)
        slot.getJSONArray("candidates").getJSONObject(0).put("id",20211).put("equippedKnown",true)
            .put("equipped",true).put("equippedMode","Unknown").put("equippedSkill",2021121).put("equippedSlot",7478334)
            .put("awakeId",2021111).put("erosionId",2021121).put("overclock",over)
        b.put("defenseTargets",JSONArray().put(JSONObject().put("action",6).put("control",-2125736)))
        val intent=JSONObject().put("rule",0).put("phase","chaining").put("confirmDelivered",true)
            .put("confirmedPreview","UnstableOverclock").put("mode","UnstableOverclock")
            .put("action",1).put("target",6).put("aimRound",1).put("aimController",7478188)
            .put("chainSent",7478334).put("linkAction",1).put("linkSkill",2021121)
            .put("linkedTap",7478334).put("linkedAt",1200).put("targetSent",true)
            .put("aimAction",6).put("aimControl",-2125736).put("sentAt",1450)
        s.put("egoIntent",intent).put("egoLedger",JSONObject().put("scope","0:0:1:7478188")
            .put("round",1).put("uses",JSONObject()).put("done",JSONObject()))
        val target=JSONObject().put("id","focus").put("purpose","battle_ego_target").put("control",-2125736)
        s.put("pending",target)
        CruiseEgo.receipt(s,JSONObject().put("id","focus").put("at",1500).put("attempted",true).put("delivered",true))
        s.remove("pending")
        return s to f.copy(controls=f.controls+
            CruiseControl(7478334,"Battle/Hand",emptyList(),420.0,680.0,"battle_ego_slot")+
            CruiseControl(-2125736,"Enemy/Slot",emptyList(),500.0,150.0,"battle_defense_target"))
    }
    @Test fun detachedSoloAfterSeparateTapsRecoversWithOneProvenPairNotAnotherEnemyTap() {
        for(outcome in listOf("linked","unlinked","cancelled")) {
            val (s,f)=detachedSoloAfterSeparateTaps()
            val intent=s.getJSONObject("egoIntent")
            fun step(t:Long,captured:Long=t,dx:Double=0.0):CruiseBattle.Action? {
                f.raw.put("capturedElapsed",captured)
                return CruiseEgo.next(s,f.copy(elapsed=t,generation=t,controls=f.controls.map{
                    if(it.id==7478334)it.copy(x=it.x+dx) else it
                }),t).action
            }
            assertNull(step(2100))
            assertFalse(intent.has("slotEnd"))
            assertNull(step(2200,2100)) // the same capture is not a second observation
            assertNull(step(2300,dx=30.0)) // either end moving resets the pair sample
            val retry=step(2450,dx=30.0)
            assertEquals("battle_ego_slot",retry?.purpose)
            assertEquals(7478334,retry?.control?.id)
            assertEquals(-2125736,intent.optInt("slotEnd"))
            assertTrue(intent.optBoolean("aimRetried"))
            assertTrue(intent.optBoolean("pairedAfterTap"))
            val cmd=JSONObject().put("id","pair").put("purpose","battle_ego_slot").put("control",7478334)
                .put("slotEnd",-2125736).put("battleController",7478188).put("battleRound",1)
            assertTrue(LimbusEgoInput.allowed(s,f.raw,cmd))
            s.put("pending",cmd)
            val receipt=JSONObject().put("id","pair").put("at",2600).put("attempted",true)
                .put("delivered",outcome!="cancelled").put("reason",if(outcome=="cancelled")"touch_cancelled" else "delivered")
            CruiseEgo.receipt(s,receipt);s.remove("pending")
            assertNull(step(3100));assertNull(step(3400))
            assertFalse(s.getJSONObject("egoLedger").getJSONObject("done").has("0"))
            if(outcome=="linked") {
                val b=f.raw.getJSONObject("battle").put("selectedAll",true)
                b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0)
                    .put("selected",20211).put("selectedSkill",2021121).put("mode","Unknown")
                assertNull(step(3500))
                assertFalse(s.has("egoIntent"))
                assertEquals("selected",s.getJSONObject("egoLedger").getJSONObject("done").getString("0"))
            }else {
                assertNull(step(11000))
                assertEquals("paused",s.getString("status"))
                assertEquals("slotLinkUnconfirmed",s.getJSONObject("egoTimeout").getString("reason"))
            }
        }
    }
    @Test fun pairRecoveryNeedsTheSameLiveActionBothControlsAndAMatchedTargetReceipt() {
        for(k in listOf("controller","round","identity","skill","mode","target","sourceDuplicate","targetDuplicate",
                "truncated","touch","transition","noReceipt","futureCapture","ordinarySelected","notSolo")) {
            val (s,base)=detachedSoloAfterSeparateTaps()
            val intent=s.getJSONObject("egoIntent")
            val b=base.raw.getJSONObject("battle")
            val slot=b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0)
            val card=slot.getJSONArray("candidates").getJSONObject(0)
            var f=base
            when(k) {
                "controller"->b.put("controllerId",7478189)
                "round"->b.put("round",2)
                "identity"->slot.put("identity",10213)
                "skill"->card.put("equippedSkill",2021111)
                "mode"->intent.put("confirmedPreview","Awakening")
                "target"->b.getJSONArray("defenseTargets").getJSONObject(0).put("control",-2125735)
                "sourceDuplicate"->f=base.copy(controls=base.controls+base.controls.single{it.id==7478334})
                "targetDuplicate"->f=base.copy(controls=base.controls+base.controls.single{it.id== -2125736})
                "truncated"->f.raw.put("truncated",true)
                "touch"->f.raw.put("touchActive",true)
                "transition"->f.raw.put("displayTransition",true)
                "noReceipt"->intent.remove("targetAt")
                "ordinarySelected"->slot.put("selectedSkill",1021201)
                "notSolo"->card.getJSONObject("overclock").put("confirmedSolo",false)
            }
            for(t in listOf(2100L,2300L)) {
                f.raw.put("capturedElapsed",if(k=="futureCapture")t+1 else t)
                val result=CruiseEgo.next(s,f.copy(elapsed=t,generation=t),t)
                assertNull(k,result.action)
                assertFalse(k,intent.has("slotEnd"))
                assertFalse(k,intent.optBoolean("pairedAfterTap"))
            }
        }
    }

    @Test fun bothEndsNeedFreshUniqueHitsAndAFullFrameAtDestination() {
        fun button(id:Int,role:String,x:Double)=JSONObject().put("id",id).put("role",role).put("enabled",true)
            .put("located",true).put("centered",true).put("hittable",true).put("x",x).put("y",150)
        val source=button(81,"battle_ego_slot",90.0)
        val end=button(-9,"battle_defense_target",770.0)
        val controls=JSONArray().put(source).put(end)
        val raw=JSONObject().put("controls",controls).put("width",1000).put("height",500)
            .put("hitTestTarget",81).put("hitTestEnd",-9)
        val req=JSONObject().put("control",81).put("slotEnd",-9).put("purpose","battle_ego_slot")
        fun endpoint()=LimbusEgoInput.linkEndpoint(raw,req)
        assertSame(end,endpoint())
        raw.put("hitTestEnd",0);assertNull(endpoint());raw.put("hitTestEnd",-9)
        end.put("hittable",false);assertNull(endpoint());end.put("hittable",true)
        end.put("x",1100);assertNull(endpoint());end.put("x",700)
        raw.put("touchActive",true);assertNull(endpoint());raw.put("touchActive",false)
        assertSame(end,endpoint())
        controls.put(end);assertNull(endpoint())
        val frames=com.lody.virtual.client.automation.LimbusGestureFrames(0,1,true)
        assertEquals(0,frames.nextSlotLink(20,2))
        for(i in 3L..5L)assertEquals(1,frames.nextSlotLink(i*20,i))
        assertEquals(1f,frames.fraction(),0f)
        assertEquals(0,frames.nextSlotLink(130,5))
        assertEquals(2,frames.nextSlotLink(145,6))
        assertEquals(3,com.lody.virtual.client.automation.LimbusGestureFrames(0,1,true).nextSlotLink(1800,1))
    }

    @Test fun focusedShotRequiresTwoNewUnlinkedSamplesAndRetriesOnlyTheEnemyOnce() {
        // 2068201: the loaded awakening is 2021112, not the base skill 2021111.
        for ((controller,target) in listOf(6703074 to -1439064,6997720 to -1588960)) {
            val r=CruiseEgoRule(10212,20211,toTurn=3,ignoreSanityThreshold=true)
            val s=state(r)
            val f=frame(round=2,theme=1119)
            val b=f.raw.getJSONObject("battle").put("controllerId",controller)
            val ego=b.getJSONObject("ego")
            val slot=ego.getJSONArray("slots").getJSONObject(0).put("action",1).put("identity",10212).put("selectedSkill",0)
            val card=slot.getJSONArray("candidates").getJSONObject(0).put("id",20211)
            val button=CruiseControl(target,"Enemy/Slot",emptyList(),500.0,150.0,"battle_defense_target")
            val enemy=JSONObject().put("action",8).put("control",target)
            b.put("defenseTargets",JSONArray().put(enemy))
            b.getJSONArray("defenseSlots").getJSONObject(0).put("action",1).put("targetAction",8)
            assertEquals("battle_ego_open",CruiseBattle.next(s,f,1000)?.purpose)
            val intent=s.getJSONObject("egoIntent").put("phase","chaining").put("chainSent",6703220)
                .put("linkAction",1).put("linkSkill",2021112).put("linkedTap",6703220).put("linkedAt",1200)
                .put("confirmDelivered",true).put("confirmedPreview","Awakening").put("aimController",controller).put("aimRound",2)
            val over=JSONObject().put("missingAction",true)
            card.put("equipped",true).put("equippedKnown",true).put("equippedSlot",6703220).put("overclock",over)
                .put("equippedMode","Awakening").put("equippedSkill",2021112).put("erosionId",2021121).put("awakeId",2021111)
            b.put("selectedAll",false)
            fun step(t:Long,at:Long=t):String? {
                f.raw.put("capturedElapsed",at)
                return CruiseEgo.next(s,f.copy(elapsed=t,controls=f.controls+button),t).action?.purpose
            }
            assertNull(step(1270))
            assertEquals("battle_ego_target",step(1530))
            val cmd=JSONObject().put("id","focus").put("purpose","battle_ego_target").put("control",target)
                .put("battleController",controller).put("battleRound",2)
            val result=JSONObject().put("id","wrong").put("delivered",true).put("attempted",true).put("at",1640)
            s.put("pending",cmd)
            CruiseEgo.receipt(s,result)
            assertFalse(intent.has("targetAt"))
            CruiseEgo.receipt(s,result.put("id","focus"))
            s.remove("pending")
            assertNull(step(2000,1630))
            assertNull(step(2150))
            assertNull(step(2400,2150))
            assertEquals("battle_ego_target",step(2600))
            fun allowed()=LimbusEgoInput.allowed(s,f.raw,cmd)
            assertTrue(allowed())
            fun reject(o:JSONObject,key:String,value:Any) {
                val old=o.opt(key);o.put(key,value);assertFalse(key,allowed())
                if(old==null)o.remove(key) else o.put(key,old)
            }
            reject(slot,"selected",20211);reject(slot,"selectedSkill",2021112);reject(slot,"identity",10213)
            reject(b,"selectedAll",true);reject(over,"missingAction",false);reject(card,"equippedSkill",2021111)
            reject(card,"equippedMode","Unknown");reject(intent,"confirmedPreview","StableOverclock")
            reject(enemy,"action",9);reject(enemy,"control",-2);reject(intent,"aimAction",7)
            reject(f.raw,"touchActive",true);reject(f.raw,"displayTransition",true)
            reject(intent,"aimController",1);reject(intent,"aimRound",1)
            assertNull(step(3300));assertNull(step(4000))
        }
    }

    @Test fun detachedActionCanOnlyFinishItsOwnConfirmedStableEnemyLink() {
        val s=state().put("battleOptions",MirrorGuide.Rabbit.battle().freeze().json())
        val f=frame()
        val b=f.raw.getJSONObject("battle")
        val ego=b.getJSONObject("ego")
        val slot=ego.getJSONArray("slots").getJSONObject(0).put("identity",10212).put("selectedSkill",0)
        val mode=JSONObject().put("known",true).put("available",true).put("stable",true)
            .put("friendlyFire",false).put("sanityAfter",0)
        val card=slot.getJSONArray("candidates").getJSONObject(0).put("id",20211).put("overclock",mode)
        val button=CruiseControl(-1316716,"Enemy/Slot",emptyList(),500.0,150.0,"battle_defense_target")
        val targets=JSONArray().put(JSONObject().put("action",40).put("control",button.id))
        b.put("defenseTargets",targets)
        assertEquals("battle_ego_open",CruiseBattle.next(s,f,1000)?.purpose)
        val intent=s.getJSONObject("egoIntent").put("phase","chaining").put("chainSent",6204626)
            .put("linkAction",30).put("linkSkill",2021121).put("linkedTap",6204626).put("linkedAt",1210)
            .put("safeStablePreview",true).put("confirmDelivered",true).put("confirmedPreview","StableOverclock")
            .put("aimController",1).put("aimRound",1)
        card.put("equipped",true).put("equippedKnown",true).put("equippedSlot",6204626)
            .put("equippedMode","Unknown").put("equippedSkill",2021121).put("erosionId",2021121).put("awakeId",2021111)
        b.put("selectedAll",false)
        mode.remove("friendlyFire")
        mode.put("known",false).put("friendlyFireKnown",false).put("availabilityKnown",true).put("forecastOk",true)
            .put("predictedUnstable",false).put("unstableAvailable",false).put("sanityAfter",-4)
        val cmd=JSONObject().put("purpose","battle_ego_target").put("control",button.id)
            .put("battleController",1).put("battleRound",1)
        fun allowed()=LimbusEgoInput.allowed(s,f.raw,cmd)
        fun step(t:Long)=CruiseEgo.next(s,f.copy(elapsed=t,controls=f.controls+button),t).action
        assertFalse(allowed())
        assertNull(step(1800)) // a failed CanTeamKill call is not an empty action
        assertFalse(intent.has("targetSent"))
        mode.put("missingAction",true)
        assertTrue(allowed())
        fun negative(o:JSONObject,k:String,v:Any){
            val old=o.opt(k);o.put(k,v);assertFalse(k,allowed());if(old==null)o.remove(k) else o.put(k,old)
        }
        negative(intent,"linkedAt",0);negative(intent,"linkAction",4);negative(intent,"linkSkill",2021111)
        negative(intent,"confirmDelivered",false);negative(intent,"safeStablePreview",false)
        negative(intent,"aimRound",2);negative(intent,"aimController",2);negative(intent,"linkedTap",99)
        negative(card,"equippedMode","UnstableOverclock");negative(card,"equippedSkill",2021111)
        negative(slot,"selectedSkill",999);negative(slot,"identity",10213);negative(ego,"open",true)
        negative(mode,"predictedUnstable",true);negative(mode,"stable",false);negative(mode,"forecastOk",false)
        negative(mode,"stableTeamKill",true);negative(mode,"friendlyFire",true);negative(b,"selectedAll",true)
        negative(cmd,"purpose","battle_ego_slot");negative(cmd,"control",888)
        targets.put(JSONObject().put("action",41).put("control",button.id));assertFalse(allowed());targets.remove(1)
        intent.put("sentAt",1800)
        assertEquals("battle_ego_target",step(1850)?.purpose)
        assertNull(step(1920))
    }

    @Test fun reservedStableTargetNeedsLiveSkillAndDeliveredLinkEvenWithAssistant() {
        val policy=MirrorGuide.Rabbit.battle().freeze()
        val intent=JSONObject().put("rule",0).put("phase","chaining").put("action",1).put("mode","StableOverclock")
            .put("target",8).put("safeStablePreview",true).put("confirmedPreview","StableOverclock")
            .put("chainSent",12953080).put("linkedTap",12953080).put("confirmDelivered",true)
        val task=JSONObject().put("battleOptions",policy.json()).put("egoIntent",intent)
        val mode=JSONObject().put("availabilityKnown",true).put("available",false).put("friendlyFireKnown",true)
            .put("friendlyFire",true).put("stableTeamKill",false).put("confirmedSolo",false)
        val card=JSONObject().put("id",20211).put("overclock",mode).put("equippedKnown",true).put("equipped",true)
            .put("equippedMode","Unknown").put("equippedSlot",12953080).put("equippedSkill",2021121)
            .put("awakeId",2021111).put("erosionId",2021121)
        val slot=JSONObject().put("identity",10212).put("action",1).put("selected",0).put("candidates",JSONArray().put(card))
        val ego=JSONObject().put("focused",true).put("open",false).put("slots",JSONArray().put(slot))
        val battle=JSONObject().put("active",true).put("turnKnown",true).put("round",2).put("controllerId",17)
            .put("ego",ego).put("defenseTargets",JSONArray().put(JSONObject().put("action",8).put("control",-3211284)))
        val request=JSONObject().put("battleController",17).put("battleRound",2).put("control",-3211284)
            .put("purpose","battle_ego_target").put("holdMs",0)
        fun allowed()=com.lody.virtual.client.automation.LimbusEgoInput.allowed(task,JSONObject().put("battle",battle),request)
        assertTrue(allowed())
        fun negative(row:JSONObject,key:String,value:Any) {
            val old=row.get(key);row.put(key,value);assertFalse(key,allowed());row.put(key,old)
        }
        // The new price may be unknown immediately after the stock was reserved.
        // It cannot authorize an initial equip; the confirmed slot is already paid for.
        mode.put("availabilityKnown",false)
        assertEquals("Unknown",com.lody.virtual.client.automation.LimbusEgoInput.resolveMode(card,policy.egoRules.single().json()))
        assertTrue(allowed())
        request.put("purpose","battle_ego_slot").put("control",12953080)
        assertFalse(allowed()) // slot already tapped
        intent.remove("linkedTap")
        assertTrue(allowed())
        negative(intent,"chainSent",12953081);negative(request,"control",12953081)
        negative(mode,"friendlyFireKnown",false);negative(mode,"stableTeamKill",true)
        negative(card,"equippedMode","UnstableOverclock");negative(intent,"confirmDelivered",false)
        request.put("purpose","battle_ego_target").put("control",-3211284)
        assertFalse(allowed())
        intent.put("linkedTap",12953080)
        assertTrue(allowed())
        val liveRule=task.getJSONObject("battleOptions").getJSONArray("egoRules").getJSONObject(0)
        liveRule.put("ignoreSanityThreshold",false).put("minSanityAfter",0)
        assertFalse(allowed())
        mode.put("sanityKnown",true).put("sanityAfter",-1);assertFalse(allowed())
        mode.put("sanityAfter",0);assertTrue(allowed())
        liveRule.put("ignoreSanityThreshold",true)
        mode.put("availabilityKnown",true)
        negative(intent,"linkedTap",0);negative(intent,"safeStablePreview",false)
        negative(intent,"confirmedPreview","UnstableOverclock");negative(intent,"confirmDelivered",false)
        negative(intent,"mode","UnstableOverclock");negative(intent,"target",4)
        negative(card,"equippedSkill",2021111);negative(card,"equippedMode","UnstableOverclock")
        negative(mode,"friendlyFireKnown",false);negative(mode,"stableTeamKill",true)
        negative(mode,"available",true);negative(ego,"open",true);negative(slot,"identity",10101)
        negative(request,"battleRound",3);negative(request,"control",99)
        mode.remove("stableTeamKill");assertFalse(allowed())
    }

    @Test fun manualSoloOverclockUsesBaseEligibilityAndLiveGamePredictionTogether() {
        val opt=MirrorGuide.Rabbit.battle().egoRules.single()
        for(mask in 0 until 128){
            fun on(bit:Int)=mask and (1 shl bit)!=0
            val over=JSONObject().put("availabilityKnown",true).put("available",false).put("stable",false)
                .put("predictedUnstable",on(0)).put("confirmedSolo",on(1)).put("resourceAvailable",false)
                .put("canEquip",false).put("unstableAvailable",false)
            val awake=JSONObject().put("availabilityKnown",on(2)).put("available",on(3))
                .put("canEquip",on(4)).put("resourceAvailable",on(5))
            val candidate=JSONObject().put("overclock",over).put("awakening",awake)
            val rule=opt.copy(soloUnstable=on(6)).json()
            fun mode()=com.lody.virtual.client.automation.LimbusEgoInput.resolveMode(candidate,rule)
            assertEquals("mask=$mask",mask==127,mode()=="UnstableOverclock")
            over.remove("predictedUnstable")
            assertNotEquals("UnstableOverclock",mode())
        }
    }
    @Test fun rosePartPreferenceUsesBothLiveBindingsAndNeverAppliesToCustomOrUnidentifiedEncounters() {
        fun sample(part:Int=102602,stage:Int=2067035,custom:Boolean=false,changed:Boolean=false,speed:Boolean=true,
                   otherClaimed:Boolean=false):Int? {
            val defaults=MirrorGuide.Rabbit.battle().freeze()
            val setting=if(custom)defaults.copy(egoRules=listOf(defaults.egoRules.single().copy(maxUses=1)))
                else defaults.copy(accelerateEgo=speed)
            val s=state().put("mirrorGuide","Rabbit").put("battleOptions",setting.json())
                .put("rabbitLineup",JSONObject().put("stage",stage).put("verified",1))
            val f=frame(theme=1109)
            val b=f.raw.getJSONObject("battle").put("enemyCount",1)
            val slot=b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0).put("identity",10212)
            val card=slot.getJSONArray("candidates").getJSONObject(0).put("id",20211)
                .put("overclock",JSONObject().put("known",true).put("available",true).put("stable",true)
                    .put("friendlyFire",false).put("sanityAfter",0))
            val head=JSONObject().put("action",41).put("control",23).put("enemyUnit",part)
            val sign=JSONObject().put("action",40).put("control",22).put("enemyUnit",102601)
            b.put("defenseTargets",JSONArray().put(sign).put(head))
            assertEquals("battle_ego_open",CruiseBattle.next(s,f,1000)?.purpose)
            val intent=s.getJSONObject("egoIntent").put("phase","chaining").put("chainSent",12)
                .put("linkedTap",12).put("confirmDelivered",true)
            card.put("equippedKnown",true).put("equipped",true).put("equippedMode","StableOverclock").put("equippedSlot",12)
            b.put("selectedAll",false)
            if(otherClaimed)b.getJSONArray("defenseSlots").put(JSONObject().put("action",31).put("targetAction",41))
            val controls=(22..23).map{CruiseControl(it,"Enemy/$it",emptyList(),500.0,150.0,"battle_defense_target")}
            val touch=CruiseBattle.next(s,f.copy(elapsed=2000,controls=f.controls+controls),2000)
            assertEquals("battle_ego_target",touch?.purpose)
            val cmd=JSONObject().put("control",touch!!.control.id).put("purpose",touch.purpose)
                .put("battleController",1).put("battleRound",1).put("holdMs",0)
            assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,f.raw,cmd))
            if(changed) {
                assertTrue(intent.getBoolean("aimFlesh"))
                head.put("enemyUnit",102601)
                assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,f.raw,cmd))
            }
            return touch.control.id
        }
        assertEquals(23,sample(changed=true))
        assertEquals(22,sample(1026))
        assertEquals(22,sample(stage=2068201))
        assertEquals(22,sample(custom=true))
        assertEquals(23,sample(speed=false))
        assertEquals(22,sample(otherClaimed=true))
    }

    @Test fun unchangedGeometryWithFreshCaptureCanConfirmFocusedTarget() {
        val s=state();CruiseBattle.next(s,frame(),1000)
        s.getJSONObject("egoIntent").put("phase","chaining").put("chainSent",12)
        val f=frame().copy(elapsed=2000,controls=frame().controls+CruiseControl(22,"Enemy/Slot",emptyList(),500.0,150.0,"battle_defense_target"))
        val b=f.raw.getJSONObject("battle");b.put("selectedAll",false)
        b.put("defenseTargets",JSONArray().put(JSONObject().put("action",40).put("control",22)))
        b.getJSONObject("ego").getJSONArray("slots").getJSONObject(0).getJSONArray("candidates").getJSONObject(0)
            .put("equippedKnown",true).put("equipped",true).put("equippedMode","Awakening").put("equippedSlot",12)
        assertEquals("battle_ego_target",CruiseBattle.next(s,f,2000)?.purpose)
    }
    @Test fun closedEgoPopupRetriesOnlyTwiceAndRequiresFreshObservation() {
        val s=state();CruiseBattle.next(s,frame(),1000)
        assertNull(CruiseBattle.next(s,frame(),2500))
        assertEquals("battle_ego_open",CruiseBattle.next(s,frame().copy(elapsed=2500),2500)?.purpose)
        assertEquals("battle_ego_open",CruiseBattle.next(s,frame().copy(elapsed=4000),4000)?.purpose)
        assertNull(CruiseBattle.next(s,frame().copy(elapsed=5500),5500))
        assertNull(CruiseBattle.next(s,frame().copy(elapsed=12501),12501))
        assertEquals("paused",s.optString("status"))
        assertEquals(2,s.getJSONObject("egoIntent").optInt("openRetries"))
    }
    @Test fun repeatedlyRejectedChainInputDoesNotRetryForever() {
        val s=state();CruiseBattle.next(s,frame(),1000)
        s.getJSONObject("egoIntent").put("phase","chaining")
        s.put("pending",JSONObject().put("purpose","battle_ego_slot"))
        repeat(6){CruiseEgo.receipt(s,JSONObject().put("attempted",false).put("delivered",false).put("reason","occluded"))}
        assertNull(CruiseBattle.next(s,frame(2),2000))
        assertEquals("paused",s.optString("status"))
        assertTrue(s.optString("label").contains("受阻"))
        s.put("status","running")
        CruiseEgo.resumed(s,3000,2)
        CruiseBattle.next(s,frame(3),3200)
        assertEquals("running",s.optString("status"))
        assertEquals(0,s.getJSONObject("egoIntent").optInt("rejectedInputs"))
    }
    @Test fun ordinaryBattleRejoinsSavedSkillsAfterEquippingEgoWithoutRerunningAutoSelect() {
        val s=state();val initial=frame()
        fun chain(control:Int,selected:Int=control,skill:Int=1010101,action:Int=30)=JSONObject().put("action",action)
            .put("selectedControl",selected).put("choices",JSONArray().put(JSONObject().put("control",control).put("skill",skill)))
        initial.raw.getJSONObject("battle").getJSONObject("ego").put("focused",false)
            .put("chain",JSONArray().put(chain(12)).put(chain(20,skill=1020101,action=31).apply {
                getJSONArray("choices").put(JSONObject().put("control",21).put("skill",1020102).put("ordinaryAttack",true))
            }))
        assertEquals("battle_ego_open",CruiseBattle.next(s,initial,1000)?.purpose)
        CruiseBattle.next(s,frame(2,true),2000)
        s.getJSONObject("egoIntent").put("phase","confirming")
        val live=frame(3).copy(controls=frame().controls+listOf(13,20).map{CruiseControl(it,"BattleUI/$it",emptyList(),100.0,100.0,"battle_ego_slot")})
        val battle=live.raw.getJSONObject("battle");val ego=battle.getJSONObject("ego")
        battle.put("selectedAll",true)
        ego.put("focused",false).put("chain",JSONArray().put(chain(13,12,2010711)).put(chain(20,skill=1020101,action=31)))
        val slot=ego.getJSONArray("slots").getJSONObject(0)
        slot.getJSONArray("candidates").getJSONObject(0).put("equippedKnown",true).put("equipped",true)
            .put("equippedMode","Awakening").put("equippedSlot",13).put("equippedSkill",2010711)
        assertEquals(13,CruiseBattle.next(s,live,2500)?.control?.id)
        assertNull(CruiseBattle.next(s,live.copy(generation=4),2800)) // Delivered input is not replayed.
        slot.put("selected",20107);battle.put("selectedAll",false)
        ego.getJSONArray("chain").getJSONObject(0).put("selectedControl",13)
        ego.getJSONArray("chain").getJSONObject(1).put("selectedControl",0)
        assertEquals(20,CruiseBattle.next(s,live.copy(generation=5),3000)?.control?.id)
        val request=JSONObject().put("purpose","battle_ego_slot").put("control",20).put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,live.raw,request))
        val blocked=JSONObject(s.toString())
        val next=live.copy(controls=live.controls+CruiseControl(21,"BattleUI/21",emptyList(),90.0,100.0,"battle_ego_slot"))
        val alternate=JSONObject().put("control",21).put("skill",1020102).put("ordinaryAttack",true)
        ego.getJSONArray("chain").getJSONObject(1).getJSONArray("choices").put(alternate)
        for(i in 1..2) {
            blocked.put("pending",request)
            assertTrue(CruiseEgo.receipt(blocked,JSONObject().put("reason","occluded").put("attempted",false).put("delivered",false)))
            blocked.remove("pending")
            val result=CruiseBattle.next(blocked,next.copy(generation=5L+i,elapsed=3000L+i*500),3000L+i*500)
            assertEquals(if(i==1)20 else 21,result?.control?.id)
        }
        val interrupted=JSONObject(s.toString())
        interrupted.put("pending",JSONObject(request.toString()).put("id","interrupted"))
        assertTrue(CruiseEgo.receipt(interrupted,JSONObject().put("id","interrupted").put("at",3100)
            .put("reason","touch_cancelled").put("attempted",true).put("delivered",false)))
        interrupted.remove("pending")
        val recovering=interrupted.getJSONObject("egoIntent")
        assertTrue(recovering.getBoolean("verifiedInterruption"))
        recovering.put("blockedLink",20).put("blockedCount",2)
        val recovered=CruiseBattle.next(interrupted,next.copy(generation=6,elapsed=3500),3500)
        assertTrue(recovered==null||recovered.control.id==20)
        assertFalse(recovering.getJSONArray("chain").getJSONObject(1).has("replacement"))
        val replacement=JSONObject(request.toString()).put("control",21)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(blocked,live.raw,replacement))
        alternate.put("ordinaryAttack",false)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(blocked,live.raw,replacement))
        ego.getJSONArray("chain").getJSONObject(1).getJSONArray("choices").getJSONObject(0).put("skill",1020102)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,live.raw,request)) // Same pooled view, different skill.
        ego.getJSONArray("chain").getJSONObject(1).getJSONArray("choices").getJSONObject(0).put("skill",1020101)
        ego.getJSONArray("chain").getJSONObject(1).put("selectedControl",20);battle.put("selectedAll",true)
        assertNull(CruiseBattle.next(s,live.copy(generation=6),3500))
        assertEquals("start",CruiseBattle.next(s,live.copy(generation=7),4000)?.purpose)
    }
    @Test fun confirmedEquipCanRepairAnIgnoredLinkOnlyOnFreshFullDelivery() {
        val s=state()
        val f=frame().copy(controls=frame().controls+CruiseControl(13,"BattleUI/13",emptyList(),100.0,100.0,"battle_ego_slot"))
        val b=f.raw.getJSONObject("battle")
        val e=b.getJSONObject("ego").put("focused",false)
        val choices=JSONArray().put(JSONObject().put("control",12).put("skill",1010101))
        val row=JSONObject().put("action",30).put("selectedControl",12).put("choices",choices)
        e.put("chain",JSONArray().put(row))
        assertEquals("battle_ego_open",CruiseBattle.next(s,f,1000)?.purpose)
        choices.put(JSONObject().put("control",13).put("skill",2010711))
        val slot=e.getJSONArray("slots").getJSONObject(0).put("selectedSkill",1010101)
        slot.getJSONArray("candidates").getJSONObject(0).put("equippedKnown",true)
            .put("equipped",true).put("equippedMode","Awakening").put("equippedSlot",13).put("equippedSkill",2010711)
        s.getJSONObject("egoIntent").put("phase","confirming").put("confirmDelivered",true)
        fun tick(ms:Long)=CruiseBattle.next(s,f.copy(generation=2,elapsed=ms),ms)?.purpose
        fun receipt(at:Long,ok:Boolean=true) {
            s.put("pending",JSONObject().put("purpose","battle_ego_slot").put("control",13))
            CruiseEgo.receipt(s,JSONObject().put("attempted",true).put("delivered",ok).put("at",at))
            s.remove("pending")
        }
        b.put("selectedAll",false)
        assertEquals("battle_ego_slot",tick(2000))
        val uncertain=JSONObject(s.toString())
        receipt(2050)
        assertNull(tick(2350))
        assertNull(CruiseBattle.next(s,f.copy(generation=3,elapsed=2050),3000))
        assertEquals("battle_ego_slot",tick(3100))
        receipt(3200)
        b.put("selectedAll",true)
        assertEquals("battle_ego_slot",tick(4100))
        receipt(4150)
        slot.put("selectedSkill",1010102)
        assertNull(tick(5100))
        assertTrue(s.has("egoIntent"))
        slot.put("selectedSkill",1010101)
        assertNull(tick(5250))
        assertFalse(s.has("egoIntent"))
        assertEquals("start",tick(5450))
        CruiseEgo.transitioned(s)
        assertEquals(0,s.getJSONObject("egoLedger").getJSONObject("uses").optInt("0"))
        assertNull(CruiseBattle.next(uncertain,f.copy(generation=4,elapsed=5700),5700))
        assertTrue(uncertain.has("egoIntent"))
    }

    @Test fun newRoundDropsStaleHandWithoutCreditingEgo() {
        val s=state()
        CruiseBattle.next(s,frame(),1000)
        val f=frame(2,round=2)
        f.raw.getJSONObject("battle").put("selectedAll",false)
        assertNull(CruiseBattle.next(s,f,2000))
        assertFalse(s.has("egoIntent"))
        assertEquals("select",CruiseBattle.next(s,f.copy(generation=3),2200)?.purpose)
    }

    @Test fun endVoiceOnlyTapsOnceDuringTheGameTouchWindow() {
        val s=state()
        val c=CruiseControl(80,"BattleUI/Announcer",emptyList(),12.0,20.0,"battle_outro")
        val f=frame().copy(controls=listOf(c))
        val b=f.raw.getJSONObject("battle").put("active",false).put("outro",80)
        assertNull(CruiseBattle.next(s,f,1000))
        s.put("seenBattle",true)
        assertNull(CruiseBattle.outro(f.copy(controls=listOf(c,c.copy(id=21,path="x/Popup(Clone)",role="")))))
        b.put("outro",81);assertNull(CruiseBattle.outro(f))
        b.put("outro",80)
        assertNull(CruiseBattle.outro(f))
        b.put("outroTouch",true)
        b.put("egoAnimation",6);assertNull(CruiseBattle.outro(f))
        b.remove("egoAnimation")
        assertNull(CruiseBattle.outro(f.copy(controls=listOf(c,c.copy(id=21,path="x/Popup(Clone)",role="")))))
        assertEquals("battle_outro",CruiseBattle.next(s,f,2000)?.purpose)
        assertNull(CruiseBattle.next(s,f,2100))
        assertEquals(0,s.optInt("turns"))
    }
    @Test fun unavailableEgoRestoresOrdinaryChainBeforeAllowingStart() {
        val s=state();val initial=frame()
        val row=JSONObject().put("action",30).put("selectedControl",12).put("choices",JSONArray()
            .put(JSONObject().put("control",12).put("skill",1010101)))
        initial.raw.getJSONObject("battle").getJSONObject("ego").put("focused",false).put("chain",JSONArray().put(row))
        CruiseBattle.next(s,initial,1000)
        s.getJSONObject("egoIntent").put("phase","restoring").put("restoreSent",true)
        val live=frame(2,ok=false).copy(controls=listOf(CruiseControl(12,"BattleUI/12",emptyList(),100.0,100.0,"battle_ego_slot")))
        val b=live.raw.getJSONObject("battle");b.put("selectedAll",false)
        b.getJSONObject("ego").put("focused",false).put("chain",JSONArray().put(JSONObject(row.toString()).put("selectedControl",0)))
        assertEquals("battle_ego_slot",CruiseBattle.next(s,live,2000)?.purpose)
        assertTrue(s.has("egoIntent"));assertEquals("restoring",s.getJSONObject("egoIntent").getString("phase"))
        val request=JSONObject().put("purpose","battle_ego_slot").put("control",12).put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,live.raw,request))
        assertNull(CruiseBattle.next(s,live.copy(generation=3),2300))
        b.put("selectedAll",true)
        b.getJSONObject("ego").getJSONArray("chain").getJSONObject(0).put("selectedControl",12)
        CruiseBattle.next(s,live.copy(generation=4),2700)
        assertFalse(s.has("egoIntent"));assertEquals("skipped",s.getJSONObject("egoLedger").getJSONObject("done").getString("0"))
    }
    @Test fun confirmedEquippedSkillCanLinkAfterItsResourcesHaveBeenReserved() {
        val configured=rule.copy(minSanityAfter=45,ignoreSanityThreshold=true)
        val s=state(configured)
        fun slotRow(control:Int,skill:Int)=JSONObject().put("action",30).put("selectedControl",12)
            .put("choices",JSONArray().put(JSONObject().put("control",control).put("skill",skill)))
        val initial=frame()
        initial.raw.getJSONObject("battle").getJSONObject("ego").put("focused",false)
            .put("chain",JSONArray().put(slotRow(12,1010101)))
        assertEquals("battle_ego_open",CruiseBattle.next(s,initial,1000)?.purpose)
        assertEquals("battle_ego_select",CruiseBattle.next(s,frame(2,true),2000)?.purpose)
        val preview=frame(3,true)
        val choice=preview.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("choices").getJSONObject(0)
            .put("equipReady",true).put("mode","Awakening")
        val confirm=JSONObject().put("purpose","battle_ego_confirm").put("control",11).put("battleController",1).put("battleRound",1)
        assertEquals("battle_ego_confirm",CruiseBattle.next(s,preview,3000)?.purpose)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,confirm))
        choice.getJSONObject("awakening").put("available",false)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,confirm))

        val live=frame(4,ok=false).copy(controls=frame().controls+CruiseControl(13,"BattleUI/13",emptyList(),100.0,100.0,"battle_ego_slot"))
        val ego=live.raw.getJSONObject("battle").getJSONObject("ego").put("focused",false)
            .put("chain",JSONArray().put(slotRow(13,2010711)))
        val candidate=ego.getJSONArray("slots").getJSONObject(0).getJSONArray("candidates").getJSONObject(0)
            .put("equippedKnown",true).put("equipped",true).put("equippedMode","Awakening")
            .put("equippedSlot",13).put("equippedSkill",2010711)
        val request=JSONObject().put("purpose","battle_ego_slot").put("control",13).put("battleController",1).put("battleRound",1)
        fun allowed()=com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,live.raw,request)
        assertFalse(allowed()) // A selected-looking slot alone cannot authorize a stock exception.
        s.put("pending",confirm)
        assertTrue(CruiseEgo.receipt(s,JSONObject().put("attempted",true).put("delivered",true)))
        s.remove("pending")
        assertTrue(allowed())
        candidate.put("equippedMode","Unknown");assertFalse(allowed())
        candidate.put("equippedMode","Awakening").put("equippedSkill",2010712);assertFalse(allowed())
        candidate.put("equippedSkill",2010711).put("equipped",false);assertFalse(allowed())
        candidate.put("equipped",true).getJSONObject("awakening").put("friendlyFire",true);assertFalse(allowed())
        candidate.getJSONObject("awakening").put("friendlyFire",false)
        val intent=s.getJSONObject("egoIntent")
        intent.put("phase","selecting");assertFalse(allowed())
        intent.put("phase","confirming")
        assertEquals(13,CruiseBattle.next(s,live,4000)?.control?.id)
        assertTrue(allowed()) // Same exact checks at DOWN after moving to chaining.
        assertNull(CruiseBattle.next(s,live.copy(generation=5),4500)) // Hold, don't replay or start.
    }
    @Test fun unassignedPreviewSkillTypeUsesExplicitModeNotSelectionHighlight() {
        val s=state();CruiseBattle.next(s,frame(),1000);CruiseBattle.next(s,frame(2,true),2000)
        val preview=frame(3,true)
        val choice=preview.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("choices").getJSONObject(0)
        choice.put("equipReady",true).put("mode","Unknown").put("previewOverclock",false)
        assertEquals("battle_ego_confirm",CruiseBattle.next(s,preview,2500)?.purpose)
        val request=JSONObject().put("purpose","battle_ego_confirm").put("control",11).put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,request))
        choice.put("previewOverclock",true)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,request))
        choice.remove("previewOverclock")
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,request))
    }
    @Test fun previewNeedsOneConfirmedSecondTapAndDoesNotRepeatWhileClosing() {
        val s=state();CruiseBattle.next(s,frame(),1000);CruiseBattle.next(s,frame(2,true),2000)
        val preview=frame(3,true)
        val choice=preview.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("choices").getJSONObject(0)
        choice.put("equipReady",true).put("mode","Awakening")
        assertEquals("battle_ego_confirm",CruiseBattle.next(s,preview,2500)?.purpose)
        val request=JSONObject().put("purpose","battle_ego_confirm").put("control",11)
            .put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,request))
        assertNull(CruiseBattle.next(s,preview.copy(generation=4),3000))
        choice.put("mode","StableOverclock")
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,preview.raw,request))
        assertNull(CruiseBattle.next(s,frame(5,false,20107),3500))
        assertEquals("start",CruiseBattle.next(s,frame(6,false,20107),4000)?.purpose)
    }
    @Test fun openingSelectorMayHideOperationLayerWithoutLosingThePendingChoice() {
        val s=state().put("phaseSince",0)
        assertEquals("battle_ego_open",CruiseBattle.next(s,frame(),1000)?.purpose)
        val hidden=frame(2).copy(controls=emptyList(),raw=JSONObject().put("battle",JSONObject().put("active",false)))
        assertNull(CruiseBattle.next(s,hidden,7200))
        assertEquals("running",s.getString("status"));assertTrue(s.has("egoIntent"))
        val popup=frame(3,true).copy(controls=frame(3,true).controls.filter{it.role=="battle_ego_choice"})
        assertEquals("battle_ego_select",CruiseBattle.next(s,popup,7500)?.purpose)
        assertNull(CruiseBattle.next(s,hidden.copy(generation=4),16000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun openingSelectorWaitsForCardsAndKnownCostsInsteadOfRestoring() {
        val s=state();CruiseBattle.next(s,frame(),1000)
        val empty=frame(2,true)
        empty.raw.getJSONObject("battle").getJSONObject("ego").put("choices",JSONArray())
        assertNull(CruiseBattle.next(s,empty,2000))
        assertEquals("opening",s.getJSONObject("egoIntent").getString("phase"))
        val unknown=frame(3,true)
        unknown.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("choices").getJSONObject(0)
            .getJSONObject("awakening").put("known",false)
        assertNull(CruiseBattle.next(s,unknown,2500))
        assertNull(CruiseBattle.next(s,frame(4,true).copy(controls=emptyList()),3000))
        assertEquals("opening",s.getJSONObject("egoIntent").getString("phase"))
        assertEquals("battle_ego_select",CruiseBattle.next(s,frame(5,true),3500)?.purpose)
        val stalled=state();CruiseBattle.next(stalled,frame(),1000)
        CruiseBattle.next(stalled,empty,10000)
        assertEquals("paused",stalled.getString("status"))
    }
    @Test fun animationIsRoutedWhileTheOperationBarIsHiddenAndDoesNotResetUsage() {
        val s=state().put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1)),AutomationBudget()).json())
        s.put("battleOptions",CruiseBattleOptions(accelerateEgo=true).json()).put("egoLedger",JSONObject().put("round",1))
        val f=frame().copy(controls=listOf(CruiseControl(77,"EGO/View",emptyList(),300.0,300.0,"battle_ego_hold")))
        f.raw.getJSONObject("battle").put("active",false).put("egoAnimation",77)
        assertEquals("battle_ego_speed",CruisePlanRunner.next(s,f,2000)?.purpose)
        assertTrue(s.has("egoLedger"))
    }
    @Test fun observedMapResetsPerBattleLimitsEvenWhenTheControllerIsReused() {
        val s=state().put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Battle,1)),AutomationBudget()).json())
        CruiseEgo.next(s,frame(),1000)
        s.getJSONObject("egoLedger").getJSONObject("uses").put("0",1)
        val map=frame(2).copy(controls=emptyList(),scene="map",raw=JSONObject()
            .put("models",JSONArray().put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager"))))
        CruisePlanRunner.next(s,map,2000)
        assertFalse(s.has("egoLedger"));assertFalse(s.has("egoIntent"))
        assertEquals("battle_ego_open",CruiseEgo.next(s,frame(3),3000).action?.purpose)
    }
    @Test fun guestRejectsChangedRoundOrResourceBeforeTouch() {
        val s=state();val f=frame();CruiseBattle.next(s,f,1000)
        val request=JSONObject().put("purpose","battle_ego_open").put("control",10).put("holdMs",600)
            .put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,f.raw,request))
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,frame(round=2).raw,request))
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,frame(ok=false).raw,request))
        request.put("holdMs",1100)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,f.raw,request))
    }
    @Test fun equippedEgoWithoutConfirmedTargetCannotStartRound() {
        val s=state();CruiseBattle.next(s,frame(),1000);CruiseBattle.next(s,frame(2,true),2000)
        val f=frame(3,false,20107);f.raw.getJSONObject("battle").put("selectedAll",false).put("endEnabled",false)
        assertNull(CruiseBattle.next(s,f,3000));assertTrue(s.has("egoIntent"))
    }
    private fun interruptedState():JSONObject {
        val s=state()
        assertEquals("battle_ego_open",CruiseEgo.next(s,frame(),1000).action?.purpose)
        assertEquals("battle_ego_select",CruiseEgo.next(s,frame(2,true),2000).action?.purpose)
        cancelChoice(s)
        return s
    }
    private fun cancelChoice(s:JSONObject,purpose:String="battle_ego_select",at:Long=2500L) {
        s.put("pending",JSONObject().put("purpose",purpose).put("id","test").put("control",11))
        assertTrue(CruiseEgo.receipt(s,JSONObject().put("attempted",true).put("delivered",false)
            .put("reason","touch_cancelled").put("id","test").put("at",at)))
        s.remove("pending")
    }
    private fun interruptedFrame(g:Long=3,ready:Boolean=false):CruiseFrame {
        val f=frame(g,true)
        val ego=f.raw.getJSONObject("battle").getJSONObject("ego")
        ego.getJSONArray("slots").getJSONObject(0).getJSONArray("candidates").getJSONObject(0)
            .put("equippedKnown",true).put("equipped",false)
        ego.getJSONArray("choices").getJSONObject(0).put("equipReady",ready)
            .put("mode","Unknown").put("previewOverclock",false)
        return f
    }
    @Test fun cancelledPickRequiresTwoCurrentObservationsAndOneGuestRecheck() {
        val s=interruptedState()
        val first=interruptedFrame()
        assertNull(CruiseEgo.next(s,first.copy(elapsed=2400),3000).action)
        assertNull(CruiseEgo.next(s,first,3100).action)
        assertNull(CruiseEgo.next(s,first,3300).action)
        val verified=interruptedFrame(4)
        val tap=CruiseEgo.next(s,verified,4000).action!!
        assertEquals("battle_ego_select",tap.purpose);assertEquals(0,tap.holdMs)
        val request=JSONObject().put("purpose",tap.purpose).put("control",11).put("holdMs",0)
            .put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,verified.raw,request))
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,interruptedFrame(5,true).raw,request))
        cancelChoice(s,at=4100)
        for(g in 5L..8L)assertNull(CruiseEgo.next(s,interruptedFrame(g),1000*g).action)
    }
    @Test fun interruptedPreviewConfirmsOnlySameStillUnequippedCard() {
        for(invalid in listOf("none","selected","equipped","newControl","transition","truncated","resource")) {
            val s=interruptedState()
            assertNull(CruiseEgo.next(s,interruptedFrame(3,true),3000).action)
            val f=interruptedFrame(4,true)
            val ego=f.raw.getJSONObject("battle").getJSONObject("ego")
            val owner=ego.getJSONArray("slots").getJSONObject(0)
            val choice=ego.getJSONArray("choices").getJSONObject(0)
            when(invalid) {
                "selected"->owner.put("selected",20107)
                "equipped"->owner.getJSONArray("candidates").getJSONObject(0).put("equipped",true)
                "newControl"->choice.put("control",12)
                "transition"->f.raw.put("displayTransition",true)
                "truncated"->f.raw.put("truncated",true)
                "resource"->choice.getJSONObject("awakening").put("available",false)
            }
            val action=CruiseEgo.next(s,f,4000).action
            if(invalid=="none")assertEquals("battle_ego_confirm",action?.purpose)
            else assertNull(invalid,action)
        }
    }
    @Test fun cancelledConfirmationObservesTheResultBeforeEitherConfirmingOrFinishing() {
        for(closed in listOf(true,false)) {
            val s=state()
            CruiseEgo.next(s,frame(),1000)
            val confirming=interruptedFrame(2,true)
            assertEquals("battle_ego_confirm",CruiseEgo.next(s,confirming,2000).action?.purpose)
            cancelChoice(s,"battle_ego_confirm")
            if(closed) {
                assertNull(CruiseEgo.next(s,frame(3,false,20107),3200).action)
                assertFalse(s.has("egoIntent"))
            } else {
                assertNull(CruiseEgo.next(s,interruptedFrame(3,true),3200).action)
                val f=interruptedFrame(4,true)
                assertEquals("battle_ego_confirm",CruiseEgo.next(s,f,4000).action?.purpose)
                val req=JSONObject().put("battleController",1).put("battleRound",1).put("control",11)
                    .put("purpose","battle_ego_confirm").put("holdMs",0)
                assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,f.raw,req))
                assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,interruptedFrame(5,false).raw,req))
            }
        }
    }
    @Test fun interruptedOverclockUsesLivePreviewAndNeverHoldsAnAlreadyChangedCard() {
        val config=rule.copy(mode=CruiseEgoMode.StableOverclock,allowUnstableOverclock=true,allowFriendlyFire=true)
        for(preview in listOf(false,true)) {
            val s=state(config)
            fun live(g:Long):CruiseFrame {
                val f=interruptedFrame(g)
                val ego=f.raw.getJSONObject("battle").getJSONObject("ego").put("open",g>1)
                val oc=JSONObject().put("known",true).put("available",false).put("unstableAvailable",true)
                    .put("resourceAvailable",false).put("sanityAfter",8)
                ego.getJSONArray("slots").getJSONObject(0).getJSONArray("candidates").getJSONObject(0).put("overclock",oc)
                ego.getJSONArray("choices").getJSONObject(0).put("overclock",oc).put("previewOverclock",preview&&g>2)
                return f
            }
            assertEquals("battle_ego_open",CruiseEgo.next(s,live(1),1000).action?.purpose)
            assertEquals(700,CruiseEgo.next(s,live(2),2000).action?.holdMs)
            cancelChoice(s)
            assertNull(CruiseEgo.next(s,live(3),3000).action)
            val f=live(4)
            val tap=CruiseEgo.next(s,f,4000).action!!
            assertEquals("battle_ego_select",tap.purpose);assertEquals(if(preview)0 else 700,tap.holdMs)
            val req=JSONObject().put("battleController",1).put("battleRound",1).put("control",11)
                .put("purpose",tap.purpose).put("holdMs",tap.holdMs)
            assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,f.raw,req))
            f.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("choices").getJSONObject(0)
                .put("previewOverclock",!preview)
            assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,f.raw,req))
        }
    }
    @Test fun manuallyStartedAnimationRetiresTheInterruptedIntentWithoutCredit() {
        val s=interruptedState()
        val f=frame(3).copy(controls=listOf(CruiseControl(77,"EGO/View",emptyList(),300.0,300.0,"battle_ego_hold")))
        // The controller remained active, selectedAll and endEnabled during animation on b509.
        f.raw.getJSONObject("battle").put("active",true).put("egoAnimation",77)
        val stillPicking=f.copy(controls=f.controls+frame().controls)
        CruiseBattle.next(s,stillPicking,3000)
        assertTrue(s.has("egoIntent"))
        CruiseBattle.next(s,f,17000)
        assertFalse(s.has("egoIntent"));assertEquals("running",s.optString("status"))
        assertEquals(0,s.getJSONObject("egoLedger").getJSONObject("uses").optInt("0"))
    }
    @Test fun rejectedSelectionRetainsPopupOwnershipAndRechecksResources() {
        val s=state();CruiseBattle.next(s,frame(),1000);CruiseBattle.next(s,frame(2,true),2000)
        s.put("pending",JSONObject().put("purpose","battle_ego_select"))
        assertTrue(CruiseEgo.receipt(s,JSONObject().put("attempted",false).put("delivered",false)))
        assertEquals("battle_ego_restore",CruiseBattle.next(s,frame(3,true,ok=false),3000)?.purpose)
        assertEquals("running",s.optString("status"))
    }
    private val rule=CruiseEgoRule(10101,20107,themes=setOf(101),toTurn=3)
    private fun candidate(ok:Boolean=true)=JSONObject().put("id",20107)
        .put("awakening",JSONObject().put("known",true).put("available",ok).put("sanityAfter",25).put("friendlyFire",false))
    private fun state(r:CruiseEgoRule=rule)=JSONObject().put("status","running").put("battlePhase","selecting")
        .put("battleOptions",CruiseBattleOptions(egoRules=listOf(r)).json())
    private fun frame(g:Long=1,open:Boolean=false,selected:Int=0,round:Int=1,ok:Boolean=true,theme:Int=101,defense:Boolean=false):CruiseFrame {
        val slot=JSONObject().put("action",30).put("identity",10101).put("portrait",10).put("holdMs",600)
            .put("restore",12).put("selected",selected).put("mode","Awakening").put("candidates",JSONArray().put(candidate(ok)))
        val choice=JSONObject(candidate(ok).toString()).put("action",30).put("ego",20107).put("control",11).put("holdMs",700)
        val ego=JSONObject().put("open",open).put("encounterKnown",true).put("focused",true).put("theme",theme)
            .put("slots",JSONArray().put(slot)).put("choices",JSONArray().apply{if(open)put(choice)})
        val battle=JSONObject().put("active",true).put("supported",true).put("turnKnown",true).put("controllerId",1).put("round",round)
            .put("selectedAll",true).put("endEnabled",true).put("ego",ego)
            .put("defenseSlots",JSONArray().put(JSONObject().put("action",30).put("targetAction",40).put("selectedDefense",defense)))
        val controls=listOf(1 to "battle_winrate",2 to "battle_start",10 to "battle_defense_portrait",11 to "battle_ego_choice",12 to "battle_ego_restore")
            .map{CruiseControl(it.first,"BattleUI/${it.first}",emptyList(),100.0,100.0,it.second)}
        return CruiseFrame(1,g,g*1000,1200,800,controls,"battle",JSONObject().put("battle",battle))
    }
    @Test fun specifiedEgoMustBeObservedBeforeStartingAndDoesNotRepeatAfterPause() {
        val s=state()
        assertEquals("battle_ego_open",CruiseBattle.next(s,frame(),1000)?.purpose)
        assertEquals("battle_ego_select",CruiseBattle.next(s,frame(2,true),2000)?.purpose)
        // Restart/pause keeps the in-flight intent; no second portrait hold is issued.
        val resumed=JSONObject(s.toString());CruiseEgo.resumed(resumed,2500,2)
        assertNull(CruiseBattle.next(resumed,frame(3,false,20107),3000))
        assertEquals("start",CruiseBattle.next(resumed,frame(4,false,20107),4000)?.purpose)
        CruiseEgo.transitioned(resumed);CruiseEgo.transitioned(resumed)
        assertEquals(1,resumed.getJSONObject("egoLedger").getJSONObject("uses").getInt("0"))
        assertEquals("start",CruiseBattle.next(resumed,frame(5,round=2),5000)?.purpose)
    }
    @Test fun unsupportedResourcesThemeFriendlyFireAndDefenseKeepOrdinarySelection() {
        assertEquals("start",CruiseBattle.next(state(),frame(ok=false),1000)?.purpose)
        assertEquals("start",CruiseBattle.next(state(),frame(theme=102),1000)?.purpose)
        assertEquals("start",CruiseBattle.next(state(),frame(defense=true),1000)?.purpose)
        assertFalse(rule.matches(1,null,true))
        assertFalse(rule.copy(encounter=CruiseEgoEncounter.Focused).matches(1,101,null))
        val c=candidate();c.getJSONObject("awakening").put("friendlyFire",true)
        assertFalse(CruiseEgo.usable(c,rule));assertTrue(CruiseEgo.usable(c,rule.copy(allowFriendlyFire=true)))
        c.getJSONObject("awakening").put("sanityAfter",-1)
        assertFalse(CruiseEgo.usable(c,rule.copy(allowFriendlyFire=true)))
        assertFalse(CruiseEgo.usable(c,rule.copy(mode=CruiseEgoMode.StableOverclock)))
    }
    @Test fun resourceChangeAfterOpeningRestoresOrdinarySkillInsteadOfSelectingAnotherEgo() {
        val s=state();CruiseBattle.next(s,frame(),1000)
        assertEquals("battle_ego_restore",CruiseBattle.next(s,frame(2,true,ok=false),2000)?.purpose)
        assertEquals("start",CruiseBattle.next(s,frame(3),3000)?.purpose)
        assertFalse(s.has("egoIntent"));assertEquals("running",s.optString("status"))
    }
    @Test fun deliveredTouchWithoutSelectionNeverStartsAndHasBoundedWait() {
        val s=state();CruiseBattle.next(s,frame(),1000);CruiseBattle.next(s,frame(2,true),2000)
        assertNull(CruiseBattle.next(s,frame(3),3000))
        assertNull(CruiseBattle.next(s,frame(11),11000))
        assertEquals("paused",s.getString("status"))
    }
    @Test fun closedPickerFallsBackOnlyAfterTwoUnequippedUnchangedOrdinaryHands() {
        for(equipped in listOf(false,true)) {
            val s=state()
            val f=frame()
            val ego=f.raw.getJSONObject("battle").getJSONObject("ego").put("focused",false)
                .put("chain",JSONArray().put(handRow(0)))
            val slot=ego.getJSONArray("slots").getJSONObject(0).put("selectedSkill",1040000)
            assertEquals("battle_ego_open",CruiseBattle.next(s,f,1000)?.purpose)
            slot.getJSONArray("candidates").getJSONObject(0)
                .put("equippedKnown",true).put("equipped",equipped)
            s.getJSONObject("egoIntent").put("phase","confirming").put("confirmDelivered",true)
            val fresh=f.copy(generation=4,elapsed=4000)
            assertNull(CruiseBattle.next(s,fresh,4000))
            assertTrue(s.has("egoIntent"))
            assertNull(CruiseBattle.next(s,fresh.copy(generation=5,elapsed=4400),4400))
            assertEquals(equipped,s.has("egoIntent"))
            assertEquals("running",s.getString("status"))
        }
    }

    @Test fun focusedTimeoutRecordsOnlyPendingSkillAndTargetEvidence() {
        val s=state(rule.copy(ignoreSanityThreshold=true,minSanityAfter=45))
        CruiseBattle.next(s,frame(),1000)
        s.getJSONObject("egoIntent").put("phase","confirming").put("confirmDelivered",true)
        s.put("lastInput",JSONObject().put("purpose","battle_ego_confirm").put("delivered",true).put("reason","private nonsense"))
        val live=frame(10,selected=20107)
        val battle=live.raw.getJSONObject("battle").put("selectedAll",false).put("endEnabled",false)
            .put("defenseTargets",JSONArray().put(JSONObject().put("action",41).put("control",22)))
        battle.put("unrelated","do not retain this")
        assertNull(CruiseEgo.next(s,live,10000).action)
        val evidence=s.getJSONObject("egoTimeout")
        assertEquals("choiceUnconfirmed",evidence.getString("reason"))
        assertEquals("confirming",evidence.getString("phase"))
        assertEquals(40,evidence.getInt("target"))
        assertEquals(0,evidence.getInt("targetControl"))
        assertEquals(1,evidence.getInt("targetCount"))
        assertEquals(20107,evidence.getInt("selected"))
        assertEquals(25,evidence.getInt("sanityAfter"))
        assertTrue(evidence.getBoolean("confirmDelivered"))
        assertTrue(evidence.getBoolean("available"))
        assertFalse(evidence.toString().contains("private"))
        assertFalse(evidence.has("unrelated"))
        CruiseEgo.next(s,live.copy(generation=11),11000)
        assertSame(evidence,s.getJSONObject("egoTimeout"))
    }
    @Test fun ignoreSanityThresholdIsOptInAtDecisionAndInputWithoutBypassingGameAvailability() {
        val f=frame()
        val mode=f.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("slots").getJSONObject(0)
            .getJSONArray("candidates").getJSONObject(0).getJSONObject("awakening").put("sanityAfter",-20)
        assertEquals("start",CruiseBattle.next(state(),f,1000)?.purpose)
        val optedIn=state(rule.copy(ignoreSanityThreshold=true))
        assertEquals("battle_ego_open",CruiseBattle.next(optedIn,f,1000)?.purpose)
        val request=JSONObject().put("purpose","battle_ego_open").put("control",10).put("holdMs",600)
            .put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(optedIn,f.raw,request))
        mode.put("available",false)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(optedIn,f.raw,request))
        mode.put("available",true).put("friendlyFire",true)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(optedIn,f.raw,request))
        mode.put("friendlyFire",false).put("known",false)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(optedIn,f.raw,request))
        mode.put("known",true).remove("sanityAfter")
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(optedIn,f.raw,request))
    }
    @Test fun optionalPolicyReadFailuresDoNotOverrideExplicitOptOuts() {
        val configured=rule.copy(ignoreSanityThreshold=true,allowFriendlyFire=true)
        val f=frame()
        val mode=f.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("slots").getJSONObject(0)
            .getJSONArray("candidates").getJSONObject(0).getJSONObject("awakening")
        mode.put("known",false).put("availabilityKnown",true).put("sanityKnown",false).put("friendlyFireKnown",false)
        mode.remove("sanityAfter");mode.remove("friendlyFire")
        val s=state(configured)
        assertEquals("battle_ego_open",CruiseBattle.next(s,f,1000)?.purpose)
        val request=JSONObject().put("purpose","battle_ego_open").put("control",10).put("holdMs",600)
            .put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,f.raw,request))
        assertFalse(CruiseEgo.usable(JSONObject().put("awakening",mode),configured.copy(allowFriendlyFire=false)))
        assertFalse(CruiseEgo.usable(JSONObject().put("awakening",mode),configured.copy(ignoreSanityThreshold=false)))
        mode.put("available",false)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,f.raw,request))
        mode.put("available",true).put("availabilityKnown",false)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,f.raw,request))
    }
    @Test fun firstCaptureWithoutCandidateWaitsThenUsesSameRoundWhenReady() {
        val s=state();val missing=frame()
        missing.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("slots").getJSONObject(0).put("candidates",JSONArray())
        assertNull(CruiseBattle.next(s,missing,1000))
        assertFalse(s.getJSONObject("egoLedger").getJSONObject("done").has("0"))
        assertEquals("battle_ego_open",CruiseBattle.next(s,frame().copy(elapsed=1500),1500)?.purpose)
        val expired=state()
        assertNull(CruiseBattle.next(expired,missing,1000))
        assertEquals("start",CruiseBattle.next(expired,missing.copy(elapsed=4000),4000)?.purpose)
        assertTrue(expired.optString("egoSkipReason").contains("尚未就绪"))
    }
    @Test fun ignoreSanityDoesNotOverrideVerifiedGameForcedAction() {
        val config=rule.copy(minSanityAfter=45,ignoreSanityThreshold=true)
        fun focusedSlot(f:CruiseFrame)=f.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("slots").getJSONObject(0)
        val controlled=frame()
        focusedSlot(controlled).put("unitUncontrollable",true).put("portraitUncontrollable",false)
            .getJSONArray("candidates").getJSONObject(0).getJSONObject("awakening").put("sanityAfter",-2)
        val permitted=state(config)
        assertEquals("battle_ego_open",CruiseEgo.next(permitted,controlled,1000).action?.purpose)
        val request=JSONObject().put("purpose","battle_ego_open").put("control",10).put("holdMs",600)
            .put("battleController",1).put("battleRound",1)
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(permitted,controlled.raw,request))
        focusedSlot(controlled).put("portraitUncontrollable",true)
        assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(permitted,controlled.raw,request))
        val forced=state(config)
        assertFalse(CruiseEgo.next(forced,controlled,1000).handled)
        assertFalse(forced.has("egoIntent"))
        assertEquals("forced",forced.getJSONObject("egoLedger").getJSONObject("done").getString("0"))
        assertEquals(0,forced.getJSONObject("egoLedger").getJSONObject("uses").optInt("0"))
        assertEquals("start",CruiseBattle.next(state(config),controlled,1000)?.purpose)
        assertEquals("battle_ego_open",CruiseEgo.next(forced,frame(2,round=2),2000).action?.purpose)

        val popup=frame(2,true)
        focusedSlot(popup).put("unitUncontrollable",true).put("portraitUncontrollable",true)
        val choice=popup.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("choices").getJSONObject(0)
            .put("equipReady",true).put("mode","Awakening")
        assertTrue(choice.optBoolean("equipReady"))
        for(purpose in listOf("battle_ego_select","battle_ego_confirm")){
            request.put("purpose",purpose).put("control",11).put("holdMs",0)
            assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(permitted,popup.raw,request))
        }
        assertNull(CruiseEgo.next(permitted,popup,2000).action)
        assertTrue(permitted.has("egoIntent")) // Never abandon a partially opened selector.
        focusedSlot(popup).put("portraitUncontrollable","true")
        assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(permitted,popup.raw,request))
    }
    @Test fun livePopupUsesAvailabilityEvenWhenOptionalDataMissingAndDefersOnlyWithinTheBattle() {
        val s=state(rule.copy(toTurn=1,shortage=CruiseEgoShortage.Retry,ignoreSanityThreshold=true,allowFriendlyFire=true))
        assertEquals("battle_ego_open",CruiseBattle.next(s,frame(),1000)?.purpose)
        val popup=frame(2,true,ok=false)
        popup.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("choices").getJSONObject(0)
            .getJSONObject("awakening").put("known",false).put("availabilityKnown",true).put("resourceAvailable",false)
        assertEquals("battle_ego_restore",CruiseBattle.next(s,popup,10001)?.purpose)
        assertEquals("running",s.optString("status"))
        assertEquals("start",CruiseBattle.next(s,frame(3),11000)?.purpose)
        s.put("battlePhase","selecting")
        assertEquals("battle_ego_open",CruiseBattle.next(s,frame(4,round=2),12000)?.purpose)
        val another=frame(5,round=2)
        another.raw.getJSONObject("battle").put("controllerId",2)
        assertEquals("start",CruiseBattle.next(s,another,13000)?.purpose)
    }
    @Test fun actualGestureAndLateInputValidationUseTheSameEffectiveMode() {
        val opt=rule.copy(mode=CruiseEgoMode.StableOverclock,allowUnstableOverclock=true,
            allowFriendlyFire=true,shortage=CruiseEgoShortage.Awakening)
        for(unstable in listOf(false,true)) {
            val s=state(opt)
            val initial=frame()
            val opened=frame(2,true)
            val over=JSONObject().put("known",true).put("available",false).put("unstableAvailable",unstable)
                .put("resourceAvailable",false).put("sanityAfter",8)
            initial.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("slots").getJSONObject(0)
                .getJSONArray("candidates").getJSONObject(0).put("overclock",over)
            val card=opened.raw.getJSONObject("battle").getJSONObject("ego").getJSONArray("choices").getJSONObject(0)
                .put("overclock",over)
            assertEquals("battle_ego_open",CruiseBattle.next(s,initial,1000)?.purpose)
            val tap=CruiseBattle.next(s,opened,2000)!!
            assertEquals("battle_ego_select",tap.purpose)
            assertEquals(if(unstable)700 else 0,tap.holdMs)
            val request=JSONObject().put("purpose",tap.purpose).put("control",11).put("holdMs",tap.holdMs)
                .put("battleController",1).put("battleRound",1)
            assertTrue(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,opened.raw,request))
            over.put("available",true)
            assertFalse(com.lody.virtual.client.automation.LimbusEgoInput.allowed(s,opened.raw,request))
            over.put("available",false).put("unstableAvailable",false)
            card.getJSONObject("awakening").put("available",false).put("resourceAvailable",false)
            card.put("mode",if(unstable)"UnstableOverclock" else "Awakening").put("equipReady",true)
            assertEquals("battle_ego_restore",CruiseBattle.next(s,opened.copy(generation=3,elapsed=3000),3000)?.purpose)
        }
    }
    @Test fun stableFirstRequiresExplicitUnstablePredictionAndPermissionOrFallsBackToAwakening() {
        val r=rule.copy(mode=CruiseEgoMode.StableOverclock,allowUnstableOverclock=true,allowFriendlyFire=true,shortage=CruiseEgoShortage.Awakening)
        val over=JSONObject().put("known",true).put("available",false).put("resourceAvailable",false).put("sanityAfter",8).put("friendlyFire",true)
        val row=candidate().put("overclock",over)
        fun mode(option:CruiseEgoRule=r)=com.lody.virtual.client.automation.LimbusEgoInput.resolveMode(row,option.json())
        assertEquals("Awakening",mode())
        over.put("unstableAvailable",true)
        assertEquals("UnstableOverclock",mode())
        assertEquals("Awakening",mode(r.copy(allowFriendlyFire=false)))
        assertEquals("Shortage",mode(r.copy(allowUnstableOverclock=false,shortage=CruiseEgoShortage.Retry)))
        over.put("available",true)
        assertEquals("StableOverclock",mode())
        assertEquals("Policy",mode(r.copy(minSanityAfter=10)))
        over.put("availabilityKnown",false)
        assertEquals("Unknown",mode())
        val profile=AutomationProfile("test","test",AalcImportKind.Team,1,CruiseTestTeams.imported().data,emptyList())
        val plan=CruisePlanSettings(mirror=true,battleOptions=CruiseBattleOptions(egoRules=listOf(r)))
        val file=CruiseConfigExport.build(profile,plan,"winrate",false)
        assertEquals(10,JSONObject(file.text).getInt("version"))
        val result=AalcImport(JSONObject()).read(CruiseShareCode.encode(file.text).toByteArray())
        assertEquals(plan,CruisePlanSettings.parse(result.data.getJSONObject("_bybus_plan")))
    }
    @Test fun ignoreSanityThresholdRequiresNewShareSchemaAndSurvivesRoundTrip() {
        assertFalse(CruiseEgoRule.parse(rule.json()).ignoreSanityThreshold)
        val profile=AutomationProfile("test","test",AalcImportKind.Team,1,CruiseTestTeams.imported().data,emptyList())
        val plan=CruisePlanSettings(mirror=true,battleOptions=CruiseBattleOptions(egoRules=listOf(rule.copy(ignoreSanityThreshold=true))))
        val file=CruiseConfigExport.build(profile,plan,"winrate",false)
        assertEquals(8,JSONObject(file.text).getInt("version"))
        val result=AalcImport(JSONObject()).read(CruiseShareCode.encode(file.text).toByteArray())
        assertEquals(plan,CruisePlanSettings.parse(result.data.getJSONObject("_bybus_plan")))
    }
    @Test fun accelerationRequiresEnabledOptionAndMatchingLiveAnimationOwner() {
        val s=state();val f=frame().copy(controls=listOf(CruiseControl(77,"EGO/View",emptyList(),300.0,300.0,"battle_ego_hold")))
        f.raw.getJSONObject("battle").put("egoAnimation",77)
        assertNull(CruiseEgo.acceleration(s,f))
        s.put("battleOptions",CruiseBattleOptions(accelerateEgo=true).json())
        assertEquals(900,CruiseEgo.acceleration(s,f)?.holdMs)
        f.raw.getJSONObject("battle").put("egoAnimation",78)
        assertNull(CruiseEgo.acceleration(s,f))
    }
    @Test fun newFeaturesRoundTripThroughExportShareAndImport() {
        val profile=AutomationProfile("test","测试",AalcImportKind.Team,1,CruiseTestTeams.imported().data,emptyList())
        val plan=CruisePlanSettings(mirror=true,battleOptions=CruiseBattleOptions(egoRules=listOf(rule.copy(mode=CruiseEgoMode.StableOverclock,allowFriendlyFire=true)),accelerateEgo=true),
            strategy=MirrorStrategy(fusionGoals=listOf(CruiseFusionGoal(9174,2,"Sinking",2))))
        val file=CruiseConfigExport.build(profile,plan,"winrate",false)
        assertEquals(7,JSONObject(file.text).getInt("version"))
        for(text in listOf(file.text,CruiseShareCode.encode(file.text))) {
            val result=AalcImport(JSONObject()).read(text.toByteArray())
            assertEquals(plan,CruisePlanSettings.parse(result.data.getJSONObject("_bybus_plan")))
        }
        val aalc=CruiseConfigExport.build(profile,plan,"winrate",true)
        assertTrue(aalc.warnings.any{it.contains("E.G.O")});assertTrue(aalc.warnings.any{it.contains("目标合成")})
        assertTrue(aalc.text.contains("do_not_fuse: true"))
    }
}
