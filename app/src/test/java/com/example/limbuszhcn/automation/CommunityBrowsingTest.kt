package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CommunityBrowsingTest {
    private val assets=File("src/main/assets/automation")
    private val feed=File(assets,"cruise-posts.json").readText()
    private val importer=AalcImport(JSONObject(File(assets,"aalc-v1.6.2-schema.json").readText()))
    private val entries=CruiseDiscovery.parse(feed,1).posts
    private fun inCache(block:(File)->Unit){
        val file=Files.createTempDirectory("cruise-discovery").toFile()
        try{block(file)}finally{file.deleteRecursively()}
    }
    @Test fun publicFeedIncludesBothGuidesWithFullFormationAndAttachedTasks()=inCache { root->
        val store=AutomationStore(root)
        assertEquals(2,entries.size)
        entries.forEach { post->
            val rabbit=post.id=="seed-rabbit-5f-speed"
            val result=post.read(importer)
            val (profile,reused)=store.importDiscovered(result)
            assertFalse(reused)
            assertEquals(post.title,profile.name)
            val team=CruiseTeams.resolve(profile)
            assertEquals(12,(FormationCode.read(CruiseTeams.displayCode(team)) as FormationRead.Known).formation.members.size)
            val saved=AutomationStore(root).profiles().single{it.id==profile.id}
            val task=requireNotNull(CruiseTeams.attachedTask(saved,"winrate"))
            assertEquals(if(rabbit)MirrorGuide.Rabbit else MirrorGuide.Thrill,task.plan.strategy.guide)
            assertEquals(if(rabbit)5 else 3,task.plan.endFloor)
            assertEquals(0,task.plan.weeklyBonus)
            assertEquals(profile.id to true,store.importDiscovered(post.read(importer)).let{it.first.id to it.second})
        }
        assertEquals(2,store.profiles().size)
    }
    @Test fun sameFormationWithDifferentTaskDoesNotReplaceOrDiscardTheNewPlan()=inCache { root->
        val store=AutomationStore(root)
        val value=entries.first().read(importer)
        val (original,_)=store.importDiscovered(value)
        val plan=CruisePlanSettings.parse(value.data.getJSONObject("_bybus_plan"))
        val changed=plan.copy(mirrorRuns=3)
        value.data.put("_bybus_plan",changed.json())
        val (next,reused)=store.importDiscovered(value)
        assertFalse(reused)
        assertNotEquals(original.id,next.id)
        // A discovered team's embedded helm stays local. Verify all the other
        // fields too, including the original and the edited number of runs.
        fun imported(value:CruisePlanSettings)=value.copy(battleOptions=value.battleOptions.copy(helmMode=HelmMode.Local))
        assertEquals(imported(changed),CruiseTeams.attachedTask(next,"winrate")!!.plan)
        assertEquals(imported(plan),CruiseTeams.attachedTask(store.profiles().first{it.id==original.id},"winrate")!!.plan)
        assertEquals(2,store.profiles().size)
    }
    @Test fun shortPostUsesOnlyVerifiedTeamLookupAndRejectsNonTeam() {
        val post=entries.first().copy(code="BB-23AB-45CD-67EF")
        fun resolve(kind:String)=CruiseOnlineShare { route,body,_->
            assertEquals("resolve",route)
            JSONObject().put("id",JSONObject(body).getString("id")).put("kind",kind).put("code",entries.first().code)
        }
        assertEquals(AalcImportKind.Team,post.read(importer,resolve("team")).kind)
        assertThrows(IllegalArgumentException::class.java){post.read(importer,resolve("events"))}
        assertThrows(Exception::class.java){post.copy(code="BYBUS3:corrupted").read(importer)}
    }
    @Test fun onlyExplicitDiscoveryRequestsUsePersonalDataFreeFirstPartyPages()=inCache { root->
        val query=CruiseQuery("破裂&x=2","破裂","top",1)
        assertTrue(query.url.startsWith("https://bybus.org/api/posts?view=cruise&"))
        assertFalse(query.url.contains("&x="))
        assertNotEquals(query.cacheKey,query.copy(page=2).cacheKey)
        assertNotEquals(query.cacheKey,query.copy(system="全部").cacheKey)
        val remote=CruiseDiscovery(root,{feed}){url->assertEquals(CruiseQuery().url,url);feed}
        assertNull(remote.cached(query))
        assertTrue(remote.offline(query.copy(search="快感")).bundled)
        val live=remote.load(CruiseQuery())
        assertTrue(live.fresh())
        assertEquals(live.posts,remote.cached(CruiseQuery())?.posts)
        val offline=remote.offline(query.copy(search="快感"))
        assertFalse(offline.bundled)
        assertEquals("破裂",offline.posts.single().system)
        assertTrue(remote.offline(query.copy(page=2)).posts.isEmpty())
    }
    @Test fun damagedOrMaintenanceResponseCannotEvictUsableCache()=inCache { root->
        val query=CruiseQuery()
        var response=feed
        val remote=CruiseDiscovery(root,{feed}){response}
        remote.load(query)
        for(invalid in listOf("{}", "<html>", "x".repeat(1048577),JSONObject(feed).put("page",2).toString())){
            response=invalid
            assertThrows(Exception::class.java){remote.load(query)}
            assertEquals(entries,remote.cached(query)?.posts)
        }
        root.listFiles()!!.single().writeText("bad")
        assertNull(remote.cached(query))
        assertEquals(entries,remote.offline(query).posts)
    }
    @Test fun repeatedIdsAndInvalidRowsAreIsolated() {
        val body=JSONObject(feed)
        val posts=body.getJSONArray("posts")
        posts.put(posts.get(0)).put(JSONObject().put("id","bad").put("title","Invalid").put("code","https://invalid.example/"))
        assertEquals(entries,CruiseDiscovery.parse(body.toString(),1).posts)
    }
}
