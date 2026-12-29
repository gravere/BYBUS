package com.example.limbuszhcn.automation

import java.nio.file.Files
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Feedback420Test {
    private val base=CruiseTestTeams.code()
    private val team=(FormationCode.read(base) as FormationRead.Known).formation
    private fun row(slot:Int)=CruiseTestTeams.row(slot,base,"编队 #${slot+1}").put("defaultCode",base)

    @Test fun comparesDecodedRosterWithoutFreeingAnySlot() {
        val archive=Base64.getDecoder().decode(base)
        archive[4]=1
        val other=Base64.getEncoder().encodeToString(archive)
        assertNotEquals(base,other)
        val r=row(1).put("code",other)
        assertTrue(CruiseTeamBinding.unused(r))
        assertTrue(CruiseTeamBinding.unused(row(39).put("name","编队").put("nameParts",JSONObject.NULL)))
        assertNull(CruiseTeamBinding.freeSlot(JSONArray().put(r),emptySet()))
        assertFalse(CruiseTeamBinding.unused(r.put("current",true)))
        assertFalse(CruiseTeamBinding.unused(row(1).put("name","初始速刷")))
        assertFalse(CruiseTeamBinding.unused(row(1).put("nameParts",JSONArray().put(1))))
        assertFalse(CruiseTeamBinding.unused(row(1).put("rosterCheck","conflict")))
    }

    @Test fun implicitStartersAndMissingTemplateRequireMatchingOrderAndEquipment() {
        fun code(change:(FormationMember)->FormationMember)=FormationCode.write(team.copy(members=team.members.map(change)))
        val implicit=code{it.copy(identity=0,egos=List(5){0})}
        val r=row(2).put("code",implicit).put("defaultCode",implicit)
            .put("equippedIds",JSONArray(team.members.map{it.identity}))
        EquippedRoster.check(JSONArray().put(r))
        assertEquals("filled",r.getString("rosterCheck"))
        assertTrue(CruiseTeamBinding.unused(r))
        assertFalse(CruiseTeamBinding.unused(row(2).put("code",CruiseTestTeams.code(2))))
        assertFalse(CruiseTeamBinding.unused(row(2).put("code",code{it.copy(order=0)})))
        assertFalse(CruiseTeamBinding.unused(row(2).put("code",code{it.copy(egos=listOf(it.egos[0],20002+100*it.sinner,0,0,0))})))
        val noDefault=row(2).apply{remove("defaultCode")}
        assertFalse(CruiseTeamBinding.unused(noDefault))
        assertTrue(CruiseTeamBinding.unused(noDefault.put("code",code{it.copy(order=0)})))
    }

    @Test fun oldLibraryOnlyRetiresUnreferencedUntouchedAutoCopies() {
        val dir=Files.createTempDirectory("sync420").toFile()
        try {
            val store=AutomationStore(dir)
            val rows=JSONArray((0..4).map{row(it).put("name","编队").put("current",true)})
            assertEquals(5,store.syncGameTeams(rows))
            val saved=store.read("profiles.json")!!
            val list=saved.getJSONArray("profiles")
            list.getJSONObject(1).getJSONObject("configuration").put("_bybusRemark","保留")
            list.getJSONObject(2).getJSONObject("configuration").put("helm",JSONObject())
            store.write("profiles.json",saved)
            store.write("plan.json",JSONObject().put("schema",1).put("team",list.getJSONObject(3).getString("id")))
            for(i in 0..3)rows.getJSONObject(i).put("current",false)
            repeat(2){assertEquals(1,store.syncGameTeams(rows))}
            assertEquals(listOf(1,2,3,4),store.profiles().map{it.configuration.getInt("_gameFormationId")})
            assertEquals(1,store.read("unused-defaults.json")!!.getJSONArray("profiles").length())
        } finally {dir.deleteRecursively()}
    }
}
