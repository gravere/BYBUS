package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseThreadPickerTest {
    // Five live rows, only three visible. At the top the fourth button is still
    // centered on the physical screen (y=1239) but below the ScrollRect mask.
    private fun frame(gen: Long, pos: Double = 1.0, skip: Boolean = false, locked: Boolean = true,
                      hidden: Set<Int> = emptySet(), missing: Set<Int> = emptySet()): CruiseFrame {
        val ids = (1..5).map { 100 + it }
        val panel = JSONObject().put("type","MainUI.ThreadDungeonCheckPopup").put("instance",10)
            .put("stages",JSONArray(ids)).put("counter",20).put("scroll",30)
            .put("scrollTop",340).put("scrollBottom",1165).put("scrollLeft",920).put("scrollRight",2260)
            .put("scrollPosition",pos)
        val counter = JSONObject().put("type","MainUI.ContMineCounterUI").put("instance",20)
            .put("minCount",1).put("maxCount",10).put("count",1)
        val models = JSONArray().put(panel).put(counter)
        val controls = mutableListOf(CruiseControl(30,"Popup/Container",emptyList(),1600.0,752.5,"thread_scroll"))
        for (n in listOf(2,4,5,1,3)) {
            if (n in missing) continue
            val y = 2.13 + 469.33 * pos + (n - 1) * 256
            val price = if (skip) 4 else 2
            models.put(JSONObject().put("type","MainUI.ThreadDungeonSelectStageButton").put("instance",100+n)
                .put("index",n-1).put("stage",3+(n-1)*7).put("enter",200+n).put("unlocked",!locked || n!=5)
                .put("count",1).put("skip",skip).put("usesModules",true).put("cost",price).put("unitCost",price))
            if (n !in hidden && y in 0.0..1439.0) controls.add(CruiseControl(200+n,"Popup/Card$n",emptyList(),1600.0,y))
        }
        return CruiseFrame(7,gen,2000+gen*500,3200,1440,controls,"daily",JSONObject().put("models",models))
    }

    private fun task(number: Int = 4, skip: Boolean = false): JSONObject {
        val plan = CruisePlanSettings(daily=true,exp=0,thread=if(skip) 0 else 1,threadStage=number,
            threadSkip=if(skip) 1 else 0,threadContinuous=false,maxModules=4).plan().json()
        return JSONObject().put("status","running").put("plan",plan)
            .put("jobScene","daily").put("jobSceneSince",1000).put("jobGeneration",1)
    }
    private fun step(s:JSONObject,f:CruiseFrame) = CruisePlanRunner.next(s,f,f.elapsed)
    private fun ack(s:JSONObject,gen:Long=3) {
        s.put("lastInput",JSONObject().put("purpose","plan_scroll_thread").put("pid",7)
            .put("at",2000+gen*500+100).put("generation",gen).put("delivered",true))
    }

    @Test fun fourthIgnoresLockedFifthAndWaitsForFreshStationaryRowsInBothModes() {
        for (skip in listOf(false,true)) {
            val s = task(skip=skip)
            val scroll = requireNotNull(step(s,frame(3,skip=skip)))
            assertEquals(30,scroll.control.id)
            assertEquals("plan_scroll_thread",scroll.purpose)
            assertTrue(scroll.dragY < 0 && scroll.control.y + scroll.dragY*1440 > 340)
            assertFalse(s.has("dailySkipReview") || s.has("selectedStage"))
            assertNull(step(s,frame(4,0.0,skip)))
            ack(s)
            assertNull(step(s,frame(3,0.0,skip)))
            assertNull(step(s,frame(5,.35,skip)))
            assertNull(step(s,frame(6,.0,skip)))
            assertNull(step(s,frame(6,.0,skip)))
            assertEquals(204,step(s,frame(7,.0,skip))?.control?.id)
            if (skip) {
                assertEquals(24,s.getJSONObject("dailySkipReview").getInt("stage"))
                assertEquals(4,s.getJSONObject("dailySkipReview").getInt("cost"))
                assertFalse(s.has("dailySkipTx"))
            } else {
                assertEquals(24,s.getInt("selectedStage"))
                assertEquals(2,s.getInt("selectedCost"))
            }
            assertFalse(s.has("dailyScrollState") || s.has("planTransaction"))
        }
    }

    @Test fun reversedAndRecycledRowsUseNumbersInsteadOfCollectionOrder() {
        assertTrue(requireNotNull(step(task(1),frame(3,0.0))).dragY>0)
        assertTrue(requireNotNull(step(task(),frame(3,hidden=setOf(4,5)))).dragY<0)
        assertTrue(requireNotNull(step(task(),frame(3,missing=setOf(4,5)))).dragY<0)
        assertEquals(204,step(task(),frame(3,0.0))?.control?.id)
        assertEquals(205,step(task(5),frame(3,0.0,locked=false))?.control?.id)
        val s=task(5)
        assertNull(step(s,frame(3)))
        assertEquals("paused",s.optString("status"))
        assertTrue(s.optString("label").contains("未解锁"))
    }

    @Test fun unboundFifthPlaceholderCannotBlockFourthOrAuthorizeItself() {
        for (skip in listOf(false,true)) {
            fun withPlaceholder(pos: Double): CruiseFrame {
                val f = frame(3,pos,skip)
                val fifth = f.models("MainUI.ThreadDungeonSelectStageButton").single { it.optInt("index") == 4 }
                fifth.remove("stage")
                fifth.remove("skip")
                return f
            }
            assertTrue(requireNotNull(step(task(4,skip),withPlaceholder(1.0))).dragY < 0)
            assertEquals(204,step(task(4,skip),withPlaceholder(0.0))?.control?.id)
            val locked = task(5,skip)
            assertNull(step(locked,withPlaceholder(0.0)))
            assertEquals("paused",locked.optString("status"))
            val incomplete = withPlaceholder(0.0)
            incomplete.models("MainUI.ThreadDungeonSelectStageButton").single { it.optInt("index")==4 }
                .put("unlocked",true)
            assertNull(step(task(5,skip),incomplete))
        }
    }

    @Test fun refusesUnrelatedPanelsInvalidBoundsAndAmbiguousNumbers() {
        for (mutation in listOf<(CruiseFrame)->Unit>(
            { it.raw.getJSONArray("models").getJSONObject(0).put("scroll",999) },
            { it.raw.getJSONArray("models").getJSONObject(0).put("scrollBottom",1500) },
            { it.raw.getJSONArray("models").getJSONObject(0).put("instance",0) },
            { it.raw.getJSONArray("models").getJSONObject(0).getJSONArray("stages").put(3,120) },
            { it.raw.getJSONArray("models").getJSONObject(2).put("index",3) },
            { it.raw.getJSONArray("models").getJSONObject(2).put("skip",true) },
            { it.raw.getJSONArray("models").put(it.raw.getJSONArray("models").getJSONObject(0)) }
        )) {
            val f=frame(3,0.0)
            mutation(f)
            val s=task()
            assertNull(step(s,f))
            assertFalse(s.has("selectedStage"))
        }
    }

    @Test fun stalledScrollCannotRetryForeverOrClickThroughMask() {
        val s=task()
        var sent=0
        for (generation in 3L..30L) {
            if (s.optString("status")=="paused") break
            step(s,frame(generation))?.let {
                assertEquals(30,it.control.id)
                ack(s,generation)
                sent++
            }
        }
        assertEquals(5,sent)
        assertEquals("paused",s.optString("status"))
        assertFalse(s.has("selectedStage"))
    }
}
