package com.example.limbuszhcn.container

import com.lody.virtual.client.automation.LimbusResolutionPolicy as Policy
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GameResolutionStoreTest {
    @get:Rule val temporary=TemporaryFolder()
    @Test fun savedChoiceIsReadByAnotherProcessAndDefaultsAreReversible() {
        val files=temporary.root.toPath()
        assertEquals(GameResolution(),GameResolutionStore(files).read())
        GameResolutionStore(files).write(GameResolution(75,50))
        assertEquals(GameResolution(75,50),GameResolutionStore(files).read())
        GameResolutionStore(files).write(GameResolution())
        assertEquals(GameResolution(),GameResolutionStore(files).read())
    }
    @Test fun malformedOrPartialConfigDoesNotResizeGame() {
        val store=GameResolutionStore(temporary.root.toPath());Files.createDirectories(store.directory)
        for(text in listOf("","50","0:0","200:50","50:10","100:50:50","x".repeat(100))) {
            Files.write(store.directory.resolve("resolution"),text.toByteArray())
            assertEquals(GameResolution(),store.read())
        }
    }
    @Test fun backgroundOverrideRestoresFrontSettingWithoutCumulativeScaling() {
        assertEquals(50,Policy.effective(75,50,true))
        assertEquals(75,Policy.effective(75,50,false))
        assertEquals(75,Policy.effective(75,0,true))
        for((w,h) in listOf(3096 to 2064,2400 to 1080,1080 to 2400,1600 to 1067)) {
            for(p in listOf(100,75,50)) {
                val size=Policy.size(w,h,p)
                assertTrue(kotlin.math.abs(size[0].toDouble()/size[1]-w.toDouble()/h)<.004)
                assertTrue(size[0]<=w&&size[1]<=h)
            }
            assertArrayEquals(intArrayOf(w,h),Policy.size(w,h,100))
        }
    }
    @Test fun touchCoordinatesScaleRelativeToOriginalBufferNotDeviceSize() {
        assertEquals(.5f,Policy.inputScale(1548,3096f),0f)
        assertEquals(.75f,Policy.inputScale(2322,3096f),0f)
        assertEquals(1f,Policy.inputScale(3096,3096f),0f)
        assertEquals(.5f,Policy.inputScale(1200,2400f),0f)
        assertEquals(1f,Policy.inputScale(0,3096f),0f)
        assertEquals(1f,Policy.inputScale(1548,Float.NaN),0f)
    }
}
