package com.lody.virtual.helper.compat;

/** Pure identity/scope rules; deliberately independent of manufacturer and SDK integers. */
public final class ProviderRoutePolicy {
    private ProviderRoutePolicy() { }

    public static boolean supportedCaller(String pkg) {
        return "com.ProjectMoon.LimbusCompany".equals(pkg)
                || MicrogBillingIdentityPolicy.isGoogleComponent(pkg);
    }

    /** Context labels can be aliases; application metadata confirms the actual owner. */
    public static boolean ownsGameDerivedContext(String label, String appPackage, boolean explicitPackageRequest) {
        return LimbusStoragePaths.GAME.equals(!explicitPackageRequest && appPackage == null ? label : appPackage);
    }

    /** A caller asking for a different package must not acquire the game storage route. */
    public static boolean isExplicitGameContextRequest(String requestedPackage) {
        return LimbusStoragePaths.GAME.equals(requestedPackage);
    }

    /** Return a same-physical-user authority; leave explicit cross-user access to Android. */
    public static String localAuthority(String raw, int physicalUser) {
        if (raw == null || raw.isEmpty() || physicalUser < 0) return null;
        int separator = raw.indexOf('@');
        String authority = raw;
        if (separator >= 0) {
            String user = raw.substring(0, separator);
            if (user.isEmpty() || user.length() > 9) return null;
            for (int i = 0; i < user.length(); i++) if (user.charAt(i) < '0' || user.charAt(i) > '9') return null;
            if (Integer.parseInt(user) != physicalUser) return null;
            authority = raw.substring(separator + 1);
        }
        if (authority.isEmpty() || authority.indexOf('@') >= 0 || authority.indexOf('/') >= 0
                || authority.indexOf(':') >= 0 || authority.indexOf(';') >= 0
                || "com.android.externalstorage.documents".equals(authority)) return null;
        for (int i = 0; i < authority.length(); i++) if (Character.isWhitespace(authority.charAt(i))) return null;
        return authority;
    }
}
