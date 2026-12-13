package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseDifficultyTest {
    private val normal=CruisePlanSettings(mirror=true,hard=false,battle=false)
    @Test fun switchOnEveryEligibleFloorPersistsAndRestores() {
        for(end in 2..5)for(start in 2..end) {
            val p=normal.withMirrorFloors(endFloor=end).withHardFrom(start)
            assertEquals(p,CruisePlanSettings.parse(p.json()))
            val o=p.plan().steps.single().options
            for(f in 1..end) {
                val saved=JSONObject().put("floor",f-1).put("theme",35).put("hard",f>=start)
                assertTrue(CruiseDifficulty.matches(o,saved))
                assertFalse(CruiseDifficulty.matches(o,saved.put("hard",f<start)))
            }
            val next=JSONObject().put("floor",start-1).put("theme",0).put("clearedFloor",start-2).put("hard",false)
            assertTrue(CruiseDifficulty.matches(o,next))
        }
    }
    @Test fun fullHardAndMixedCannotBeConfusedOnImport() {
        assertFalse(normal.json().has("hardFromFloor"))
        val mixed=normal.withHardFrom(4)
        assertEquals(2,mixed.withMirrorFloors(endFloor=2).hardFromFloor)
        assertEquals(0,mixed.withMirrorFloors(endFloor=1).hardFromFloor)
        assertEquals(0,mixed.withMirrorFloors(true,15).hardFromFloor)
        assertEquals(4,CruiseDifficulty.from(mixed.json().put("hardFromFloor",4L)))
        for((key,v) in listOf("hardFromFloor" to 4294967299L,"weeklyBonus" to 0.5,"endFloor" to "4","endFloor" to 6,"hardFromFloor" to 6,"weeklyBonus" to 2,"hard" to true,"hardFromFloor" to 2.5))
            assertTrue(runCatching{CruisePlanSettings.parse(mixed.json().put(key,v))}.isFailure)
    }
}
