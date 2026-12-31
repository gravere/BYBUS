package com.example.limbuszhcn.update

import com.example.limbuszhcn.container.ContainerStatus
import org.junit.Assert.*
import org.junit.Test

class GameReleaseTest {
    private val id=PlayListing.PACKAGE
    private val tap="""<script type="application/json" id="__NUXT_DATA__" data-ssr="true">[
        {"identifier":1,"platform":2,"action":3,"download":4},"$id","android","download",
        {"apk":5,"splits":6},{"version_code":7,"version_name":8,"name":9},[10,11],
        517,"1.122.1","$id-517.apk",{"name":12},{"name":13},
        "$id-517.UnityDataAssetPack.apk","$id-517.config.arm64_v8a.apk"
        ]</script><div>User review 9.8.1</div>"""
    private val qoo="""<script type="application/ld+json">{"@type":"MobileApplication",
        "name":"Limbus Company","operatingSystem":"Android 8.0+","softwareVersion":"1.122.1",
        "url":"https://apps.qoo-app.com/en/app/20754"}</script>"""

    @Test fun onlyBoundAndroidListingsSignalARelease() {
        assertEquals("1.122.1",GameRelease.tapVersion(tap))
        assertEquals("1.122.1",GameRelease.qooVersion(qoo))
        for(bad in listOf(tap.replace(id,"another.package"),tap.replace("arm64_v8a","x86"),
            tap.replace("517.Unity","514.Unity"),tap.replace("1.122.1","beta"),tap.replace("[10,11]","[10]"))) {
            assertTrue(runCatching{GameRelease.tapVersion(bad)}.isFailure)
        }
        assertTrue(runCatching{GameRelease.qooVersion(qoo.replace("20754","20755"))}.isFailure)
        assertTrue(runCatching{GameRelease.qooVersion(qoo+qoo)}.isFailure)
        assertNull(GameRelease.resolve(null,"1.122.1","1.122.0"))
        assertNull(GameRelease.resolve(null,"1.122.1",null))
        assertEquals("1.122.1",GameRelease.resolve(null,null,"1.122.1","1.122.1")?.name)
        assertEquals("1.122.1",GameRelease.resolve(null,"1.122.1","1.121.1","1.122.1")?.name)
        assertNull(GameRelease.resolve(null,"1.122.1","1.120.1","1.121.1"))
        assertEquals("1.122.1",GameRelease.resolve(null,"1.122.1","1.122.1")?.name)
        assertEquals("1.122.2",GameRelease.resolve("1.122.2","1.122.1","1.122.1")?.name)
    }

    @Test fun metadataDoesNotTurnAnOldOrUnreachableArchiveIntoAnUpdate() {
        val old=GameOffer(514,"1.122.0",1234,true)
        val newer=GameOffer(517,"1.122.1",2345,true,GameMirror.QooApp)
        val published=GameRelease("1.122.1","Google Play")
        val behind=GameChannelCheck(old,old,published=published)
        assertTrue(behind.behindPublication)
        assertNull(behind.updateFor(511,null))
        assertNull(behind.updateFor(511,old))
        val complete=IndependentChannel.choose(511,behind,GameChannelCheck(newer,newer)).copy(published=published)
        assertEquals(newer,complete.updateFor(511,null))
        assertFalse(complete.behindPublication)
        assertNull(complete.updateFor(511,old))
        assertNull(complete.updateFor(517,newer))
    }

    @Test fun missingDesktopAllowsRecoveryWithoutDowngradingOrSwitchingModesSilently() {
        val unavailable=ContainerStatus(false,false,"offline")
        assertNull(IndependentTarget.resolve(unavailable,null))
        val empty=ContainerStatus(true,false,"empty")
        val first=IndependentTarget.resolve(empty,null)!!
        assertTrue(first.creating)
        val installed=ContainerStatus(true,true,"prior",importedVersionCode=517,importSource="installed")
        val target=IndependentTarget.resolve(installed,null)!!
        assertTrue(target.creating)
        assertNull(IndependentTarget.resolve(installed,517))
        assertNull(IndependentTarget.resolve(installed.copy(importSource="manual"),null))
        val old=GameOffer(514,"1.122.0",1,true)
        val current=GameOffer(517,"1.122.1",2,true)
        assertTrue(first.accepts(old))
        assertFalse(target.accepts(old))
        assertTrue(target.accepts(current))
        val existing=IndependentTarget.resolve(installed.copy(importSource="independent"),517)!!
        assertNotEquals(target,existing)
        assertFalse(existing.accepts(current))
        val repair=IndependentTarget.resolve(installed.copy(importSource="independent",gameImported=false),null)!!
        assertTrue(repair.accepts(current))
        assertFalse(repair.accepts(old))
        assertNotEquals(existing,repair)
        assertFalse(existing.accepts(current.copy(code=518,arm64=false)))
        assertTrue(existing.accepts(current.copy(code=518)))
    }

    @Test fun externalGuidedDownloadRequiresTheExactAppAndNeverAuthorizesInstallation() {
        val html="""<a><h1 id="detail-app-name" data-code="1272469" data-file-id="1259495671">
            Limbus Company</h1></a><div class="version">1.122.1</div>
            <th>Package Name</th><td>$id</td><th scope="row">Architecture</th><td>arm64-v8a</td>
            <th scope="row">File type</th><td>XAPK</td>
            <button data-download-version="1259495671"></button><button class="button variants"></button>"""
        val manual=IndependentArchive.parse(html)
        assertTrue(manual.matches(null,null))
        assertTrue(manual.matches("1.122.0",GameRelease("1.122.1","Google Play")))
        assertFalse(manual.matches("1.122.1",null))
        assertFalse(manual.matches("1.122.0",GameRelease("1.123.0","Google Play")))
        assertTrue(IndependentArchive.allowed(manual.page))
        assertEquals(manual,IndependentArchive.parse(html.replace("arm64-v8a","armeabi-v7a, arm64-v8a")))
        assertTrue(runCatching{IndependentArchive.parse(html.replace("arm64-v8a","armeabi-v7a"))}.isFailure)
        for(value in listOf(manual.page+"?x",manual.page+"/x",manual.page.replace("https:","http:"),
            manual.page.replace(".com/",".com.evil.org/")))assertFalse(IndependentArchive.allowed(value))
        for(bad in listOf(html.replace(id,"other"),html.replace("XAPK","APK"),html.replace("arm64-v8a","x86"),
            html.replaceFirst("1259495671","42"),html.replace("1272469","1"))) {
            assertTrue(runCatching{IndependentArchive.parse(bad)}.isFailure)
        }
    }

    @Test fun serverIgnoringRangeStillSupportsOnlyAnExactFullPart() {
        val catalog=java.io.File("src/main/assets/"+SplitGameSource.ASSET).readText()
        val part=SplitGameSource.parse(catalog).parts.first { it.split=="UnityDataAssetPack" }
        val header=byteArrayOf(80,75,3,4)
        val range="bytes 0-3/${part.bytes}"
        val full=(header+ByteArray(30)).inputStream()
        val p=IndependentChannel.probePart(part,200,part.bytes,null,full)
        assertNull(p.delta)
        assertNull(p.baseFile)
        assertEquals(30,full.available())
        assertEquals(part,IndependentChannel.probePart(part,206,4L,range,header.inputStream()))
        for((status,size,value) in listOf(Triple(206,4L,range+"0"),Triple(200,4L,null),Triple(403,part.bytes,null))) {
            assertTrue(runCatching{IndependentChannel.probePart(part,status,size,value,header.inputStream())}.isFailure)
        }
        assertTrue(runCatching{IndependentChannel.probePart(part,200,part.bytes,null,"<htm".byteInputStream())}.isFailure)
    }

    @Test fun relativeAndCanonicalLinksChooseTheHighestValidCode() {
        val path="/apps/$id/download/"
        val html="""<a href='${path}511'>old</a><a href="${path}517">new</a>"""
        assertEquals(517L,IndependentChannel.potCode(html))
        assertTrue(runCatching{IndependentChannel.potCode("""<a href="https://other.example${path}517">""")}.isFailure)
        assertTrue(IndependentChannel.allowed(java.net.URL(SplitGameSource.CDN)))
        assertFalse(IndependentChannel.allowed(java.net.URL(SplitGameSource.CDN+"?x=1")))
    }
}
