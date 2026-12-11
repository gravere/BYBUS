package com.lody.virtual.client.automation;

/** Durable host task phases that authorize a running guest cruise. */
public final class LimbusCruiseLifecycle {
    private LimbusCruiseLifecycle() {}
    public static boolean active(String phase) {
        return "waiting".equals(phase)||"running".equals(phase)||"recovering".equals(phase);
    }
}
