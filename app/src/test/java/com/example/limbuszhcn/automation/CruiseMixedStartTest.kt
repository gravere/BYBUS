package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusBattleStartEvidence
import com.lody.virtual.client.automation.LimbusGestureOwnership
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseMixedStartTest {
    private fun slot(i:Int,guard:Boolean=false)=JSONObject().put("action",i).put("unit",i)
        .put("identity",10000+i).put("playable",true).put("picked",i*10+1)
        .put("defense",200+i).put("selectedDefense",guard).put("equipped",guard)
        .put("hand",JSONArray().put(JSONObject().put("id",i*10+1).put("skill",1000+i)))
    private fun board()=JSONObject().put("active",true).put("supported",true).put("focused",false)
        .put("turnKnown",true).put("round",1).put("controllerId",54).put("tactics",true)
        .put("guardFloorIndex",0).put("defenseComplete",true).put("selectedAll",true).put("endEnabled",true)
        .put("barRead",7).put("slotCount",7).put("defenseSlots",JSONArray((1..7).map{slot(it,it==2)}))
    private fun animationBoard()=board().put("defenseComplete",false).put("defenseSlots",JSONArray())
    private fun state()=JSONObject().put("status","running")
        .put("battleOptions",CruiseBattleOptions(smart=SmartPolicy(enabled=true,rules=emptyList())).json())

    @Test fun mixedReadyHandGetsOneFreshStartReplanWithoutCountingTwice() {
        val s=state()
        val b=board()
        assertNull(OrdinaryGuard.startKey(s,b))
        val key=LimbusBattleStartEvidence.mixedChain(b)!!
        fun delivered(retry:Boolean) {
            s.put("pending",JSONObject().put("id","start").put("purpose","start")
                .put("createdAt",if(retry)3100 else 900).put("control",500).put("path","Battle/Start")
                .put("displayEpoch",1).put("pid",12).put("generation",if(retry)5 else 1)
                .put("battleController",54).put("battleRound",1).put("selectionChain",key)
                .put("guardStartRetry",retry))
            assertTrue(CruiseReceipts.settle(s,JSONObject().put("id","start").put("delivered",true)
                .put("at",if(retry)3200 else 1000)))
            assertEquals(1,s.optInt("turns"))
        }
        delivered(false)
        for(n in 2L..4L)assertNull(CruiseBattle.next(s,frame(b,n),n*600))
        assertEquals("start",CruiseBattle.next(s,frame(b,5),3000)?.purpose)
        assertEquals(900,s.optInt("battleStartReplanOriginalAt"))
        delivered(true)
        for(n in 6L..12L)assertNull(CruiseBattle.next(s,frame(b,n),n*600))
        assertEquals(1,s.optInt("turns"))
    }

    private fun frame(b:JSONObject,n:Long)=CruiseFrame(12,n,n*600,1600,720,listOf(
        CruiseControl(500,"Battle/Start",emptyList(),100.0,200.0,role="battle_start"),
        CruiseControl(501,"Battle/P",emptyList(),150.0,200.0,role="battle_winrate")
    ),"battle",JSONObject().put("battle",b).put("focused",true).put("displayEpoch",1)
        .put("capturedElapsed",n*600).put("controls",JSONArray()))

    @Test fun mixedReplanRejectsChangedSelectionContextAndIncompleteEvidence() {
        for(kind in listOf("manual","slot","card","skill","guard","unlinked","incomplete","duplicate",
            "controller","round","epoch","button","animation","popup","frozen","sameFrame","stale")) {
            val s=state()
            val b=board()
            val key=LimbusBattleStartEvidence.mixedChain(b)!!
            s.put("pending",JSONObject().put("id","s").put("purpose","start").put("createdAt",900)
                .put("control",500).put("path","Battle/Start").put("displayEpoch",1).put("pid",12)
                .put("generation",1).put("battleController",54).put("battleRound",1).put("selectionChain",key))
            CruiseReceipts.settle(s,JSONObject().put("id","s").put("delivered",true).put("at",1000))
            for(n in 2L..8L) {
                var f=frame(b,if(kind=="sameFrame")2 else n)
                if(n>=3)when(kind) {
                    "manual"->f.raw.put("lastUserInput",JSONObject().put("at",1100))
                    "slot"->b.getJSONArray("defenseSlots").getJSONObject(0).put("action",94)
                    "card"->b.getJSONArray("defenseSlots").getJSONObject(0).put("picked",12)
                    "skill"->b.getJSONArray("defenseSlots").getJSONObject(0).getJSONArray("hand").getJSONObject(0).put("skill",99)
                    "guard"->b.getJSONArray("defenseSlots").getJSONObject(1).put("selectedDefense",false)
                    "unlinked"->b.put("selectedAll",false)
                    "incomplete"->b.put("defenseComplete",false)
                    "duplicate"->b.getJSONArray("defenseSlots").getJSONObject(0).put("action",2)
                    "controller"->b.put("controllerId",55)
                    "round"->b.put("round",2)
                    "epoch"->f.raw.put("displayEpoch",2)
                    "button"->f=f.copy(controls=f.controls.map{if(it.id==500)it.copy(id=502)else it})
                    "animation"->f=f.copy(controls=emptyList())
                    "popup"->f=f.copy(controls=f.controls+CruiseControl(9,"Battle/Popup(Clone)",emptyList(),5.0,7.0))
                    "stale"->f.raw.put("capturedElapsed",1100)
                }
                if(kind=="frozen")f.raw.put("privateDisplay",true).put("displayFrames",10).put("displayLastFrameElapsed",1100)
                assertNull("$kind/$n",CruiseBattleReceipt.linkedStart(s,f,n*600,kind=="animation"&&n>=3))
            }
        }
    }

    @Test fun retryRetainsOriginalManualInputCutoffAtDown() {
        val request=JSONObject().put("createdAt",3100).put("guardStartRetry",true)
        assertEquals(0L,LimbusBattleStartEvidence.unchangedSince(request))
        request.put("selectionUnchangedSince",900)
        val original=LimbusBattleStartEvidence.unchangedSince(request)
        assertEquals(900L,original)
        val gestures=LimbusGestureOwnership()
        assertTrue(gestures.canBeginAutomatic(original))
        // Touch occurred after host proof, but before the retry was enqueued.
        gestures.beginManual(3000)
        gestures.endManual()
        assertTrue(gestures.canBeginAutomatic(3100))
        assertFalse(gestures.canBeginAutomatic(original))
        request.put("selectionUnchangedSince",3200)
        assertEquals(0L,LimbusBattleStartEvidence.unchangedSince(request))
    }

    @Test fun mixedStartRequiresObservedAnimationOrRealRoundAdvance() {
        fun waiting():JSONObject {
            val s=state()
            val b=board()
            CruiseBattleWait.delivered(s,JSONObject().put("pid",12).put("generation",1).put("createdAt",900)
                .put("purpose","start").put("battleController",54).put("battleRound",1)
                .put("selectionChain",LimbusBattleStartEvidence.mixedChain(b)),JSONObject().put("at",1000))
            return s
        }
        for(kind in listOf("selection","unknown","unreadBar","popup","network","frozen","disabledRaw","unlocatedRaw","handStillRead","partialHand","egoOpen")) {
            val s=waiting()
            val b=animationBoard()
            for(n in 2L..5L) {
                var f=frame(b,n).copy(controls=emptyList())
                when(kind) {
                    "selection"->{b.put("selectedAll",false);f=frame(b,n)}
                    "handStillRead"->{b.put("defenseComplete",true).put("defenseSlots",board().getJSONArray("defenseSlots"))}
                    "partialHand"->{b.put("defenseSlots",JSONArray().put(slot(1)))}
                    "egoOpen"->b.put("ego",JSONObject().put("open",true))
                    "unknown"->f.raw.remove("battle")
                    "unreadBar"->b.put("barRead",0)
                    "popup"->f=f.copy(controls=listOf(CruiseControl(9,"Battle/Popup(Clone)",emptyList(),5.0,7.0)))
                    "network"->f.raw.put("models",JSONArray().put(JSONObject().put("type","NetworkingUI").put("connecting",true)))
                    "frozen"->f.raw.put("privateDisplay",true).put("displayFrames",10).put("displayLastFrameElapsed",1100)
                    "disabledRaw","unlocatedRaw"->f.raw.put("controls",JSONArray().put(JSONObject()
                        .put("role","battle_start").put("path",JSONArray().put("Battle").put("Start"))
                        .put("enabled",kind=="unlocatedRaw").put("located",kind=="disabledRaw")))
                }
                assertFalse(kind,CruiseBattleWait.transitioned(s,f,true))
            }
        }
        val animation=waiting()
        assertFalse(CruiseBattleWait.transitioned(animation,frame(animationBoard(),2).copy(controls=emptyList()),true))
        assertTrue(CruiseBattleWait.transitioned(animation,frame(animationBoard(),3).copy(controls=emptyList()),true))
        val rounds=waiting()
        assertTrue(CruiseBattleWait.transitioned(rounds,frame(board().put("round",2),2),false))
    }

    @Test fun interruptedCorrectiveStartCannotAcceptDisabledRawBarOrIssueThirdStart() {
        for(reason in listOf("touch_cancelled","game_frames_stalled")) {
            val b=board()
            val s=state().put("battlePhase","await_transition").put("battleStartReplannedRound","12:54:1")
            s.put("pending",JSONObject().put("id","retry").put("purpose","start").put("createdAt",900)
                .put("pid",12).put("generation",1).put("displayEpoch",1).put("battleController",54).put("battleRound",1)
                .put("control",500).put("path","Battle/Start").put("guardStartRetry",true)
                .put("selectionChain",LimbusBattleStartEvidence.mixedChain(b)))
            val receipt=JSONObject().put("id","retry").put("attempted",true).put("delivered",false).put("reason",reason).put("at",1000)
            assertTrue(CruiseBattleReceipt.begin(s,frame(b,1),receipt,1100))
            CruiseReceipts.settle(s,receipt)
            for(n in 2L..5L) {
                val f=frame(b,n).copy(controls=emptyList())
                f.raw.put("controls",JSONArray().put(JSONObject().put("role","battle_start")
                    .put("enabled",false).put("located",false)))
                assertNull(CruiseBattleReceipt.next(s,f,n*600))
                assertTrue(s.has(CruiseBattleReceipt.KEY))
                assertEquals("await_transition",s.optString("battlePhase"))
            }
            assertNull(CruiseBattleReceipt.next(s,frame(b,6),3600))
            assertTrue(s.has(CruiseBattleReceipt.KEY))
            assertEquals("await_transition",s.optString("battlePhase"))
            assertNull(CruiseBattleReceipt.next(s,frame(animationBoard(),7).copy(controls=emptyList()),4200))
            assertTrue(s.has(CruiseBattleReceipt.KEY))
            assertNull(CruiseBattleReceipt.next(s,frame(animationBoard(),8).copy(controls=emptyList()),4800))
            assertFalse(s.has(CruiseBattleReceipt.KEY))
            assertEquals("battle_animation",s.getJSONObject("battleStartEvidence").optString("result"))
            assertEquals(0,s.optInt("turns")) // already-counted corrective attempt adds no turn
        }
    }

    @Test fun onlyUntouchedInitialMixedStartMayReplanAChangedDownWitness() {
        for(kind in listOf("initial","retry","attempted","delivered","missingWitness","manual")) {
            val s=state()
            val b=board()
            val pending=JSONObject().put("id","start").put("purpose","start").put("createdAt",900)
                .put("pid",12).put("generation",1).put("battleController",54).put("battleRound",1)
                .put("selectionChain",LimbusBattleStartEvidence.mixedChain(b)).put("guardStartRetry",kind=="retry")
            if(kind=="missingWitness")pending.remove("selectionChain")
            s.put("pending",pending)
            val f=frame(b,2)
            if(kind=="manual")f.raw.put("lastUserInput",JSONObject().put("at",1100))
            val receipt=JSONObject().put("id","start").put("attempted",kind=="attempted").put("delivered",kind=="delivered")
                .put("reason","battle_selection_changed")
            assertEquals(kind,kind=="initial",CruiseReceipts.retryBattle(s,f,receipt,1200))
            if(kind=="initial") {
                assertTrue(CruiseReceipts.retryBattle(s,f,receipt,1200))
                assertTrue(CruiseReceipts.retryBattle(s,f,receipt,1200))
                assertFalse(CruiseReceipts.retryBattle(s,f,receipt,1200))
            }
        }
    }

    @Test fun mixedFingerprintCannotBeMadeFromFlagsWithoutAnExactLinkedHand() {
        assertNotNull(LimbusBattleStartEvidence.mixedChain(board()))
        for(kind in listOf("unknown","focused","missing","duplicate","unpicked","ambiguous","drawing","allGuard","allAttack","unequippedGuard","missingUnit")) {
            val b=board()
            val rows=b.getJSONArray("defenseSlots")
            when(kind) {
                "unknown"->b.put("turnKnown",false)
                "focused"->b.put("focused",true)
                "missing"->rows.remove(6)
                "duplicate"->rows.getJSONObject(0).put("action",2)
                "unpicked"->rows.getJSONObject(0).put("picked",0)
                "ambiguous"->rows.getJSONObject(0).getJSONArray("hand").put(JSONObject().put("id",11).put("skill",1001))
                "drawing"->b.put("guardDrawing",true)
                "unequippedGuard"->rows.getJSONObject(1).put("equipped",false)
                "missingUnit"->rows.getJSONObject(0).remove("unit")
                "allGuard"->(0 until rows.length()).forEach{rows.getJSONObject(it).put("selectedDefense",true)}
                "allAttack"->(0 until rows.length()).forEach{rows.getJSONObject(it).put("selectedDefense",false)}
            }
            assertNull(kind,LimbusBattleStartEvidence.mixedChain(b))
        }
    }
}