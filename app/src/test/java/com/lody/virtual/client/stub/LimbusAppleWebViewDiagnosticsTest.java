package com.lody.virtual.client.stub;

import org.junit.Test;
import static org.junit.Assert.*;

public class LimbusAppleWebViewDiagnosticsTest {
    @Test public void scriptFailuresAreFixedCodesNotMessagesOrLoginResults() {
        assertEquals(1,LimbusAppleWebViewDiagnostics.scriptFailure("Uncaught SyntaxError: unexpected token"));
        assertEquals(2,LimbusAppleWebViewDiagnostics.scriptFailure("ReferenceError: missing feature"));
        assertEquals(0,LimbusAppleWebViewDiagnostics.scriptFailure("arbitrary account or network text"));
        assertEquals(0,LimbusAppleWebViewDiagnostics.scriptFailure("failed to load: SyntaxError: elsewhere"));
        assertEquals(0,LimbusAppleWebViewDiagnostics.scriptFailure(null));
    }
    @Test public void providerVersionDoesNotAdmitArbitraryText() {
        assertEquals("120.0.6099.230",LimbusAppleWebViewDiagnostics.version("120.0.6099.230"));
        assertEquals("unknown",LimbusAppleWebViewDiagnostics.version("120 account"));
        assertEquals("unknown",LimbusAppleWebViewDiagnostics.version(null));
    }
}
