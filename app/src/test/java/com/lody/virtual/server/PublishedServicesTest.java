package com.lody.virtual.server;

import static org.junit.Assert.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class PublishedServicesTest {
    @Test public void attachDoesNotBlockOrExposeHalfInitializedServices() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        PublishedServices gate = new PublishedServices(() -> {
            calls.incrementAndGet();
            entered.countDown();
            return release.await(5, TimeUnit.SECONDS);
        });
        assertEquals(0, calls.get());
        assertFalse(gate.ready(true, 5000));
        Thread worker = new Thread(gate::start);
        worker.start();
        assertTrue(entered.await(2,TimeUnit.SECONDS));
        try {
            assertFalse(gate.ready(false, 5));
            gate.start();
            assertFalse(gate.ready(true, 5000));
        } finally { release.countDown(); }
        worker.join(2000);
        assertTrue(gate.ready(false, 0));
        assertTrue(gate.ready(true, 0));
        assertEquals(1,calls.get());
    }

    @Test public void failedScanNeverPublishesBinder() {
        PublishedServices failed = new PublishedServices(() -> {throw new IllegalStateException();});
        failed.start();
        assertFalse(failed.ready(false,0));
        PublishedServices incomplete = new PublishedServices(() -> false);
        incomplete.start();
        assertFalse(incomplete.ready(false,0));
    }
}
