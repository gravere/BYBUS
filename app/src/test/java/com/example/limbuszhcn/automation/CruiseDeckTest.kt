package com.example.limbuszhcn.automation

import java.io.File
import java.security.MessageDigest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CruiseDeckTest {
    @get:Rule val folder=TemporaryFolder()

    @Test fun nestedPagesKeepTheirOuterRailAndPreserveTheNotificationRoutes() {
        assertEquals(listOf(0,1,3,2),(0..3).map(CruisePaging::fromRoute))
        assertTrue(CruisePaging.ownsPage("cruise"))
        assertTrue(CruisePaging.ownsPage("helm"))
        assertFalse(CruisePaging.ownsPage("home"))
        for(width in listOf(280f,312f,680f,1040f))for(page in 0..3) {
            assertEquals(page,CruisePaging.adjacent(page,width*.06f,width,4))
            assertEquals(maxOf(page-1,0),CruisePaging.adjacent(page,width*.45f,width,4))
            assertEquals(minOf(page+1,3),CruisePaging.adjacent(page,-width*.8f,width,4))
        }
    }

    @Test fun emptyDailyDoesNotBlockMirrorOrStartExtraRuns() {
        val only=CruisePlanSettings(daily=true,exp=0,thread=0)
        assertThrows(IllegalArgumentException::class.java){only.plan()}
        assertThrows(IllegalArgumentException::class.java){only.copy(refill=true).plan()}
        val combined=only.copy(mirror=true,hard=false,saveRewards=true)
        val decoded=CruisePlanSettings.parse(combined.json())
        assertEquals(listOf(AutomationJob.Mirror),decoded.plan().steps.map {it.job})
        assertEquals(combined.copy(daily=false).moduleBudget(),decoded.moduleBudget())
        assertEquals(2,decoded.copy(threadSkip=2).dailyAttempts)
        assertEquals(2,decoded.copy(threadSkip=2).plan().steps.size)
        assertThrows(IllegalArgumentException::class.java){combined.copy(thread=-1).plan()}
    }

    @Test fun orderIsAPermutationAndCancelLeavesTheDraftAlone() {
        val original=(0..11).toList()
        for(from in original.indices)for(to in original.indices) {
            val moved=CruiseLoadouts.move(original,from,to)
            assertEquals(original[from],moved[to])
            assertEquals(original,moved.sorted())
            assertEquals(original,CruiseLoadouts.move(moved,to,from))
        }
        assertEquals((0..11).toList(),original)
        assertSame(original,CruiseLoadouts.move(original,0,-1))
        assertSame(original,CruiseLoadouts.move(original,11,12))
        assertEquals(emptyList<Int>(),CruiseLoadouts.move(emptyList(),0,1))
    }

    @Test fun previewDoesNotChangeTeamsOrCreateGameData() {
        val store=AutomationStore(folder.root)
        val staged=store.createTeam(CruiseSinners.set(CruiseLoadouts.fresh().configuration,listOf(2,4,7)),CruisePlanSettings())
        val file=File(folder.root,"profiles.json")
        val content=file.readBytes()
        val whenSaved=file.lastModified()
        val list=store.previewProfiles()
        val index=CruiseLibraryIndex.build(list)
        assertEquals(staged.id,index.teams.single().id)
        assertEquals(listOf(10301,10501,10801),index.portraits.getValue(staged.id).activeIds)
        assertArrayEquals(content,file.readBytes())
        assertEquals(whenSaved,file.lastModified())
        assertFalse(File(folder.root,"cruise.json").exists())
    }

    @Test fun portraitStripsFitInsideTheirPage() {
        for(width in listOf(176f,230f,276f,318f,600f))for(count in 1..12) {
            val columns=rosterColumns(width,count)
            assertTrue(columns in 1..minOf(count,6))
            val w=(width-6*(columns-1))/columns
            assertTrue(w>=44f)
            assertTrue(w*columns+6*(columns-1)<=width+.01f)
        }
    }

    @Test fun everyBundledEgoHasItsOwnWebpForEverySuppliedRankAndSinner() {
        val assets=File("src/main/assets/automation")
        val egos=JSONObject(File(assets,"roster-options.json").readText()).getJSONObject("egos")
        val ids=egos.keys().asSequence().toSet()
        val pictures=File(assets,"ego").listFiles().orEmpty().filter{it.extension=="webp"}
        assertEquals(ids,pictures.map{it.nameWithoutExtension}.toSet())
        assertEquals((201..212).toSet(),ids.map{it.toInt()/100}.toSet())
        // An empty ALEPH tab is valid when the game has no equipment of that rank.
        assertEquals(5,CruiseLoadouts.levels.size)
        assertTrue(ids.all {egos.getJSONArray(it).getInt(0) in CruiseLoadouts.levels.indices})
        val digests=pictures.map {
            val bytes=it.readBytes()
            assertEquals("RIFF",String(bytes,0,4,Charsets.US_ASCII))
            assertEquals("WEBP",String(bytes,8,4,Charsets.US_ASCII))
            MessageDigest.getInstance("SHA-256").digest(bytes).toList()
        }
        assertEquals(ids.size,digests.distinct().size)
    }
}
