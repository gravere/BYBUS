package com.lody.virtual.client.stub;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LimbusApplePageFeedbackTest {
    @Test public void finishingAnErrorPageDoesNotHideTheRetryInstruction() {
        LimbusApplePageFeedback page = new LimbusApplePageFeedback(null);
        assertTrue(page.canShowPageHost());
        page.fail(LimbusApplePageFeedback.Failure.PAGE_LOAD);
        assertFalse(page.canShowPageHost());
        assertEquals(LimbusApplePageFeedback.Failure.PAGE_LOAD, page.failure());
    }

    @Test public void recreationPreservesRetryButNewAttemptStartsClean() {
        LimbusApplePageFeedback page = new LimbusApplePageFeedback(null);
        page.fail(LimbusApplePageFeedback.Failure.HTTP);
        LimbusApplePageFeedback restored = new LimbusApplePageFeedback(page.failure().name());
        assertFalse(restored.canShowPageHost());
        assertEquals(LimbusApplePageFeedback.Failure.HTTP, restored.failure());
        assertTrue(new LimbusApplePageFeedback(null).canShowPageHost());
        assertTrue(new LimbusApplePageFeedback("unexpected").canShowPageHost());
    }

    @Test public void rendererFailureSupersedesEarlierHttpMessage() {
        LimbusApplePageFeedback page = new LimbusApplePageFeedback(null);
        page.fail(LimbusApplePageFeedback.Failure.HTTP);
        page.fail(LimbusApplePageFeedback.Failure.PAGE_LOAD);
        assertEquals(LimbusApplePageFeedback.Failure.HTTP, page.failure());
        page.fail(LimbusApplePageFeedback.Failure.RENDERER);
        assertEquals(LimbusApplePageFeedback.Failure.RENDERER, page.failure());
        assertFalse(page.canShowPageHost());
    }
}
