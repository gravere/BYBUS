package com.example.limbuszhcn.automation

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseEntranceTargetsTest {
    private fun model(id: Int, phase: String = "Stage", selected: Any? = false) =
        JSONObject().put("type", "MainUI.LowerMenuButtonSlot").put("instance", id)
            .put("navigationPhase", phase).apply { selected?.let { put("navigationSelected", it) } }
    private fun raw(id: Int, reachable: Any? = true) = JSONObject().put("id", id).apply {
        reachable?.let { put("navigationReachable", it) }
    }
    private fun f(models: List<JSONObject>, raw: List<JSONObject>, controls: List<Int> = listOf(41, 7),
                  typed: Boolean = true): CruiseFrame =
        CruiseFrame(2, 5, 2000, 1000, 800,
            controls.map { CruiseControl(it, if (it == 7) "UI/LowerMenuButtonSlot (2)" else "UI/RenamedSlot", emptyList(), 100.0, 600.0) },
            "scene", JSONObject().put("navigationSchema", if (typed) 1 else 0)
                .put("models", JSONArray(models)).put("controls", JSONArray(raw)))

    @Test fun stageUsesBoundPhaseInsteadOfLegacyIndex() {
        val frame = f(listOf(model(41), model(7, "Lobby")), listOf(raw(41), raw(7)))
        assertEquals(41, CruiseEntranceTargets.bottomTab(frame, "Stage")?.id)
        assertEquals(7, CruiseEntranceTargets.bottomTab(frame, "Lobby")?.id)
    }
    @Test fun duplicateModelsOrRaycastWitnessesAreAmbiguous() {
        assertNull(CruiseEntranceTargets.bottomTab(f(listOf(model(41), model(7)), listOf(raw(41), raw(7))), "Stage"))
        assertNull(CruiseEntranceTargets.bottomTab(f(listOf(model(41)), listOf(raw(41), raw(41))), "Stage"))
        assertNull(CruiseEntranceTargets.bottomTab(f(listOf(model(41)), listOf(raw(41)), listOf(41, 41)), "Stage"))
    }
    @Test fun hitProofMustBePositiveNativeAndControlStillPresent() {
        for (unproven in listOf(false, null, "true"))
            assertNull(CruiseEntranceTargets.bottomTab(f(listOf(model(41)), listOf(raw(41, unproven))), "Stage"))
        assertNull(CruiseEntranceTargets.bottomTab(f(listOf(model(41)), listOf(raw(41)), listOf(7)), "Stage"))
    }
    @Test fun selectedOrUnknownStateNeverEnqueuesTabInput() {
        for (unknown in listOf(null, "false", true))
            assertNull(CruiseEntranceTargets.bottomTab(f(listOf(model(41, selected = unknown)), listOf(raw(41))), "Stage"))
        assertTrue(CruiseEntranceTargets.selected(f(listOf(model(41, selected = true)), listOf(raw(41))), "Stage"))
        assertFalse(CruiseEntranceTargets.selected(f(listOf(model(41, selected = "true")), listOf(raw(41))), "Stage"))
    }
    @Test fun noTypedSchemaNoDiscoveryAndArbitraryOtherPhaseNotEligible() {
        val f = f(listOf(model(41), model(7, "Store")), listOf(raw(41), raw(7)), typed = false)
        assertFalse(CruiseEntranceTargets.hasTypedTabs(f))
        assertNull(CruiseEntranceTargets.bottomTab(f,"Stage"))
        assertNull(CruiseEntranceTargets.bottomTab(f.copy(raw=f.raw.put("navigationSchema",1)), "Store"))
    }
    @Test fun directoryAndMapBackUseDifferentBoundOwners() {
        val mirror = raw(41).put("navigationStageRoute", "MirrorDirectory")
        val mining = raw(7).put("navigationStageRoute", "MiningDirectory")
        val chapter = f(emptyList(), listOf(mirror, mining))
        assertEquals(41, CruiseEntranceTargets.stageEntry(chapter, true)?.id)
        assertEquals(7, CruiseEntranceTargets.stageEntry(chapter, false)?.id)
        assertNull(CruiseEntranceTargets.stageMapBack(chapter))
        val map = f(emptyList(), listOf(raw(7).put("navigationStageRoute", "StageMapBack")))
        assertEquals(7, CruiseEntranceTargets.stageMapBack(map)?.id)
        assertNull(CruiseEntranceTargets.stageEntry(map, true))
    }
    @Test fun ambiguousOrCoveredRouteDoesNotAuthorizeInput() {
        val routable = raw(41).put("navigationStageRoute", "MirrorDirectory")
        val covered = raw(7, false).put("navigationStageRoute", "MirrorDirectory")
        assertNull(CruiseEntranceTargets.stageEntry(f(emptyList(), listOf(routable, covered)), true))
        assertNull(CruiseEntranceTargets.stageEntry(f(emptyList(), listOf(covered)), true))
        assertNull(CruiseEntranceTargets.stageEntry(f(emptyList(), listOf(raw(41))), true))
        assertNull(CruiseEntranceTargets.stageEntry(f(emptyList(), listOf(routable), typed = false), true))
    }

    @Test fun entranceOnlyGateRejectsOtherControlsAndAnActiveBattle() {
        val frame = f(listOf(model(41)), listOf(raw(41), raw(7)))
        val intended = frame.controls.single { it.id == 41 }
        assertTrue(CruiseEntranceTargets.qaAllows(frame, intended))
        assertFalse(CruiseEntranceTargets.qaAllows(frame, frame.controls.single { it.id == 7 }))
        assertFalse(CruiseEntranceTargets.qaAllows(frame, intended.copy(path = "different owner")))
        frame.raw.put("battle", JSONObject().put("active", true).put("controllerId", -41))
        assertFalse(CruiseEntranceTargets.qaAllows(frame, intended))
    }
    @Test fun trialUsesOnlyItsOwnNavigationStateAndWaitsForReceipt() {
        val f = f(listOf(model(41)), listOf(raw(41), raw(7))).apply { raw.put("focused", true) }
        val trial = CruiseEntranceTrial.start("trial", f, 2000)
        val result = CruiseEntranceTrial.next(trial, f, 2100, null) as CruiseEntranceTrial.Decision.Navigate
        assertEquals(41, result.action.control.id)
        assertEquals("plan_navigate", result.action.purpose)
        trial.put("pending", JSONObject().put("id","tap").put("expires",3000).put("generation",5))
        assertEquals(CruiseEntranceTrial.Decision.Wait, CruiseEntranceTrial.next(trial,f,2200,null))
        assertEquals(CruiseEntranceTrial.Decision.Wait, CruiseEntranceTrial.next(trial,f,2200,
            JSONObject().put("id","tap").put("delivered",true)))
        assertEquals(CruiseEntranceTrial.Decision.Stop("input_rejected"), CruiseEntranceTrial.next(trial,f,2200,
            JSONObject().put("id","tap").put("delivered",false)))
    }

    @Test fun trialRefusesManualTouchProtectedSurfaceRestartAndTimeout() {
        val f = f(listOf(model(41)), listOf(raw(41), raw(7))).apply { raw.put("focused", true) }
        val trial = CruiseEntranceTrial.start("trial",f,2000)
        assertEquals(CruiseEntranceTrial.Decision.Stop("timeout"),
            CruiseEntranceTrial.next(trial,f,26000,null))
        assertEquals(CruiseEntranceTrial.Decision.Stop("process_changed"),
            CruiseEntranceTrial.next(trial,f.copy(pid=9),2100,null))
        f.raw.put("touchActive",true)
        assertEquals(CruiseEntranceTrial.Decision.Stop("manual_or_unfocused"),CruiseEntranceTrial.next(trial,f,2100,null))
        f.raw.remove("touchActive")
        f.raw.put("battle",JSONObject().put("active", true))
        assertEquals(CruiseEntranceTrial.Decision.Stop("protected_surface"),CruiseEntranceTrial.next(trial,f,2100,null))
    }

    @Test fun trialStopsAtTheConfirmedEntranceWithoutPressingItsEnterButton() {
        val f = f(listOf(JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("enter",41)),
            listOf(raw(41)),controls=listOf(41))
        f.raw.put("focused",true)
        val enter=f.controls.single().copy(path="[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/Enter")
        val frame=f.copy(controls=listOf(enter))
        val trial=CruiseEntranceTrial.start("trial",frame,2000)
        assertEquals(CruiseEntranceTrial.Decision.Stop("mirror_entrance"),CruiseEntranceTrial.next(trial,frame,2100,null))
        assertFalse(trial.has("pending"))
    }
    @Test fun isolatedTrialCanPersistRequestsAndTerminalStateWithoutReplacingCruise() {
        val dir = java.nio.file.Files.createTempDirectory("entrance-qa-store").toFile()
        try {
            val store = AutomationStore(dir)
            val saved = File(dir,"cruise.json")
            val savedText = JSONObject().put("schema", 1).put("status", "paused").put("id", "old").toString()
            saved.writeText(savedText)
            val f = f(listOf(model(41)), listOf(raw(41), raw(7)))
            val trial = CruiseEntranceTrial.start("qa", f, 123)
            store.write(CruiseEntranceTrial.FILE, trial)
            assertEquals("qa", store.read(CruiseEntranceTrial.FILE)?.optString("id"))
            store.write(CruiseEntranceTrial.FILE, JSONObject().put("schema", 1).put("status","ended").put("id","qa"))
            assertEquals("ended", store.read(CruiseEntranceTrial.FILE)?.optString("status"))
            assertEquals(savedText, saved.readText())
        } finally {
            dir.deleteRecursively()
        }
    }
}
