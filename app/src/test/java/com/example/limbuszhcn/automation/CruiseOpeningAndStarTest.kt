package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseOpeningAndStarTest {
    @Test fun firstFightNotEveryFightOrEveryFloor() {
        val p=SmartPolicy(enabled=true,guardIdentity=10414,guardTurns=5,guardOpeningBattle=true)
        val b=JSONObject().put("turnKnown",true).put("stageType","MIRROR_DUNGEON").put("guardFloorIndex",0).put("round",1)
        assertNull(p.guardThisTurn(b))
        for(index in 0..1) for(first in listOf(true,false)) for(round in 1..7) {
            b.put("guardFloorIndex",index).put("openingBattle",first).put("round",round)
            assertEquals(index==0&&first&&round<=5,p.guardThisTurn(b))
        }
        assertEquals(false,p.guardThisTurn(b.put("round",1).put("stageType","NORMAL")))
        assertEquals(p,SmartRuleShare.preview(SmartRuleShare.export(p),p))
        assertEquals(p,SmartPolicy.parse(p.json()))
        assertFalse(SmartPolicy().guardOpeningBattle)
    }

    private fun panel()=JSONObject().put("fixedResult",false).put("resultTier",4).put("starPrice","20")
        .put("starBalance","1,300").put("starAvailable",1300).put("starCount",2).put("starlight",false)
    @Test fun realBenchNeedsItsOwnIntermediateConfirmation() {
        val s=JSONObject();val tx=JSONObject()
        val p=panel().put("starAskVisible",true).put("starAskOpen",true).put("starAskText","是否要消耗<color=#aaa>5</color>星芒以提升合成概率？")
            .put("starAskConfirm",-979926).put("starAskCancel",-979856).put("starCount",0).put("resultTier",2)
            .put("starPrice","5").put("starAvailable",2713).put("starBalance","2713")
        assertFalse(CruiseFusionStars.promptMatches(s,tx,p,20))
        CruiseFusionStars.remember(tx,p,5,101L)
        assertTrue(CruiseFusionStars.promptMatches(s,tx,p,5))
        assertFalse(CruiseFusionStars.promptMatches(s,tx,p,4))
        for((key,v) in listOf("starAskOpen" to false,"starAskVisible" to false,"starAskText" to "是否要消耗15星芒？",
            "starAskText" to "5 / 20","starAskConfirm" to -979856,"starCount" to 1,"starAvailable" to 2712,"resultTier" to 3)) {
            assertFalse(key,CruiseFusionStars.promptMatches(s,tx,JSONObject(p.toString()).put(key,v),20))
        }
        assertFalse(CruiseFusionStars.promptMatches(s,tx.put("starRejected",true),p,20))
    }
    @Test fun stablePricePaidOnceAcrossShopsAndResetsAtNextRun() {
        val s=JSONObject()
        val tx=JSONObject()
        val panel=panel()
        val modal=JSONObject().put("starlight",true).put("resultTier",4)
        assertEquals(20,CruiseFusionStars.quote(s,tx,panel,20))
        CruiseFusionStars.remember(tx,panel,20,37L)
        assertFalse(CruiseFusionStars.reserve(s,tx,panel,modal,20))
        panel.put("starlight",true)
        assertFalse(CruiseFusionStars.reserve(s,tx,panel.put("starPrice","10"),modal,20))
        assertTrue(CruiseFusionStars.reserve(s,tx,panel.put("starPrice","20"),modal,20))
        assertFalse(CruiseFusionStars.reserve(s,tx,panel,modal,100))
        assertEquals(20,s.getInt("fusionStarsSpent"))
        assertNull(CruiseFusionStars.quote(s,JSONObject(),panel(),20))
        CruisePlanRunner.clearRound(s)
        assertEquals(20,CruiseFusionStars.quote(s,JSONObject(),panel(),20))
    }
    @Test fun noImplicitOrUnpricedStarPayments() {
        val s=JSONObject(); val tx=JSONObject()
        for(n in listOf(0,19))assertNull(CruiseFusionStars.quote(s,tx,panel(),n))
        for((k,v) in listOf("starCount" to -1,"starAvailable" to 19,"starPrice" to "20/40","fixedResult" to true,
                "starBalance" to "19","resultTier" to 0))assertNull(CruiseFusionStars.quote(s,tx,panel().put(k,v),20))
        assertFalse(CruiseFusionStars.reserve(s,tx,panel(),JSONObject().put("starlight",true),20))
        assertTrue(CruiseFusionStars.reserve(s,tx,panel(),JSONObject().put("starlight",false),0))
        assertNull(CruiseFusionStars.quote(s,tx.put("expectedResult",9001),panel(),20))
    }
    @Test fun screenShadeDoesNotStrandPausedOrFinishedTasks() {
        for(status in listOf("waiting","running","recovering","paused","done","ended","idle"))
            assertEquals(status in setOf("waiting","running","recovering"),CruiseShade.active(JSONObject().put("status",status)))
        assertFalse(CruiseShade.active(null))
    }
}
