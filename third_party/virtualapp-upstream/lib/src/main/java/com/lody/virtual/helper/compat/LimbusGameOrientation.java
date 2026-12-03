package com.lody.virtual.helper.compat;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.os.IBinder;
import com.lody.virtual.client.core.VirtualCore;
import com.lody.virtual.helper.utils.VLog;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Only the game surface opts in. Login, billing and host activities keep their own orientation. */
public final class LimbusGameOrientation {
    private static final Map<IBinder, Integer> REQUESTS = Collections.synchronizedMap(new WeakHashMap<>());
    private LimbusGameOrientation() { }

    public static int select(String packageName, String className, int original, int preference) {
        if (!isGameSurface(packageName, className)) return original;
        return preference == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                || preference == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                || preference == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE ? preference : original;
    }

    public static int resolve(ActivityInfo info) {
        if (info == null) return ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
        if (!isGameSurface(info)) return info.screenOrientation;
        try {
            return select(info.packageName, info.name, info.screenOrientation,
                    VirtualCore.getConfig().getLimbusGameOrientation());
        } catch (RuntimeException e) {
            return info.screenOrientation;
        }
    }

    /** Register before Unity.onCreate: Unity also requests orientation later from its render thread. */
    public static boolean prepare(Activity activity) {
        try {
            ActivityInfo info = mirror.android.app.Activity.mActivityInfo.get(activity);
            if (!isGameSurface(info)) return false;
            IBinder token = mirror.android.app.Activity.mToken.get(activity);
            int preference = VirtualCore.getConfig().getLimbusGameOrientation();
            remember(token, info.packageName, info.name, preference);
            VLog.i("GameOrientation", "Game surface preference=%d original=%d", preference, info.screenOrientation);
            return token != null && REQUESTS.containsKey(token);
        } catch (RuntimeException e) {
            VLog.w("GameOrientation", "Unable to prepare game orientation: %s", e.getClass().getSimpleName());
            return false;
        }
    }

    public static void remember(IBinder token, String packageName, String className, int preference) {
        if (token == null) return;
        int requested = select(packageName, className, ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, preference);
        if (requested == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) REQUESTS.remove(token);
        else REQUESTS.put(token, requested);
    }

    public static void forget(IBinder token) {
        if (token != null) REQUESTS.remove(token);
    }

    /** AM (8-9), ATM (10-11) and ActivityClient (12+) share this exact token-scoped request. */
    public static void rewriteRequest(String methodName, Object[] args) {
        if (!"setRequestedOrientation".equals(methodName) || args == null || args.length != 2
                || !(args[0] instanceof IBinder) || !(args[1] instanceof Integer)) return;
        Integer requested = REQUESTS.get((IBinder) args[0]);
        if (requested != null) args[1] = requested;
    }

    public static boolean apply(Activity activity) {
        try {
            ActivityInfo info = mirror.android.app.Activity.mActivityInfo.get(activity);
            if (!isGameSurface(info)) return false;
            int requested = select(info.packageName, info.name, ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
                    VirtualCore.getConfig().getLimbusGameOrientation());
            if (requested == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) return false;
            if (activity.getRequestedOrientation() != requested) activity.setRequestedOrientation(requested);
            return true;
        } catch (RuntimeException e) {
            VLog.w("GameOrientation", "Unable to apply game orientation: %s", e.getClass().getSimpleName());
            return false;
        }
    }

    private static boolean isGameSurface(ActivityInfo info) {
        return info != null && isGameSurface(info.packageName, info.name);
    }

    private static boolean isGameSurface(String packageName, String className) {
        return "com.ProjectMoon.LimbusCompany".equals(packageName)
                && ("com.ProjectMoon.LimbusCompany.LimbusCompanyActivity".equals(className)
                || "com.unity3d.player.UnityPlayerActivity".equals(className));
    }
}
