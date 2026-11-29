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
            ZeroUpstreamRelease.Page("${ZeroGitHub.RELEASES}/tag/2026112801", if(url.endsWith("/latest")) "<relative-time datetime=\"2026-11-28T05:51:27Z\">" else "")
        } }
    }
}
