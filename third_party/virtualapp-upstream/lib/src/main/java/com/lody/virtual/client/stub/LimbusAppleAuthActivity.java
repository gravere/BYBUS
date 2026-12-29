package com.lody.virtual.client.stub;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.provider.Settings;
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
import com.lody.virtual.helper.compat.ContainerRuntimeEvent;
import com.lody.virtual.helper.compat.LimbusAppleAuthBridge;
import com.lody.virtual.helper.compat.LimbusAppleAuthPolicy;
import com.lody.virtual.helper.compat.LimbusAppleNavigation;

/** Private browser for the game's Apple flow. It intercepts the package-targeted return before
 * Android would open the separately installed original game. No JS bridge or credential access. */
public final class LimbusAppleAuthActivity extends Activity {
    private WebView browser;
    private TextView status, slowStatus;
    private Button componentSettings, retry;
    private LimbusAppleFirstLoad firstLoad;
    private PackageInfo providerBefore;
    private boolean pageCommitted;
    private String event, initialHost;
    private boolean delivered;
    private LimbusAppleNavigation navigation;
    private LimbusApplePageFeedback pageFeedback;
    private final LimbusAppleSlowLoad slowLoad = new LimbusAppleSlowLoad();
    private final Handler feedbackHandler = new Handler(Looper.getMainLooper());
    private boolean visible;
    private int scriptFailures;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (LimbusAppleAuthBridge.returnOnly(getIntent())) {
            // Resume the SDK as a cancelled browser. No auth URL, callback, or WebView.
            setResult(RESULT_CANCELED);
            return;
        }
        String url = getIntent().getDataString();
        event = LimbusAppleAuthPolicy.event(url);
        if (event == null) { finish(); return; }
        initialHost = Uri.parse(url).getHost();
        navigation = new LimbusAppleNavigation(initialHost);
        delivered = saved != null && saved.getBoolean("resultDelivered", false);
        scriptFailures = saved == null ? 0 : saved.getInt("scriptFailures",0) & 3;
        if (delivered) { finish(); return; }
        pageFeedback = new LimbusApplePageFeedback(saved == null ? null : saved.getString("pageFailure"));
        firstLoad = new LimbusAppleFirstLoad(SystemClock.elapsedRealtime(),saved!=null);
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
        slowStatus.setTextSize(13);
        slowStatus.setPadding(dp(16),dp(8),dp(16),dp(8));
        slowStatus.setVisibility(View.GONE);
        root.addView(slowStatus);
        retry=new Button(this);
        retry.setText("重新打开登录页");
        retry.setVisibility(View.GONE);
        root.addView(retry);
        componentSettings = new Button(this);
        componentSettings.setText("查看网页组件设置");
        componentSettings.setVisibility(View.GONE);
        componentSettings.setOnClickListener(v -> showComponentSettings());
        root.addView(componentSettings);
        ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100); root.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));
        retry.setOnClickListener(v -> {
            retry.setVisibility(View.GONE);
            if (!visible || delivered || isFinishing() || !event.equals(LimbusAppleAuthPolicy.event(url))
                    || !firstLoad.consume(SystemClock.elapsedRealtime())) {
                status.setText("请返回游戏重新发起登录");
                return;
            }
            disposeBrowser(root);
            pageFeedback=new LimbusApplePageFeedback(null);
            navigation=new LimbusAppleNavigation(initialHost);
            scriptFailures=0;
            status.setText("Apple 账号登录");
            slowStatus.setVisibility(View.GONE);
            componentSettings.setVisibility(View.GONE);
            progress.setProgress(0);
            progress.setVisibility(View.VISIBLE);
            openWindow(root,progress,url,null);
        });
        setContentView(root);
        openWindow(root,progress,url,saved);
    }

    private void openWindow(LinearLayout root,ProgressBar progress,String url,Bundle saved) {
        LimbusApplePageFeedback.Entry entry = pageFeedback.entry(saved != null);
        if (entry == LimbusApplePageFeedback.Entry.RETURN_ONLY) {
            progress.setVisibility(View.GONE);
            updateComponentRecovery();
            return;
        }
        providerBefore = currentProvider();
        recordProvider(providerBefore, false);
        int setupStage = 1;
        try {
            browser = new WebView(this);
            recordProvider(currentProvider(), true);
            setupStage = 2;
            configureBrowser(root, progress);
        } catch (RuntimeException | LinkageError unavailable) {
            ContainerRuntimeEvent.APPLE_WEBVIEW_SETUP_FAILED.record(
                    LimbusAppleWebViewDiagnostics.failureCode(setupStage, unavailable));
            disposeBrowser(root);
            firstLoad.failedBeforeConnection();
            pageFailed(LimbusApplePageFeedback.Failure.WEB_COMPONENT);
            progress.setVisibility(View.GONE);
            return;
        }
        root.addView(browser, new LinearLayout.LayoutParams(-1, 0, 1));
        android.util.Log.i("LimbusVA", "Apple OAuth window ready");
        ContainerRuntimeEvent.APPLE_WINDOW_OPENED.record(0);
        if (entry == LimbusApplePageFeedback.Entry.FRESH) {
            navigation.requested(url);
            beginLoadFeedback();
            try { browser.loadUrl(url); }
            catch (RuntimeException | LinkageError unavailable) {
                ContainerRuntimeEvent.APPLE_WEBVIEW_SETUP_FAILED.record(
                        LimbusAppleWebViewDiagnostics.failureCode(3, unavailable));
                disposeBrowser(root);
                progress.setVisibility(View.GONE);
                pageFailed(LimbusApplePageFeedback.Failure.WEB_COMPONENT);
            }
        } else {
            boolean restored;
            try { restored = browser.restoreState(saved) != null; }
            catch (RuntimeException restoreFailure) { restored = false; }
            if (!restored) {
                // A failed restore is not a new request. Never replay the original authorization.
                pageFailed(LimbusApplePageFeedback.Failure.RESTORE);
                progress.setVisibility(View.GONE);
                disposeBrowser(root);
                return;
            }
            if (!pageCommitted && pageFeedback.canShowPageHost()) {
                slowLoad.restore(saved.getLong("loadStartedAtUptime", -1L), SystemClock.uptimeMillis());
            }
            navigation.requested(browser.getUrl());
        }
    }

    private void configureBrowser(LinearLayout root, ProgressBar progress) {
        final WebView owner=browser;
        final LimbusAppleNavigation sessionNavigation=navigation;
        final String firstUrl=getIntent().getDataString();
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
                if (view!=browser) return;
                progress.setProgress(value); progress.setVisibility(value == 100 ? View.INVISIBLE : View.VISIBLE);
            }
            @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage message) {
                if(owner!=browser||delivered||message==null||message.messageLevel()!=android.webkit.ConsoleMessage.MessageLevel.ERROR)return true;
                int code=LimbusAppleWebViewDiagnostics.scriptFailure(message.message());
                if(code!=0&&(scriptFailures&code)==0) {
                    scriptFailures|=code;
                    ContainerRuntimeEvent.APPLE_SCRIPT_FAILED.record(code);
                    updateComponentRecovery();
                }
                return true; // Do not forward web console contents to logcat.
            }
        });
        browser.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                // shouldOverrideUrlLoading is not called for POST. Record only the top-frame
                // URL's allowlisted origin/path, never headers, cookies, payload or query values.
                if (request.isForMainFrame()) {
                    String target=request.getUrl().toString();
                    if (!"GET".equals(request.getMethod()) || !firstUrl.equals(target)) firstLoad.block();
                    sessionNavigation.requested(target);
                }
                return null;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return request.isForMainFrame() ? navigate(view, request.getUrl().toString()) : false;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String target) { return navigate(view, target); }
            @Override public void onPageFinished(WebView view, String target) {
                if (view!=browser) return;
                com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_PAGE_FINISHED.record(0);
                // A finish can be an error page. It does not certify the page or the login.
            }
            @Override public void onPageCommitVisible(WebView view, String target) {
                if (view != browser || delivered || !pageFeedback.canShowPageHost()
                        || !LimbusAppleAuthPolicy.navigation(target, initialHost)) return;
                firstLoad.block();
                pageCommitted = true;
                ContainerRuntimeEvent.APPLE_PAGE_COMMITTED.record(0);
                finishLoadFeedback();
                updateComponentRecovery();
            }
            @Override public void onPageStarted(WebView view, String target, android.graphics.Bitmap icon) {
                if (view!=browser) return;
                if (!firstUrl.equals(target)) firstLoad.block();
                com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_PAGE_STARTED.record(0);
                pageCommitted = false;
                navigation.requested(target);
                if (!delivered && pageFeedback.canShowPageHost()) beginLoadFeedback();
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (view==browser && request.isForMainFrame()) {
                    if ("GET".equals(request.getMethod()) && firstUrl.equals(request.getUrl().toString())
                            && (error.getErrorCode()==ERROR_HOST_LOOKUP || error.getErrorCode()==ERROR_CONNECT))
                        firstLoad.failedBeforeConnection();
                    else firstLoad.block();
                    com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_PAGE_FAILED.record(error.getErrorCode());
                    pageFailed(LimbusApplePageFeedback.Failure.PAGE_LOAD);
                }
            }
            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, android.webkit.WebResourceResponse response) {
                if (view==browser && request.isForMainFrame()) {
                    firstLoad.block();
                    com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_PAGE_FAILED.record(response.getStatusCode());
                    pageFailed(LimbusApplePageFeedback.Failure.HTTP);
                }
            }
            @Override public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                ContainerRuntimeEvent.APPLE_RENDERER_EXITED.record(detail.didCrash() ? 1 : 0);
                if (view == browser) {
                    firstLoad.block();
                    disposeBrowser(root);
                    progress.setVisibility(View.GONE);
                    pageFailed(LimbusApplePageFeedback.Failure.RENDERER);
                }
                return true;
            }
            @Override public void onReceivedSslError(WebView view, android.webkit.SslErrorHandler handler,
                    android.net.http.SslError error) {
                // Retain Android's reject-by-default behavior. Do not log certificates or URLs.
                handler.cancel();
                if (view==browser) firstLoad.block();
                if (view == browser && error != null && error.getUrl() != null
                        && error.getUrl().equals(view.getUrl())) {
                    ContainerRuntimeEvent.APPLE_PAGE_FAILED.record(WebViewClient.ERROR_FAILED_SSL_HANDSHAKE);
                    pageFailed(LimbusApplePageFeedback.Failure.TLS);
                }
            }
        });
    }

    private static PackageInfo currentProvider() {
        if (Build.VERSION.SDK_INT < 26) return null;
        try { return WebView.getCurrentWebViewPackage(); }
        catch (RuntimeException | LinkageError ignored) { return null; }
    }

    private static void recordProvider(PackageInfo provider, boolean loaded) {
        // Fixed stage/status plus numeric Android version code only. No web data or app inventory.
        int stage = loaded ? 20 : 10;
        int state = Build.VERSION.SDK_INT < 26 ? 0 : provider == null ? 1
                : provider.applicationInfo != null && !provider.applicationInfo.enabled ? 2 : 3;
        ContainerRuntimeEvent.APPLE_WEBVIEW_PROVIDER.record(stage + state);
        if (provider != null) {
            android.util.Log.i("LimbusVA", "Apple WebView provider " + (loaded ? "loaded: " : "selected: ")
                    + provider.packageName + " versionName=" + LimbusAppleWebViewDiagnostics.version(provider.versionName)
                    + " versionCode=" + provider.versionCode);
        }
    }

    private void updateComponentRecovery() {
        if (componentSettings == null || delivered) return;
        boolean failed=pageFeedback.failure()!=LimbusApplePageFeedback.Failure.NONE;
        boolean canRetry=failed && firstLoad.available(SystemClock.elapsedRealtime());
        retry.setVisibility(canRetry ? View.VISIBLE : View.GONE);
        if(!failed&&scriptFailures==0)return;
        componentSettings.setVisibility(View.VISIBLE);
        showPageFailure();
        PackageInfo provider=currentProvider();
        if(provider==null)provider=providerBefore;
        String version=provider==null?"未能读取":LimbusAppleWebViewDiagnostics.version(provider.versionName);
        slowStatus.setText((scriptFailures!=0?"页面脚本未能正常运行。":"")+
                "当前网页组件："+version+"。可检查组件更新，再返回游戏重新发起登录；这不会退出游戏账号。");
        slowStatus.setVisibility(View.VISIBLE);
        if (canRetry) {
            status.setText("登录页未能打开");
            slowStatus.setText("请检查网络或网页组件，然后重新打开登录页。");
        }
    }

    private void showComponentSettings() {
        PackageInfo provider = currentProvider();
        if (provider == null) provider = providerBefore;
        try {
            if (provider != null && provider.packageName != null) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", provider.packageName, null)));
            } else {
                startActivity(new Intent(Settings.ACTION_APPLICATION_SETTINGS));
            }
        } catch (RuntimeException unavailable) {
            status.setText("请在系统应用设置中检查网页组件，然后返回游戏重新发起");
        }
    }

    private void disposeBrowser(LinearLayout root) {
        WebView previous = browser;
        browser = null;
        if (previous == null) return;
        if (root != null) root.removeView(previous);
        try { previous.destroy(); } catch (RuntimeException | LinkageError ignored) { }
    }

    private boolean navigate(WebView view, String url) {
        if (view!=browser || delivered || url==null) return true;
        firstLoad.block();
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
                Bundle route = getIntent().getExtras();
                android.os.IBinder owner = route == null ? null : route.getBinder(LimbusAppleAuthPolicy.RETURN_OWNER);
                // Do not launch another Firebase activity if the initiating game
                // has gone away. The SDK owns the original event and sign-in.
                int code = owner == null ? -1 : VActivityManager.get().startActivity(
                        result, null, owner, null, LimbusAppleAuthPolicy.RETURN_OWNER, -1, 0);
                android.util.Log.i("LimbusVA", "Apple OAuth return forwarded result=" + code);
                (result.hasExtra("firebaseError")
                        ? com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_ERROR_RETURN
                        : com.lody.virtual.helper.compat.ContainerRuntimeEvent.APPLE_RETURN).record(code);
                if (code == 0) { delivered = true; view.stopLoading(); finish(); }
                else status.setText("原登录窗口已关闭，请返回游戏重新发起授权");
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
            componentSettings.setVisibility(View.VISIBLE);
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

    @Override protected void onResume() {
        super.onResume();
        if (LimbusAppleAuthBridge.returnOnly(getIntent())) {
            finish();
            return;
        }
        if (pageFeedback != null && pageFeedback.failure() == LimbusApplePageFeedback.Failure.WEB_COMPONENT) {
            PackageInfo selected = currentProvider();
            if (selected != null) providerBefore = selected;
            recordProvider(selected, false);
            updateComponentRecovery();
        }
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
        updateComponentRecovery();
    }

    private void showPageFailure() {
        switch (pageFeedback.failure()) {
            case PAGE_LOAD: status.setText("登录页未能加载，请返回后重试"); break;
            case HTTP: status.setText("登录服务暂时不可用，请返回后重试"); break;
            case RESTORE: status.setText("无法恢复 Apple 授权页，请返回游戏后重新发起"); break;
            case RENDERER: status.setText("登录窗口已关闭，请返回后重试"); break;
            case WEB_COMPONENT:
                status.setText(providerBefore == null
                        ? "网页组件未能初始化。请在系统设置中检查，完成后返回游戏重新发起"
                        : "网页组件未能启动。可检查是否已启用或需要更新，然后返回游戏重新发起");
                break;
            case TLS: status.setText("无法验证登录页的安全连接，请返回游戏后重试"); break;
            default: break;
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("resultDelivered", delivered);
        state.putInt("scriptFailures",scriptFailures);
        if (pageFeedback != null) state.putString("pageFailure", pageFeedback.failure().name());
        state.putLong("loadStartedAtUptime", slowLoad.startedAt());
        if (browser != null) {
            try { browser.saveState(state); }
            catch (RuntimeException | LinkageError unavailable) {
                state.putString("pageFailure", LimbusApplePageFeedback.Failure.RESTORE.name());
            }
        }
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy() {
        finishLoadFeedback();
        if (browser != null) disposeBrowser((LinearLayout) browser.getParent());
        super.onDestroy();
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
