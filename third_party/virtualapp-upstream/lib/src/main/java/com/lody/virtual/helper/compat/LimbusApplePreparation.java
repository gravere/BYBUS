package com.lody.virtual.helper.compat;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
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
    private boolean returning;

    LimbusApplePreparation(Activity owner) {
        this.owner = owner;
        main.postDelayed(this::show, 400);
        main.postDelayed(this::slow, 5000);
        main.postDelayed(this::deadline, 75000);
    }

    private boolean live() {
        return !dismissed && LimbusAppleAuthBridge.current(owner);
    }

    private int dp(int n) { return Math.round(n * owner.getResources().getDisplayMetrics().density); }

    private void show() {
        if (!live()) return;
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
            status.setText("正在连接登录服务，请保持此页打开");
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
            ContainerRuntimeEvent.APPLE_PREPARE_FAILED.record(1);
        }
    }

    private GradientDrawable surface(int color, int corner) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(corner));
        return d;
    }

    private void slow() {
        if (!live() || returning) return;
        ContainerRuntimeEvent.APPLE_PREPARE_WAIT.record(1);
        if (status != null) status.setText("还在等待授权地址。可以继续等待，或返回游戏，检查网络后重新发起。");
    }

    private void deadline() {
        if (live() && !returning && dialog != null && dialog.isShowing() &&
                dialog.getWindow() != null && dialog.getWindow().getDecorView().hasWindowFocus()) leave(true);
    }

    boolean returning() { return returning; }

    private void leave(boolean timedOut) {
        if (!live() || returning) return;
        returning = true;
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
