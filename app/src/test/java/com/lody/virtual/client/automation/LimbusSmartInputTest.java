package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class LimbusSmartInputTest {
    private JSONObject slot(int id, String role, int x) throws Exception {
        return new JSONObject().put("id",id).put("role",role).put("x",x).put("y",40)
            .put("centered",true).put("located",true).put("enabled",true).put("hittable",true);
    }

    @Test public void missingLineRetryIsRevalidatedOnTheActualTouchFrame() throws Exception {
        JSONObject source=slot(12,"battle_smart_skill",120);
        JSONObject target=slot(402,"battle_defense_target",570);
        JSONObject actor=new JSONObject().put("action",1).put("unit",41).put("identity",10316)
            .put("playable",true).put("equipped",false).put("selectedDefense",false)
            .put("picked",0).put("targetAction",0).put("hand",new JSONArray()
                .put(new JSONObject().put("id",12).put("skill",1031602)));
        JSONObject other=new JSONObject().put("action",2).put("unit",42).put("identity",10115)
            .put("playable",true).put("equipped",false).put("selectedDefense",false)
            .put("picked",21).put("targetAction",52).put("hand",new JSONArray()
                .put(new JSONObject().put("id",21).put("skill",1011501))
                .put(new JSONObject().put("id",22).put("skill",1011502)));
        JSONObject b=new JSONObject().put("active",true).put("supported",true).put("turnKnown",true)
            .put("controllerId",54).put("round",6).put("tactics",true).put("defenseComplete",true)
            .put("focused",true).put("selectedAll",false).put("guardDrawing",true).put("slotCount",2)
            .put("defenseSlots",new JSONArray().put(actor).put(other))
            .put("defenseTargets",new JSONArray().put(new JSONObject().put("action",51).put("control",402)));
        JSONObject frame=new JSONObject().put("battle",b).put("displayEpoch",5).put("pid",12)
            .put("generation",762).put("capturedElapsed",5400)
            .put("controls",new JSONArray().put(source).put(target));
        JSONObject proof=new JSONObject().put("reopenedVacancy",true).put("source",12).put("action",1)
            .put("unit",41).put("identity",10316).put("skill",1031602).put("target",51)
            .put("controller",54).put("round",6).put("pid",12).put("generation",753).put("epoch",5)
            .put("created",3150).put("at",3270).put("targetDelivered",3733).put("targetGeneration",756)
            .put("attempts",2);
        proof.put("pickerWitness",LimbusSmartInput.pickerWitness(frame,proof,402));
        assertTrue(proof.has("pickerWitness"));
        assertNull(LimbusBattleSlots.selections(b));
        JSONObject input=new JSONObject().put("action",1).put("unit",41).put("identity",10316)
            .put("skill",1031602).put("target",51).put("control",402).put("stage","target")
            .put("picked",0).put("sourceControl",12).put("pairPicker",true).put("witnessRetry",true);
        JSONObject request=new JSONObject().put("purpose","battle_smart").put("control",402)
            .put("battleController",54).put("battleRound",6).put("smartInput",input);
        JSONObject task=new JSONObject().put("smartInput",new JSONObject(input.toString()))
            .put("smartHand",new JSONObject().put("openPair",proof))
            .put("battleOptions",new JSONObject().put("smart",new JSONObject().put("enabled",true)));
        assertTrue(LimbusSmartInput.matches(task,frame,request,target));
        other.put("picked",22);
        assertFalse(LimbusSmartInput.matches(task,frame,request,target));
        other.put("picked",21).put("targetAction",51);
        assertFalse(LimbusSmartInput.matches(task,frame,request,target));
        other.put("targetAction",52);
        actor.put("targetAction",51);
        assertFalse(LimbusSmartInput.matches(task,frame,request,target));
        actor.put("targetAction",0);
        frame.put("lastUserInput",new JSONObject().put("at",4000));
        assertFalse(LimbusSmartInput.matches(task,frame,request,target));
        frame.remove("lastUserInput");
        frame.put("capturedElapsed",3733);
        assertFalse(LimbusSmartInput.matches(task,frame,request,target));
        frame.put("capturedElapsed",8000);
        assertFalse(LimbusSmartInput.matches(task,frame,request,target));
        frame.put("capturedElapsed",5400);
        proof.put("attempts",3);
        assertFalse(LimbusSmartInput.matches(task,frame,request,target));
        proof.put("attempts",2);
        assertTrue(LimbusSmartInput.matches(task,frame,request,target));
        input.remove("witnessRetry");
        assertFalse(LimbusSmartInput.matches(task,frame,request,target));
    }

    @Test public void ordinaryOrderedCardMustStillReplaceTheSameSelectedSkillAtDown() throws Exception {
        JSONObject old=new JSONObject().put("id",11).put("skill",1011501);
        JSONObject next=new JSONObject().put("id",12).put("skill",1011502);
        JSONObject row=new JSONObject().put("action",1).put("identity",10115).put("playable",true)
            .put("picked",11).put("hand",new JSONArray().put(old).put(next));
        JSONObject battle=new JSONObject().put("active",true).put("supported",true).put("turnKnown",true)
            .put("controllerId",34).put("round",2).put("tactics",true).put("defenseComplete",true)
            .put("focused",false).put("selectedAll",true).put("slotCount",1)
            .put("defenseSlots",new JSONArray().put(row));
        JSONObject frame=new JSONObject().put("battle",battle);
        JSONObject input=new JSONObject().put("stage","card").put("quick",true).put("action",1)
            .put("identity",10115).put("skill",1011502).put("fromSkill",1011501).put("picked",11)
            .put("control",12).put("target",0);
        JSONObject request=new JSONObject().put("purpose","battle_smart").put("control",12)
            .put("battleController",34).put("battleRound",2).put("smartInput",input);
        JSONObject desired=new JSONObject(input.toString());
        JSONObject task=new JSONObject().put("smartInput",desired)
            .put("battleOptions",new JSONObject().put("smart",new JSONObject().put("enabled",true)));
        JSONObject hit=slot(12,"battle_smart_skill",220);
        assertTrue(LimbusSmartInput.matches(task,frame,request,hit));
        old.put("skill",1011503); // The pooled selected control id did not change.
        assertFalse(LimbusSmartInput.matches(task,frame,request,hit));
        old.put("skill",1011501);
        input.put("fromSkill",1011503);
        assertFalse(LimbusSmartInput.matches(task,frame,request,hit));
        input.put("fromSkill",1011501);
        input.remove("fromSkill");
        assertFalse(LimbusSmartInput.matches(task,frame,request,hit));
        input.put("fromSkill",1011501);
        row.getJSONArray("hand").put(new JSONObject(old.toString())); // Ambiguous source identity.
        assertFalse(LimbusSmartInput.matches(task,frame,request,hit));
        row.put("hand",new JSONArray().put(old).put(next));
        assertTrue(LimbusSmartInput.matches(task,frame,request,hit));
    }

    @Test public void onlySameSlotDoubleHitCanRebindAnEmptyFiller() throws Exception {
        JSONObject other=slot(42,"battle_smart_skill",190).put("path",new JSONArray().put("card").put("b"));
        JSONArray hit=new JSONArray().put("card").put("b").put("icon");
        JSONObject wanted=slot(41,"battle_smart_skill",150).put("hittable",false).put("hitSamples",14)
                .put("path",new JSONArray().put("card").put("a")).put("centreHitPath",hit).put("hitPath",hit);
        JSONObject row=new JSONObject().put("unit",5).put("identity",10614).put("action",5).put("picked",0)
                .put("equipped",false).put("selectedDefense",false).put("hand",new JSONArray()
                .put(new JSONObject().put("id",41).put("skill",1061402)).put(new JSONObject().put("id",42).put("skill",1061401)));
        JSONObject frame=new JSONObject().put("hitTestTarget",41).put("generation",29415).put("displayEpoch",7)
                .put("battle",new JSONObject().put("defenseSlots",new JSONArray().put(row)))
                .put("controls",new JSONArray().put(other).put(wanted));
        JSONObject request=new JSONObject().put("purpose","battle_smart").put("control",41)
                .put("smartInput",new JSONObject().put("action",5).put("unit",5).put("identity",10614)
                .put("control",41).put("skill",1061402));
        JSONObject receipt=LimbusSmartOcclusionEvidence.capture(frame,request,wanted);
        assertEquals(41,receipt.getInt("blockedControl"));
        assertEquals(42,receipt.getInt("coverControl"));
        assertEquals(1061401,receipt.getInt("coverSkill"));
        assertFalse(LimbusSmartOcclusionEvidence.sanitized(receipt).has("coverControl"));
        row.put("picked",42);
        assertFalse(LimbusSmartOcclusionEvidence.capture(frame,request,wanted).has("coverControl"));
        row.put("picked",0);wanted.put("hitPath",new JSONArray().put("[Canvas]NetworkingUI(Clone)"));
        assertFalse(LimbusSmartOcclusionEvidence.capture(frame,request,wanted).has("coverControl"));
    }

    @Test public void orderedOcclusionRecordsClassificationNotLiveUiPathsOrText() throws Exception {
        String privateUi="fixture-private-ui-label";
        JSONObject selected=slot(11,"battle_smart_skill",110).put("path",new JSONArray().put("Battle").put(privateUi));
        JSONObject wanted=slot(12,"battle_smart_skill",210).put("hittable",false).put("hitSamples",99)
            .put("path",new JSONArray().put("Battle").put("OtherCard"))
            .put("centreHitPath",new JSONArray().put("Battle").put(privateUi).put("Text"))
            .put("hitPath",new JSONArray().put("[Canvas]NetworkingUI(Clone)").put(privateUi))
            .put("centreHitComponents",new JSONArray().put("UnityEngine.UI.Button").put(privateUi)
                .put("UnityEngine.UI.Button").put("another-private-component"));
        JSONObject row=new JSONObject().put("action",1).put("identity",10115).put("picked",11)
            .put("hand",new JSONArray().put(new JSONObject().put("id",11)).put(new JSONObject().put("id",12)));
        JSONObject frame=new JSONObject().put("hitTestTarget",12).put("generation",25).put("displayEpoch",3)
            .put("battle",new JSONObject().put("defenseSlots",new JSONArray().put(row)))
            .put("controls",new JSONArray().put(selected).put(wanted));
        JSONObject request=new JSONObject().put("purpose","battle_smart").put("control",12)
            .put("smartInput",new JSONObject().put("action",1).put("identity",10115).put("control",12));
        JSONObject result=LimbusSmartOcclusionEvidence.capture(frame,request,wanted);
        assertNotNull(result);
        assertEquals("same_slot_selected_card",result.getString("centreOwner"));
        assertEquals("network",result.getString("lastReportedOwner"));
        assertEquals("battle_smart_skill",result.getString("targetRole"));
        assertEquals(25,result.getLong("generation"));assertEquals(3,result.getLong("displayEpoch"));
        assertTrue(result.getBoolean("slotMatches"));assertFalse(result.getBoolean("hittable"));
        assertEquals(32,result.getInt("hitSamples"));
        JSONArray components=result.getJSONArray("centreComponents");
        assertEquals(2,components.length());assertEquals("UnityEngine.UI.Button",components.getString(0));
        assertEquals("other",components.getString(1));
        assertFalse(result.toString().contains(privateUi));assertFalse(result.has("hitPath"));
        JSONObject exported=LimbusSmartOcclusionEvidence.sanitized(result.put("rawText",privateUi)
            .put("targetRole",privateUi).put("centreOwner",privateUi).put("hitSamples",-9));
        assertFalse(exported.toString().contains(privateUi));
        assertEquals("other",exported.getString("targetRole"));assertEquals("other",exported.getString("centreOwner"));
        assertEquals(0,exported.getInt("hitSamples"));
    }

    @Test public void occlusionClassificationDoesNotClaimAnAmbiguousOrUnprobedSlot() throws Exception {
        JSONObject picked=slot(11,"battle_smart_skill",110).put("path",new JSONArray().put("CardA"));
        JSONObject wanted=slot(12,"battle_smart_skill",210).put("hittable",false)
            .put("centreHitPath",new JSONArray().put("CardA").put("Child"));
        JSONObject row=new JSONObject().put("action",1).put("identity",10115).put("picked",11)
            .put("hand",new JSONArray().put(new JSONObject().put("id",11)));
        JSONObject battle=new JSONObject().put("defenseSlots",new JSONArray().put(row));
        JSONObject frame=new JSONObject().put("hitTestTarget",12).put("battle",battle)
            .put("controls",new JSONArray().put(picked).put(wanted));
        JSONObject request=new JSONObject().put("purpose","battle_smart").put("control",12)
            .put("smartInput",new JSONObject().put("action",1).put("identity",10115).put("control",12));
        assertEquals("same_slot_selected_card",LimbusSmartOcclusionEvidence.capture(frame,request,wanted).getString("centreOwner"));
        battle.getJSONArray("defenseSlots").put(new JSONObject(row.toString()));
        JSONObject uncertain=LimbusSmartOcclusionEvidence.capture(frame,request,wanted);
        assertFalse(uncertain.getBoolean("slotMatches"));
        assertEquals("other_battle_control",uncertain.getString("centreOwner"));
        battle.put("defenseSlots",new JSONArray().put(row));
        frame.getJSONArray("controls").put(new JSONObject(picked.toString()).put("id",99));
        assertEquals("ambiguous",LimbusSmartOcclusionEvidence.capture(frame,request,wanted).getString("centreOwner"));
        frame.put("hitTestTarget",13);
        assertNull(LimbusSmartOcclusionEvidence.capture(frame,request,wanted));
        frame.put("hitTestTarget",12);wanted.put("hittable",true);
        assertNull(LimbusSmartOcclusionEvidence.capture(frame,request,wanted));
        wanted.remove("hittable");
        assertNull(LimbusSmartOcclusionEvidence.capture(frame,request,wanted));
    }

    private JSONObject fixedCase(String stage) throws Exception {
        boolean target=stage.equals("target"), equipped=!stage.equals("open");
        int control=target?402:equipped?201:101;
        JSONObject hit=slot(control,target?"battle_defense_target":equipped?"battle_defense_skill":"battle_defense_portrait",34);
        JSONObject row=new JSONObject().put("action",1).put("identity",10115).put("unit",101)
            .put("playable",true).put("equipped",equipped).put("selectedDefense",target)
            .put("picked",target?201:11).put("targetAction",target?0:52).put("portrait",101).put("defense",201);
        JSONObject b=new JSONObject().put("active",true).put("supported",true).put("turnKnown",true)
            .put("tactics",true).put("defenseComplete",true).put("focused",true).put("firstRound",true)
            .put("controllerId",34).put("round",1).put("slotCount",1).put("selectedAll",!target)
            .put("defenseSlots",new JSONArray().put(row)).put("defenseTargets",new JSONArray()
                .put(new JSONObject().put("action",52).put("control",402)));
        JSONObject input=new JSONObject().put("stage",stage).put("waiting","round:1:"+stage)
            .put("action",1).put("unit",101).put("identity",10115).put("picked",row.getInt("picked"))
            .put("equipped",equipped).put("selectedDefense",target).put("fromTarget",row.getInt("targetAction"))
            .put("control",control).put("target",target?52:0);
        JSONObject task=new JSONObject().put("battleOptions",new JSONObject().put("firstRoundDefense",true))
            .put("defenseWaiting",input.getString("waiting")).put("defenseInput",new JSONObject(input.toString()));
        JSONObject request=new JSONObject().put("purpose","battle_defense").put("control",control)
            .put("battleController",34).put("battleRound",1).put("defenseInput",input);
        return new JSONObject().put("task",task).put("frame",new JSONObject().put("battle",b))
            .put("request",request).put("hit",hit);
    }

    private boolean matchesFixed(JSONObject c) throws Exception {
        return LimbusSmartInput.matchesFixed(c.getJSONObject("task"),c.getJSONObject("frame"),
            c.getJSONObject("request"),c.getJSONObject("hit"));
    }

    @Test public void fixedDefenseRechecksEverySlotIdentityAndPolicyBeforeDown() throws Exception {
        for(String stage:new String[]{"open","card"}) {
            JSONObject c=fixedCase(stage), task=c.getJSONObject("task"), frame=c.getJSONObject("frame");
            JSONObject request=c.getJSONObject("request"), hit=c.getJSONObject("hit"), b=frame.getJSONObject("battle");
            JSONObject row=b.getJSONArray("defenseSlots").getJSONObject(0);
            assertTrue(matchesFixed(c));
            for(String key:new String[]{"identity","unit","picked","targetAction","action"}) {
                int old=row.getInt(key);row.put(key,old+1);
                assertFalse(key,matchesFixed(c));row.put(key,old);
            }
            row.put("selectedDefense",true);assertFalse(matchesFixed(c));row.put("selectedDefense",false);
            row.put("equipped",!row.getBoolean("equipped"));assertFalse(matchesFixed(c));
            row.put("equipped",!row.getBoolean("equipped"));
            row.put("unableToAct",true);assertFalse(matchesFixed(c));row.remove("unableToAct");
            row.put("playable",false);assertFalse(matchesFixed(c));row.put("playable",true);
            for(String key:new String[]{"truncated","touchActive","displayTransition"}) {
                frame.put(key,true);assertFalse(key,matchesFixed(c));frame.remove(key);
            }
            b.put("round",2);assertFalse(matchesFixed(c));b.put("round",1);
            b.put("controllerId",35);assertFalse(matchesFixed(c));b.put("controllerId",34);
            b.put("defenseComplete",false);assertFalse(matchesFixed(c));b.put("defenseComplete",true);
            b.put("defenseSlots",new JSONArray().put(row).put(new JSONObject(row.toString()))).put("slotCount",2);
            assertFalse(matchesFixed(c));b.put("defenseSlots",new JSONArray().put(row)).put("slotCount",1);
            String role=hit.getString("role");hit.put("role","battle_defense_target");
            assertFalse(matchesFixed(c));hit.put("role",role);
            request.getJSONObject("defenseInput").put("identity",10116);assertFalse(matchesFixed(c));
            request.getJSONObject("defenseInput").put("identity",10115);
            task.put("defenseWaiting","different");assertFalse(matchesFixed(c));
            task.put("defenseWaiting",task.getJSONObject("defenseInput").getString("waiting"));
            JSONObject opts=task.getJSONObject("battleOptions");
            opts.put("firstRoundDefense",false);assertFalse(matchesFixed(c));
            opts.put("soloDefenseTurns",1);assertTrue(matchesFixed(c));
            task.put("soloDefenseUsed",1);assertFalse(matchesFixed(c));task.put("soloDefenseUsed",0);
            opts.put("smart",new JSONObject().put("enabled",true).put("guardTurns",-1));
            assertFalse(matchesFixed(c));opts.remove("smart");
            assertTrue(matchesFixed(c));
        }
    }

    @Test public void fixedTargetCompletesOnlyItsPendingUnlinkedGuardAndNeverRedirects() throws Exception {
        JSONObject c=fixedCase("target"), task=c.getJSONObject("task"), frame=c.getJSONObject("frame");
        JSONObject b=frame.getJSONObject("battle"), input=c.getJSONObject("request").getJSONObject("defenseInput");
        JSONObject row=b.getJSONArray("defenseSlots").getJSONObject(0);
        assertTrue(matchesFixed(c));
        row.put("targetAction",52);assertFalse(matchesFixed(c));row.put("targetAction",0);
        b.put("selectedAll",true);assertFalse(matchesFixed(c));b.put("selectedAll",false);
        b.put("focused",false);assertFalse(matchesFixed(c));b.put("focused",true);
        JSONObject target=b.getJSONArray("defenseTargets").getJSONObject(0);
        target.put("action",53);assertFalse(matchesFixed(c));target.put("action",52);
        target.put("control",403);assertFalse(matchesFixed(c));target.put("control",402);
        b.getJSONArray("defenseTargets").put(new JSONObject(target.toString()));assertFalse(matchesFixed(c));
        b.put("defenseTargets",new JSONArray().put(target));
        input.put("target",53);assertFalse(matchesFixed(c));input.put("target",52);
        task.put("mirrorGuide","Rabbit");assertFalse(matchesFixed(c));
        task.put("egoIntent",new JSONObject());assertTrue(matchesFixed(c));
    }

    @Test public void repairCannotReachDownAfterTheGuardOrTheTargetChanges() throws Exception {
        JSONObject source=slot(-13,"battle_defense_skill",34), dest=slot(402,"battle_defense_target",350);
        JSONObject row=new JSONObject().put("action",1).put("identity",10115).put("playable",true)
            .put("equipped",true).put("defense",-13).put("picked",0).put("targetAction",0);
        JSONObject battle=new JSONObject().put("tactics",true).put("active",true).put("focused",true)
            .put("supported",true).put("turnKnown",true).put("controllerId",34).put("round",2)
            .put("slotCount",1).put("selectedAll",false).put("guardDrawing",false)
            .put("defenseComplete",true).put("defenseSlots",new JSONArray().put(row))
            .put("defenseTargets",new JSONArray().put(new JSONObject().put("action",52).put("control",402)));
        JSONObject f=new JSONObject().put("width",800).put("height",600).put("battle",battle)
            .put("controls",new JSONArray().put(source).put(dest)).put("hitTestTarget",-13).put("hitTestEnd",402);
        JSONObject input=new JSONObject().put("stage","card").put("action",1).put("identity",10115)
            .put("skill",0).put("control",-13).put("slotEnd",402).put("target",52).put("picked",0)
            .put("repairLink",true);
        JSONObject task=new JSONObject().put("smartInput",new JSONObject(input.toString()))
            .put("battleOptions",new JSONObject().put("smart",new JSONObject().put("enabled",true)));
        JSONObject request=new JSONObject().put("smartInput",input).put("purpose","battle_smart")
            .put("control",-13).put("slotEnd",402).put("battleController",34).put("battleRound",2);
        assertTrue(LimbusSmartInput.matches(task,f,request,source));
        assertSame(dest,LimbusSmartInput.linkEndpoint(f,request));
        for (String flag:new String[]{"guardDrawing","selectedAll"}) {
            battle.put(flag,true);
            assertNull(LimbusSmartInput.linkEndpoint(f,request));
            battle.put(flag,false);
        }
        row.put("targetAction",52);
        assertFalse(LimbusSmartInput.matches(task,f,request,source));
        row.put("targetAction",0).put("selectedDefense",true);
        assertNull(LimbusSmartInput.linkEndpoint(f,request));
        row.put("selectedDefense",false).put("equipped",false);
        assertNull(LimbusSmartInput.linkEndpoint(f,request));
        row.put("equipped",true);
        input.remove("repairLink");
        assertFalse(LimbusSmartInput.matches(task,f,request,source));
        assertNull(LimbusSmartInput.linkEndpoint(f,request));
    }

    @Test public void acceptsOnlyThePlannedFreshPairAndChecksBothHitResults() throws Exception {
        JSONObject source=slot(-12,"battle_smart_skill",34), dest=slot(402,"battle_defense_target",350);
        JSONObject card=new JSONObject().put("skill",1011503).put("id",-12);
        JSONObject row=new JSONObject().put("action",1).put("identity",10115).put("playable",true)
            .put("picked",11).put("hand",new JSONArray().put(card));
        JSONObject aim=new JSONObject().put("action",52).put("control",402);
        JSONObject battle=new JSONObject().put("tactics",true).put("active",true).put("focused",true)
            .put("supported",true).put("turnKnown",true).put("controllerId",34).put("round",2)
            .put("defenseComplete",true).put("defenseSlots",new JSONArray().put(row))
            .put("defenseTargets",new JSONArray().put(aim));
        JSONObject f=new JSONObject().put("width",800).put("height",600).put("battle",battle)
            .put("controls",new JSONArray().put(source).put(dest)).put("hitTestTarget",-12).put("hitTestEnd",402);
        JSONObject input=new JSONObject().put("stage","card").put("action",1).put("identity",10115)
            .put("skill",1011503).put("control",-12).put("slotEnd",402).put("target",52).put("picked",11);
        JSONObject task=new JSONObject().put("smartInput",new JSONObject(input.toString()))
            .put("battleOptions",new JSONObject().put("smart",new JSONObject().put("enabled",true)));
        JSONObject request=new JSONObject().put("smartInput",input).put("purpose","battle_smart")
            .put("control",-12).put("slotEnd",402).put("battleController",34).put("battleRound",2);
        assertTrue(LimbusSmartInput.matches(task,f,request,source));
        assertSame(dest,LimbusSmartInput.linkEndpoint(f,request));
        assertNull(LimbusEgoInput.linkEndpoint(f,request));
        dest.put("hittable",false);
        assertNull(LimbusSmartInput.linkEndpoint(f,request));
        dest.put("hittable",true);
        assertNull(LimbusSmartInput.linkEndpoint(f.put("hitTestEnd",301),request));
        f.put("hitTestEnd",402);
        for (String key : new String[]{"truncated","displayTransition","touchActive"}) {
            assertNull(LimbusSmartInput.linkEndpoint(f.put(key,true),request));
            f.remove(key);
        }
        assertFalse(LimbusSmartInput.matches(task,f,request.put("slotEnd",403),source));
        request.put("slotEnd",402);
        input.put("slotEnd",404);
        assertFalse(LimbusSmartInput.matches(task,f,request,source));
        input.put("slotEnd",402);
        card.put("skill",1011501);
        assertFalse(LimbusSmartInput.matches(task,f,request,source));
        card.put("skill",1011503);
        battle.put("focused",false);
        assertFalse(LimbusSmartInput.matches(task,f,request,source));
        battle.put("focused",true);
        battle.getJSONArray("defenseTargets").put(new JSONObject(aim.toString()));
        assertNull(LimbusSmartInput.linkEndpoint(f,request));
    }
    @Test public void guardPairRevalidatesTheOriginalCardIdentityAndBothLiveControls() throws Exception {
        JSONObject source=slot(-13,"battle_defense_skill",34), dest=slot(402,"battle_defense_target",350);
        JSONObject card=new JSONObject().put("id",11).put("skill",1011501);
        JSONObject row=new JSONObject().put("action",1).put("identity",10115).put("unit",101)
            .put("playable",true).put("equipped",true).put("defense",-13).put("picked",11)
            .put("targetAction",52).put("hand",new JSONArray().put(card));
        JSONObject target=new JSONObject().put("action",52).put("control",402);
        JSONObject battle=new JSONObject().put("active",true).put("supported",true).put("tactics",true)
            .put("focused",true).put("turnKnown",true).put("controllerId",34).put("round",2)
            .put("defenseComplete",true).put("slotCount",1).put("selectedAll",true).put("guardDrawing",false)
            .put("defenseSlots",new JSONArray().put(row)).put("defenseTargets",new JSONArray().put(target));
        JSONObject frame=new JSONObject().put("width",800).put("height",600).put("battle",battle)
            .put("controls",new JSONArray().put(source).put(dest)).put("hitTestTarget",-13).put("hitTestEnd",402);
        JSONObject input=new JSONObject().put("stage","card").put("action",1).put("identity",10115)
            .put("control",-13).put("slotEnd",402).put("target",52).put("skill",0).put("picked",11)
            .put("guardPair",true).put("fromTarget",52).put("fromSkill",1011501);
        JSONObject task=new JSONObject().put("smartInput",new JSONObject(input.toString()))
            .put("battleOptions",new JSONObject().put("smart",new JSONObject().put("enabled",true)));
        JSONObject request=new JSONObject().put("purpose","battle_smart").put("control",-13).put("slotEnd",402)
            .put("battleController",34).put("battleRound",2).put("smartInput",input);
        assertTrue(LimbusSmartInput.matches(task,frame,request,source));
        assertSame(dest,LimbusSmartInput.linkEndpoint(frame,request));
        // Position changes are acceptable only after both controls are re-hit in this frame.
        dest.put("x",450);
        assertSame(dest,LimbusSmartInput.linkEndpoint(frame,request));
        frame.put("hitTestEnd",403);
        assertNull(LimbusSmartInput.linkEndpoint(frame,request));
        frame.put("hitTestEnd",402);
        row.put("selectedDefense",true);
        assertFalse(LimbusSmartInput.canLink(frame,input)); row.remove("selectedDefense");
        row.put("playable",false);
        assertFalse(LimbusSmartInput.canLink(frame,input)); row.put("playable",true);
        row.put("identity",10215);
        assertFalse(LimbusSmartInput.canLink(frame,input)); row.put("identity",10115);
        row.put("defense",-14);
        assertFalse(LimbusSmartInput.canLink(frame,input)); row.put("defense",-13);
        row.put("targetAction",53);
        assertFalse(LimbusSmartInput.canLink(frame,input)); row.put("targetAction",52);
        row.put("picked",12);
        assertFalse(LimbusSmartInput.canLink(frame,input)); row.put("picked",11);
        card.put("skill",1011502);
        assertFalse(LimbusSmartInput.canLink(frame,input)); card.put("skill",1011501);
        target.put("control",403);
        assertFalse(LimbusSmartInput.canLink(frame,input)); target.put("control",402);
        source.put("role","battle_defense_target");
        assertFalse(LimbusSmartInput.canLink(frame,input)); source.put("role","battle_defense_skill");
        dest.put("enabled",false);
        assertFalse(LimbusSmartInput.canLink(frame,input)); dest.put("enabled",true);
        battle.put("guardDrawing",true);
        assertFalse(LimbusSmartInput.canLink(frame,input)); battle.put("guardDrawing",false);
        frame.put("touchActive",true);
        assertFalse(LimbusSmartInput.canLink(frame,input)); frame.remove("touchActive");
        battle.put("round",3);
        assertFalse(LimbusSmartInput.matches(task,frame,request,source)); battle.put("round",2);
        battle.put("defenseTargets",new JSONArray().put(target).put(new JSONObject(target.toString())));
        assertFalse(LimbusSmartInput.canLink(frame,input));
        battle.put("defenseTargets",new JSONArray().put(target));
        assertTrue(LimbusSmartInput.canLink(frame,input));
    }

    @Test public void startGuardProofRejectsChangedOrIncompleteDefenseAndExactTarget() throws Exception {
        JSONObject row=new JSONObject().put("action",1).put("identity",10115).put("unit",101)
            .put("selectedDefense",true).put("targetAction",52).put("evade",true);
        JSONObject b=new JSONObject().put("focused",true).put("selectedAll",true)
            .put("defenseComplete",true).put("guardDrawing",false).put("slotCount",1)
            .put("defenseSlots",new JSONArray().put(row));
        JSONArray proof=new JSONArray().put(new JSONObject().put("action",1).put("identity",10115)
            .put("unit",101).put("target",52).put("evade",true));
        assertTrue(LimbusSmartInput.guardsMatch(b,proof));
        row.put("selectedDefense",false);
        assertFalse(LimbusSmartInput.guardsMatch(b,proof)); row.put("selectedDefense",true);
        row.put("identity",10116);
        assertFalse(LimbusSmartInput.guardsMatch(b,proof)); row.put("identity",10115);
        row.put("unit",102);
        assertFalse(LimbusSmartInput.guardsMatch(b,proof)); row.put("unit",101);
        row.put("targetAction",53);
        assertFalse(LimbusSmartInput.guardsMatch(b,proof)); row.put("targetAction",52);
        row.put("evade",false);
        assertFalse(LimbusSmartInput.guardsMatch(b,proof)); row.put("evade",true);
        b.put("defenseSlots",new JSONArray());
        assertFalse(LimbusSmartInput.guardsMatch(b,proof));
        b.put("defenseSlots",new JSONArray().put(row).put(new JSONObject(row.toString()))).put("slotCount",2);
        assertFalse(LimbusSmartInput.guardsMatch(b,proof));
        b.put("slotCount",1).put("defenseSlots",new JSONArray().put(row)).put("guardDrawing",true);
        assertFalse(LimbusSmartInput.guardsMatch(b,proof));
        b.put("guardDrawing",false).put("selectedAll",false);
        assertFalse(LimbusSmartInput.guardsMatch(b,proof));
    }

    @Test public void snapshotBindsEachGuardAndRejectsEmptyOrUnidentifiedProof() throws Exception {
        JSONObject guard=new JSONObject().put("action",1).put("identity",10115).put("unit",101)
            .put("selectedDefense",true).put("targetAction",52).put("evade",true);
        JSONObject attack=new JSONObject().put("action",2).put("identity",10201).put("unit",102)
            .put("selectedDefense",false).put("targetAction",53);
        JSONObject b=new JSONObject().put("focused",true).put("selectedAll",true)
            .put("defenseComplete",true).put("guardDrawing",false).put("slotCount",2)
            .put("defenseSlots",new JSONArray().put(guard).put(attack));
        JSONArray snapshot=LimbusSmartInput.guardSnapshot(b);
        assertEquals(1,snapshot.length());
        JSONObject saved=snapshot.getJSONObject(0);
        assertEquals(1,saved.getInt("action"));
        assertEquals(10115,saved.getInt("identity"));
        assertEquals(101,saved.getInt("unit"));
        assertEquals(52,saved.getInt("target"));
        assertTrue(saved.getBoolean("evade"));
        assertTrue(LimbusSmartInput.guardsMatch(b,snapshot));
        assertFalse(LimbusSmartInput.guardsMatch(b,new JSONArray().put(saved).put(new JSONObject(saved.toString()))));
        guard.put("targetAction",0);
        assertFalse(LimbusSmartInput.guardsMatch(b,snapshot));
        assertFalse(LimbusSmartInput.guardsMatch(b,LimbusSmartInput.guardSnapshot(b)));
        guard.put("targetAction",53);
        assertFalse(LimbusSmartInput.guardsMatch(b,snapshot));
        assertEquals(52,saved.getInt("target")); // No alias back to mutable live rows.
        guard.put("targetAction",52);
        assertFalse(LimbusSmartInput.guardsMatch(b,new JSONArray()));
        assertFalse(LimbusSmartInput.guardsMatch(b,new JSONArray().put(new JSONObject().put("action",1))));
        assertFalse(LimbusSmartInput.guardsMatch(b,new JSONArray().put(new JSONObject().put("action",0).put("identity",10115))));
        b.put("focused",false);
        snapshot=LimbusSmartInput.guardSnapshot(b);
        assertFalse(snapshot.getJSONObject(0).has("target"));
        assertTrue(LimbusSmartInput.guardsMatch(b,snapshot));
    }

}
