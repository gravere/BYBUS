package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusGestureFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CruiseGestureFramesTest {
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
