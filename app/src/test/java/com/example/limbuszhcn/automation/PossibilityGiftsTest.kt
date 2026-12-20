package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PossibilityGiftsTest {
    private val strategy=MirrorStrategy(startBuffs=listOf(109),preferredGifts=setOf(9011),
        possibilityGifts=listOf(9040,9013,9012))
    private fun setup(config:MirrorStrategy=strategy)=CruisePlanSettings(mirror=true,battle=false,hard=false,strategy=config)
    private fun state()=JSONObject().put("status","running").put("plan",setup().plan().json()).put("planStep",0)
    private fun offer(selected:Set<Int> = emptySet(),maximum:Int=1,floor:Int=0,omit:Int=0,
                      ids:List<Int> = listOf(9011,9012,9013)):CruiseFrame {
        val raw=JSONArray().put(JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager")
            .put("floor",floor).put("clearedFloor",floor-1).put("running",true).put("hard",false))
            .put(JSONObject().put("type",PossibilityGifts.PANEL).put("maximum",maximum)
                .put("confirm",44).put("selectedCount",selected.size))
        ids.forEachIndexed {i,id->raw.put(JSONObject().put("type",PossibilityGifts.ITEM)
            .put("selected",id in selected).put("gift",id).put("select",i+1))}
        return CruiseFrame(71,2,3000,1200,800,(listOf(1,2,3,44)-omit).map{
            CruiseControl(it,"SelectEgoGiftPanel/Slot$it",emptyList(),it*12.0,20.0)
        },"bonus",JSONObject().put("models",raw))
    }
    private fun next(s:JSONObject,f:CruiseFrame,config:MirrorStrategy=strategy)=
        CruiseMirror.next(s,f,setup(config).plan().steps.single(),3000+f.generation)?.control?.id

    @Test fun postEliteSingleGiftTakesPriorityOverStaleCombatWithoutEverGivingUp() {
        fun tap(selected:Boolean,confirm:Int=44,agree:Boolean=true):Int? {
            val f=offer(if(selected)setOf(9011) else emptySet(),floor=1,ids=listOf(9011))
            val panel=f.raw.getJSONArray("models").getJSONObject(1)
            panel.put("giveUp",3).put("confirm",confirm)
            if(!agree)panel.put("selectedCount",0)
            f.raw.put("battle",JSONObject().put("active",true))
            return CruisePlanRunner.next(state(),f,3000)?.control?.id
        }
        assertEquals(1,tap(false))
        assertEquals(44,tap(true))
        assertNull(tap(true,3))
        assertNull(tap(true,agree=false))
    }

    @Test fun priorityWinsOnlyOnFirstFloorWithThatBuff() {
        assertEquals(3,next(state(),offer()))
        assertEquals(1,next(state(),offer(floor=1)))
        assertEquals(1,next(state().put(PossibilityGifts.CLOSED,true),offer()))
        assertEquals(1,next(state(),offer(),strategy.copy(startBuffs=listOf(100))))
        assertEquals(1,next(state(),offer(),strategy.copy(possibilityGifts=emptyList())))
        assertEquals(1,next(state(),offer(ids=listOf(9011,9020,9021))))
    }

    @Test fun twoAndThreeChoicesFollowConfirmedCountAndPreserveManualSelection() {
        for(cap in 2..3) {
            val s=state()
            val chosen=linkedSetOf<Int>()
            for(i in 0 until cap) {
                assertEquals(3-i,next(s,offer(chosen,cap).copy(generation=3L+i)))
                chosen.add(9013-i)
            }
            assertEquals(44,next(s,offer(chosen,cap).copy(generation=7)))
            assertFalse(s.has("observationTx"))
            assertFalse(s.has("starSpent"))
        }
        assertEquals(3,next(state(),offer(setOf(9011),2)))
        assertEquals(44,next(state(),offer(setOf(9011),1)))
    }

    @Test fun waitForBindingAndNeverGuessOnTransition() {
        assertNull(next(state(),offer(omit=3)))
        val f=offer()
        f.raw.getJSONArray("models").getJSONObject(1).put("selectedCount",1)
        assertNull(next(state(),f))
        assertFalse(PossibilityGifts.active(state(),offer().copy(raw=JSONObject()),strategy))
        assertFalse(PossibilityGifts.active(state(),offer(),strategy.copy(manualStartBuffs=true)))
    }

    @Test fun priorityAndPaidListRoundTripIndependently() {
        val profile=AutomationProfile("test","test",AalcImportKind.Team,0,CruiseTestTeams.imported().data,emptyList())
        val config=strategy.copy(observedGifts=listOf(9021),observationBudget=80)
        val file=CruiseConfigExport.build(profile,setup(config),"winrate",false)
        assertEquals(16,JSONObject(file.text).getInt("version"))
        val restored=AalcImport(JSONObject()).read(CruiseShareCode.encode(file.text).toByteArray(),AalcImportKind.TeamCode)
        assertEquals(config,CruisePlanSettings.parse(restored.data.getJSONObject("_bybus_plan")).strategy)
        assertThrows(IllegalArgumentException::class.java){CruiseConfigExport.read(JSONObject(file.text).put("version",15))}
        for(bad in listOf("[5,5]","[0]","[-1]","[1.5]","[4294967297]")) {
            assertThrows(IllegalArgumentException::class.java){MirrorStrategy.parse(config.json().put("possibilityGifts",JSONArray(bad)))}
        }
    }
}
