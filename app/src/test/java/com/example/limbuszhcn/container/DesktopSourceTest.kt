package com.example.limbuszhcn.container

import com.example.limbuszhcn.container.AndroidInstalledGameImporter.Companion.Desktop
import org.junit.Assert.*
import org.junit.Test

class DesktopSourceTest {
    @Test fun onlyAnInstalledSameProfileSourceCanOfferAnIndependentCopy() {
        val pkg=LocalContainerRuntime.GAME_PACKAGE
        val base="/data/app/game/base.apk"
        val splits=listOf("/data/app/game/data.apk","/data/app/game/arm64.apk")
        fun paths(actual:String?=pkg,installed:Boolean=true,own:Boolean=true,path:String?=base,parts:List<String> = splits) =
            DesktopSource.paths(pkg,actual,installed,own,path,parts)
        assertEquals(listOf(base)+splits,paths())
        assertNull(paths(actual="another.package"))
        assertNull(paths(installed=false))
        assertNull(paths(own=false))
        assertNull(paths(path=null))
        assertNull(paths(parts=splits+base))
        assertNull(paths(parts=listOf("relative.apk")))
    }

    @Test fun fallbackFilesNeverAuthorizeFollowSystemOrOverwriteAnExistingCopy() {
        val match=Desktop(517,"1.122.1")
        assertEquals(517L,match.followCode)
        val recovered=match.copy(availability=DesktopAvailability.CopyOnly)
        assertEquals(517L,recovered.code)
        assertNull(recovered.followCode)
        assertNull(match.copy(availability=DesktopAvailability.Archived).followCode)
        assertNull(match.copy(availability=DesktopAvailability.Unavailable).followCode)
        assertNull(match.copy(availability=DesktopAvailability.Disabled).followCode)
        assertNull(Desktop().followCode)
    }
}
