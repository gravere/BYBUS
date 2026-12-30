package com.example.limbuszhcn

import com.example.limbuszhcn.PreviewDelivery.Action.*
import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewDeliveryTest {
    private fun action(now:Long,last:Long=0,visible:Boolean=true,retried:Boolean=false,expired:Boolean=false)=
        PreviewDelivery.action(now,1000,last,visible,retried,expired)

    @Test fun onlyTheCurrentPortraitOwnerCanRestoreAfterLogin() {
        val expected=PreviewDelivery.Retirement.RECONNECT
        assertEquals(expected,PreviewDelivery.retirement(92,92,true,false,true,true))
        for((id,owner,leaving) in listOf(Triple(0L,true,false),Triple(91L,true,false),Triple(92L,false,false),Triple(92L,true,true))) {
            assertEquals(PreviewDelivery.Retirement.IGNORE,PreviewDelivery.retirement(92,id,owner,leaving,true,true))
        }
        assertEquals(PreviewDelivery.Retirement.RELEASE,PreviewDelivery.retirement(92,92,true,false,false,true))
        assertEquals(PreviewDelivery.Retirement.RELEASE,PreviewDelivery.retirement(92,92,true,false,true,false))
    }

    @Test fun anOldPlayerCannotReopenAfterAnotherSessionOrTheExpiry() {
        val gate=com.lody.virtual.client.automation.LimbusPreviewReturn()
        assertEquals(false,gate.offer(0,100,true,true,false))
        assertEquals(false,gate.offer(1,100,false,true,false))
        assertEquals(false,gate.offer(1,100,true,false,false))
        assertEquals(false,gate.offer(1,100,true,true,true))
        assertEquals(true,gate.offer(2,100,true,true,false))
        assertEquals(false,gate.take(1,105))
        assertEquals(true,gate.take(2,3100))
        assertEquals(false,gate.take(2,3100))
        gate.offer(3,100,true,true,false)
        assertEquals(false,gate.take(3,3101))
        gate.offer(4,100,true,true,false)
        gate.clear()
        assertEquals(false,gate.take(4,150))
        gate.offer(5,100,true,true,false)
        assertEquals(false,gate.take(5,99))
    }

    @Test fun aMissingFirstFrameCanRenewOnlyOnce() {
        assertEquals(NONE,action(2599))
        assertEquals(RENEW,action(2600))
        assertEquals(NONE,action(9999,retried=true))
        assertEquals(TIMEOUT,action(13001,retried=true))
        assertEquals(NONE,action(13002,retried=true,expired=true))
    }
    @Test fun hiddenOrReplacedPagesDoNotRenewOrTimeOut() {
        assertEquals(NONE,action(9900,visible=false))
        assertEquals(NONE,action(20000,last=1100,visible=false))
        assertEquals(NONE,action(900))
        assertEquals(NONE,action(4000,last=4001))
    }
    @Test fun aDeliveredFrameAlwaysWinsAndNeverTriggersRepeatedAttach() {
        assertEquals(NONE,action(2650,last=2650))
        assertEquals(NONE,action(9200,last=2700))
        assertEquals(RENEW,action(9201,last=2700))
        assertEquals(TIMEOUT,action(9201,last=2700,retried=true))
        assertEquals(NONE,action(9201,last=2700,visible=false))
        assertEquals(NONE,action(15400,last=15370,retried=true))
    }
}
