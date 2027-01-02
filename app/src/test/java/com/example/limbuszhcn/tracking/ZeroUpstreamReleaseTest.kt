package com.example.limbuszhcn.tracking

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ZeroUpstreamReleaseTest {
    private fun response(tag:String) = ZeroUpstreamRelease.fetch { url ->
        if (url.endsWith("/latest")) ZeroUpstreamRelease.Page("${ZeroGitHub.RELEASES}/tag/$tag",
            """<relative-time datetime="2026-11-28T05:51:27Z">now</relative-time>""")
        else ZeroUpstreamRelease.Page(url,"""<li><a href="/LocalizeLimbusCompany/LocalizeLimbusCompany/releases/download/$tag/LimbusLocalize_$tag.7z">file</a><clipboard-copy value="sha256:${"a".repeat(64)}"></clipboard-copy></li>""")
    }
    @Test fun directUpstreamCanAdvanceWithoutScheduledFeed() {
        assertEquals("2026112801",JSONObject(response("2026112801")).getString("tag_name"))
        assertEquals("2026112901",JSONObject(response("2026112901")).getString("tag_name"))
        assertEquals("sha256:${"a".repeat(64)}",JSONObject(response("2026112801")).getJSONArray("assets").getJSONObject(0).getString("digest"))
    }
    @Test fun rejectsWrongRepositoryAndMissingAsset() {
        assertThrows(IllegalArgumentException::class.java) { ZeroUpstreamRelease.fetch { ZeroUpstreamRelease.Page("https://github.com/other/tag/2026112801", "") } }
        assertThrows(NoSuchElementException::class.java) { ZeroUpstreamRelease.fetch { url ->
            ZeroUpstreamRelease.Page(if (url.endsWith("/latest")) "${ZeroGitHub.RELEASES}/tag/2026112801" else url, if(url.endsWith("/latest")) "<relative-time datetime=\"2026-11-28T05:51:27Z\">" else "")
        } }
    }

    private val now = java.time.Instant.parse("2027-01-01T06:00:00Z").toEpochMilli()
    private val newTag = "2027010101"

    private fun fromPage(html: String) = ZeroUpstreamRelease.fetch { url ->
        if (url.endsWith("/latest")) ZeroUpstreamRelease.Page("${ZeroGitHub.RELEASES}/tag/$newTag", html)
        else ZeroUpstreamRelease.Page(url, """<li><a href="/LocalizeLimbusCompany/LocalizeLimbusCompany/releases/download/$newTag/LimbusLocalize_$newTag.7z">7z</a><clipboard-copy value="sha256:${"b".repeat(64)}"></clipboard-copy></li>""")
    }

    @Test fun releaseDateIsNotTheSignedCommitOrAnUnrelatedTimestamp() {
        val release = """released this
            <relative-time class="no-wrap" prefix="" datetime="2027-01-01T05:46:37Z">01 Jan</relative-time>"""
        val commit = """<relative-time datetime="2026-12-25 14:39:38 UTC" threshold="PT0S"></relative-time>"""
        val other = """<relative-time datetime="2026-12-25T14:39:38Z"></relative-time>"""
        for (html in listOf(release + commit, commit + release, other + release + commit)) {
            val value = JSONObject(fromPage(html))
            assertEquals("2027-01-01T05:46:37Z", value.getString("published_at"))
            assertEquals(newTag, value.getString("tag_name"))
        }
        assertThrows(IllegalArgumentException::class.java) { fromPage(commit) }
        assertThrows(IllegalArgumentException::class.java) { fromPage(other + other) }
        assertThrows(IllegalArgumentException::class.java) { fromPage(release + release) }
    }

    private fun upstream() = fromPage("""<relative-time datetime="2027-01-01T05:46:37Z" />""")
    private val cache = org.junit.rules.TemporaryFolder()
    @get:org.junit.Rule val folder get() = cache

    @Test fun validReleaseJsonNeedsNoHtmlOrFeed() {
        val lookup = ZeroReleaseLookup(cache.root.toPath().resolve("retry"), { now }, { upstream() },
            { error("HTML should not be requested") })
        assertEquals(newTag, GitHubSnapshotCodec.parseResponse(lookup.latest(),now).tag)
    }

    @Test fun apiLimitSkipsOnlyRestSurvivesColdStartAndExpires() {
        var attempts = 0
        var pages = 0
        var at = now
        val file = cache.root.toPath().resolve("retry")
        fun check() = ZeroReleaseLookup(file,{ at },{
            attempts++
            if (attempts==1) throw ProjectFetchException(ProjectIssue.RateLimited,now+90_000)
            upstream()
        },{ pages++;upstream() }).latest()
        assertEquals(upstream(),check())
        at += 4_000
        check()
        assertEquals(1, attempts)
        assertEquals(2, pages)
        at += 90_000
        check()
        assertEquals(2, attempts)
        assertEquals(2, pages)
    }

    @Test fun untrustedOrBrokenApiCannotPoisonCacheOrDropChecksum() {
        val original = upstream()
        val invalid = listOf(
            original.replace("LocalizeLimbusCompany", "different"),
            original.replace("sha256:", "invalid:"),
            original.replace("2027-01-01T05:46:37Z","unexpected"),
            original.replace(".7z", ".bin"),
            JSONObject(original).apply { getJSONArray("assets").put(getJSONArray("assets")[0]) }.toString(),
            JSONObject(original).apply { getJSONArray("assets").getJSONObject(0).put("size",0) }.toString()
        )
        for (bad in invalid) {
            val lookup = ZeroReleaseLookup(cache.root.toPath().resolve("retry"), { now }, { bad }, { original })
            assertEquals(original, lookup.latest())
        }
    }

    @Test fun invalidDataIsReportedSeparatelyFromConnectivity() {
        val lookup = ZeroReleaseLookup(cache.root.toPath().resolve("retry"), { now },
            { throw java.io.IOException("offline") }, { "{}" })
        val problem = assertThrows(ProjectFetchException::class.java) { lookup.latest() }
        assertEquals(ProjectIssue.InvalidData, problem.issue)
    }

    @Test fun cancelNeverTriggersAnAdditionalRequestOrLeavesLoading() {
        val lookup = ZeroReleaseLookup(cache.root.toPath().resolve("retry"), { now },
            { throw java.util.concurrent.CancellationException() }, { error("unexpected fetch") })
        val repo = GitHubProjectRepository(cache.root.toPath().resolve("state"), lookup::latest, { now })
        assertThrows(java.util.concurrent.CancellationException::class.java) { repo.refresh() }
        assertFalse(repo.cached().loading)
    }
    @Test fun rejectsAssetsForAnotherTagBeforeReadingRows() {
        assertThrows(IllegalArgumentException::class.java) {
            ZeroUpstreamRelease.fetch { url ->
                if (url.endsWith("/latest")) ZeroUpstreamRelease.Page("${ZeroGitHub.RELEASES}/tag/$newTag",
                    """<relative-time datetime="2027-01-01T05:46:37Z">""")
                else ZeroUpstreamRelease.Page("${ZeroGitHub.RELEASES}/expanded_assets/2026122501", "")
            }
        }
    }

    @Test fun firstLaunchTransientFailureRetriesOnlyOnceAndHonoursTheNextLimit() {
        var calls=0
        val file=cache.root.toPath().resolve("temporary")
        val lookup=ZeroReleaseLookup(file,{ now },{
            if(++calls==1)throw java.net.SocketTimeoutException()
            upstream()
        },{ throw java.io.IOException("network temporarily unavailable") })
        assertEquals(upstream(),lookup.latest())
        assertEquals(2,calls)
        var limited=0
        val restricted=ZeroReleaseLookup(file,{now},{
            limited++
            throw ProjectFetchException(ProjectIssue.RateLimited,now+120_000L)
        },{ throw java.io.IOException() })
        repeat(2){assertThrows(java.io.IOException::class.java){restricted.latest()}}
        assertEquals(1,limited)
        var retry=0
        val offline=ZeroReleaseLookup(cache.root.toPath().resolve("offline"),{now},{
            retry++
            throw java.io.IOException()
        },{throw java.io.IOException()})
        assertThrows(java.io.IOException::class.java){offline.latest()}
        assertEquals(2,retry)
    }

}
