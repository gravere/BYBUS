package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CruiseShelfTest {
    private fun run()=JSONObject().put("schema",1).put("id","a").put("status","paused")
    private fun change(code:String="fresh")=JSONObject().put("current",code)
        .put("savedTeam",JSONObject().put("team_code","privateCode"))
    private fun row(id:String,code:String="fresh")=AutomationProfile(id,"调试编队",AalcImportKind.Team,1,
        JSONObject().put(CruiseTeamChanges.SAVED,change(code)), emptyList())
    private fun key(profile:AutomationProfile)=CruiseShelf.token(requireNotNull(CruiseShelf.savedChange(profile)))
    @Test fun multiplePendingDecisionsWithOneLiveJobSurviveViewProjection() {
        val run=run()
        val teams=listOf(row("1"),row("2"))
        val keys=setOf(requireNotNull(CruiseShelf.token(run)),key(teams[0]),key(teams[1]))
        val flat=keys.joinToString(",")
        assertFalse(flat.contains("privateCode"))
        assertFalse(flat.contains("fresh"))
        assertEquals(keys,CruiseShelf.decode("invalid,$flat,$flat"))
        assertEquals(3,CruiseShelf.resolve(keys,CruiseProgress.uiSnapshot(run),teams+teams).size)
        assertEquals(2,CruiseShelf.resolve(keys,run.put("status","running"),teams).size)
        assertEquals(1,CruiseShelf.resolve(keys,null,listOf(teams[0],row("2","new"))).size)
        assertTrue(CruiseShelf.resolve(keys,null,emptyList()).isEmpty())
    }
    @Test fun changedTeamAndDuplicateReplaceOrdinaryPauseAndRequireTheirOwnFreshDecision() {
        val base=run()
        val old=requireNotNull(CruiseShelf.token(base))
        base.put(CruiseTeamChanges.TASK,change())
        val k=requireNotNull(CruiseShelf.token(base))
        assertNotEquals(old,k)
        val ui=CruiseProgress.uiSnapshot(base)
        assertTrue(ui.has(CruiseTeamChanges.TASK))
        assertFalse(ui.toString().contains("privateCode"))
        assertFalse(CruiseNotificationResume.eligible(ui,"a"))
        assertEquals(k,CruiseShelf.token(ui))
        assertEquals(1,CruiseShelf.resolve(setOf(old,k),base,emptyList()).size)
        base.put(CruiseTeamChanges.TASK,change("new"))
        assertTrue(CruiseShelf.resolve(setOf(old,k),base,emptyList()).isEmpty())
        val dup=run().put("teamDuplicate",JSONObject().put("request","r1").put("profile","p"))
        val q=requireNotNull(CruiseShelf.token(dup))
        assertNotEquals(old,q)
        dup.getJSONObject("teamDuplicate").put("request","r2")
        assertNotEquals(q,CruiseShelf.token(dup))
        assertFalse(CruiseNotificationResume.eligible(dup,"a"))
    }
    @Test fun repeatedPauseWhileUiIsAwayCannotReopenEarlierBookmark() {
        val dir=Files.createTempDirectory("bybus-shelf").toFile()
        try{
            val store=AutomationStore(dir)
            val task=run()
            fun commit():String? {
                store.write("cruise.json",task)
                return CruiseShelf.token(CruiseProgress.uiSnapshot(store.read("cruise.json")!!))
            }
            val first=commit()
            assertNotNull(first)
            task.put("label","检查进度")
            assertEquals(first,commit())
            task.put("status","running")
            assertNull(commit())
            task.put("status","paused")
            assertNotEquals(first,commit())
            task.put("status","ended")
            assertNull(commit())
        }finally{dir.deleteRecursively()}
    }
    @Test fun projectingNeverEnablesAWaitingRetryOrDiscardsTheExitToggle() {
        val source=run().put(CruiseCompletion.EXIT,true).put(CruiseNotificationResume.KEY,123L)
            .put("popupPaused",true).put("popupLast",JSONObject().put("description","确认选择").put("raw","private"))
        val ui=CruiseProgress.uiSnapshot(source)
        assertTrue(ui.optBoolean(CruiseCompletion.EXIT))
        assertTrue(ui.has(CruiseNotificationResume.KEY))
        assertEquals("确认选择",ui.getJSONObject("popupLast").getString("description"))
        assertFalse(ui.toString().contains("private"))
        assertEquals(123L,source.getLong(CruiseNotificationResume.KEY))
    }
}
