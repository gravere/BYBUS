package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusHelmCapture
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class HelmSceneTest {
    private val global = SmartPolicy(true, listOf(SmartRule(move=SmartMove.First)))
    private val rail = SmartPolicy(true, listOf(SmartRule(move=SmartMove.Second, wave=SmartWave.Final,
        threat=SmartThreat.Shielded, targetEffect="Rupture", targetStacks=3)))
    private val mapping = SmartPolicy(true, emptyList(), guardTurns=2)
    private val mirror = SmartPolicy(true, emptyList(), guardTurns=1)
    private val floor = SmartPolicy(true, emptyList(), guardTurns=-1)
    private val team = global.copy(scenes=mapOf(SmartVenue.Railway to rail, SmartVenue.Mapping to mapping,
        SmartVenue.Mirror to mirror),floors=mapOf(4 to floor))
    private val ids = (1..6).map{10001+100*it}
    private fun state(policy:SmartPolicy=global) = JSONObject().put("smartOnly",true)
        .put("battleOptions",CruiseBattleOptions(smart=policy).json())
        .put("autoHelmTeam",true).put("helmGlobal",policy.json())
    private fun profile(policy:SmartPolicy=team):AutomationProfile {
        val original=CruiseTestTeams.imported()
        return AutomationProfile("id","测试队",original.kind,1,
            original.data.put(CruiseTeams.IMPORT_HELM,policy.json()),emptyList())
    }
    private fun frame(people:List<Int> = ids, controller:Int=17, stage:String="RAILWAY_DUNGEON"):CruiseFrame{
        val slots=people.mapIndexed{i,id->JSONObject().put("action",10+i).put("identity",id).put("unit",id+1)}
        val b=JSONObject().put("active",true).put("turnKnown",true).put("round",1)
            .put("stageType",stage).put("controllerId",controller).put("tactics",true)
            .put("defenseComplete",true).put("defenseSlots",JSONArray(slots)).put("slotCount",slots.size)
        return CruiseFrame(12,5,3000,1600,720,emptyList(),"Battle",JSONObject().put("battle",b))
    }
    private fun smart(s:JSONObject)=SmartBattle.explicit(s).smart

    @Test fun explicitScenesAndOutsideUseTypedStageOnly(){
        val cases=mapOf("RAILWAY_DUNGEON" to SmartVenue.Railway,"BOSS_RAID" to SmartVenue.Mapping,
            "STORY_MIRROR_DUNGEON" to SmartVenue.Story,"NORMAL_BATTLE" to SmartVenue.Story,
            "STORY_DUNGEON" to SmartVenue.Story,"PROJECT_GS" to SmartVenue.Event,
            "EVENT_DAWN_OF_GREEN" to SmartVenue.Event,"THREAD_DUNGEON" to SmartVenue.Daily,
            "EXP_DUNGEON" to SmartVenue.Daily,"MIRROR_DUNGEON" to SmartVenue.Mirror)
        for((type,venue) in cases){
            val b=JSONObject().put("stageType",type)
            assertEquals(venue,HelmScene.of(b))
            assertEquals(venue!=SmartVenue.Mirror,SmartVenue.Outside.accepts(b))
        }
        assertNull(HelmScene.of(JSONObject().put("title","映射战斗")))
    }

    @Test fun floorThenSceneThenCommonNeverCarriesRailwayIntoRaid(){
        val s=state(team)
        fun select(type:String,n:Int=-1):SmartPolicy{
            val b=JSONObject().put("stageType",type).put("guardFloorIndex",n)
            assertTrue(HelmFloor.select(s,b))
            return smart(s)
        }
        assertEquals(rail,select("RAILWAY_DUNGEON"))
        assertEquals(mapping,select("BOSS_RAID"))
        assertEquals(global,select("NEW_MECHANIC"))
        assertEquals(floor,select("MIRROR_DUNGEON",3))
        assertEquals(mirror,select("MIRROR_DUNGEON",4))
        assertEquals(global,select("NORMAL_BATTLE"))
        assertEquals(rail,select("RAILWAY_DUNGEON"))
        assertEquals(floor,HelmFloor.deployment(s.put("mirrorFloor",3)).smart)
        assertEquals(mirror,HelmFloor.deployment(s.put("mirrorFloor",0)).smart)
    }

    @Test fun unknownSceneAndMissingStageCannotStealAnIssuedCommand(){
        val s=state(team.copy(floors=emptyMap()))
        val b=JSONObject().put("controllerId",6).put("stageType","BOSS_RAID")
        assertTrue(HelmFloor.select(s,b))
        b.remove("stageType")
        assertTrue(HelmFloor.select(s,b))
        assertEquals(mapping,smart(s))
        b.put("controllerId",7)
        s.put("egoIntent",JSONObject())
        assertFalse(HelmFloor.select(s,b))
        assertEquals(mapping,smart(s))
        s.remove("egoIntent")
        assertTrue(HelmFloor.select(s,b))
        assertEquals(global,smart(s))
    }

    @Test fun autoReadsOnceDeduplicatesSpeedSlotsAndPinsUntilNextBattle(){
        val s=state()
        var reads=0
        val f=frame(ids.reversed()+ids.first())
        HelmRecognition.prepare(s,f){reads++;listOf(profile())}
        assertEquals("测试队",s.getString("helmMatchName"))
        assertEquals(team,smart(s))
        assertTrue(HelmFloor.select(s,f.raw.getJSONObject("battle")))
        assertEquals(rail,smart(s))
        HelmRecognition.prepare(s,frame(ids.drop(1))){reads++;emptyList()}
        assertEquals(1,reads)
        assertEquals(rail,smart(s))
        assertEquals("折射轨道",CruiseProgress.uiSnapshot(s).optString("helmSceneName"))
        StandaloneHelm.retire(s)
        assertFalse(s.has("helmMatchName"))
        assertEquals(global,smart(s))
        HelmRecognition.prepare(s,frame(controller=18)){reads++;emptyList()}
        assertEquals(2,reads)
        assertEquals(global,smart(s))
    }

    @Test fun incompleteHandsDisabledSwitchTasksAndInflightInputsNeverLoadTheLibrary(){
        val f=frame()
        val s=state()
        var loads=0
        fun check(v:JSONObject){HelmRecognition.prepare(v,f){loads++;listOf(profile())}}
        check(state().put("autoHelmTeam",false))
        check(state().put("plan",JSONObject()))
        check(state().put("pending",JSONObject()))
        val b=f.raw.getJSONObject("battle")
        b.put("defenseComplete",false)
        check(s)
        b.put("defenseComplete",true).put("slotCount",9)
        check(s)
        b.put("slotCount",6)
        val first=b.getJSONArray("defenseSlots").getJSONObject(0)
        first.put("identity",0)
        check(s)
        assertEquals(0,loads)
        first.put("identity",ids.first())
        check(s)
        assertEquals(1,loads)
        assertEquals(team,smart(s))
    }

    @Test fun unresolvedDuplicateFollowDisabledOrDifferentIdentityKeepsGlobal(){
        val follow=profile()
        follow.configuration.put("_bybus_team_plan",JSONObject().put("battleOptions",
            CruiseBattleOptions(smart=team,helmMode=HelmMode.Follow).json()))
        val changed=profile()
        changed.configuration.put(CruiseTeamChanges.SAVED,JSONObject())
        for(library in listOf(listOf(profile(),profile().copy(id="b")),listOf(follow),listOf(changed),
            listOf(profile(team.copy(enabled=false))),emptyList())){
            val s=state()
            HelmRecognition.prepare(s,frame()){library}
            assertEquals(global,smart(s))
            assertFalse(s.has("helmMatchName"))
        }
        for(people in listOf(ids.dropLast(1),ids.dropLast(1)+10602,ids+10701)){
            val s=state()
            HelmRecognition.prepare(s,frame(people)){listOf(profile())}
            assertEquals(global,smart(s))
        }
    }

    @Test fun explicitSoloOrderIsAuthoritativeAndOnlySmartRulesTravel(){
        val p=profile()
        val config=CruiseSinners.set(p.configuration,listOf(2))
        config.put("_bybus_team_plan",JSONObject().put("battleOptions",CruiseBattleOptions(
            firstRoundDefense=true,smart=team,helmMode=HelmMode.Local,accelerateEgo=true,
            egoRules=listOf(CruiseEgoRule(10101,20107))).json()))
        val s=state()
        HelmRecognition.prepare(s,frame(listOf(10301,10301))){listOf(p.copy(configuration=config))}
        assertEquals(CruiseBattleOptions(smart=team),SmartBattle.explicit(s))
        assertFalse(s.has("plan"))
    }

    @Test fun scopedMechanismSelectsSecondSkillOnlyAgainstMatchingShieldAndEffect(){
        val b=frame(listOf(10101)).raw.getJSONObject("battle")
        val slot=b.getJSONArray("defenseSlots").getJSONObject(0)
        val status=JSONObject().put("key","Rupture").put("stack",3)
        val enemy=JSONObject().put("action",77).put("effects",JSONArray().put(status))
        b.put("focused",true).put("waves",2).put("waveIndex",1).put("defenseTargets",JSONArray().put(enemy))
        slot.put("targetAction",77).put("targetShield",2).put("playable",true).put("hp",80)
            .put("maxHp",100).put("sanity",20).put("picked",11).put("portrait",101).put("defense",201)
            .put("hand",JSONArray((1..2).map{tier->JSONObject().put("id",10+tier).put("tier",tier)
                .put("skill",1010100+tier).put("power",tier*2).put("coins",tier).put("scale",2).put("color",1)}))
        assertEquals(1010102,SmartPlanner.plan(b,rail).single().skill)
        status.put("stack",2)
        assertTrue(SmartPlanner.plan(b,rail).isEmpty())
        status.put("stack",3)
        enemy.put("action",78)
        assertTrue(SmartPlanner.plan(b,rail).isEmpty())
        enemy.put("action",77)
        slot.put("targetShield",0)
        assertTrue(SmartPlanner.plan(b,rail).isEmpty())
        slot.put("targetShield",2)
        b.put("waveIndex",0)
        assertTrue(SmartPlanner.plan(b,rail).isEmpty())
        b.put("waveIndex",1).put("focused",false)
        assertTrue(SmartPlanner.plan(b,rail).isEmpty())
    }

    @Test fun missingAndImpossibleWavesDoNotCountAsFirstOrLast(){
        val b=JSONObject()
        for(index in listOf(-1,2,999)){
            b.put("waves",2).put("waveIndex",index)
            assertEquals(listOf(SmartWave.Any),SmartWave.entries.filter{it.accepts(b)})
        }
        b.put("waveIndex",0).put("waves",1)
        assertTrue(SmartWave.First.accepts(b))
        assertTrue(SmartWave.Final.accepts(b))
        assertFalse(SmartWave.Later.accepts(b))
        b.put("waveIndex",1).put("waves",3)
        assertTrue(SmartWave.Later.accepts(b))
        assertFalse(SmartWave.Final.accepts(b))
    }

    @Test fun exactEnemyDefenseKindsDoNotUseTheActorsOwnMove(){
        val slot=JSONObject().put("evade",true).put("selectedDefense",true)
        val b=JSONObject().put("round",1)
        fun matches(t:SmartThreat)=SmartPlanner.matches(SmartRule(threat=t),slot,b,1,true,listOf(slot))
        assertFalse(matches(SmartThreat.Evading))
        slot.put("targetKind","GUARD")
        assertTrue(matches(SmartThreat.Guarding))
        assertFalse(matches(SmartThreat.Evading))
        slot.put("targetKind","EVADE")
        assertTrue(matches(SmartThreat.Evading))
        assertFalse(matches(SmartThreat.Guarding))
    }

    @Test fun independentTuningTakesLocalSceneAndRemoteNewScenes(){
        val base=global.copy(scenes=mapOf(SmartVenue.Railway to rail))
        val mine=base.copy(scenes=mapOf(SmartVenue.Railway to floor))
        val updated=team.copy(guardTurns=3)
        val result=HelmDefaults.merge(base,mine,updated)
        assertEquals(updated.copy(scenes=updated.scenes+(SmartVenue.Railway to floor)),result)
    }

    @Test fun ruleCodeKeepsNestedSettingsButNeverEnablesTheReceiver(){
        val code=CruiseShareCode.forClipboard(SmartRuleShare.export(team))
        assertEquals(team.copy(enabled=false),SmartRuleShare.preview(code,SmartPolicy()))
        assertEquals(team,SmartPolicy.parse(team.json()))
        assertFalse(global.needsSceneFormat())
        assertFalse(global.json().has("scenes"))
        assertTrue(team.needsSceneFormat())
        assertTrue(team.copy(scenes=emptyMap(),floors=mapOf(1 to rail)).needsSceneFormat())
        assertTrue(global.copy(scenes=mapOf(SmartVenue.Story to SmartPolicy(true,listOf(
            SmartRule(family=SmartFamily.Solo,soloUnstable=true))))).let{CruiseBattleOptions(smart=it).hasSoloUnstable()})
    }

    @Test fun fullTeamCodeSelectsImportedSceneWithoutChangingGlobalSettings(){
        val original=CruiseTestTeams.imported()
        val p=AutomationProfile("id","导出",original.kind,1,original.data,emptyList())
        fun export(policy:SmartPolicy):String {
            val opts=CruiseBattleOptions(smart=policy,helmMode=HelmMode.Local)
            return CruiseConfigExport.build(p,CruisePlanSettings(mirror=true,mirrorRuns=1,
                battleOptions=opts),"damage",false).text
        }
        val document=export(team)
        assertEquals(20,JSONObject(document).getInt("version"))
        assertTrue(JSONObject(export(global)).getInt("version")<20)
        val code=CruiseShareCode.forClipboard(CruiseShareCode.encode(document))
        assertTrue(code.startsWith("BYBUS-S1:"))
        val dir=Files.createTempDirectory("helm-scene").toFile()
        try {
            val store=AutomationStore(dir)
            val saved=store.import(AalcImport(JSONObject()).read(code.toByteArray()),forceNew=true)
            assertEquals(team,HelmDefaults.forTask(saved,CruiseBattleOptions(),global).smart)
            val s=state()
            val f=frame(stage="BOSS_RAID")
            HelmRecognition.prepare(s,f){store.profiles()}
            assertTrue(HelmFloor.select(s,f.raw.getJSONObject("battle")))
            assertEquals(mapping,smart(s))
            StandaloneHelm.retire(s)
            assertEquals(global,smart(s))
        } finally {dir.deleteRecursively()}
    }

    @Test fun malformedOrRecursiveSceneGraphsAreRejected(){
        for(key in listOf("floors","scenes")){
            val bad=team.json()
            bad.getJSONObject("scenes").getJSONObject("Railway").put(key,JSONObject())
            assertThrows(IllegalArgumentException::class.java){SmartPolicy.parse(bad)}
        }
        assertThrows(IllegalArgumentException::class.java){global.copy(scenes=mapOf(SmartVenue.Any to rail))}
        assertThrows(IllegalArgumentException::class.java){global.copy(floors=mapOf(2 to team))}
        assertThrows(IllegalArgumentException::class.java){SmartRule(targetStacks=4)}
        assertThrows(IllegalArgumentException::class.java){SmartRule(targetEffect="x",targetStacks=-1)}
    }

    @Test fun rulelessCommonPolicyStillRequestsBoardAndSceneForRecognition(){
        val basic=SmartPolicy(true,emptyList())
        assertEquals(0,LimbusHelmCapture.flags(JSONObject(),basic.json()))
        assertEquals(84,LimbusHelmCapture.flags(state(),basic.json()))
        val root=basic.copy(scenes=mapOf(SmartVenue.Story to rail))
        assertEquals(84,LimbusHelmCapture.flags(JSONObject(),root.json()))
        assertEquals(0,LimbusHelmCapture.flags(state(),root.copy(enabled=false).json()))
    }
}
