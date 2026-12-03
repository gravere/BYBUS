package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseConfigurationTest {
    @Test fun absentDeletedThemeAndEmptyTeamsCannotAuthorizeRun() {
        assertThrows(IllegalArgumentException::class.java){CruiseTeams.resolve(null)}
        fun profile(kind:AalcImportKind,data:JSONObject)=AutomationProfile("id","队伍",kind,1,data,emptyList())
        assertThrows(IllegalArgumentException::class.java){CruiseTeams.resolve(profile(AalcImportKind.ThemeWeights,JSONObject().put("1",5)))}
        assertThrows(IllegalArgumentException::class.java){CruiseTeams.resolve(profile(AalcImportKind.Team,JSONObject()))}
        val result=CruiseTeams.slot(3)
        assertThrows(IllegalArgumentException::class.java){CruiseTeams.resolve(profile(result.kind,result.data))}
        result.data.put("_gameFormationId",2)
        val team=CruiseTeams.resolve(profile(result.kind,result.data))
        result.data.put("team_number",19)
        assertEquals(3,team.getInt("team_number"))
        val slotWithOldCode=CruiseTeams.slot(4).data.put("team_code","stale-invalid-code").put("_gameFormationId",3)
        val frozen=CruiseTeams.resolve(profile(AalcImportKind.Team,slotWithOldCode))
        assertEquals(4,frozen.getInt("team_number"));assertEquals("",frozen.getString("team_code"))
    }
    @Test fun autoBudgetFollowsCountButManualBudgetSurvivesCountAndReload() {
        val auto=CruisePlanSettings().withRefillTarget(3)
        assertEquals(156,auto.lunacyLimit)
        assertEquals(1430,auto.withRefillTarget(10).lunacyLimit)
        assertEquals(156,CruisePlanSettings.parse(JSONObject().put("refillTarget",3).put("lunacyLimit",26)).lunacyLimit)
        val manual=auto.copy(automaticLunacy=false,lunacyLimit=91).withRefillTarget(5)
        assertEquals(91,manual.lunacyLimit)
        assertEquals(manual,CruisePlanSettings.parse(manual.json()))
    }
    @Test fun nativeCommunityCodeRoundTripsActualMembersAndDeploymentOrder() {
        val members=(1..12).map{FormationMember(it,10001+it*100,if(it<=6)7-it else 0,List(5){j->20001+it*100+j})}
        val formation=Formation("bitset-553",members)
        assertEquals(formation,(FormationCode.read(FormationCode.write(formation)) as FormationRead.Known).formation)
        assertThrows(IllegalArgumentException::class.java){FormationCode.write(formation.copy(members=members.drop(1)))}
    }
    @Test fun publicTeamProjectionIgnoresScriptsAndRejectsIncompleteDetails() {
        val id="00000000-0000-0000-0000-000000000001"
        val ids=JSONArray((1..12).map{10001+it*100})
        val row=JSONObject().put("id",id).put("identity_ids",ids).put("keyword_ids",JSONArray(listOf(1,7)))
        val payload="1:"+JSONObject().put("activeBuilds",JSONArray().put(row))
        val html="<script>self.__next_f.push("+JSONArray(listOf(1,payload))+")</script>"
        val parsed=NativeTeamCatalog.parse(NativeTeamCatalog.publicArray(html,"activeBuilds"))
        assertEquals(listOf(MirrorSystem.Burn,MirrorSystem.Charge),parsed.single().systems)
        assertThrows(IllegalStateException::class.java){NativeTeamCatalog.publicObject(html,id)}
        assertThrows(IllegalArgumentException::class.java){NativeTeamCatalog.publicArray("x".repeat(2*1024*1024+1),"activeBuilds")}
    }
    @Test fun routeSelectionPreservesPriority() {
        assertEquals(1,CruiseMirror.routePriority("MIRROR_SHOP",CruiseRoute.Shop))
        assertEquals(1,CruiseMirror.routePriority("BATTLE",CruiseRoute.Battle))
    }
}
