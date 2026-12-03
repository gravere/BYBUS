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
        for(order in listOf(JSONArray(),JSONArray(listOf(1,1,3)),JSONArray(listOf(0,13)),JSONArray(listOf(1,2)))) {
            val team=NativeTeamCatalog.parse(JSONArray().put(row().put("deployment_order",order))).single()
            assertTrue(team.activeIdentities.isEmpty());assertTrue(team.importable)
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
