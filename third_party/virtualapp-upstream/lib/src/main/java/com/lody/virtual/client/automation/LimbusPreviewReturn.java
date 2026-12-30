package com.lody.virtual.client.automation;

/** Main-looper, single-use permission for the just-retired portrait viewer.
 * Carries no Activity, Surface, account data or input permission. */
public final class LimbusPreviewReturn {
    private long ticket, retiredAt;

    public void clear() { ticket = retiredAt = 0; }

    public boolean offer(long id, long now, boolean portrait, boolean delivered, boolean parked) {
        clear();
        if (id <= 0 || now < 0 || !portrait || !delivered || parked) return false;
        ticket = id;
        retiredAt = now;
        return true;
    }

    public boolean take(long id, long now) {
        if (id <= 0 || id != ticket) return false;
        boolean timely = now >= retiredAt && now - retiredAt <= 3000;
        clear();
        return timely;
    }
}
