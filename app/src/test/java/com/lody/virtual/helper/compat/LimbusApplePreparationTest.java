package com.lody.virtual.helper.compat;

import org.junit.Test;
import static org.junit.Assert.*;

public class LimbusApplePreparationTest {
    private static final String PREFIX = "com.google.firebase.auth.internal.NONGMSCORE_";

    @Test public void guestBindingAndSignInBothWaitForDiscovery() {
        for (String kind : new String[]{"SIGN_IN", "LINK", "REAUTHENTICATE"}) {
            assertTrue(LimbusAppleAuthPolicy.preparing(LimbusAppleAuthPolicy.GAME,
                    LimbusAppleAuthPolicy.ACTIVITY, PREFIX + kind, "apple.com"));
        }
    }

    @Test public void onlyFinalDestructionRetiresTheExactOwner() {
        for (int flags = 0; flags < 8; flags++) {
            assertEquals(flags == 3, LimbusAppleAuthPolicy.retireOwner(
                    (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0));
        }
    }

    @Test public void noInterceptionOfCallbackOrOtherProviders() {
        String game = LimbusAppleAuthPolicy.GAME, sdk = LimbusAppleAuthPolicy.ACTIVITY;
        for (String other : new String[]{"android.intent.action.VIEW", "LOGIN", null})
            assertFalse(LimbusAppleAuthPolicy.preparing(game, sdk, other, "apple.com"));
        assertFalse(LimbusAppleAuthPolicy.preparing(game, sdk, PREFIX + "LINK", "google.com"));
        assertFalse(LimbusAppleAuthPolicy.preparing(game, "Other", PREFIX + "LINK", "apple.com"));
        assertFalse(LimbusAppleAuthPolicy.preparing("Other", sdk, PREFIX + "LINK", "apple.com"));
    }
}
