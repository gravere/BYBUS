package com.example.limbuszhcn

import com.example.limbuszhcn.PreviewDelivery.Action.*
import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewDeliveryTest {
    private fun action(now:Long,last:Long=0,visible:Boolean=true,retried:Boolean=false,expired:Boolean=false)=
        PreviewDelivery.action(now,1000,last,visible,retried,expired)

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
