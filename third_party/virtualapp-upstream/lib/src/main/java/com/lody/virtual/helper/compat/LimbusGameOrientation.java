package com.lody.virtual.helper.compat;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import com.lody.virtual.client.core.VirtualCore;
import com.lody.virtual.helper.utils.VLog;

/** Only the game surface opts in. Login, billing and host activities keep their own orientation. */
public final class LimbusGameOrientation {
    private LimbusGameOrientation() { }

    public static int select(String packageName, String className, int original, int preference) {
        if (!"com.ProjectMoon.LimbusCompany".equals(packageName)
                || !"com.unity3d.player.UnityPlayerActivity".equals(className)) return original;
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
        return info != null && "com.ProjectMoon.LimbusCompany".equals(info.packageName)
                && "com.unity3d.player.UnityPlayerActivity".equals(info.name);
    }
}
