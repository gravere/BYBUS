package com.lody.virtual.client;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ReceiverCallNotAllowedException;
import android.content.ServiceConnection;
import android.os.Build;
import android.os.Handler;
import android.os.UserHandle;

import java.util.concurrent.Executor;

/** Repair the null framework receiver context for precisely the guest's Unity alarm. */
final class LimbusNotificationReceiverContext {
    private static final String LIMBUS_PACKAGE = "com.ProjectMoon.LimbusCompany";
    private static final String UNITY_RECEIVER =
            "com.unity.androidnotifications.UnityNotificationManager";

    static Context resolve(Context restricted, Context base, Application application,
                           String boundPackage, ComponentName component) {
        if (restricted != null) return restricted;
        if (component == null || !LIMBUS_PACKAGE.equals(boundPackage)
                || !LIMBUS_PACKAGE.equals(component.getPackageName())
                || !UNITY_RECEIVER.equals(component.getClassName())
                || application == null || base == null
                || application.getBaseContext() != base
                || base.getApplicationContext() != application) return null;

        // Match restricted broadcast behavior; Unity's local alarm needs only
        // the bound guest application, never the host or a new package Context.
        return Build.VERSION.SDK_INT >= 34 ? new RestrictedApi34(base) : new Restricted(base);
    }

    private static class Restricted extends ContextWrapper {
        Restricted(Context base) {
            super(base);
        }

        private static void checkRegistration(BroadcastReceiver receiver) {
            if (receiver != null) throw new ReceiverCallNotAllowedException(
                    "BroadcastReceiver components are not allowed to register to receive intents");
        }

        static ReceiverCallNotAllowedException bindDenied() {
            return new ReceiverCallNotAllowedException(
                    "BroadcastReceiver components are not allowed to bind to services");
        }

        @Override
        public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter) {
            checkRegistration(receiver);
            return super.registerReceiver(null, filter);
        }

        @Override
        public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter, int flags) {
            checkRegistration(receiver);
            return super.registerReceiver(null, filter, flags);
        }

        @Override
        public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter,
                                       String permission, Handler scheduler) {
            checkRegistration(receiver);
            return super.registerReceiver(null, filter, permission, scheduler);
        }

        @Override
        public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter,
                                       String permission, Handler scheduler, int flags) {
            checkRegistration(receiver);
            return super.registerReceiver(null, filter, permission, scheduler, flags);
        }

        @Override
        public boolean bindService(Intent service, ServiceConnection connection, int flags) {
            throw bindDenied();
        }

        @Override
        public boolean bindService(Intent service, int flags, Executor executor,
                                   ServiceConnection connection) {
            throw bindDenied();
        }

        @Override
        public boolean bindIsolatedService(Intent service, int flags, String instanceName,
                                           Executor executor, ServiceConnection connection) {
            throw bindDenied();
        }

        @Override
        public boolean bindServiceAsUser(Intent service, ServiceConnection connection, int flags,
                                         UserHandle user) {
            throw bindDenied();
        }
    }

    @android.annotation.TargetApi(34)
    private static final class RestrictedApi34 extends Restricted {
        RestrictedApi34(Context base) {
            super(base);
        }

        @Override
        public boolean bindService(Intent service, ServiceConnection connection,
                                   Context.BindServiceFlags flags) {
            throw bindDenied();
        }

        @Override
        public boolean bindService(Intent service, Context.BindServiceFlags flags, Executor executor,
                                   ServiceConnection connection) {
            throw bindDenied();
        }

        @Override
        public boolean bindServiceAsUser(Intent service, ServiceConnection connection,
                                         Context.BindServiceFlags flags, UserHandle user) {
            throw bindDenied();
        }
    }

    private LimbusNotificationReceiverContext() {}
}
