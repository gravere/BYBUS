package com.lody.virtual.client.automation;

/** Durable host task phases that authorize a running guest cruise. */
public final class LimbusCruiseLifecycle {
    private LimbusCruiseLifecycle() {}
    public static boolean active(String phase) {
        return "waiting".equals(phase)||"running".equals(phase)||"recovering".equals(phase);
    }
    public static boolean canRepair(boolean armed,boolean stopped,boolean focused,boolean switching,
                                    int attempts,long now,long deadline) {
        return armed && stopped && !focused && !switching && attempts>=0 && attempts<2 && now>=deadline;
    }
    public static boolean foregroundAudio(boolean hasFocus, boolean guestWindow, boolean privateDisplay, boolean resumed) {
        return resumed && hasFocus && !guestWindow && !privateDisplay;
    }
}
