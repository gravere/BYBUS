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
    @Test public void visibleWaitSurvivesTemporaryFocusLossAndNeverExpiresAnInactiveOwner() {
        long elapsed=LimbusAppleAuthPolicy.visibleWait(73000,1000,true);
        assertEquals(74000,elapsed);
        assertEquals(elapsed,LimbusAppleAuthPolicy.visibleWait(elapsed,90000,false));
        assertEquals(elapsed,LimbusAppleAuthPolicy.visibleWait(elapsed,-10,true));
        assertFalse(LimbusAppleAuthPolicy.stillWaiting(elapsed,true,false,true));
        elapsed=LimbusAppleAuthPolicy.visibleWait(elapsed,1000,true);
        assertTrue(LimbusAppleAuthPolicy.stillWaiting(elapsed,true,false,true));
        assertFalse(LimbusAppleAuthPolicy.stillWaiting(elapsed,false,false,true));
        assertFalse(LimbusAppleAuthPolicy.stillWaiting(elapsed,true,true,true));
        assertFalse(LimbusAppleAuthPolicy.stillWaiting(elapsed,true,false,false));
    }

    @Test public void oneTimePortraitReturnOnlyAfterTheRealPlayerIsReady() {
        for(int mode=0;mode<=3;mode++) for(int flags=0;flags<32;flags++) {
            boolean ready=com.lody.virtual.client.automation.LimbusPreviewReturn.ready(
                    (flags&1)!=0,mode,(flags&2)!=0,(flags&4)!=0,(flags&8)!=0,(flags&16)!=0);
            assertEquals(mode==1 && flags==27,ready);
        }
    }

    @Test public void onlyTheGamesActualAccountPickersGetALease() {
        for(String action:new String[]{"GOOGLE_SIGN_IN","ASSISTED_SIGNIN"}) {
            String kind="com.google.android.gms.auth.api.credentials."+action;
            String pkg=LimbusAppleAuthPolicy.GAME;
            assertTrue(MicrogAuthUiPolicy.isIdentityHandoff(pkg,MicrogAuthUiPolicy.GMS,kind,true,0));
            assertFalse(MicrogAuthUiPolicy.isIdentityHandoff("other",MicrogAuthUiPolicy.GMS,kind,true,0));
            assertFalse(MicrogAuthUiPolicy.isIdentityHandoff(pkg,"other",kind,true,0));
            assertFalse(MicrogAuthUiPolicy.isIdentityHandoff(pkg,MicrogAuthUiPolicy.GMS,"billing",true,0));
            assertFalse(MicrogAuthUiPolicy.isIdentityHandoff(pkg,MicrogAuthUiPolicy.GMS,kind,false,0));
            assertFalse(MicrogAuthUiPolicy.isIdentityHandoff(pkg,MicrogAuthUiPolicy.GMS,kind,true,-1));
        }
    }
    @Test public void delayedGoogleWebViewsAreCheckedWithoutPerpetualPolling() {
        assertTrue(MicrogAuthUiPolicy.recheckLoginPage(0,9));
        assertFalse(MicrogAuthUiPolicy.recheckLoginPage(1,9));
        assertTrue(MicrogAuthUiPolicy.recheckLoginPage(1,0));
        assertTrue(MicrogAuthUiPolicy.recheckLoginPage(2,5));
        assertTrue(MicrogAuthUiPolicy.recheckLoginPage(2,16));
        assertFalse(MicrogAuthUiPolicy.recheckLoginPage(3,1));
        assertFalse(MicrogAuthUiPolicy.recheckLoginPage(3,0));
    }
}
