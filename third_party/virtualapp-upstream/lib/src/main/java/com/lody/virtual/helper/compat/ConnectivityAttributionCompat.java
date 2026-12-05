package com.lody.virtual.helper.compat;

/** API-31-only attribution types must never be linked by an older network proxy. */
public final class ConnectivityAttributionCompat {
    private ConnectivityAttributionCompat() { }
    public static Object rewrite(int sdk, Object value, String guest, String host, int uid) {
        if (sdk < 31 || value == null || !"android.content.AttributionSource".equals(value.getClass().getName()))
            return value;
        return Api31.rewrite(value, guest, host, uid);
    }
    @android.annotation.TargetApi(31)
    private static final class Api31 {
        static Object rewrite(Object value, String guest, String host, int uid) {
            android.content.AttributionSource source = (android.content.AttributionSource) value;
            if (!guest.equals(source.getPackageName()) && source.getUid() == uid) return value;
            return new android.content.AttributionSource.Builder(uid).setPackageName(host).build();
        }
    }
}
