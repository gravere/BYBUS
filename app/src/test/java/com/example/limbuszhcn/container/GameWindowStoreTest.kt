package com.example.limbuszhcn.container

import com.lody.virtual.client.automation.LimbusViewport
import com.lody.virtual.client.automation.LimbusResolutionPolicy
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class GameWindowStoreTest {
    @Test fun noControlsUntilEnabledAndInvalidValuesStayOff() {
        val dir = Files.createTempDirectory("game-window")
        try {
            val first = GameWindowStore(dir)
            assertEquals(0, first.read())
            assertFalse(Files.exists(dir.resolve("game-display")))
            for (mode in listOf(1,2,3,1,0)) {
                first.write(mode)
                assertEquals(mode, GameWindowStore(dir).read())
            }
            assertThrows(IllegalArgumentException::class.java) { first.write(4) }
            for (bad in listOf("","-1","4","1x","00","x")) {
                Files.write(dir.resolve("game-display/window-mode"), bad.toByteArray(Charsets.UTF_8))
                assertEquals(0, first.read())
            }
        } finally { dir.toFile().deleteRecursively() }
    }

    @Test fun desktopReturnsToPortraitOnlyForAConfirmedExistingPlayer() {
        val dir=Files.createTempDirectory("desktop-window")
        try {
            val store=GameWindowStore(dir)
            for(mode in listOf(0,1,2,3)) {
                store.write(mode)
                assertFalse(store.restoreDesktopPortrait(false,true){true})
                assertFalse(store.restoreDesktopPortrait(true,false){true})
                var count=0
                assertFalse(store.restoreDesktopPortrait(true,true){++count==1})
                assertEquals(mode,store.read())
                assertEquals(mode==1,store.restoreDesktopPortrait(true,true){true})
                assertEquals(if(mode==1)3 else mode,store.read())
            }
        } finally { dir.toFile().deleteRecursively() }
    }

    @Test fun fitsWithinCutoutsAndRoundTripsInputAtAllRenderScales() {
        val devices = listOf(
            intArrayOf(3200,1440,4,130,0,0,0), intArrayOf(1440,3200,4,0,100,0,90),
            intArrayOf(2560,1600,2,0,56,38,54), intArrayOf(1280,720,2,0,42,36,35),
            intArrayOf(1860,1860,3,0,0,0,80), intArrayOf(720,640,3,0,0,0,0)
        )
        for (d in devices) {
            val w=d[0];val h=d[1]
            var last=0f
            for(size in listOf(60,80,100)) {
                val v=LimbusViewport.fit(w,h,d[2].toFloat(),d[3],d[4],d[5],d[6],size)
                assertTrue(v.scale>last && v.scale<1)
                last=v.scale
                assertTrue(v.left>=d[3] && v.top>=d[4])
                assertTrue(v.left+w*v.scale+(if(v.sidebar)v.panelSize else 0f)<=w-d[5])
                assertTrue(v.top+h*v.scale+(if(!v.sidebar)v.panelSize else 0f)<=h-d[6])
                assertFalse(v.contains(v.left-1,v.top))
                assertFalse(v.contains(v.left,v.top+h*v.scale))
                for(i in 0..10)for(j in 0..10) {
                    val px=i*(w-1)/10f;val py=j*(h-1)/10f
                    val x=v.left+px*v.scale;val y=v.top+py*v.scale
                    assertTrue(v.contains(x,y))
                    for(percent in listOf(50,75,100)) {
                        val sx=LimbusResolutionPolicy.inputScale(w*percent/100,w.toFloat())
                        val sy=LimbusResolutionPolicy.inputScale(h*percent/100,h.toFloat())
                        assertEquals(px*sx,v.gameX(x)*sx,.002f)
                        assertEquals(py*sy,v.gameY(y)*sy,.002f)
                    }
                }
            }
        }
    }
}
