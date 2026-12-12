package com.lody.virtual.client.stub;

/** A user may recreate the browser once, only before any authorization page
 * or response has been received. Never retain an address or a session token. */
final class LimbusAppleFirstLoad {
    private final long started;
    private boolean blocked;
    private boolean failed;

    LimbusAppleFirstLoad(long now, boolean restored) {
        started=now;
        blocked=restored;
    }
    synchronized void block() { blocked=true; }
    synchronized void failedBeforeConnection() { failed=true; }
    synchronized boolean available(long now) {
        return failed && !blocked && now>=started && now-started<=90000L;
    }
    synchronized boolean consume(long now) {
        if (!available(now)) return false;
        blocked=true;
        return true;
    }
}
