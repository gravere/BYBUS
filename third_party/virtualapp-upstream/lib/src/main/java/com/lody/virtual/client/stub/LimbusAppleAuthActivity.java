package com.lody.virtual.client.stub;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.CookieManager;
import android.webkit.WebResourceResponse;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.lody.virtual.client.ipc.VActivityManager;
import com.lody.virtual.helper.compat.LimbusAppleAuthBridge;
import com.lody.virtual.helper.compat.LimbusAppleAuthPolicy;
import com.lody.virtual.helper.compat.LimbusAppleNavigation;

/** Private browser for the game's Apple flow. It intercepts the package-targeted return before
 * Android would open the separately installed original game. No JS bridge or credential access. */
public final class LimbusAppleAuthActivity extends Activity {
    private WebView browser;
    private TextView status, slowStatus;
    private String event, initialHost;
    private boolean delivered;
    private LimbusAppleNavigation navigation;
    private LimbusApplePageFeedback pageFeedback;
    private final LimbusAppleSlowLoad slowLoad = new LimbusAppleSlowLoad();
    private final Handler feedbackHandler = new Handler(Looper.getMainLooper());
    private boolean visible;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String url = getIntent().getDataString();
        event = LimbusAppleAuthPolicy.event(url);
        if (event == null) { finish(); return; }
        initialHost = Uri.parse(url).getHost();
        navigation = new LimbusAppleNavigation(initialHost);
        delivered = saved != null && saved.getBoolean("resultDelivered", false);
        if (delivered) { finish(); return; }
        pageFeedback = new LimbusApplePageFeedback(saved == null ? null : saved.getString("pageFailure"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(248, 248, 242));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout header = new LinearLayout(this);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        Button back = new Button(this);
        back.setText("返回"); back.setOnClickListener(v -> finish());
        header.addView(back);
        status = new TextView(this);
        status.setText("Apple 账号登录"); status.setTextSize(16);
        showPageFailure();
        status.setTextColor(Color.rgb(31, 67, 56));
        header.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(header);
        slowStatus = new TextView(this);
        slowStatus.setText("Apple 授权页加载较慢，可继续等待，或返回游戏后重试");
        slowStatus.setTextColor(Color.rgb(31, 67, 56));
        slowStatus.setVisibility(View.GONE);
        root.addView(slowStatus);
        ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100); root.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));
        LimbusApplePageFeedback.Entry entry = pageFeedback.entry(saved != null);
        if (entry == LimbusApplePageFeedback.Entry.RETURN_ONLY) {
            progress.setVisibility(View.GONE);
            setContentView(root);
            return;
        }
        try { browser = new WebView(this); }
        catch (RuntimeException unavailable) {
            status.setText("请先启用或更新 Android System WebView");
            setContentView(root); return;
        }
        WebSettings settings = browser.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSaveFormData(false);
        // Firebase and Apple cross sites during the POST-based OAuth return. This preference
        // belongs only to this private authorization WebView; never inspect or export cookies.
        CookieManager.getInstance().setAcceptThirdPartyCookies(browser, true);
        // OAuth uses a redirect in the same window; never expose a Javascript interface.
        settings.setSupportMultipleWindows(false);
        browser.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int value) {
                progress.setProgress(value); progress.setVisibility(value == 100 ? View.INVISIBLE : View.VISIBLE);
            }
        });
        browser.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                // shouldOverrideUrlLoading is not called for POST. Record only the top-frame
                // URL's allowlisted origin/path, never headers, cookies, payload or query values.
                if (request.isForMainFrame()) navigation.requested(request.getUrl().toString());
                return null;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return request.isForMainFrame() ? navigate(view, request.getUrl().toString()) : false;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String target) { return navigate(view, target); }
            @Override public void onPageFinished(WebView view, String target) {
                com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_PAGE_FINISHED.record(0);
                finishLoadFeedback();
                if (!delivered && pageFeedback.canShowPageHost() && LimbusAppleAuthPolicy.navigation(target, initialHost))
                    status.setText("Apple 账号登录 · " + Uri.parse(target).getHost());
            }
            @Override public void onPageStarted(WebView view, String target, android.graphics.Bitmap icon) {
                com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_PAGE_STARTED.record(0);
                navigation.requested(target);
                if (!delivered && pageFeedback.canShowPageHost()) beginLoadFeedback();
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_PAGE_FAILED.record(error.getErrorCode());
                    pageFailed(LimbusApplePageFeedback.Failure.PAGE_LOAD);
                }
            }
            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, android.webkit.WebResourceResponse response) {
                if (request.isForMainFrame()) {
                    com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_PAGE_FAILED.record(response.getStatusCode());
                    pageFailed(LimbusApplePageFeedback.Failure.HTTP);
                }
            }
            @Override public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                root.removeView(view); view.destroy(); browser = null;
                pageFailed(LimbusApplePageFeedback.Failure.RENDERER); return true;
            }
        });
        root.addView(browser, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        if (entry == LimbusApplePageFeedback.Entry.FRESH) {
            navigation.requested(url);
            beginLoadFeedback();
            browser.loadUrl(url);
        } else {
            boolean restored;
            try { restored = browser.restoreState(saved) != null; }
            catch (RuntimeException restoreFailure) { restored = false; }
            if (!restored) {
                // A failed restore is not a new user request. Never replay the original authorization.
                pageFailed(LimbusApplePageFeedback.Failure.RESTORE);
                progress.setVisibility(View.GONE);
                WebView previous = browser;
                browser = null;
                root.removeView(previous);
                previous.destroy();
                return;
            }
            if (pageFeedback.canShowPageHost()) {
                slowLoad.restore(saved.getLong("loadStartedAtUptime", -1L), SystemClock.uptimeMillis());
            }
            navigation.requested(browser.getUrl());
        }
        android.util.Log.i("LimbusVA", "Apple OAuth window ready");
        com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_WINDOW_OPENED.record(0);
    }

    private boolean navigate(WebView view, String url) {
        if (delivered) return true;
        if (url.startsWith("intent:") || url.startsWith("genericidp:")) {
            // Only the official Firebase handler may deliver a result to this bound session.
            String current = view.getUrl();
            if (!navigation.canReturn(current)) {
                status.setText("未能确认登录返回页面，请返回后重试");
                android.util.Log.w("LimbusVA", "Apple OAuth callback rejected: handler not observed");
                com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_CALLBACK_REJECTED.record(1);
                return true;
            }
            try {
                Intent incoming = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                Intent result = LimbusAppleAuthBridge.result(incoming, event);
                if (result == null) {
                    status.setText("登录结果无效，请返回后重试");
                    android.util.Log.w("LimbusVA", "Apple OAuth callback rejected: event or fields invalid");
                    com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_CALLBACK_REJECTED.record(2);
                    return true;
                }
                int code = VActivityManager.get().startActivity(result, 0);
                android.util.Log.i("LimbusVA", "Apple OAuth return forwarded result=" + code);
                (result.hasExtra("firebaseError")
                        ? com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_ERROR_RETURN
                        : com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_RETURN).record(code);
                if (code == 0) { delivered = true; view.stopLoading(); finish(); }
                else status.setText("未能返回游戏，请返回后重试");
            } catch (Exception ignored) { status.setText("登录结果无效，请返回后重试"); }
            return true;
        }
        if (navigation.requested(url)) return false;
        status.setText("请在当前窗口完成 Apple 登录");
        return true;
    }

    private final Runnable showSlowLoad = () -> {
        if (!visible || delivered || isFinishing() || browser == null || !pageFeedback.canShowPageHost()) return;
        if (slowLoad.showHintIfDue(SystemClock.uptimeMillis())) {
            slowStatus.setVisibility(View.VISIBLE);
        } else {
            scheduleLoadFeedback();
        }
    };

    private void beginLoadFeedback() {
        slowLoad.started(SystemClock.uptimeMillis());
        scheduleLoadFeedback();
    }

    private void scheduleLoadFeedback() {
        feedbackHandler.removeCallbacks(showSlowLoad);
        if (!visible || isFinishing()) return;
        long delay = slowLoad.delayUntilHint(SystemClock.uptimeMillis());
        if (delay >= 0L) feedbackHandler.postDelayed(showSlowLoad, delay);
    }

    private void finishLoadFeedback() {
        slowLoad.ended();
        feedbackHandler.removeCallbacks(showSlowLoad);
        if (slowStatus != null) slowStatus.setVisibility(View.GONE);
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        scheduleLoadFeedback();
    }

    @Override protected void onStop() {
        visible = false;
        feedbackHandler.removeCallbacks(showSlowLoad);
        super.onStop();
    }

    private void pageFailed(LimbusApplePageFeedback.Failure failure) {
        finishLoadFeedback();
        pageFeedback.fail(failure);
        showPageFailure();
    }

    private void showPageFailure() {
        switch (pageFeedback.failure()) {
            case PAGE_LOAD: status.setText("登录页未能加载，请返回后重试"); break;
            case HTTP: status.setText("登录服务暂时不可用，请返回后重试"); break;
            case RESTORE: status.setText("无法恢复 Apple 授权页，请返回游戏后重新发起"); break;
            case RENDERER: status.setText("登录窗口已关闭，请返回后重试"); break;
            default: break;
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("resultDelivered", delivered);
        if (pageFeedback != null) state.putString("pageFailure", pageFeedback.failure().name());
        state.putLong("loadStartedAtUptime", slowLoad.startedAt());
        if (browser != null) browser.saveState(state);
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy() {
        finishLoadFeedback();
        if (browser != null) { browser.stopLoading(); browser.destroy(); browser = null; }
        super.onDestroy();
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
