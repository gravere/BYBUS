package com.lody.virtual.client;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ReceiverCallNotAllowedException;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class LimbusNotificationReceiverContextTest {
    private static final String GAME = "com.ProjectMoon.LimbusCompany";
    private static final String UNITY = "com.unity.androidnotifications.UnityNotificationManager";
    private static final ComponentName ALARM = new ComponentName(GAME, UNITY);

    private static final class TestApplication extends Application {
        TestApplication(Context context) {
            super.attachBaseContext(context);
        }
    }

    private static final class GuestBase extends ContextWrapper {
        Application owner;
        final Intent sticky = new Intent("sticky-fixture");

        GuestBase() {
            super(null);
        }

        @Override public Context getApplicationContext() {
            return owner;
        }

        @Override public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter) {
            return sticky;
        }
    }

    @Test public void normalFrameworkContextIsPreservedForAllReceivers() {
        Context normal = new ContextWrapper(null);
        assertSame(normal, LimbusNotificationReceiverContext.resolve(normal, null, null, "", null));
        assertSame(normal, LimbusNotificationReceiverContext.resolve(normal, null, null, GAME, ALARM));
    }

    @Test public void onlyBoundLimbusUnityAlarmCanUseVerifiedGuestBase() {
        GuestBase base = new GuestBase();
        base.owner = new TestApplication(base);
        Context fallback = LimbusNotificationReceiverContext.resolve(null, base, base.owner, GAME, ALARM);
        assertNotNull(fallback);
        assertNotSame(base, fallback);
        assertSame(base.owner, fallback.getApplicationContext());
        assertNull(LimbusNotificationReceiverContext.resolve(null, base, base.owner, "host", ALARM));
        assertNull(LimbusNotificationReceiverContext.resolve(null, base, base.owner, GAME,
                new ComponentName("another.guest", UNITY)));
        assertNull(LimbusNotificationReceiverContext.resolve(null, base, base.owner, GAME,
                new ComponentName(GAME, "other.Receiver")));
    }

    @Test public void mismatchedGuestIdentityAndUnattachedBaseFailClosed() {
        GuestBase base = new GuestBase();
        Application guest = new TestApplication(base);
        assertNull(LimbusNotificationReceiverContext.resolve(null, base, guest, GAME, ALARM));
        base.owner = new TestApplication(base);
        assertNull(LimbusNotificationReceiverContext.resolve(null, base, guest, GAME, ALARM));
        base.owner = guest;
        GuestBase anotherBase = new GuestBase();
        anotherBase.owner = guest;
        assertNull(LimbusNotificationReceiverContext.resolve(null, anotherBase, guest, GAME, ALARM));
    }

    @Test public void fallbackPreservesStickyLookupButDeniesRegistrationAndBinding() {
        GuestBase base = new GuestBase();
        base.owner = new TestApplication(base);
        Context fallback = LimbusNotificationReceiverContext.resolve(null, base, base.owner, GAME, ALARM);
        assertNotNull(fallback);
        assertSame(base.sticky, fallback.registerReceiver(null, new IntentFilter("sticky-fixture")));
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {}
        };
        try {
            fallback.registerReceiver(receiver, new IntentFilter("sticky-fixture"));
            fail("Receiver context must deny registration.");
        } catch (ReceiverCallNotAllowedException expected) {}
        try {
            fallback.bindService(new Intent("no-service-fixture"), null, Context.BIND_AUTO_CREATE);
            fail("Receiver context must deny binding.");
        } catch (ReceiverCallNotAllowedException expected) {}
    }
}
