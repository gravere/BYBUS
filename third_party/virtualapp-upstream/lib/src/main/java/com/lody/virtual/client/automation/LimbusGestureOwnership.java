package com.lody.virtual.client.automation;

/** Main-thread arbitration for touch streams that share Unity's touchscreen. */
public final class LimbusGestureOwnership {
    private volatile boolean manualActive;
    private Runnable automaticCancellation;
    private long lastManualDown = -1;

    public boolean manualActive() { return manualActive; }
    public boolean canBeginAutomatic(long requestedAt) {
        return !manualActive && automaticCancellation == null && requestedAt > lastManualDown;
    }

    public void beginAutomatic(Runnable cancellation) { automaticCancellation = cancellation; }

    public void endAutomatic(Runnable cancellation) {
        if (automaticCancellation == cancellation) automaticCancellation = null;
    }

    /** Called before the physical DOWN enters Unity; never cancel it afterward. */
    public void beginManual(long now) {
        manualActive = true;
        lastManualDown = now;
        Runnable cancellation = automaticCancellation;
        automaticCancellation = null;
        if (cancellation != null) cancellation.run();
    }

    public void endManual() { manualActive = false; }
}
