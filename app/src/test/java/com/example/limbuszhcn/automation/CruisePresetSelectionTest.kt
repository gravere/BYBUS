package com.example.limbuszhcn.automation

import android.content.SharedPreferences
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class CruisePresetSelectionTest {
    private fun team(id:String, rules:CruisePlanSettings=CruisePlanSettings()) =
        AutomationProfile(id,"Team $id",AalcImportKind.Team,1L,
            JSONObject().put("team_number",2).put("_gameFormationId",1)
                .put("_bybus_team_plan",rules.json()),emptyList())

    @Test fun onePreferenceEditAppliesFullDraftAndLegacyMutationsClearMarker() {
        val recorder=PreferencesRecorder()
        val plan=CruisePlanSettings(daily=true,exp=5,thread=0,missions=true,refill=true)
        val preset=CruisePreset("p","Daily","t","damage",plan,1)
        val active=JSONObject().put("id","running").put("policy","winrate").put("plan",CruisePlanSettings(mail=true).json())
        val activeBefore=active.toString()
        val applied=CruisePresetSelection.fromPreset(preset,listOf(team("t")))
        CruisePresetSelection.write(recorder.preferences,applied)

        assertEquals(1,recorder.writes)
        assertEquals("t",recorder.values["selected_profile"])
        assertEquals("damage",recorder.values["battle_policy"])
        assertEquals("p",recorder.values["selected_preset"])
        assertEquals(applied,CruisePresetSelection.read(recorder.values))
        assertEquals(activeBefore,active.toString())

        recorder.values["selected_profile"]="legacy-team"
        val fresh=CruisePresetSelection.read(recorder.values)
        assertEquals("legacy-team",fresh.profile)
        assertEquals(applied.plan,fresh.plan)
        assertNull(fresh.presetId)
        CruisePresetSelection.write(recorder.preferences,fresh)
        assertFalse(recorder.values.containsKey("selected_preset"))
    }

    @Test fun newTeamRebasesOnlyTeamRulesAndSameTeamKeepsSnapshot() {
        val original=CruisePlanSettings(daily=true,exp=3,thread=0,refill=true,missions=true,
            strategy=MirrorStrategy(system=MirrorSystem.Burn))
        val otherRules=CruisePlanSettings(mail=true,refill=false,
            strategy=MirrorStrategy(system=MirrorSystem.Bleed),
            battleOptions=CruiseBattleOptions(firstRoundDefense=true))
        val draft=CruisePresetSelection.Draft("a","damage",original,"preset")
        assertEquals(draft,CruisePresetSelection.withTeam(draft,team("a",otherRules)))
        val rebased=CruisePresetSelection.withTeam(draft,team("b",otherRules))
        assertEquals("b",rebased.profile)
        assertEquals("damage",rebased.policy)
        assertNull(rebased.presetId)
        assertEquals(original.copy(strategy=otherRules.strategy,battleOptions=otherRules.battleOptions),rebased.plan)
    }

    @Test fun legacyUnboundOrDeletedTeamNeverSilentlySelectsAnotherTeam() {
        val legacy=CruisePreset("p","Daily",null,"winrate",CruisePlanSettings(daily=true),1L)
        val teams=listOf(team("replacement"))
        assertThrows(IllegalArgumentException::class.java){CruisePresetSelection.fromPreset(legacy,teams)}
        assertThrows(IllegalArgumentException::class.java){
            CruisePresetSelection.fromPreset(legacy.copy(profile="deleted"),teams)
        }
        val oldValues=mapOf("selected_profile" to "replacement","battle_policy" to "damage")
        val current=CruisePresetSelection.read(oldValues)
        assertEquals("replacement",current.profile)
        assertEquals("damage",current.policy)
        assertNull(current.presetId)
    }

    @Test fun deleteOnlyClearsMatchingSourceAndPreservesTheLoadedPlan() {
        val recorder=PreferencesRecorder()
        val draft=CruisePresetSelection.Draft("t","winrate",CruisePlanSettings(daily=true,exp=5),"old")
        CruisePresetSelection.write(recorder.preferences,draft)
        CruisePresetSelection.forgetDeleted(recorder.preferences,"other")
        assertEquals(draft,CruisePresetSelection.read(recorder.values))
        assertEquals(1,recorder.writes)
        CruisePresetSelection.forgetDeleted(recorder.preferences,"old")
        assertEquals(draft.copy(presetId=null),CruisePresetSelection.read(recorder.values))
        assertFalse(recorder.values.containsKey("selected_preset_context"))
        CruisePresetSelection.forgetDeleted(recorder.preferences,"old")
        assertEquals(2,recorder.writes)
    }

    private class PreferencesRecorder {
        val values=mutableMapOf<String,Any>()
        var writes=0
        val preferences=Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)) { _,method,inputs ->
            if(method.name=="getString")return@newProxyInstance values[inputs!![0]]?:inputs[1]
            check(method.name=="edit")
            val pending=values.toMutableMap()
            Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java)) { self,operation,args ->
                when(operation.name) {
                    "putString" -> { val key=args!![0] as String
                        val value=args[1];if(value==null)pending.remove(key) else pending[key]=value;self }
                    "remove" -> { pending.remove(args!![0] as String);self }
                    "apply" -> { values.clear();values.putAll(pending);writes++;null }
                    else -> error(operation.name)
                }
            }
        } as SharedPreferences
    }
}
