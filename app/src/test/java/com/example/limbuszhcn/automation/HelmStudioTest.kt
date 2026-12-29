package com.example.limbuszhcn.automation

import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HelmStudioTest {
    @Test fun showObservedBattleEvenWithOnlyGenericRulesAndExpireItWithItsOwner() {
        val state=JSONObject().put("status","running").put("smartOnly",true)
            .put("battleOptions",CruiseBattleOptions(smart=SmartPolicy(enabled=true)).json())
        val origin=state.getJSONObject("battleOptions")
        val frame=JSONObject().put("controllerId",51)
        for((type,venue) in mapOf(
            "MIRROR_DUNGEON" to SmartVenue.Mirror,"BOSS_RAID" to SmartVenue.Mapping,
            "RAILWAY_DUNGEON" to SmartVenue.Railway,"EXP_DUNGEON" to SmartVenue.Daily,
            "THREAD_DUNGEON" to SmartVenue.Daily,"STORY_MIRROR_DUNGEON" to SmartVenue.Story,
            "STORY_DUNGEON" to SmartVenue.Story,"NORMAL_BATTLE" to SmartVenue.Story,
            "PROJECT_GS" to SmartVenue.Event,"EVENT_DAWN_OF_GREEN" to SmartVenue.Event)) {
            assertTrue(HelmFloor.select(state,frame.put("stageType",type)))
            assertEquals(venue,CruiseProgress.currentScene(CruiseProgress.uiSnapshot(state)))
            assertTrue(HelmFloor.select(state,frame.put("stageType","")))
            assertEquals(venue,CruiseProgress.currentScene(state))
            assertSame(origin,state.getJSONObject("battleOptions"))
            assertFalse(state.has("helmBase"))
        }
        state.put("checkpoint",JSONObject().put("battle",52).put("battleActive",true))
        assertNull(CruiseProgress.currentScene(CruiseProgress.uiSnapshot(state)))
        state.remove("checkpoint")
        HelmFloor.select(state,frame.put("controllerId",52))
        assertNull(CruiseProgress.currentScene(state))
        HelmFloor.select(state,frame.put("stageType","BOSS_RAID"))
        assertNull(CruiseProgress.currentScene(state.put("status","waiting")))
        state.put("status","running")
        HelmFloor.select(state,frame.put("stageType","UNKNOWN"))
        assertNull(CruiseProgress.currentScene(state))
        HelmFloor.select(state,frame.put("stageType","BOSS_RAID"))
        HelmRecognition.retire(state)
        assertNull(CruiseProgress.currentScene(state))
    }


    @Test fun browsingIsReadOnlyAndResetOnlyTouchesTheCurrentScene() {
        val original=SmartPolicy(enabled=false,floors=mapOf(3 to SmartPolicy(enabled=true,guardTurns=2)))
        assertEquals(HelmScene.choices.toSet()+SmartVenue.Any,HelmStudioModel.scenes.toSet())
        assertEquals(HelmStudioModel.scenes.size,HelmStudioModel.titles.size)
        for(s in HelmStudioModel.scenes) {
            val p=HelmStudioModel.resolve(original,s)
            assertSame(original,HelmStudioModel.save(original,s,p))
        }
        val mode=SmartVenue.Mapping
        val local=HelmStudioModel.resolve(original,mode).copy(guardTurns=2)
        val changed=HelmStudioModel.save(original,mode,local)
        assertFalse(changed.enabled)
        assertTrue(changed.scenes.getValue(mode).enabled)
        assertEquals(original.floors,changed.floors)
        assertEquals(original,HelmStudioModel.reset(changed,mode))
        assertEquals(3,SmartFamily.entries.filter{it!=SmartFamily.Personal}.map{HelmStudioModel.group(it)}.toSet().size)
        val mirror=HelmStudioModel.save(changed,SmartVenue.Mirror,local.copy(guardTurns=5))
        val read=SmartPolicy.parse(mirror.copy(enabled=true).json())
        assertEquals(2,read.onFloor(3).guardTurns)
        assertEquals(5,read.onFloor(2).guardTurns)
        assertEquals(2,read.scenes.getValue(mode).guardTurns)
        assertEquals(0,read.guardTurns)
        assertTrue(read.scenes.values.all{it.scenes.isEmpty() && it.floors.isEmpty()})
    }

    @Test fun sceneOrderingPrioritisesRelevantTriggersWithoutRemovingAny() {
        for(scene in HelmStudioModel.scenes) {
            val visible=HelmStudioModel.threats(scene)
            assertEquals(SmartThreat.entries.toSet(),visible.toSet())
            assertEquals(SmartThreat.entries.size,visible.size)
            assertTrue(HelmStudioModel.includes(scene,SmartVenue.Any))
            assertTrue(HelmStudioModel.includes(scene,scene))
        }
        assertTrue(HelmStudioModel.includes(SmartVenue.Railway,SmartVenue.Outside))
        assertFalse(HelmStudioModel.includes(SmartVenue.Mirror,SmartVenue.Outside))
        assertFalse(HelmStudioModel.includes(SmartVenue.Mapping,SmartVenue.Story))
        assertEquals(SmartThreat.Shielded,HelmStudioModel.threats(SmartVenue.Mapping)[1])
        assertEquals(SmartThreat.Red,HelmStudioModel.threats(SmartVenue.Railway)[1])
    }

    @Test fun aUiCollectorSkipsIdenticalReadsButObservesEditsAndFileReplacement() {
        val dir=Files.createTempDirectory("bybus-ui")
        val file=dir.resolve("task")
        try {
            Files.write(file,byteArrayOf(97))
            val reader=CruiseUiReader(file)
            var reads=0
            fun get(old:JSONObject?)=reader.current(old){reads++;JSONObject().put("value",String(Files.readAllBytes(file)))}
            val first=get(null)
            repeat(9){assertSame(first,get(first))}
            assertEquals(1,reads)
            val catalog=CruiseUiReader(file,trackTask=false)
            val initial=catalog.current{JSONObject()}
            CruiseUiSignal.committed(JSONObject(),JSONObject())
            assertSame(initial,catalog.current{error("a task write must not reparse inventory")})
            val refreshed=get(first)
            assertNotSame(first,refreshed)
            assertEquals(2,reads)
            val temp=dir.resolve("new")
            Files.write(temp,byteArrayOf(98))
            Files.setLastModifiedTime(temp,java.nio.file.attribute.FileTime.fromMillis(
                Files.getLastModifiedTime(file).toMillis()+2000))
            Files.move(temp,file,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            assertEquals("b",get(refreshed)?.getString("value"))
            assertEquals(3,reads)
            assertNotSame(initial,catalog.current{JSONObject()})
            Files.delete(file)
            assertNull(catalog.current{null})
        } finally {
            Files.deleteIfExists(dir.resolve("new"));Files.deleteIfExists(file);Files.deleteIfExists(dir)
        }
    }
}
