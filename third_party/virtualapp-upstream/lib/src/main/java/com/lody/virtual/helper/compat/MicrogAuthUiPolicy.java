package com.lody.virtual.helper.compat;

/** Exact UI boundaries for the bundled microG, independent of device manufacturer. */
public final class MicrogAuthUiPolicy {
    public static final String GMS = "com.google.android.gms";
    public static final String GAME = "com.ProjectMoon.LimbusCompany";
    public static final String ASSISTED = "org.microg.gms.auth.signin.AssistedSignInActivity";
    public static final String AUTH = "org.microg.gms.auth.signin.AuthSignInActivity";
    public static final String LOGIN = "org.microg.gms.auth.login.LoginActivity";
    public static final String BRIDGED_LOGIN = "_VA_|_google_identity_bridge_";

    private MicrogAuthUiPolicy() { }

    /** One post-layout check even if the original view was ready. Absent or
     * network-blocked WebViews get at most two more checks. No URL reload. */
    public static boolean recheckLoginPage(int attempt,int flags) {
        return attempt >= 0 && attempt < 3 && (attempt==0 || (flags & 8)==0);
    }

    /** A rendered page may be awaiting input indefinitely. Never offer to
     * replay navigation once a form, a different page or history is present. */
    public static final class PageLoad {
        private int progress = -1;
        private long lastProgress;
        private boolean rendered;

        public boolean stalled(long now, int percent, int height, boolean history, boolean visible) {
            if (height>0 || history) rendered=true;
            if (rendered || percent<0 || percent>100 || height<0) return false;
            if (!visible || percent!=progress || now<lastProgress) {
                progress=visible ? percent : -1;
                lastProgress=now;
                return false;
            }
            return now-lastProgress>=12000L;
        }

        public boolean rendered() { return rendered; }
    }

    public static boolean isIdentityHandoff(String caller, String creator, String action, boolean hasRecipient, int requestCode) {
        return GAME.equals(caller) && GMS.equals(creator) && hasRecipient && requestCode >= 0 &&
                ("com.google.android.gms.auth.api.credentials.GOOGLE_SIGN_IN".equals(action)
                || "com.google.android.gms.auth.api.credentials.ASSISTED_SIGNIN".equals(action));
    }

    public static boolean isSystemPermissionRequest(String caller, String action) {
        return (GMS.equals(caller) || "com.android.vending".equals(caller))
                && LimbusActivityCompat.isRuntimePermissionRequestAction(action);
    }

    public static boolean isConsentTarget(String creator, String targetPackage, String activity) {
        return GMS.equals(creator) && GMS.equals(targetPackage)
                && ("org.microg.gms.auth.AskPermissionActivity".equals(activity)
                    || "org.microg.gms.auth.AskPackageOverrideActivity".equals(activity));
    }

    public static boolean canRelayConsent(String caller, boolean hasResultToken, int requestCode) {
        return GMS.equals(caller) && hasResultToken && requestCode >= 0;
    }

    public static int finishTaskMode(String pkg, String activity, boolean taskRoot, int requested) {
        // LoginActivity uses finishAndRemoveTask even when AccountManager launched it as a child.
        // Keep the parent sign-in/game task and its result receiver alive.
        return GMS.equals(pkg) && LOGIN.equals(activity) && !taskRoot && requested == 2 ? 0 : requested;
    }

    public static boolean useClientLocal(String currentPackage, String currentProcess,
            String targetPackage, String targetProcess, String activity) {
        return GMS.equals(currentPackage) && GMS.equals(targetPackage)
                && currentProcess != null && currentProcess.equals(targetProcess)
                && (ASSISTED.equals(activity) || AUTH.equals(activity) || LOGIN.equals(activity)
                    || "org.microg.gms.accountsettings.ui.MainActivity".equals(activity));
    }

    public static boolean isGameIdentityBridge(String creator, String targetPackage,
            String activity, String action, String clientPackage) {
        return GMS.equals(creator) && GMS.equals(targetPackage) && ASSISTED.equals(activity)
                && GAME.equals(clientPackage)
                && "com.google.android.gms.auth.api.credentials.ASSISTED_SIGNIN".equals(action);
    }
}
