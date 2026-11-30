package com.lody.virtual.helper.compat;

import android.content.ClipData;
import android.content.ClipDescription;
import android.text.TextUtils;

import java.lang.reflect.Method;

/** Contracts of the clipboard proxy, not a catch-all for vendor Binder methods. */
public final class ClipboardMethodCompat {
    private ClipboardMethodCompat() { }

    public static String operation(Method method) {
        String name = method.getName();
        Class<?> result = method.getReturnType();
        switch (name) {
            // MagicOS TextView.canPaste reaches this alias even without a paste gesture.
            // Use the same container clipboard as hasPrimaryClip, never the system clipboard.
            case "hasHnPrimaryClip":
                return result == boolean.class ? "hasPrimaryClip" : null;
            case "hasPrimaryClip":
            case "hasClipboardText":
                return result == boolean.class ? name : null;
            case "getPrimaryClip":
                return result == ClipData.class ? name : null;
            case "getPrimaryClipDescription":
                return result == ClipDescription.class ? name : null;
            case "setPrimaryClip":
                Class<?>[] types = method.getParameterTypes();
                return result == void.class && types.length > 0 && types[0] == ClipData.class
                        ? name : null;
            case "clearPrimaryClip":
            case "addPrimaryClipChangedListener":
            case "removePrimaryClipChangedListener":
                return result == void.class ? name : null;
            default:
                return null;
        }
    }

    public static boolean hasText(ClipData clip) {
        // Match ClipboardService.hasClipboardText: only the primary item is considered.
        return clip != null && clip.getItemCount() > 0
                && !TextUtils.isEmpty(clip.getItemAt(0).getText());
    }

    /** Listener registrations still reach Android. Rewrite only its actual caller slot. */
    public static boolean rewriteListenerCaller(Method method, Object[] args,
                                                String guestPackage, String hostPackage) {
        String name = method.getName();
        if ((!"addPrimaryClipChangedListener".equals(name)
                && !"removePrimaryClipChangedListener".equals(name))
                || method.getReturnType() != void.class || args == null
                || guestPackage == null || guestPackage.isEmpty()
                || hostPackage == null || hostPackage.isEmpty()) return false;
        Class<?>[] types = method.getParameterTypes();
        if (args.length != types.length || types.length < 2 || types.length > 5
                || !"android.content.IOnPrimaryClipChangedListener".equals(types[0].getName())
                || types[1] != String.class || !guestPackage.equals(args[1])) return false;
        // Android 8: listener/package; 9+: userId; 12+: attributionTag; 14+: deviceId.
        int firstInt = types.length >= 4 ? 3 : 2;
        if (firstInt == 3 && types[2] != String.class) return false;
        for (int i = firstInt; i < types.length; i++) if (types[i] != int.class) return false;
        args[1] = hostPackage;
        return true;
    }
}
