package com.lody.virtual.helper.compat;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;

import java.lang.reflect.Method;
import java.util.ArrayList;

public class StorageManagerCompat {

    private StorageManagerCompat() {
    }

    /** Android 8-12 resolves the operation package before reaching our mount proxy.
     * Keep this framework-owned lookup separate from the guest's package queries. */
    public static boolean isFrameworkStorageUidQuery(int sdk, String guest, String target,
            String host, int requestedUser, int realUser, StackTraceElement[] stack) {
        if (sdk < 26 || sdk > 32 || !"com.ProjectMoon.LimbusCompany".equals(guest)
                || host == null || !host.equals(target) || requestedUser != realUser || stack == null) return false;
        for (int i = 0; i < Math.min(stack.length, 24); i++) {
            StackTraceElement frame = stack[i];
            if (frame != null && "android.os.storage.StorageManager".equals(frame.getClassName())
                    && "getVolumeList".equals(frame.getMethodName())) return true;
        }
        return false;
    }

    /**
     * Resolve the identity expected by IStorageManager#getVolumeList.
     *
     * Android 12 and older expose the first Binder argument as a UID. Android 13 changed the
     * same transaction to accept a userId. Passing the host UID to the newer interface makes the
     * system interpret (for example) 10624 as a cross-user request and reject ordinary apps with
     * INTERACT_ACROSS_USERS.
     */
    public static int getVolumeListCallerIdentity(int sdkInt, int realUid, int realUserId) {
        return sdkInt >= Build.VERSION_CODES.TIRAMISU ? realUserId : realUid;
    }

    /** A framework lookup that already resolved the host operation package needs no
     * virtual package search. Preserve the full request including the storage flags. */
    public static boolean isResolvedHostVolumeRequest(int sdk, String guest, String host,
            int realUid, Object[] args) {
        return sdk >= 26 && sdk <= 32 && LimbusStoragePaths.GAME.equals(guest)
                && host != null && !host.isEmpty() && realUid > 0
                && args != null && args.length == 3 && Integer.valueOf(realUid).equals(args[0])
                && host.equals(args[1]) && args[2] instanceof Integer;
    }

    public static String volumeOutcome(Object result) {
        if (result == null || !result.getClass().isArray()) return "invalid";
        return java.lang.reflect.Array.getLength(result) > 0 ? "available" : "empty";
    }

    public static String[] getAllPoints(Context context) {
        StorageManager manager = (StorageManager)
                context.getSystemService(Activity.STORAGE_SERVICE);
        String[] points = null;
        try {
            Method method = manager.getClass().getMethod("getVolumePaths");
            points = (String[]) method.invoke(manager);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return points;
    }

    public static boolean isMounted(Context context, String point) {
        if (point == null)
            return false;
        StorageManager manager = (StorageManager)
                context.getSystemService(Activity.STORAGE_SERVICE);
        try {
            Method method = manager.getClass().getMethod("getVolumeState", String.class);
            String state = (String) method.invoke(manager, point);
            return Environment.MEDIA_MOUNTED.equals(state);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return false;
    }

    public static ArrayList<String> getMountedPoints(Context context) {
        StorageManager manager = (StorageManager)
                context.getSystemService(Activity.STORAGE_SERVICE);
        ArrayList<String> mountedPoints = new ArrayList<String>();
        try {
            Method getVolumePaths = manager.getClass().getMethod("getVolumePaths");
            String[] points = (String[]) getVolumePaths.invoke(manager);
            if (points != null && points.length > 0) {
                Method getVolumeState = manager.getClass().getMethod("getVolumeState", String.class);
                for (String point : points) {
                    String state = (String) getVolumeState.invoke(manager, point);
                    if (Environment.MEDIA_MOUNTED.equals(state))
                        mountedPoints.add(point);
                }
                return mountedPoints;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }
}
