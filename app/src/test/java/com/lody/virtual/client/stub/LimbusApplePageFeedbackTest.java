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
    @Test public void failedRestoreAndRendererDeathRequireAnExplicitFreshGameAttempt() {
        LimbusApplePageFeedback page = new LimbusApplePageFeedback(null);
        assertEquals(LimbusApplePageFeedback.Entry.FRESH, page.entry(false));
        assertEquals(LimbusApplePageFeedback.Entry.RESTORE, page.entry(true));
        page.fail(LimbusApplePageFeedback.Failure.RESTORE);
        assertEquals(LimbusApplePageFeedback.Entry.RETURN_ONLY, page.entry(true));

        LimbusApplePageFeedback recreated = new LimbusApplePageFeedback(page.failure().name());
        assertEquals(LimbusApplePageFeedback.Entry.RETURN_ONLY, recreated.entry(true));
        LimbusApplePageFeedback renderer = new LimbusApplePageFeedback("RENDERER");
        assertEquals(LimbusApplePageFeedback.Entry.RETURN_ONLY, renderer.entry(true));
        assertEquals(LimbusApplePageFeedback.Entry.FRESH, new LimbusApplePageFeedback(null).entry(false));
    }
    @Test public void componentSetupFailureSurvivesRotationWithoutRetryingOldAuthorization() {
        LimbusApplePageFeedback page = new LimbusApplePageFeedback(null);
        page.fail(LimbusApplePageFeedback.Failure.WEB_COMPONENT);
        page.fail(LimbusApplePageFeedback.Failure.HTTP);
        assertEquals(LimbusApplePageFeedback.Failure.WEB_COMPONENT, page.failure());
        LimbusApplePageFeedback restored = new LimbusApplePageFeedback(page.failure().name());
        assertEquals(LimbusApplePageFeedback.Entry.RETURN_ONLY, restored.entry(true));
        assertFalse(restored.canShowPageHost());
        assertEquals(LimbusApplePageFeedback.Entry.FRESH, new LimbusApplePageFeedback(null).entry(false));
    }

    @Test public void tlsFailureDoesNotBecomeSuccessAfterFinishingLoad() {
        LimbusApplePageFeedback page = new LimbusApplePageFeedback(null);
        page.fail(LimbusApplePageFeedback.Failure.TLS);
        assertEquals(LimbusApplePageFeedback.Failure.TLS, page.failure());
        assertFalse(page.canShowPageHost());
    }
    @Test public void webViewFailureClassAndStageDoNotDependOnExceptionText() {
        assertEquals(12, LimbusAppleWebViewDiagnostics.failureCode(1,
                new RuntimeException("arbitrary diagnostic text", new UnsatisfiedLinkError())));
        assertEquals(23, LimbusAppleWebViewDiagnostics.failureCode(2, new NoClassDefFoundError()));
        assertEquals(24, LimbusAppleWebViewDiagnostics.failureCode(2, new SecurityException()));
        assertEquals(35, LimbusAppleWebViewDiagnostics.failureCode(3, new IllegalStateException()));
    }

    @Test public void providerVersionIsNumericAndBounded() {
        assertEquals("150.0.7871.181", LimbusAppleWebViewDiagnostics.version("150.0.7871.181"));
        assertEquals("83.0.4103.106", LimbusAppleWebViewDiagnostics.version("83.0.4103.106"));
        assertEquals("unknown", LimbusAppleWebViewDiagnostics.version(null));
        assertEquals("unknown", LimbusAppleWebViewDiagnostics.version("150.0.1; extra field"));
    }
}
