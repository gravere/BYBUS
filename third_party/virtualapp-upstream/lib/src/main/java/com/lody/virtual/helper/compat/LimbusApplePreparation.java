package com.lody.virtual.helper.compat;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.lody.virtual.client.core.VirtualCore;

/**
 * Firebase owns a transparent Activity while it discovers the authorization
 * domain. The WebView does not exist yet. Never touch its Intent or replay the
 * operation: even an apparent sign-in can be part of a guest binding.
 */
final class LimbusApplePreparation {
    static final String RETURN = "com.lody.virtual.apple.RETURN_TO_GAME";
    private final Handler main = new Handler(Looper.getMainLooper());
    final Activity owner;
    private Dialog dialog;
    private TextView status;
    private boolean dismissed;
    private volatile boolean returning;
    private int showAttempts;
    private long lastTick = SystemClock.elapsedRealtime();
    private long visibleTime;
    private int lastHint = -1;
    private boolean slowRecorded;
    private long sentAt = -1;
    private boolean dispatchRecorded;

    LimbusApplePreparation(Activity owner) {
        this.owner = owner;
        main.postDelayed(this::show, 150);
        main.postDelayed(this::tick, 650);
    }

    private boolean live() {
        return !dismissed && LimbusAppleAuthBridge.current(owner);
    }

    private int dp(int n) { return Math.round(n * owner.getResources().getDisplayMetrics().density); }

    private void show() {
        if (!live() || returning || (dialog != null && dialog.isShowing())) return;
        showAttempts++;
        try {
            Dialog d = new Dialog(owner, android.R.style.Theme_Material_Light_Dialog_NoActionBar);
            dialog = d;
            d.setCanceledOnTouchOutside(false);
            d.setOnCancelListener(ignored -> leave(false));
            LinearLayout panel = new LinearLayout(owner);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setGravity(Gravity.CENTER_HORIZONTAL);
            panel.setPadding(dp(24), dp(20), dp(24), dp(14));
            panel.setBackground(surface(0xfff6f8f4, 24));
            ProgressBar progress = new ProgressBar(owner);
            progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xff31594e));
            panel.addView(progress, dp(32), dp(32));
            TextView title = new TextView(owner);
            title.setText("正在准备 Apple 登录");
            title.setGravity(Gravity.CENTER);
            title.setTextSize(19);
            title.setTextColor(0xff193b32);
            title.setPadding(0,dp(12),0,dp(6));
            panel.addView(title);
            status = new TextView(owner);
            status.setText("正在向游戏登录服务请求授权地址");
            status.setTextColor(0xff455a53);
            status.setTextSize(15);
            status.setGravity(Gravity.CENTER);
            status.setPadding(0,0,0,dp(16));
            panel.addView(status);
            Button back = new Button(owner);
            back.setText("取消并返回游戏");
            back.setTextSize(15);
            back.setTextColor(Color.WHITE);
            back.setBackground(surface(0xff31594e, 16));
            back.setOnClickListener(v -> leave(false));
            panel.addView(back, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            android.widget.ScrollView scroll = new android.widget.ScrollView(owner);
            scroll.addView(panel);
            d.setContentView(scroll);
            d.show();
            Window window = d.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setLayout(Math.min(dp(360), Math.max(dp(180),
                        owner.getResources().getDisplayMetrics().widthPixels - dp(40))), ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            ContainerRuntimeEvent.APPLE_PREPARING.record(1);
        } catch (RuntimeException unavailable) {
            if (dialog != null) try { dialog.dismiss(); } catch (RuntimeException ignored) { }
            dialog = null;
            status = null;
            if (showAttempts < 3) {
                ContainerRuntimeEvent.APPLE_DIALOG_RETRY.record(showAttempts);
                main.postDelayed(this::show, 300L * showAttempts);
            } else {
                ContainerRuntimeEvent.APPLE_PREPARE_FAILED.record(1);
                // A container-supplied theme may not be able to create a dialog.
                // A content view on this same empty SDK activity needs no new window token.
                try {
                    Button retry = new Button(owner);
                    retry.setText("正在等待 Apple 登录，点此取消并返回游戏");
                    retry.setOnClickListener(v -> leave(false));
                    owner.setContentView(retry);
                } catch (RuntimeException ignored) { }
            }
        }
    }

    private GradientDrawable surface(int color, int corner) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(corner));
        return d;
    }

    // Never probe a second authorization endpoint or replay a binding. The
    // network hint uses only Android's current default-network capabilities.
    private int connectivity() {
        try {
            ConnectivityManager cm = (ConnectivityManager) owner.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return 0;
            android.net.Network network = cm.getActiveNetwork();
            if (network == null) return 1;
            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            if (caps == null) return 0;
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)) return 2;
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return 1;
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return 3;
        } catch (RuntimeException ignored) { }
        return 0;
    }

    void dispatched() {
        main.post(() -> {
            if (live() && !returning) sentAt = visibleTime;
        });
    }

    private void tick() {
        if (!live() || returning) return;
        long now = SystemClock.elapsedRealtime();
        Window w = dialog != null && dialog.isShowing() ? dialog.getWindow() : owner.getWindow();
        boolean focused = w != null && w.getDecorView().hasWindowFocus();
        visibleTime = LimbusAppleAuthPolicy.visibleWait(visibleTime, now - lastTick, focused);
        lastTick = now;
        if (LimbusAppleAuthPolicy.stillWaiting(visibleTime, true, returning, focused)) {
            leave(true);
            return;
        }
        if (focused && status != null && sentAt >= 0 && visibleTime - sentAt >= 3000) {
            if (!dispatchRecorded) {
                dispatchRecorded = true;
                ContainerRuntimeEvent.APPLE_DISPATCH_WAIT.record(1);
                status.setText("已收到授权地址，但登录窗口没有打开。请取消后从游戏重新进入。");
            }
        } else if (focused && status != null && visibleTime >= 3500 && sentAt < 0) {
            if (!slowRecorded) {
                slowRecorded = true;
                ContainerRuntimeEvent.APPLE_PREPARE_WAIT.record(1);
            }
            int hint = connectivity();
            if (hint != lastHint) {
                lastHint = hint;
                ContainerRuntimeEvent.APPLE_NETWORK_HINT.record(hint);
            }
            String help = hint == 1 ? "当前没有可用网络。请恢复网络后重试。"
                    : hint == 2 ? "此 Wi-Fi 需要先完成网络认证。"
                    : hint == 3 ? "系统尚未确认网络可用。可换个网络再试。"
                    : "游戏登录服务尚未返回授权地址。可继续等待，或取消后切换网络重试。";
            status.setText(help + "\n将在 " + ((75000L-visibleTime+999L)/1000L) + " 秒后返回游戏");
        }
        main.postDelayed(this::tick, focused ? 1000 : 750);
    }

    boolean returning() { return returning; }

    private void leave(boolean timedOut) {
        if (!live() || returning) return;
        returning = true;
        LimbusAppleAuthBridge.leaving(owner, true);
        try {
            // Start and return from the normal private browser host with NO URI.
            // This gives Firebase its normal cancelled-browser onResume path.
            // Finishing GenericIdpActivity ourselves strands the game's pending task.
            Intent close = new Intent(RETURN).setClassName(VirtualCore.get().getHostPkg(), LimbusAppleAuthBridge.WINDOW);
            owner.startActivity(close);
            ContainerRuntimeEvent.APPLE_PREPARE_RETURN.record(timedOut ? 2 : 1);
            main.postDelayed(this::notLaunched, 2500);
        } catch (RuntimeException failed) {
            notLaunched();
        }
    }

    private void notLaunched() {
        if (!live()) return;
        returning = false;
        LimbusAppleAuthBridge.leaving(owner, false);
        main.removeCallbacksAndMessages(null);
        visibleTime = 0;
        lastTick = SystemClock.elapsedRealtime();
        main.postDelayed(this::tick,1000);
        ContainerRuntimeEvent.APPLE_PREPARE_FAILED.record(2);
        if (dialog != null && !dialog.isShowing()) show();
        if (status != null) status.setText("暂时无法返回游戏，请重试");
    }

    void dismiss() {
        dismissed = true;
        main.removeCallbacksAndMessages(null);
        if (dialog != null) {
            dialog.setOnCancelListener(null);
            try { dialog.dismiss(); } catch (RuntimeException ignored) { }
        }
    }
}
