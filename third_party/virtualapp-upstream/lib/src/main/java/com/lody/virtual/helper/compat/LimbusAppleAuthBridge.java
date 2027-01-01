package com.lody.virtual.helper.compat;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import com.lody.virtual.client.core.VirtualCore;
import java.lang.ref.WeakReference;

/** Only the live guest Apple OAuth Activity can resolve and open the private authorization window. */
public final class LimbusAppleAuthBridge {
    public static final String WINDOW = "com.lody.virtual.client.stub.LimbusAppleAuthActivity";
    private static volatile WeakReference<Activity> pending = new WeakReference<>(null);
    private static volatile ActivityInfo hostWindow;
    private static volatile LimbusApplePreparation preparation;
    private static volatile boolean cancelling;
    private static volatile boolean windowSent;
    private static final java.util.concurrent.atomic.AtomicLong attempts = new java.util.concurrent.atomic.AtomicLong();

    private static void notifyPlayer(long attempt, String text) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            if (attempts.get()!=attempt || active()) return;
            try {
                android.widget.Toast.makeText(VirtualCore.get().getContext(), text,
                        android.widget.Toast.LENGTH_LONG).show();
            } catch (RuntimeException ignored) { }
        });
    }

    static void leaving(Activity source,boolean value) {
        if(current(source)) cancelling=value;
    }

    public static void dispatched(int result) {
        ContainerRuntimeEvent.APPLE_WINDOW_DISPATCHED.record(result);
        LimbusApplePreparation now=preparation;
        if(result>=0 && now!=null && current(now.owner)) {
            windowSent=true;
            now.dispatched();
        }
    }
    private LimbusAppleAuthBridge() {}

    // Resolve the real, private host declaration while PackageManager still sees
    // the host. Firebase probes ACTION_VIEW without any URL before launching.
    public static void rememberWindow(PackageManager pm, String host) {
        try {
            ActivityInfo info=pm.getActivityInfo(new android.content.ComponentName(host,WINDOW),0);
            if (info != null && info.enabled && !info.exported && WINDOW.equals(info.name)
                    && host.equals(info.packageName) && info.applicationInfo != null && info.applicationInfo.enabled
                    && info.applicationInfo.uid == android.os.Process.myUid()) hostWindow=new ActivityInfo(info);
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            // A later probe may still resolve it. Do not fail guest startup.
        }
    }

    public static String forLog(Intent intent) {
        if (intent == null) return "null";
        Uri data = intent.getData();
        if (data != null && ("genericidp".equals(data.getScheme()) || "recaptcha".equals(data.getScheme()) ||
                "/__/auth/handler".equals(data.getPath())))
            return "Intent{action=" + intent.getAction() + " data=<auth> component=" + intent.getComponent() + "}";
        return intent.toString();
    }

    public static void created(Activity activity) {
        if (!LimbusAppleAuthPolicy.ACTIVITY.equals(activity.getClass().getName())) return;
        if (preparation != null) paused(preparation.owner);
        pending = new WeakReference<>(null);
        Intent intent = activity.getIntent();
        boolean guest = LimbusAppleAuthPolicy.GAME.equals(activity.getPackageName());
        boolean apple = intent != null && "apple.com".equals(intent.getStringExtra("com.google.firebase.auth.KEY_PROVIDER_ID"));
        ContainerRuntimeEvent.APPLE_SDK_CREATED.record((guest ? 1 : 0) | (apple ? 2 : 0));
        if (guest && apple && LimbusAppleAuthPolicy.preparing(activity.getPackageName(),
                activity.getClass().getName(),intent.getAction(),"apple.com")) {
            attempts.incrementAndGet();
            cancelling=false;
            windowSent=false;
            pending = new WeakReference<>(activity);
        }
    }

    public static void beforeResume(Activity activity) {
        if (LimbusAppleAuthPolicy.ACTIVITY.equals(activity.getClass().getName()) && pending.get()!=activity)
            created(activity);
    }

    static boolean current(Activity owner) {
        return owner != null && pending.get() == owner && !owner.isFinishing() && !owner.isDestroyed();
    }

    public static void resumed(Activity activity) {
        if (!current(activity) || preparation != null || cancelling || windowSent) return;
        Intent i = activity.getIntent();
        if (i != null && LimbusAppleAuthPolicy.preparing(activity.getPackageName(), activity.getClass().getName(),
                i.getAction(), i.getStringExtra("com.google.firebase.auth.KEY_PROVIDER_ID"))) {
            preparation = new LimbusApplePreparation(activity);
        }
    }

    public static void paused(Activity activity) {
        if (preparation == null || preparation.owner != activity) return;
        LimbusApplePreparation old = preparation;
        preparation = null;
        old.dismiss();
    }

    /** Only created() can register an Apple SDK owner. A late destroy must not clear its successor. */
    public static boolean destroyed(Activity activity) {
        paused(activity);
        boolean sameOwner = activity != null && pending.get() == activity;
        if (!sameOwner) return false;
        pending = new WeakReference<>(null);
        boolean retire=LimbusAppleAuthPolicy.retireOwner(sameOwner, activity.isFinishing(),
                activity.isChangingConfigurations());
        if(retire && !cancelling && !windowSent) {
            ContainerRuntimeEvent.APPLE_DISCOVERY_EXIT.record(1);
            notifyPlayer(attempts.get(),"游戏未能获取 Apple 授权地址，请检查网络后从游戏重试");
        }
        if(!activity.isChangingConfigurations())
            com.lody.virtual.client.automation.LimbusGameResolution.authWindowRetired();
        return retire;
    }

    public static boolean returnOnly(Intent intent) {
        return intent != null && LimbusApplePreparation.RETURN.equals(intent.getAction())
                && intent.getData() == null && intent.getSelector() == null;
    }

    public static Intent closeWindow(String caller, Intent intent, android.os.IBinder from) {
        if (!returnOnly(intent) || !LimbusAppleAuthPolicy.GAME.equals(caller)
                || preparation == null || !preparation.returning() || !current(preparation.owner)
                || from == null || from != mirror.android.app.Activity.mToken.get(preparation.owner)) return null;
        // Only relay a fresh, payload-free Intent to the non-exported host.
        return new Intent(LimbusApplePreparation.RETURN).setClassName(VirtualCore.get().getHostPkg(), WINDOW);
    }

    public static boolean stale(String caller, Intent intent, android.os.IBinder from) {
        if (!LimbusAppleAuthPolicy.GAME.equals(caller) || intent == null ||
                !Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null ||
                !"/__/auth/handler".equals(intent.getData().getPath()) ||
                LimbusAppleAuthPolicy.event(intent.getDataString()) == null) return false;
        Activity owner = pending.get();
        return !current(owner) || cancelling || windowSent || preparation != null && preparation.returning()
                || from != null && from != mirror.android.app.Activity.mToken.get(owner);
    }

    public static boolean active() {
        Activity activity = pending.get();
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    public static ResolveInfo resolveBrowserProbe(Intent intent) {
        if (!active() || intent == null || !Intent.ACTION_VIEW.equals(intent.getAction()) ||
                intent.getData() != null || intent.getType() != null || intent.getComponent() != null ||
                intent.getPackage() != null || intent.getSelector() != null) return null;
        String host=VirtualCore.get().getHostPkg();
        ActivityInfo info=hostWindow;
        boolean cached=info!=null;
        if (!cached) {
            rememberWindow(VirtualCore.get().getUnHookPackageManager(),host);
            info=hostWindow;
        }
        if (info==null || !info.packageName.equals(host)) {
            ContainerRuntimeEvent.APPLE_BROWSER_PROBE.record(-1);
            return null;
        }
        ContainerRuntimeEvent.APPLE_BROWSER_PROBE.record(cached?1:0);
        ResolveInfo result=new ResolveInfo();
        result.activityInfo=new ActivityInfo(info);
        return result;
    }

    public static void requested(String caller, Intent intent) {
        if (!LimbusAppleAuthPolicy.GAME.equals(caller) || intent == null) return;
        android.content.ComponentName component = intent.getComponent();
        if (component == null || !LimbusAppleAuthPolicy.ACTIVITY.equals(component.getClassName())) return;
        try {
            if (!LimbusAppleAuthPolicy.preparing(component.getPackageName(), component.getClassName(),
                    intent.getAction(), intent.getStringExtra("com.google.firebase.auth.KEY_PROVIDER_ID"))) return;
        } catch (RuntimeException ignored) { return; }
        ContainerRuntimeEvent.APPLE_SDK_REQUESTED.record(0);
        long request=attempts.incrementAndGet();
        // Fire only if Android never creates this exact SDK owner. Do not retain
        // the Intent in delayed work or start another OAuth/association request.
        android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
        main.postDelayed(() -> notifyPlayer(request, "正在打开 Apple 登录…"), 1100);
        main.postDelayed(() -> {
            if(attempts.get()!=request || active())return;
            ContainerRuntimeEvent.APPLE_OWNER_MISSING.record(1);
            notifyPlayer(request, "登录窗口未能启动，请返回游戏重新打开 Apple 登录");
        }, 8000);
    }

    public static Intent browserIntent(String caller, Intent intent) {
        if (LimbusAppleAuthPolicy.GAME.equals(caller) && intent != null && Intent.ACTION_VIEW.equals(intent.getAction()) &&
                intent.getData() != null && "/__/auth/handler".equals(intent.getData().getPath())) {
            int stage = (active() ? 1 : 0) | (intent.getSelector() == null ? 2 : 0) |
                    (LimbusAppleAuthPolicy.event(intent.getDataString()) != null ? 4 : 0);
            ContainerRuntimeEvent.APPLE_BROWSER_REQUEST.record(stage);
        }
        if (!LimbusAppleAuthPolicy.GAME.equals(caller) || !active() || intent == null ||
                !Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getSelector() != null ||
                LimbusAppleAuthPolicy.event(intent.getDataString()) == null) return null;
        // Carry only the existing activity handle to the non-exported host
        // window. It is never appended to the URL or handed to Firebase.
        Activity owner = pending.get();
        android.os.IBinder token = current(owner) ? mirror.android.app.Activity.mToken.get(owner) : null;
        if (token == null) return new Intent(LimbusApplePreparation.RETURN)
                .setClassName(VirtualCore.get().getHostPkg(), WINDOW);
        android.os.Bundle route = new android.os.Bundle();
        route.putBinder(LimbusAppleAuthPolicy.RETURN_OWNER, token);
        return new Intent(Intent.ACTION_VIEW, intent.getData()).putExtras(route)
                .setClassName(VirtualCore.get().getHostPkg(), WINDOW);
    }

    /** An unexported WebView window provides the expected event; no browser Bundle is forwarded. */
    public static Intent result(Intent incoming, String expectedEvent) {
        try {
            Uri uri = incoming.getData();
            if (!Intent.ACTION_VIEW.equals(incoming.getAction()) || uri == null ||
                    !"genericidp".equals(uri.getScheme()) || !"firebase.auth".equals(uri.getHost()) ||
                    !"/".equals(uri.getPath()) || uri.getPort() != -1 || uri.getUserInfo() != null ||
                    uri.getQuery() != null || uri.getFragment() != null || expectedEvent == null) return null;
            String event = incoming.getStringExtra("eventId");
            String error = incoming.getStringExtra("firebaseError");
            String link = incoming.getStringExtra("link");
            // Error callbacks from the official handler may omit eventId. The window is already
            // bound to the request, and only its trusted top-level handler can submit a callback.
            if (event != null && !expectedEvent.equals(event)) return null;
            Intent clean = new Intent(Intent.ACTION_VIEW, Uri.parse("genericidp://firebase.auth/"))
                    .setClassName(LimbusAppleAuthPolicy.GAME, LimbusAppleAuthPolicy.ACTIVITY)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if (error != null) {
                if (error.isEmpty() || error.length() > 8192 || link != null) return null;
                return clean.putExtra("firebaseError", error);
            }
            if (!expectedEvent.equals(event) || link == null || link.isEmpty() || link.length() > 65536) return null;
            return clean.putExtra("eventId", event).putExtra("link", link)
                    .putExtra("encryptionEnabled", incoming.getBooleanExtra("encryptionEnabled", true));
        } catch (RuntimeException ignored) { return null; }
    }
}
