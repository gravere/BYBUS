package com.lody.virtual.client.stub;

import static org.junit.Assert.*;
import org.junit.Test;

public class LimbusAppleFirstLoadTest {
    @Test public void explicitRetryOnlyAfterFailedSetupOrConnectionAndOnlyOnce() {
        LimbusAppleFirstLoad attempt=new LimbusAppleFirstLoad(500,false);
        assertFalse(attempt.consume(510));
        attempt.failedBeforeConnection();
        assertTrue(attempt.available(520));
        assertTrue(attempt.consume(530));
        attempt.failedBeforeConnection();
        assertFalse(attempt.consume(540));
    }

    @Test public void lateNetworkErrorCannotReplayAfterProviderOrCallback() {
        LimbusAppleFirstLoad attempt=new LimbusAppleFirstLoad(500,false);
        attempt.failedBeforeConnection();
        attempt.block();
        attempt.failedBeforeConnection();
        assertFalse(attempt.consume(540));
    }

    @Test public void noRetryOnRestoreExpirationOrClockReset() {
        LimbusAppleFirstLoad attempt=new LimbusAppleFirstLoad(500,true);
        attempt.failedBeforeConnection();
        assertFalse(attempt.consume(600));
        attempt=new LimbusAppleFirstLoad(500,false);
        attempt.failedBeforeConnection();
        assertFalse(attempt.consume(90501));
        assertFalse(attempt.consume(200));
    }
}
