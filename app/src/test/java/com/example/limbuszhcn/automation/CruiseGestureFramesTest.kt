package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusGestureFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CruiseGestureFramesTest {
    @Test fun aMovingTargetGetsTheDragBudgetInTheGuestAndBothReceiptReaders(){
        val g=LimbusGestureFrames(100,1,true)
        fun move(frame:Long,x:Int)=g.followSlot(100+200*frame,frame+1,
            (x.toLong() shl 40)+(300L shl 8),1200,780)
        for(n in 2L..9L)assertEquals(LimbusGestureFrames.MOVE,move(n,300+n.toInt()*8))
        assertEquals(LimbusGestureFrames.UP,move(10,372))
        val p=org.json.JSONObject().put("purpose","battle_smart").put("slotEnd",-3)
        assertTrue(CruiseReceipts.dragging(p))
        assertFalse(LimbusGestureFrames.receiptExpired(10,2510,6000,CruiseReceipts.dragging(p)))
        assertTrue(CruiseReceipts.dragging(p.put("purpose","battle_ego_slot")))
        assertFalse(CruiseReceipts.dragging(p.put("purpose","plan_navigate")))
        val stalled=LimbusGestureFrames(100,1,true)
        assertEquals(LimbusGestureFrames.CANCEL,stalled.followSlot(1701,1,0,1200,780))
    }

    @Test fun trackSameActionAcrossZoomUntilReleasedInsideItsLiveSlot() {
        val g=LimbusGestureFrames(100,0,true)
        fun sample(f:Long,x:Int,y:Int)=g.followSlot(100+f*40,f,(x.toLong() shl 40)+(y.toLong() shl 8),1200,800)
        assertEquals(LimbusGestureFrames.WAIT,sample(1,740,149))
        assertEquals(LimbusGestureFrames.MOVE,sample(2,674,172))
        assertEquals(LimbusGestureFrames.MOVE,sample(3,598,208))
        assertEquals(LimbusGestureFrames.MOVE,sample(4,538,213))
        assertEquals(1f,g.fraction())
        assertEquals(LimbusGestureFrames.MOVE,sample(5,555,220))
        assertEquals(LimbusGestureFrames.WAIT,sample(5,555,220))
        assertEquals(LimbusGestureFrames.UP,sample(6,556,221))
        assertEquals(556f,g.slotX())
        assertEquals(221f,g.slotY())
    }

    @Test fun lostOrRecycledSlotNeverReleasesAtOldCoordinates() {
        for(bad in listOf(-1L,0L,1200L shl 40 or 50000L,900L shl 8 or (8L shl 40))) {
            val g=LimbusGestureFrames(100,0,true)
            assertEquals(LimbusGestureFrames.MOVE,g.followSlot(150,2,(600L shl 40)+40000,1200,800))
            assertEquals(LimbusGestureFrames.CANCEL,g.followSlot(170,3,bad,1200,800))
        }
    }

    @Test fun duplicateEnemyActionOrReusedControlCannotOwnTheEndpoint() {
        fun enemy(a:Int,c:Int)=org.json.JSONObject().put("action",a).put("control",c)
        fun link(second:org.json.JSONObject):Int {
            val b=org.json.JSONObject().put("turnKnown",true).put("controllerId",177).put("round",3)
                .put("defenseTargets",org.json.JSONArray().put(enemy(26,417)).put(second))
            return com.lody.virtual.client.automation.LimbusSmartInput.linkAction(b,417)
        }
        assertEquals(26,link(enemy(27,441)))
        assertEquals(0,link(enemy(26,441)))
        assertEquals(0,link(enemy(27,417)))
    }

    @Test fun speedHoldStaysDownOnlyOnOneLiveAnimationWithNewFrames() {
        val g=LimbusGestureFrames(100,0,false,900)
        for(i in 0..61) {
            val time=100+i*200L
            assertEquals(LimbusGestureFrames.WAIT,g.nextAnimation(time,i.toLong(),-8,-8))
            assertEquals(i>0&&i%5==0,g.renewAnimation(time))
        }
        assertEquals(LimbusGestureFrames.CANCEL,g.nextAnimation(12400,62,-8,0))
        assertFalse(g.renewAnimation(13400))
        assertEquals(LimbusGestureFrames.CANCEL,g.nextAnimation(12450,63,-8,-8))
        fun held()=LimbusGestureFrames(0,7,false,900)
        for(other in listOf(0,8))assertEquals(LimbusGestureFrames.CANCEL,held().nextAnimation(50,8,7,other))
        assertEquals(LimbusGestureFrames.CANCEL,held().nextAnimation(20,6,7,7))
        assertEquals(LimbusGestureFrames.CANCEL,held().nextAnimation(1600,7,7,7))
        val capped=held()
        for(i in 1..14)assertEquals(LimbusGestureFrames.WAIT,capped.nextAnimation(i*1000L,i+7L,7,7))
        assertEquals(LimbusGestureFrames.UP,capped.nextAnimation(15000,22,7,7))
        assertFalse(LimbusGestureFrames.receiptExpired(0,2500,14700,false,"battle_ego_speed"))
        assertTrue(LimbusGestureFrames.receiptExpired(0,2500,18501,false,"battle_ego_speed"))
        assertTrue(LimbusGestureFrames.receiptExpired(0,2500,5101,false,"battle_ego_open"))
        assertTrue(LimbusGestureFrames.receiptExpired(0,2500,5101,false,"battle_ego_select"))
    }
    @Test fun backgroundEgoHoldStartsAtFirstNewUnityFrameWithoutExtendingWatchdog() {
        val press=LimbusGestureFrames(0,10,false,850)
        assertEquals(LimbusGestureFrames.WAIT,press.next(175,10,true))
        assertEquals(LimbusGestureFrames.WAIT,press.next(214,11,true))
        assertEquals(LimbusGestureFrames.WAIT,press.next(851,14,true))
        assertEquals(LimbusGestureFrames.UP,press.next(1065,15,true))
        val stalled=LimbusGestureFrames(0,10,false,1000)
        assertEquals(LimbusGestureFrames.WAIT,stalled.next(732,11,true))
        assertEquals(LimbusGestureFrames.CANCEL,stalled.next(1600,13,true))
        assertEquals(LimbusGestureFrames.UP,LimbusGestureFrames(0,10,false,850).next(851,14,false))
        assertEquals(LimbusGestureFrames.UP,LimbusGestureFrames(0,10,false).next(70,13,true))
    }
    @Test fun guardPortraitReleasesInSameDispatchEvenAtFiveFps() {
        for (purpose in listOf("battle_defense","battle_smart")) {
            assertTrue(LimbusGestureFrames.guardTap(purpose,"battle_defense_portrait",0,0.0,0.0))
            assertFalse(LimbusGestureFrames.guardTap(purpose,"battle_defense_target",0,0.0,0.0))
            assertFalse(LimbusGestureFrames.guardTap(purpose,"battle_defense_portrait",0,0.0,0.1))
            assertFalse(LimbusGestureFrames.guardTap(purpose,"battle_defense_portrait",650,0.0,0.0))
        }
        assertFalse(LimbusGestureFrames.guardTap("battle_ego_open","battle_defense_portrait",650,0.0,0.0))
        val hold=LimbusGestureFrames(0,5,false,650)
        assertEquals(LimbusGestureFrames.WAIT,hold.next(400,7))
        assertEquals(LimbusGestureFrames.UP,hold.next(800,9))
    }

    @Test fun throttledDragsFinishOnRealFramesAndHostWaitsForTheirReceipts() {
        for(period in listOf(100L,200L,250L,350L))for(scroll in listOf(false,true)) {
            val drag=LimbusGestureFrames(1000,50,true,0,scroll)
            var moves=0
            var last=0f
            for(i in 1L..12L) {
                val action=drag.next(1000+i*period,50+i)
                assertTrue(action!=LimbusGestureFrames.CANCEL)
                if(action==LimbusGestureFrames.UP)break
                if(action==LimbusGestureFrames.MOVE){
                    assertTrue(drag.fraction()>=last)
                    moves++;last=drag.fraction()
                }
            }
            assertTrue(moves>=4)
            assertEquals(1f,drag.fraction(),0f)
            if(scroll)assertEquals(1f,last,0f)
        }
        val stalled=LimbusGestureFrames(1000,50,true)
        assertEquals(LimbusGestureFrames.CANCEL,stalled.next(4000,50))
        assertFalse(LimbusGestureFrames.receiptExpired(1000,3500,6400,true))
        assertTrue(LimbusGestureFrames.receiptExpired(1000,3500,7501,true))
    }
    @Test fun formationScrollSettlesAtItsEndpointBeforeReleasingAndStillNeedsFreshFrames() {
        val drag=LimbusGestureFrames(1000,20,true,0,true)
        var previous=0f
        for(step in 1..11) {
            assertEquals(LimbusGestureFrames.MOVE,drag.next(1000L+step*40,21L+step))
            assertTrue(drag.fraction()>=previous)
            if(step>=8)assertEquals(1f,drag.fraction(),0f)
            previous=drag.fraction()
            assertEquals(LimbusGestureFrames.WAIT,drag.next(1000L+step*40+30,21L+step))
        }
        assertEquals(LimbusGestureFrames.UP,drag.next(1480,33))
        assertEquals(1f,drag.fraction(),0f)
    }
    @Test fun longHoldWaitsForBothDurationAndFramesAndCancelsWhenGameStalls() {
        val hold=LimbusGestureFrames(1000,20,false,900)
        assertEquals(LimbusGestureFrames.WAIT,hold.next(1899,55))
        assertEquals(LimbusGestureFrames.UP,hold.next(1900,56))
        val stalled=LimbusGestureFrames(1000,20,false,900)
        assertEquals(LimbusGestureFrames.WAIT,stalled.next(1900,21))
        assertEquals(LimbusGestureFrames.CANCEL,stalled.next(2600,21))
    }
    @Test fun slowQueueDoesNotTakeTimeAwayFromAnAdmittedPress() {
        assertTrue(LimbusGestureFrames.canBegin(1000,3500,3245))
        val tap=LimbusGestureFrames(3245,50,false)
        assertEquals(LimbusGestureFrames.WAIT,tap.next(3501,51))
        assertEquals(LimbusGestureFrames.UP,tap.next(3710,52))
        assertFalse(LimbusGestureFrames.canBegin(1000,3500,3501))
        assertFalse(LimbusGestureFrames.receiptExpired(1000,3500,5000))
        assertTrue(LimbusGestureFrames.receiptExpired(1000,3500,6101))
    }
    @Test fun queueDeadlineCannotBeExtendedOrAdmitFutureRequests() {
        assertFalse(LimbusGestureFrames.canBegin(1000,5000,1500))
        assertFalse(LimbusGestureFrames.canBegin(1000,3500,999))
        assertTrue(LimbusGestureFrames.receiptExpired(1000,Long.MAX_VALUE,6101))
    }
    @Test fun slowCaptureCannotCollapsePressAndReleaseIntoOneGameFrame() {
        val tap=LimbusGestureFrames(1000,20,false)
        assertEquals(LimbusGestureFrames.WAIT,tap.next(1045,20))
        assertEquals(LimbusGestureFrames.WAIT,tap.next(1400,21))
        assertEquals(LimbusGestureFrames.UP,tap.next(1450,22))
    }
    @Test fun fastFramesStillRetainMinimumPressTime() {
        val tap=LimbusGestureFrames(1000,20,false)
        assertEquals(LimbusGestureFrames.WAIT,tap.next(1030,23))
        assertEquals(LimbusGestureFrames.UP,tap.next(1045,24))
    }
    @Test fun stoppedGameCancelsInsteadOfReportingAnUnconsumedClick() {
        val tap=LimbusGestureFrames(1000,20,false)
        assertEquals(LimbusGestureFrames.WAIT,tap.next(2599,21))
        assertEquals(LimbusGestureFrames.CANCEL,tap.next(2600,21))
    }
    @Test fun dragUsesDistinctFramesAndReachesExactDestinationBeforeRelease() {
        val drag=LimbusGestureFrames(1000,20,true)
        assertEquals(LimbusGestureFrames.WAIT,drag.next(1030,21))
        for(step in 1..11) {
            assertEquals(LimbusGestureFrames.MOVE,drag.next(1000L+step*40,21L+step))
            assertEquals(step/12f,drag.fraction(),.00001f)
            assertEquals(LimbusGestureFrames.WAIT,drag.next(1000L+step*40+30,21L+step))
        }
        assertEquals(LimbusGestureFrames.UP,drag.next(1480,33))
        assertEquals(1f,drag.fraction(),0f)
    }
    @Test fun unavailableOrResetFrameClockCannotDeliverTouch() {
        assertEquals(LimbusGestureFrames.CANCEL,LimbusGestureFrames(1000,-1,false).next(1050,0))
        assertEquals(LimbusGestureFrames.CANCEL,LimbusGestureFrames(1000,20,false).next(1050,19))
        assertEquals(LimbusGestureFrames.CANCEL,LimbusGestureFrames(1000,20,false).next(999,22))
    }
}
