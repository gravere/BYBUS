package com.lody.virtual.client.automation;

import org.junit.Test;
import static org.junit.Assert.*;
import com.lody.virtual.helper.compat.MicrogAuthUiPolicy;

public final class GoogleReturnTest {
    @Test public void eachPickerRequiresTheActualPlayerToHaveFocusBeforeReturn() {
        Object player=new Object(), other=new Object();
        LimbusAutomationActivity.IdentityReturn<Object> gate=new LimbusAutomationActivity.IdentityReturn<>();
        for (int i=0; i<4; ++i) {
            long t=100000L*i;
            gate.requested(player,t);
            assertFalse(gate.pause(other,t+10));
            assertFalse(gate.ready(player,true,true));
            assertTrue(gate.pause(player,t+100));
            assertTrue(gate.blocks(player,t+98000));
            assertFalse(gate.resume(other));
            assertTrue(gate.resume(player));
            assertTrue(gate.resume(player)); // duplicate Application and Instrumentation callbacks
            assertFalse(gate.ready(other,true,true));
            assertFalse(gate.ready(player,false,true));
            assertFalse(gate.ready(player,true,false));
            assertTrue(gate.pause(player,t+98001));
            assertFalse(gate.ready(player,true,true));
            assertTrue(gate.resume(player));
            assertTrue(gate.ready(player,true,true));
            gate.clear(player);
            assertFalse(gate.ready(player,true,true));
            assertFalse(gate.blocks(player,t+98001));
        }
    }
    @Test public void expiredLaunchAndRecreatedWindowDoNotDisableOrdinaryBackgroundUse() {
        Object first=new Object(), replacement=new Object();
        LimbusAutomationActivity.IdentityReturn<Object> gate=new LimbusAutomationActivity.IdentityReturn<>();
        gate.requested(first,0);
        assertFalse(gate.pause(first,5000));
        assertFalse(gate.resume(first));
        gate.requested(first,6000);
        assertTrue(gate.pause(first,6001));
        gate.resume(first);
        gate.requested(replacement,6200);
        gate.clear(first);
        assertFalse(gate.ready(first,true,true));
        assertFalse(gate.ready(replacement,true,true));
        assertTrue(gate.pause(replacement,6201));
        gate.clear(replacement);
        assertFalse(gate.resume(replacement));
    }
    @Test public void aPausedOrProgressingWebViewDoesNotQualifyAsBlank() {
        MicrogAuthUiPolicy.PageLoad page=new MicrogAuthUiPolicy.PageLoad();
        assertFalse(page.stalled(0,10,0,false,true));
        assertFalse(page.stalled(60000,10,0,false,false));
        assertFalse(page.stalled(66000,10,0,false,true));
        assertFalse(page.stalled(76000,40,0,false,true));
        assertFalse(page.stalled(87999,40,0,false,true));
        assertTrue(page.stalled(88000,40,0,false,true));
        assertFalse(page.stalled(88001,41,0,false,true));
    }
    @Test public void renderedOrNavigatedLoginIsNeverReloadedAfterAWait() {
        for (boolean navigated:new boolean[]{false,true}) {
            MicrogAuthUiPolicy.PageLoad page=new MicrogAuthUiPolicy.PageLoad();
            assertFalse(page.stalled(0,100,0,false,true));
            assertTrue(page.stalled(12000,100,0,false,true));
            assertFalse(page.stalled(12001,100,navigated?0:500,navigated,true));
            assertTrue(page.rendered());
            assertFalse(page.stalled(600000,100,0,false,true));
        }
    }
}
