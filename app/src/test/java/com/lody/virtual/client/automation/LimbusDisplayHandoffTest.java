package com.lody.virtual.client.automation;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

public final class LimbusDisplayHandoffTest {
    @Test public void eachBeginInvalidatesOldCallbacksWithoutEndingTheNewLease() {
        LimbusDisplayHandoff h=new LimbusDisplayHandoff();
        assertFalse(h.isCurrent(0));
        long first=h.begin(),second=h.begin();
        assertFalse(h.isCurrent(first));assertTrue(h.isCurrent(second));
        assertEquals(second,h.current());assertTrue(h.isCurrent(second));
    }
    @Test public void restoreOrParkInvalidatesPendingCallbacksAndFrames() {
        LimbusDisplayHandoff h=new LimbusDisplayHandoff();long one=h.begin();
        h.frame(one,100);h.invalidate();h.frame(one,150);
        assertFalse(h.isCurrent(one));assertEquals(0,h.frames());assertEquals(0,h.lastFrameElapsed());
    }
    @Test public void staleReaderCannotMakeNewRendererAppearLive() {
        LimbusDisplayHandoff h=new LimbusDisplayHandoff();long one=h.begin();
        h.frame(one,100);h.invalidate();long two=h.begin();
        h.frame(one,200);assertEquals(0,h.frames());assertEquals(0,h.lastFrameElapsed());
        h.frame(two,210);assertEquals(1,h.frames());assertEquals(210,h.lastFrameElapsed());
    }
    @Test public void imageAcquiredBeforeRestoreCannotBeCountedAfterNewBegin() throws Exception {
        LimbusDisplayHandoff h=new LimbusDisplayHandoff();long old=h.begin();
        CountDownLatch acquired=new CountDownLatch(1),restored=new CountDownLatch(1);
        AtomicReference<Throwable> error=new AtomicReference<>();
        Thread worker=new Thread(()->{try{acquired.countDown();restored.await();h.frame(old,500);}catch(Throwable t){error.set(t);}});
        worker.start();acquired.await();h.invalidate();long current=h.begin();restored.countDown();worker.join();
        assertNull(error.get());assertTrue(h.isCurrent(current));assertEquals(0,h.frames());assertEquals(0,h.lastFrameElapsed());
    }
    @Test public void concurrentCurrentFramesAreNotLost() throws Exception {
        LimbusDisplayHandoff h=new LimbusDisplayHandoff();long current=h.begin();
        Thread[] workers=new Thread[4];
        for(int t=0;t<workers.length;t++)workers[t]=new Thread(()->{for(int i=0;i<1000;i++)h.frame(current,700);});
        for(Thread w:workers)w.start();for(Thread w:workers)w.join();
        assertEquals(4000,h.frames());assertEquals(700,h.lastFrameElapsed());
    }
    @Test public void noFramesAreAcceptedUntilFirstAuthorizedTransfer() {
        LimbusDisplayHandoff h=new LimbusDisplayHandoff();
        h.frame(0,100);h.frame(-1,100);h.frame(1,100);
        assertEquals(0,h.frames());assertEquals(0,h.lastFrameElapsed());
    }
}
