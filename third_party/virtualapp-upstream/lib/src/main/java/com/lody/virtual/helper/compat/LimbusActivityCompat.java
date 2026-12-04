package com.lody.virtual.helper.compat;

import android.content.Intent;

/** Narrow exceptions needed for system-owned activities started by Limbus. */
public final class LimbusActivityCompat {
    private static final String ACTION_REQUEST_PERMISSIONS =
            "android.content.pm.action.REQUEST_PERMISSIONS";
    private static final String ACTION_GOOGLE_SIGN_IN =
            "com.google.android.gms.auth.api.credentials.GOOGLE_SIGN_IN";
    private static final String ACTION_ASSISTED_SIGN_IN =
            "com.google.android.gms.auth.api.credentials.ASSISTED_SIGNIN";
    private static final String EXTRA_GOOGLE_CLIENT_PACKAGE = "client_package_name";

    private LimbusActivityCompat() {
    }

    public static boolean isRuntimePermissionRequest(Intent intent) {
        return intent != null && isRuntimePermissionRequestAction(intent.getAction());
    }

    public static boolean isRuntimePermissionRequestAction(String action) {
        return ACTION_REQUEST_PERMISSIONS.equals(action);
    }

    public static boolean isTextShareChooser(String caller, String action, String targetPackage,
            String componentPackage, String nestedAction, String mimeType, boolean hasUri) {
        return "com.ProjectMoon.LimbusCompany".equals(caller)
                && ("android.intent.action.CHOOSER".equals(action)
                    || "com.huawei.intent.action.hwCHOOSER".equals(action))
                && (targetPackage == null || "com.huawei.android.internal.app".equals(targetPackage))
                && componentPackage == null && "android.intent.action.SEND".equals(nestedAction)
                && "text/plain".equals(mimeType) && !hasUri;
    }

    /** Copy only user-selected plain text, never guest grants, URIs or arbitrary extras. */
    public static String selectedShareText(String caller, Intent intent) {
        try {
            Intent target = intent == null ? null : intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (target == null || intent.getSelector() != null || target.getSelector() != null
                    || target.getComponent() != null || target.getPackage() != null
                    || !isTextShareChooser(caller, intent.getAction(), intent.getPackage(),
                        intent.getComponent() == null ? null : intent.getComponent().getPackageName(),
                        target.getAction(), target.getType(), target.getData() != null
                            || hasShareAttachment(target) || target.hasExtra(Intent.EXTRA_STREAM))) return null;
            CharSequence text = target.getCharSequenceExtra(Intent.EXTRA_TEXT);
            return text != null && text.length() > 0 && text.length() <= 65536 ? text.toString() : null;
        } catch (RuntimeException ignored) { return null; }
    }

    private static boolean hasShareAttachment(Intent target) {
        android.content.ClipData clip=target.getClipData();
        if(clip==null)return false;
        if(clip.getItemCount()>16)return true;
        for(int i=0;i<clip.getItemCount();i++)
            if(clip.getItemAt(i).getUri()!=null || clip.getItemAt(i).getIntent()!=null)return true;
        return false;
    }

    /**
     * Restore the OAuth client identity after the GMS broker request has crossed the host Binder
     * boundary on the legacy system-service route. Bundled microG identity and authorization
     * services retain the game package end to end, including account selection and sign-out.
     * A real system service still requires the physical host caller; its OAuth UI restores
     * the game identity here without changing account or credential data.
     */
    public static boolean restoreGoogleOAuthClientPackage(
            Intent intent,
            String hostPackage,
            String virtualPackage
    ) {
        if (intent == null || hostPackage == null || virtualPackage == null) {
            return false;
        }
        if (!shouldRestoreGoogleOAuthClientPackage(
                intent.getAction(),
                intent.getStringExtra(EXTRA_GOOGLE_CLIENT_PACKAGE),
                hostPackage)) {
            return false;
        }
        intent.putExtra(EXTRA_GOOGLE_CLIENT_PACKAGE, virtualPackage);
        return true;
    }

    public static boolean shouldRestoreGoogleOAuthClientPackage(
            String action,
            String currentPackage,
            String hostPackage
    ) {
        return hostPackage != null
                && hostPackage.equals(currentPackage)
                && (ACTION_GOOGLE_SIGN_IN.equals(action) || ACTION_ASSISTED_SIGN_IN.equals(action));
    }
}
