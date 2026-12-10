package com.lody.virtual.client.stub;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LimbusAppleSlowLoadTest {
    @Test public void aSlowRedirectChainShowsOneHintAtTheOriginalDeadline() {
        LimbusAppleSlowLoad feedback = new LimbusAppleSlowLoad();
        feedback.started(1000);
        feedback.started(9000);
        feedback.started(15000);
        assertEquals(1L, feedback.delayUntilHint(15999));
        assertFalse(feedback.showHintIfDue(15999));
        assertTrue(feedback.showHintIfDue(16000));
        assertFalse(feedback.showHintIfDue(35000));
    }

    @Test public void finishingOrFailingOnAWeakNetworkClearsThePendingHint() {
        LimbusAppleSlowLoad feedback = new LimbusAppleSlowLoad();
        feedback.started(1000);
        feedback.ended();
        assertEquals(-1L, feedback.delayUntilHint(30000));
        assertFalse(feedback.showHintIfDue(30000));
        feedback.started(31000);
        assertEquals(15000L, feedback.delayUntilHint(31000));
    }

    @Test public void resumingAfterTheDeadlineShowsAnAdvisoryNotATerminalState() {
        LimbusAppleSlowLoad feedback = new LimbusAppleSlowLoad();
        feedback.started(1000);
        assertEquals(0L, feedback.delayUntilHint(26000));
        assertTrue(feedback.showHintIfDue(26000));
        feedback.ended();
        feedback.started(26001);
        assertTrue(feedback.showHintIfDue(41001));
    }
    @Test public void rotationPreservesTheOriginalDeadlineButRejectsFutureState() {
        LimbusAppleSlowLoad initial = new LimbusAppleSlowLoad();
        initial.started(1000);
        LimbusAppleSlowLoad restored = new LimbusAppleSlowLoad();
        restored.restore(initial.startedAt(), 13000);
        assertEquals(1000L, restored.delayUntilHint(15000));
        assertTrue(restored.showHintIfDue(16000));

        LimbusAppleSlowLoad invalid = new LimbusAppleSlowLoad();
        invalid.restore(1000, 999);
        assertFalse(invalid.showHintIfDue(30000));
    }
}
