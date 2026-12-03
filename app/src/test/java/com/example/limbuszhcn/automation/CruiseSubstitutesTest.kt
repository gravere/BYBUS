package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class CruiseSubstitutesTest {
    private fun roster(blocked:Set<Int> = emptySet())=(0..11).map {
        JSONObject().put("identity",(101+it)*100+1).put("blocked",it in blocked)
    }
    @Test fun optionIsExplicitAndSurvivesPlanSerialization() {
        assertFalse(MirrorStrategy.parse(JSONObject()).useAvailableSubstitutes)
        assertTrue(MirrorStrategy.parse(MirrorStrategy(useAvailableSubstitutes=true).json()).useAvailableSubstitutes)
    }
    @Test fun availablePreferredMembersKeepOrderBeforeBench() {
        assertEquals(listOf(10401,11101,10201,10301,10601,10701,11001),
            CruiseSinners.withAvailableSubstitutes(listOf(10401,10501,10801,10901,11101,11201,10101),roster(setOf(0,4,7,8,11))))
    }
    @Test fun healthyPartyIsUnchanged() {
        val chosen=listOf(10801,10401,10201)
        assertEquals(chosen,CruiseSinners.withAvailableSubstitutes(chosen,roster()))
    }
    @Test fun incompleteRosterCannotSupplySubstitutes() {
        assertThrows(IllegalArgumentException::class.java){CruiseSinners.withAvailableSubstitutes(listOf(10101),roster().dropLast(1))}
    }
    @Test fun unknownAvailabilityCannotSupplySubstitutes() {
        val roster=roster();roster[3].remove("blocked")
        assertThrows(IllegalArgumentException::class.java){CruiseSinners.withAvailableSubstitutes(listOf(10101),roster)}
    }
    @Test fun duplicateSinnerAndMissingPreferredIdentityAreRejected() {
        val roster=roster();roster[11].put("identity",10102)
        assertThrows(IllegalArgumentException::class.java){CruiseSinners.withAvailableSubstitutes(listOf(10101),roster)}
        assertThrows(IllegalArgumentException::class.java){CruiseSinners.withAvailableSubstitutes(listOf(10199),roster())}
    }
    @Test fun insufficientPartyNeverSilentlyReducesCount() {
        assertThrows(IllegalArgumentException::class.java){CruiseSinners.withAvailableSubstitutes(listOf(10101,10201),roster((1..11).toSet()))}
    }
    @Test fun actualSelectionRequiresExplicitLockedMirrorOption() {
        val members=(1..12).map{FormationMember(it,10000+it*100+1,if(it<=2)it else 0,listOf(20000+it*100+1,0,0,0,0))}
        val team=CruiseSinners.set(JSONObject().put("team_code",FormationCode.write(Formation("bitset-553",members))),listOf(0,1))
        val plan=CruisePlanSettings(mirror=true,battle=false,strategy=MirrorStrategy(useAvailableSubstitutes=true)).plan().json()
        val state=JSONObject().put("status","running").put("teamSnapshot",team).put("plan",plan)
        val models=JSONArray(members.map {member->JSONObject().put("type","MainUI.FormationPersonalityUI")
            .put("identity",member.identity).put("egos",JSONArray(member.egos)).put("hasData",true)
            .put("blocked",member.sinner==1).put("selected",member.sinner in 2..3)
            .put("order",if(member.sinner in 2..3)member.sinner-1 else -1)})
        val formation=JSONObject().put("type","MainUI.FormationUIPanel").put("battle",true).put("mirrorFormation",true)
            .put("showDeck",false).put("maximum",2).put("selectedCount",2).put("canStart",true)
        models.put(formation)
        val frame=CruiseFrame(1,2,1000,1200,800,emptyList(),"formation",JSONObject().put("models",models))
        assertTrue(CruiseFormation.ready(state,frame,formation))
        formation.put("mirrorFormation",false)
        assertFalse(CruiseFormation.ready(state,frame,formation))
        formation.put("mirrorFormation",true)
        plan.getJSONArray("steps").getJSONObject(0).getJSONObject("options").getJSONObject("strategy").put("useAvailableSubstitutes",false)
        assertFalse(CruiseFormation.ready(state,frame,formation))
    }
}
