package com.lody.virtual.client.automation;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewTreeObserver;
import com.lody.virtual.client.NativeEngine;
import com.lody.virtual.helper.compat.GoogleAuthDiagnostics;
import java.lang.ref.WeakReference;

/** Main-thread handoff for BYBUS-owned display and automation only. Android
 * delivers the original activity result and lifecycle without any delay. */
final class LimbusIdentityWindow {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final LimbusAutomationActivity.IdentityReturn<Activity> state =
            new LimbusAutomationActivity.IdentityReturn<>();
    private static Pending pending;

    private LimbusIdentityWindow() { }
    static void requested() {
        if (Looper.myLooper()!=Looper.getMainLooper()) {
            main.post(LimbusIdentityWindow::requested);
            return;
        }
        Activity a=LimbusGameResolution.player();
        if (a==null || a.isFinishing() || a.isDestroyed()) return;
        cancelPending();
        state.requested(a,SystemClock.elapsedRealtime());
        // An embedded player may already have paused before the account picker opens.
        if (LimbusEmbedded.owns(a) && !a.hasWindowFocus()) paused(a);
    }

    static boolean blocks(Activity a) {
        return state.blocks(a,SystemClock.elapsedRealtime());
    }

    static boolean paused(Activity a) {
        if (state.held(a)) return true; // both lifecycle observers can see the same pause
        if (!state.pause(a,SystemClock.elapsedRealtime())) return false;
        cancelPending();
        LimbusAutomationGuest.suspendForIdentity(a);
        return true;
    }

    static boolean defer(Activity a) {
        if (!state.resume(a)) return false;
        if (pending==null && !a.isFinishing() && !a.isDestroyed()) {
            Pending next=new Pending(a);
            pending=next;
            next.start();
        }
        return true;
    }

    static void destroyed(Activity a) {
        if (pending!=null && pending.owner.get()==a) cancelPending();
        state.clear(a);
    }

    private static void cancelPending() {
        Pending p=pending;
        pending=null;
        if (p!=null) p.stop();
    }

    private static final class Pending implements ViewTreeObserver.OnWindowFocusChangeListener, Runnable {
        final WeakReference<Activity> owner;
        final WeakReference<View> decor;
        Pending(Activity a) {
            owner=new WeakReference<>(a);
            decor=new WeakReference<>(a.getWindow().getDecorView());
        }
        void start() {
            View v=decor.get();
            if (v==null) return;
            ViewTreeObserver tree=v.getViewTreeObserver();
            if (tree.isAlive()) tree.addOnWindowFocusChangeListener(this);
            onWindowFocusChanged(v.hasWindowFocus());
            GoogleAuthDiagnostics.record(GoogleAuthDiagnostics.Event.PLAYER_RESUMED,0,v.hasWindowFocus());
        }
        @Override public void onWindowFocusChanged(boolean focused) {
            View v=decor.get();
            if (v==null || pending!=this) return;
            v.removeCallbacks(this);
            if (focused) v.postOnAnimation(this);
        }
        @Override public void run() {
            if (pending!=this) return;
            Activity a=owner.get();
            View v=decor.get();
            if (a==null || v==null || a.isDestroyed() || a.isFinishing() || a!=LimbusGameResolution.player()) {
                cancelPending();
                state.clear(a);
                return;
            }
            if (!state.ready(a,a.hasWindowFocus(),v.isAttachedToWindow())) return;
            cancelPending();
            state.clear(a);
            GoogleAuthDiagnostics.record(GoogleAuthDiagnostics.Event.PLAYER_FOCUSED,0,true);
            LimbusGameResolution.resumed(a);
            if (NativeEngine.isLimbusAutomationEnabled()) LimbusAutomationGuest.resumed(a);
            else LimbusCruiseDisplay.foregrounded(a);
        }
        void stop() {
            View v=decor.get();
            if (v==null) return;
            v.removeCallbacks(this);
            ViewTreeObserver tree=v.getViewTreeObserver();
            if (tree.isAlive()) tree.removeOnWindowFocusChangeListener(this);
        }
    }
}
