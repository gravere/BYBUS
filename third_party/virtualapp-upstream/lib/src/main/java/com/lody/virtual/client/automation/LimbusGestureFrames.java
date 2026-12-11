package com.lody.virtual.client.automation;

/** Pace real touch events by Unity frames, not Android's handler clock alone. */
public final class LimbusGestureFrames {
    public static final int WAIT = 0, MOVE = 1, UP = 2, CANCEL = 3;
    public static final int TIMEOUT_MS = 1600;
    public static final int START_WINDOW_MS = 2500;
    public static final int RECEIPT_GRACE_MS = 1000;
    private final long started;
    private final boolean dragging;
    private final int holdMillis;
    private final boolean settleScroll;
    private long at, frame;
    private int step;
    private boolean finished;

    public LimbusGestureFrames(long now, long frame, boolean dragging) {
        this(now,frame,dragging,0);
    }
    public LimbusGestureFrames(long now, long frame, boolean dragging,int holdMillis) {
        this(now,frame,dragging,holdMillis,false);
    }
    public LimbusGestureFrames(long now, long frame, boolean dragging,int holdMillis,boolean settleScroll) {
        if(holdMillis<0||holdMillis>1100||dragging&&holdMillis!=0)throw new IllegalArgumentException("Invalid hold");
        if(settleScroll&&!dragging)throw new IllegalArgumentException("Scroll requires drag");
        this.started = this.at = now;
        this.frame = frame;
        this.dragging = dragging;
        this.holdMillis=holdMillis;
        this.settleScroll=settleScroll;
    }

    /** The request deadline admits DOWN; a started gesture has its own bounded clock. */
    public static boolean canBegin(long created, long expires, long now) {
        return now >= created && expires >= created && expires - created <= START_WINDOW_MS && now <= expires;
    }

    public static boolean receiptExpired(long created, long expires, long now) {
        return now > Math.min(expires, created + START_WINDOW_MS) + TIMEOUT_MS + RECEIPT_GRACE_MS;
    }

    public int next(long now, long currentFrame) {
        if (finished || now < at || now - started >= TIMEOUT_MS || frame < 0 || currentFrame < frame) {
            finished = true;
            return CANCEL;
        }
        // The first callback can belong to the frame already in flight at DOWN.
        // Two distinct game frames ensure a pressed frame precedes MOVE / UP.
        if (now - at < (dragging ? 28 : Math.max(45,holdMillis)) || currentFrame - frame < (step == 0 ? 2 : 1)) return WAIT;
        frame = currentFrame;
        at = now;
        if (dragging && ++step < 12) return MOVE;
        finished = true;
        return UP;
    }

    public float fraction() {
        if(!settleScroll)return step/12f;
        // Ease out, then keep the endpoint through several rendered frames before
        // releasing. A fling would move the next target after its geometry was read.
        float t=Math.min(1f,step/8f);
        return 1f-(1f-t)*(1f-t)*(1f-t);
    }
}
