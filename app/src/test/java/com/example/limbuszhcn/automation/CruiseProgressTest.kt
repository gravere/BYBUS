package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseProgressTest {
    private fun state() = JSONObject().put("status", "running").put("planStep", 0)
        .put("plan", CruisePlanSettings(mirror = true).plan().json()).put("label", "等待下个回合")
    private fun frame(floor: Int? = 2, pid: Int = 71) = CruiseFrame(pid, 2, 2000, 1200, 800,
        emptyList(), "event", JSONObject().put("models", JSONArray().apply {
            if (floor != null) put(JSONObject().put("type", "Dungeon.Mirror.MirrorDungeonUIManager")
                .put("running", true).put("floor", floor).put("floors", 5))
        }))

    @Test fun verifiedFloorSurvivesUiProjectionAndMissingSceneData() {
        val s = state()
        assertNull(CruiseProgress.location(s))
        CruiseProgress.observe(s, frame())
        CruiseProgress.observe(s, frame(null))
        assertEquals("镜像迷宫 · 第 3 层 / 共 5 层", CruiseProgress.location(CruiseProgress.uiSnapshot(s)))
        assertEquals(CruiseProgress.location(s), CruisePlanRunner.progress(CruiseProgress.uiSnapshot(s)))
    }

    @Test fun invalidFloorDoesNotBecomeFirstFloor() {
        for (floor in listOf(-1, 5, 99)) {
            val s = state(); CruiseProgress.observe(s, frame(floor))
            assertNull(CruiseProgress.location(s))
        }
    }

    @Test fun pausedTaskKeepsSavedLocationDespiteUserNavigation() {
        val s = state(); CruiseProgress.observe(s, frame())
        s.put("status", "paused"); CruiseProgress.observe(s, frame(3))
        assertTrue(CruiseProgress.notificationTitle(s).contains("已暂停 · 第 3 层"))
    }

    @Test fun otherTaskAndRestartCannotInheritMirrorLocation() {
        val s = state(); CruiseProgress.observe(s, frame())
        CruiseProgress.observe(s, frame(0, pid = 72))
        assertNull(CruiseProgress.location(s))
        CruiseProgress.observe(s, frame(0, pid = 72))
        assertNull(CruiseProgress.location(s))
        val next = state(); CruiseProgress.observe(next, frame())
        next.put("plan", CruisePlanSettings(daily = true).plan().json())
        assertNull(CruiseProgress.location(next))
    }

    @Test fun notificationChangesWhenOnlyFloorChanges() {
        val s = state(); CruiseProgress.observe(s, frame())
        val before = CruiseProgress.notificationKey(s)
        CruiseProgress.observe(s, frame(3))
        assertNotEquals(before, CruiseProgress.notificationKey(s))
        assertTrue(CruiseProgress.notificationTitle(s).contains("第 4 层"))
    }

    @Test fun extendedFloorsRemainVisibleInOverlayAndNotification() {
        val s = state().put("plan", CruisePlanSettings(mirror=true,hard=true,endFloor=15).plan().json())
        for (floor in listOf(9,10,14)) {
            val f=frame(floor).apply {raw.getJSONArray("models").getJSONObject(0).put("floors",15)}
            CruiseProgress.observe(s,f)
            val projected=CruiseProgress.uiSnapshot(s)
            assertEquals("镜像迷宫 · 第 ${floor+1} 层 / 共 15 层",CruiseProgress.location(projected))
            assertTrue(CruiseProgress.notificationTitle(projected).contains("第 ${floor+1} 层"))
        }
        val invalid=frame(15).apply {raw.getJSONArray("models").getJSONObject(0).put("floors",15)}
        CruiseProgress.observe(s,invalid)
        assertEquals(14,s.getInt("mirrorFloor"))
    }

    @Test fun battleDispatchStillCapturesFloor() {
        val s = state()
        val f = frame().apply { raw.put("battle", JSONObject().put("active", true)) }
        CruisePlanRunner.next(s, f, 2000)
        assertEquals("镜像迷宫 · 第 3 层 / 共 5 层", CruiseProgress.location(s))
    }
}
