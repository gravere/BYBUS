package com.lody.virtual.helper.compat;

import android.app.Activity;
import android.content.ClipData;
import com.lody.virtual.client.automation.LimbusAutomationActivity;
import java.lang.ref.WeakReference;
import android.content.ClipDescription;
import android.text.TextUtils;

import java.lang.reflect.Method;

/** Contracts of the clipboard proxy, not a catch-all for vendor Binder methods. */
public final class ClipboardMethodCompat {
    private ClipboardMethodCompat() { }

    private static final String GAME = "com.ProjectMoon.LimbusCompany";
    private static volatile WeakReference<Activity> player = new WeakReference<>(null);

    // This also runs with cruise disabled. Do not rely on the observer, which can
    // remain alive in the background, or treat an OAuth web window as the player.
    public static void resumed(Activity activity) {
        if (!GAME.equals(activity.getPackageName())) return;
        for (Class<?> type = activity.getClass(); type != null; type = type.getSuperclass()) {
            if (LimbusAutomationActivity.isPlayerClass(type.getName())) {
                player = new WeakReference<>(activity);
                return;
            }
        }
        player = new WeakReference<>(null);
    }

    public static void paused(Activity activity) {
        WeakReference<Activity> current = player;
        if (current.get() == activity) current.clear();
    }

    public static boolean gameWindowFocused() {
        Activity current = player.get();
        return current != null && !current.isFinishing() && !current.isDestroyed() && current.hasWindowFocus();
    }

    // AOSP has added userId, attributionTag and deviceId in successive releases.
    // Unknown vendor signatures remain private. Never guess which string is the
    // caller by searching the clipboard content or the attribution tag.
    public static boolean acceptsGameCopy(Method method, Object[] args, String guest, String host) {
        if (!GAME.equals(guest) || host == null || host.isEmpty() || args == null ||
                !"setPrimaryClip".equals(operation(method))) return false;
        Class<?>[] types = method.getParameterTypes();
        if (args.length != types.length || types.length < 2 || types.length > 6 ||
                types[1] != String.class || !(guest.equals(args[1]) || host.equals(args[1]))) return false;
        int start = types.length >= 4 ? 3 : 2;
        if (start == 3 && types[2] != String.class) return false;
        // API 37 appends a boolean after userId and deviceId. Match this
        // signature exactly and pass the flag through without changing it.
        if (types.length == 6 && types[5] != boolean.class) return false;
        for (int i = start; i < Math.min(types.length, 5); i++) if (types[i] != int.class) return false;
        return true;
    }

    public static Object[] gameCopy(Method method, Object[] args, String guest, String host) {
        if (!acceptsGameCopy(method, args, guest, host) || !(args[0] instanceof ClipData)) return null;
        ClipData clip = (ClipData) args[0];
        if (clip.getItemCount() != 1 || clip.getDescription() == null ||
                !clip.getDescription().hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) return null;
        ClipData.Item item = clip.getItemAt(0);
        if (item.getUri() != null || item.getIntent() != null || item.getHtmlText() != null ||
                TextUtils.isEmpty(item.getText()) || item.getText().length() > 65536) return null;
        Object[] out = args.clone();
        // Strip spans, links, extras and labels supplied by the guest. Preserve
        // the sensitive flag so Android can suppress clipboard previews.
        ClipData plain = ClipData.newPlainText("BYBUS", item.getText().toString());
        if (android.os.Build.VERSION.SDK_INT >= 24 && clip.getDescription().getExtras() != null &&
                clip.getDescription().getExtras().getBoolean(ClipDescription.EXTRA_IS_SENSITIVE)) {
            android.os.PersistableBundle flags = new android.os.PersistableBundle();
            flags.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            plain.getDescription().setExtras(flags);
        }
        out[0] = plain;
        out[1] = host;
        return out;
    }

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
