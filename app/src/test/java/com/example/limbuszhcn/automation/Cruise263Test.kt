package com.example.limbuszhcn.automation

import com.lody.virtual.helper.compat.ConnectivityAttributionCompat
import com.lody.virtual.helper.compat.LimbusStoragePaths
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class Cruise263Test {
    private fun frame(rows:JSONArray?=null):CruiseFrame {
        val raw=JSONObject().put("models",JSONArray().put(JSONObject()
            .put("type","MainUI.LowerMenuButtonSlot").put("formation",8)))
        if(rows!=null)raw.put("formations",rows)
        return CruiseFrame(12,3,1000,1200,800,listOf(CruiseControl(8,"Home/Formation",emptyList(),500.0,400.0)),"home",raw)
    }
    @Test fun syncCanNavigateBeforeLazyCatalogueIsLoaded() {
        val state=JSONObject().put("status","running")
        assertFalse(CruiseTeamSync.update(state,null,12,2000){error("not loaded")})
        assertEquals(8,CruiseTeamSync.navigate(state,frame(),2000)!!.control.id)
    }
    @Test fun importOpensPageAndUnknownNameDoesNotMeanUserConflict() {
        val dir=Files.createTempDirectory("team263").toFile()
        try {
            val store=AutomationStore(dir);val profile=store.import(CruiseTestTeams.imported())
            store.reserve(profile.id,6,CruiseTestTeams.code(2))
            val state=JSONObject().put("status","running")
            val action=CruiseTeamTransfer.next(state,frame(),2000,store.profiles(),{_,_,_->error("reserved")},store::bind)
            assertEquals(8,action!!.control.id)
            state.remove("planNavigation")
            val row=CruiseTestTeams.row(6,CruiseTestTeams.code(2)).put("nameParts",JSONObject.NULL)
            CruiseTeamTransfer.next(state,frame(JSONArray().put(row)),3000,store.profiles(),{_,_,_->error("reserved")},store::bind)
            assertEquals("running",state.getString("status"))
            assertFalse(state.getJSONObject("teamTransferCheck").getBoolean("namesReadable"))
            row.put("nameParts",JSONArray().put(JSONObject().put("k",0).put("v",101)))
            CruiseTeamTransfer.next(state,frame(JSONArray().put(row)),4000,store.profiles(),{_,_,_->error("reserved")},store::bind)
            assertEquals("paused",state.getString("status"))
            assertTrue(state.getString("label").contains("未覆盖"))
        } finally {dir.deleteRecursively()}
    }
    @Test fun selectedImportStillRespectsOtherTeamsReservedSlots() {
        val dir=Files.createTempDirectory("reserved263").toFile()
        try {
            val store=AutomationStore(dir)
            val other=store.import(CruiseTestTeams.imported())
            store.reserve(other.id,0,CruiseTestTeams.code(2))
            val selected=store.import(CruiseTestTeams.imported(),forceNew=true)
            val rows=JSONArray((0..1).map {CruiseTestTeams.row(it,CruiseTestTeams.code(2))
                .put("defaultCode",CruiseTestTeams.code(2))})
            var reservedId="";var reservedSlot=-1
            CruiseTeamTransfer.next(JSONObject().put("status","running"),frame(rows),2000,store.profiles(),
                {id,slot,_->reservedId=id;reservedSlot=slot},{_,_->error("not created")},selected.id)
            assertEquals(selected.id,reservedId)
            assertEquals(1,reservedSlot)
            assertEquals(0,store.profiles().first{it.id==other.id}.configuration.getInt("_gameTargetId"))
        } finally {dir.deleteRecursively()}
    }
    @Test fun stickyRecoveryKeepsJournalButNeverResumesExplicitPauseOrEnd() {
        for(status in listOf("running","recovering","waiting","paused","ended","done")) {
            val state=JSONObject().put("id","task").put("status",status).put("hostSession","old")
                .put("pending",JSONObject().put("id","unconfirmed"))
                .put("observationTx",JSONObject().put("cost",150)).put("planStep",2)
            CruiseRecovery.restoreSession(state,"new",systemRestart=true)
            assertEquals(if(status in setOf("running","recovering","waiting"))"recovering" else status,state.getString("status"))
            assertEquals("unconfirmed",state.getJSONObject("pending").getString("id"))
            assertEquals(150,state.getJSONObject("observationTx").getInt("cost"))
            assertEquals(2,state.getInt("planStep"))
        }
    }
    @Test fun protectionCanStartBeforeUnityModelsAndRejectsStaleWindow() {
        val window=JSONObject().put("pid",10).put("observedElapsed",9000)
        assertEquals(10,CruiseProcessTarget.candidate(null,window,10000,0))
        assertEquals(0,CruiseProcessTarget.candidate(null,window,30000,0))
        val frame=JSONObject().put("pid",20).put("receivedElapsed",9500)
        assertEquals(20,CruiseProcessTarget.candidate(frame,window,10000,10))
        assertEquals(10,CruiseProcessTarget.candidate(null,window,30000,10))
    }
    @Test fun physicalFallbackOnlyForVerifiedMissingRouteOrTranslatedRuntime() {
        assertTrue(LimbusStoragePaths.needsJavaPathFallback(false,false,true,false,true))
        assertTrue(LimbusStoragePaths.needsJavaPathFallback(false,true,true,false,true))
        assertFalse(LimbusStoragePaths.needsJavaPathFallback(false,false,false,false,false))
        assertFalse(LimbusStoragePaths.needsJavaPathFallback(false,true,true,true,true))
        assertTrue(LimbusStoragePaths.needsJavaPathFallback(true,true,true,true,true))
    }
    @Test fun oldSdkNetworkArgumentsNeverLinkAttributionSource() {
        val network=Any()
        for(sdk in 26..37) {
            assertSame(network,ConnectivityAttributionCompat.rewrite(sdk,network,"game","host",10000))
            assertNull(ConnectivityAttributionCompat.rewrite(sdk,null,"game","host",10000))
        }
    }
}
