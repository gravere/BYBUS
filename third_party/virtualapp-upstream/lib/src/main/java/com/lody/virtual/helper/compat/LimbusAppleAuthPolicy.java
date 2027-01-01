package com.lody.virtual.helper.compat;

import java.net.URI;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Map;

/** URL validation only. The original game's Firebase SDK owns identity and result verification. */
public final class LimbusAppleAuthPolicy {
    public static final String GAME = "com.ProjectMoon.LimbusCompany";
    public static final String ACTIVITY = "com.google.firebase.auth.internal.GenericIdpActivity";
    private LimbusAppleAuthPolicy() {}
    // Private VAM route, never a browser-supplied action or URL.
    public static final String RETURN_OWNER = "bybus.firebase.apple.liveOwner";

    public static boolean boundReturn(String targetPackage, String targetClass, String action,
                                      String uri, boolean sameToken, boolean live, boolean top) {
        return sameToken && live && top && GAME.equals(targetPackage) && ACTIVITY.equals(targetClass)
                && "android.intent.action.VIEW".equals(action) && "genericidp://firebase.auth/".equals(uri);
    }

    public static boolean preparing(String pkg, String activity, String action, String provider) {
        return GAME.equals(pkg) && ACTIVITY.equals(activity) && "apple.com".equals(provider) &&
                ("com.google.firebase.auth.internal.NONGMSCORE_SIGN_IN".equals(action)
                || "com.google.firebase.auth.internal.NONGMSCORE_LINK".equals(action)
                || "com.google.firebase.auth.internal.NONGMSCORE_REAUTHENTICATE".equals(action));
    }

    // A short loss of focus (permission prompt, notification shade, multi-window)
    // cannot expire a request, and must not disable the next deadline check.
    static long visibleWait(long previous, long interval, boolean focused) {
        return previous + (focused ? Math.min(1500L, Math.max(0L, interval)) : 0L);
    }

    static boolean stillWaiting(long visible, boolean active, boolean returning, boolean focused) {
        return active && !returning && focused && visible >= 75000L;
    }

    // GenericIdpActivity is singleTask. Keep its token across a configuration
    // change, but never dispatch a second request to an owner which has finished.
    static boolean retireOwner(boolean sameOwner, boolean finishing, boolean recreating) {
        return sameOwner && finishing && !recreating;
    }

    public static String event(String url) {
        try {
            if (url == null || url.length() > 32768) return null;
            URI uri = new URI(url);
            if (!secure(uri) || !firebaseHost(uri.getHost()) || !"/__/auth/handler".equals(uri.getRawPath())) return null;
            Map<String, String> args = new HashMap<>();
            for (String part : uri.getRawQuery().split("&")) {
                String[] pair = part.split("=", 2);
                String key = URLDecoder.decode(pair[0], "UTF-8");
                String value = pair.length == 2 ? URLDecoder.decode(pair[1], "UTF-8") : "";
                if (args.put(key, value) != null) return null;
            }
            String event = args.get("eventId");
            if (!GAME.equals(args.get("apn")) || !"apple.com".equals(args.get("providerId")) ||
                    !"signInWithRedirect".equals(args.get("authType")) || event == null ||
                    !event.matches("[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}")) return null;
            if (empty(args.get("sessionId")) || empty(args.get("apiKey")) || empty(args.get("publicKey")) ||
                    !String.valueOf(args.get("sha1Cert")).matches("[a-fA-F0-9]{40}")) return null;
            return event;
        } catch (Exception ignored) { return null; }
    }

    public static boolean navigation(String url, String initialHost) {
        try {
            URI uri = new URI(url);
            String host = uri.getHost();
            return secure(uri) && host != null && (host.equals(initialHost) ||
                    host.equals("appleid.apple.com") || host.equals("account.apple.com") ||
                    host.equals("idmsa.apple.com"));
        } catch (Exception ignored) { return false; }
    }

    private static boolean firebaseHost(String host) {
        return host != null && host.matches("[a-z0-9-]+\\.(firebaseapp\\.com|web\\.app)");
    }
    private static boolean secure(URI uri) {
        return "https".equals(uri.getScheme()) && uri.getRawUserInfo() == null &&
                (uri.getPort() == -1 || uri.getPort() == 443);
    }
    private static boolean empty(String value) { return value == null || value.isEmpty(); }
}
