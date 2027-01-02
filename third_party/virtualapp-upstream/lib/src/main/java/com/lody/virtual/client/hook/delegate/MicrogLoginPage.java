package com.lody.virtual.client.hook.delegate;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.lody.virtual.helper.compat.GoogleAuthDiagnostics;
import com.lody.virtual.helper.compat.MicrogAuthUiPolicy;
import java.lang.ref.WeakReference;

/** Watch only the initial blank web surface owned by the bundled LoginActivity.
 * No navigation interception, cookie, URL, text, DOM or account access. */
final class MicrogLoginPage {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final WeakReference<Activity> owner;
    private WeakReference<WebView> current=new WeakReference<>(null);
    private MicrogAuthUiPolicy.PageLoad load=new MicrogAuthUiPolicy.PageLoad();
    private WeakReference<Button> retry=new WeakReference<>(null);
    private boolean closed;
    private int checks;
    private WeakReference<View> waitingOn=new WeakReference<>(null);
    // INVISIBLE -> VISIBLE may invalidate pixels without a layout pass.
    // Observe the next actual draw instead of polling a hidden sign-in surface.
    private final ViewTreeObserver.OnPreDrawListener reveal=()->{
        resumeIfVisible();
        return true;
    };
    private final ViewTreeObserver.OnWindowFocusChangeListener focus=focused->{
        if (focused) resumeIfVisible();
    };
    private final ViewTreeObserver.OnPreDrawListener dismissOnContent=()->{
        WebView web=current.get();
        if (!closed && web!=null && retry.get()!=null) {
            try {
                if (!web.isShown() || web.getContentHeight()>0) main.post(this::hideRetry);
            } catch (RuntimeException | LinkageError unavailable) { main.post(this::hideRetry); }
        }
        return true;
    };

    MicrogLoginPage(Activity activity) { owner=new WeakReference<>(activity); }
    boolean owns(Activity activity) { return owner.get()==activity; }
    void start() { check(); }
    void close() {
        closed=true;
        stopWaiting();
        main.removeCallbacksAndMessages(null);
        hideRetry();
        current.clear();
        owner.clear();
    }
    private void hideRetry() {
        Button button=retry.get();
        retry.clear();
        if (button!=null) {
            button.setOnClickListener(null);
            ViewTreeObserver tree=button.getViewTreeObserver();
            if (tree.isAlive()) tree.removeOnPreDrawListener(dismissOnContent);
            if (button.getParent() instanceof ViewGroup)
                ((ViewGroup)button.getParent()).removeView(button);
        }
    }
    private boolean live(Activity a) {
        return !closed && a!=null && !a.isFinishing() && !a.isDestroyed();
    }
    private boolean visible(Activity a,WebView web) {
        return a.hasWindowFocus() && web.isAttachedToWindow() && web.isShown() &&
                web.getWidth()>0 && web.getHeight()>0;
    }
    // The provider creates an INVISIBLE WebView behind its initial confirmation
    // page. Time spent deciding whether to sign in must not use the load budget.
    private boolean waitForDisplay(Activity a) {
        View decor=a.getWindow().getDecorView();
        ViewTreeObserver tree=decor.getViewTreeObserver();
        if (!tree.isAlive()) return false;
        waitingOn=new WeakReference<>(decor);
        tree.addOnPreDrawListener(reveal);
        tree.addOnWindowFocusChangeListener(focus);
        return true;
    }
    private void stopWaiting() {
        View decor=waitingOn.get();
        waitingOn.clear();
        if (decor==null) return;
        ViewTreeObserver tree=decor.getViewTreeObserver();
        if (tree.isAlive()) {
            tree.removeOnPreDrawListener(reveal);
            tree.removeOnWindowFocusChangeListener(focus);
        }
    }
    private void resumeIfVisible() {
        Activity a=owner.get();
        if (waitingOn.get()==null || !live(a)) return;
        WebView web=current.get();
        if (web!=null && web.isAttachedToWindow() && !visible(a,web)) return;
        stopWaiting();
        checks=0;
        load=new MicrogAuthUiPolicy.PageLoad();
        main.post(this::check);
    }
    private boolean stalled(Activity a,WebView web) {
        return load.stalled(SystemClock.elapsedRealtime(),web.getProgress(),web.getContentHeight(),
                web.canGoBack(),visible(a,web));
    }
    private void check() {
        Activity a=owner.get();
        if (!live(a)) return;
        int attempt=checks++;
        int flags=0;
        boolean hidden=false;
        try {
            WebView web=find(a.findViewById(android.R.id.content));
            if (current.get()!=web) {
                hideRetry();
                current=new WeakReference<>(web);
                load=new MicrogAuthUiPolicy.PageLoad();
            }
            if (web!=null) {
                WebSettings settings=web.getSettings();
                flags=1;
                if (settings.getCacheMode()==WebSettings.LOAD_CACHE_ONLY) {
                    flags|=2;
                    settings.setCacheMode(WebSettings.LOAD_DEFAULT);
                }
                if (settings.getBlockNetworkLoads()) {
                    flags|=4;
                    settings.setBlockNetworkLoads(false);
                }
                if (!settings.getBlockNetworkLoads() && settings.getCacheMode()!=WebSettings.LOAD_CACHE_ONLY) flags|=8;
                // Unblocking network access does not reload an already blank document.
                // Offer an explicit retry; never repeat login, consent or a form submission.
                hidden=!visible(a,web) && !load.rendered();
                if (!hidden && (flags & 8)!=0 && stalled(a,web)) showRetry(a);
                else hideRetry();
            }
        } catch (RuntimeException | LinkageError unavailable) {
            flags|=16;
            hideRetry();
        }
        if (attempt==0 || attempt==3 || (flags & 6)!=0 || attempt==18)
            GoogleAuthDiagnostics.record(GoogleAuthDiagnostics.Event.LOGIN_WEB_COMPONENT,flags,attempt>0);
        if (hidden && waitForDisplay(a)) return;
        if (MicrogAuthUiPolicy.recheckLoginPage(attempt,flags)) {
            main.postDelayed(this::check,attempt==0 ? 250 : attempt==1 ? 950 : 2500);
        } else if (!load.rendered() && attempt<18) {
            main.postDelayed(this::check,2000);
        } else if (!load.rendered() && a.hasWindowFocus() && retry.get()==null) {
            hint(a);
        }
    }
    private void showRetry(Activity a) {
        if (retry.get()!=null) return;
        Button button=new Button(a);
        button.setText("登录页未加载 · 重新加载");
        button.setOnClickListener(v->retryBlankPage());
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.CENTER);
        a.addContentView(button,params);
        retry=new WeakReference<>(button);
        button.getViewTreeObserver().addOnPreDrawListener(dismissOnContent);
        GoogleAuthDiagnostics.record(GoogleAuthDiagnostics.Event.LOGIN_WEB_STALLED,0,true);
    }
    private void retryBlankPage() {
        Activity a=owner.get();
        WebView web=current.get();
        hideRetry();
        if (!live(a) || web==null) return;
        try {
            if (web!=find(a.findViewById(android.R.id.content)) || !stalled(a,web)) return;
            main.removeCallbacksAndMessages(null);
            load=new MicrogAuthUiPolicy.PageLoad();
            checks=0;
            web.reload();
            GoogleAuthDiagnostics.record(GoogleAuthDiagnostics.Event.LOGIN_WEB_RETRY,0,true);
            main.postDelayed(this::check,250);
        } catch (RuntimeException | LinkageError unavailable) { hint(a); }
    }
    private static void hint(Activity a) {
        try {
            Toast.makeText(a,"Google 登录页尚未加载，请检查网络和系统 WebView 后返回重试",Toast.LENGTH_LONG).show();
        } catch (RuntimeException ignored) { }
    }
    private static WebView find(View v) {
        if (v instanceof WebView) return (WebView)v;
        if (v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for (int i=0;i<group.getChildCount();i++) {
                WebView web=find(group.getChildAt(i));
                if (web!=null) return web;
            }
        }
        return null;
    }
}
