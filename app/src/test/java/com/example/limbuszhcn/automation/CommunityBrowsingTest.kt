package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.io.File

class CommunityBrowsingTest {
    private fun row()=JSONObject().put("id","a3008c50-3434-4d2a-8280-8704d4ff7b99")
        .put("title","Public team").put("identity_ids",JSONArray((1..12).map{(100+it)*100+1}))
        .put("deployment_order",JSONArray(listOf(11,12,2,3,10,9,5,6,7,1,4,8))).put("active_sinners",7)

    @Test fun previewFollowsActualDeploymentAndDoesNotTruncateTheSeventhMember() {
        val team=NativeTeamCatalog.parse(JSONArray().put(row())).single()
        assertEquals(listOf(11101,11201,10201,10301,11001,10901,10501),team.activeIdentities)
        assertEquals(listOf(10101,10401,10601,10701,10801),team.reserveIdentities)
        assertEquals(12,(team.activeIdentities+team.reserveIdentities).distinct().size)
    }
    @Test fun absentOrInvalidDeploymentDoesNotInventActiveMembers() {
        for(order in listOf(JSONArray(),JSONArray(listOf(1,1,3)),JSONArray(listOf(0,13)))) {
            val team=NativeTeamCatalog.parse(JSONArray().put(row().put("deployment_order",order))).single()
            assertTrue(team.activeIdentities.isEmpty());assertTrue(team.importable)
        }
    }
    private fun detail(order:List<Int>)=row().put("deployment_order",JSONArray(order))
        .put("ego_ids",JSONArray((1..12).map{i->listOf(20001+i*100,null,null,null,null)}))

    private fun verifyImport(data:JSONObject) {
        val team=NativeTeamCatalog.parse(JSONArray().put(data)).single()
        val result=NativeTeamCatalog(File(".")).buildImport(team,data)
        val read=FormationCode.read(result.data.getString("team_code")) as FormationRead.Known
        val actual=read.formation.active.sortedBy{it.order}.map{it.identity}
        assertTrue(actual.isNotEmpty())
        if(team.deploymentOrder.isEmpty()) {
            assertTrue(result.warnings.isNotEmpty())
            assertEquals(team.identities.filter{it>0}.take(7),actual)
        } else {
            assertEquals(team.activeIdentities,actual)
            assertTrue(result.warnings.isEmpty())
        }
        read.formation.members.forEach { member->
            assertEquals(data.getJSONArray("identity_ids").optInt(member.sinner-1),member.identity)
            val egos=data.getJSONArray("ego_ids").getJSONArray(member.sinner-1)
            assertEquals(List(5){egos.optInt(it)},member.egos)
        }
    }
    @Test fun explicitSmallTeamsAreNotPaddedToCapacity() {
        for(order in listOf(listOf(4),listOf(9,1),listOf(7,3,9,11,2,1),emptyList())) {
            val data=detail(order)
            assertEquals(order.size,NativeTeamCatalog.parse(JSONArray().put(data)).single().activeIdentities.size)
            verifyImport(data)
        }
        for(order in listOf(listOf(3,3),listOf(0),listOf(14))) {
            val data=detail(order)
            val team=NativeTeamCatalog.parse(JSONArray().put(data)).single()
            assertThrows(IllegalArgumentException::class.java){NativeTeamCatalog(File(".")).buildImport(team,data)}
        }
    }

    @Test fun byteCountedProseCannotConsumeOrImpersonateFollowingBuild() {
        val data=detail(listOf(11,3))
        val id=data.getString("id")
        val prose="多行简介🌱\n6:"+detail(listOf(1)).toString()+"\nEnd"
        val head="12:T"+prose.toByteArray().size.toString(16)+","+prose
        fun script(line:String)="<script>self.__next_f.push("+JSONArray(listOf(1,line))+")</script>"
        val html=script(head.take(14))+script(head.drop(14)+"6:[\"$\","+data+"]\n")
        verifyImport(NativeTeamCatalog.publicObject(html,id).also{
            assertEquals(11,it.getJSONArray("deployment_order").getInt(0))
        })
        assertThrows(IllegalStateException::class.java){NativeTeamCatalog.publicObject(script(head),id)}
    }

    @Test fun verifyPublicSnapshotsWhenPresent() {
        val dir=System.getenv("BYBUS_PUBLIC_TEAMS")?.let(::File)
        org.junit.Assume.assumeTrue(dir?.isDirectory==true)
        val snapshots=requireNotNull(dir).listFiles{file->file.extension=="html"}.orEmpty()
        assertTrue(snapshots.isNotEmpty())
        snapshots.forEach { file->
            val id=file.resolveSibling(file.nameWithoutExtension+".id").readText().trim()
            verifyImport(NativeTeamCatalog.publicObject(file.readText(),id))
        }
    }

    @Test fun sharedCachePreservesOrderAndSeparatesSearchPagesWithoutPrivateFields() {
        val root=Files.createTempDirectory("community-cache").toFile()
        try {
            val query=CommunityQuery()
            val cached=CommunityTeamCache(root).write(query,JSONArray().put(row().put("user_avatar_id","discard-me")))
            val reopened=CommunityTeamCache(root)
            assertEquals(cached,reopened.peek(query));assertTrue(cached.fresh())
            assertFalse(cached.fresh(cached.savedAt+6*60*60_000L))
            assertNull(reopened.peek(query.copy(page=2)))
            val disk=root.listFiles()!!.single().readText()
            assertTrue(disk.contains("deployment_order"));assertFalse(disk.contains("discard-me"))
        } finally {root.deleteRecursively()}
    }
    @Test fun corruptDiskCacheIsAMissInsteadOfARepeatedLoadFailure() {
        val root=Files.createTempDirectory("community-corrupt").toFile()
        try {
            val query=CommunityQuery(text="other")
            File(root,"search-v2-${query.cacheKey}.json").writeText("partial [")
            assertNull(CommunityTeamCache(root).read(query))
        } finally {root.deleteRecursively()}
    }
    @Test fun translatedNavigationPreservesDestinationAndSearchWithoutDuplicatingParameters() {
        val source="https://limbus.eldritchtools.com/builds/search?search=a%26b&sortBy=top#teams"
        val translated=CommunityNavigation.translated(source)!!
        assertEquals(source,CommunityNavigation.original(translated))
        assertEquals(translated,CommunityNavigation.translated(translated))
        assertFalse(CommunityNavigation.needsTranslation(translated))
        assertFalse(CommunityNavigation.needsTranslation(translated.replace("#teams","&_x_tr_pto=wapp#teams")))
        assertTrue(CommunityNavigation.needsTranslation("https://limbus-eldritchtools-com.translate.goog/builds/next"))
        assertTrue(CommunityNavigation.needsTranslation(source))
    }
    @Test fun translationCannotBroadenAllowedOriginsOrHideCredentialsInUrls() {
        for(url in listOf("http://limbus.eldritchtools.com/builds","https://limbus.eldritchtools.com.evil.example/",
            "https://user@limbus.eldritchtools.com/","https://limbus.eldritchtools.com:8443/","javascript:alert(1)",
            "https://translate.google.com/translate?u=https%3A%2F%2Fevil.example")) {
            assertFalse(url,CommunityNavigation.allowed(url));assertNull(CommunityNavigation.translated(url))
        }
    }
    @Test fun readerSuppressesOnlyCommunityRuntimeAndLeavesStylesAndTranslationIntact() {
        assertTrue(CommunityNavigation.isPageRuntime("https://limbus.eldritchtools.com/_next/static/chunks/runtime.js"))
        assertTrue(CommunityNavigation.isPageRuntime("https://limbus-eldritchtools-com.translate.goog/_next/static/chunks/app.js?_x_tr_tl=zh-CN"))
        assertFalse(CommunityNavigation.isPageRuntime("https://limbus.eldritchtools.com/_next/static/chunks/style.css"))
        assertFalse(CommunityNavigation.isPageRuntime("https://www.gstatic.com/_/translate_http/js/translator.js"))
        assertFalse(CommunityNavigation.isPageRuntime("https://limbus.eldritchtools.com/cdn-cgi/challenge-platform/script.js"))
    }
    @Test fun readerOnlyOffersDocumentsWithServerRenderedTeamDetails() {
        val detail="https://limbus.eldritchtools.com/builds/ce2d168b-f7b4-4155-a557-44e668af8f80"
        assertTrue(CommunityNavigation.supportsReading(detail))
        assertTrue(CommunityNavigation.supportsReading(CommunityNavigation.translated(detail)))
        for(path in listOf("/builds","/builds/search?search=team","/profile/Microecobus","/identities/11116","/builds/not-an-id"))
            assertFalse(path,CommunityNavigation.supportsReading("https://limbus.eldritchtools.com$path"))
    }
}
