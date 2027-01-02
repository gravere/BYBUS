package com.lody.virtual.client.automation;

/** Pace real touch events by Unity frames, not Android's handler clock alone. */
public final class LimbusGestureFrames {
    public static final int WAIT = 0, MOVE = 1, UP = 2, CANCEL = 3;
    public static final int TIMEOUT_MS = 1600;
    // Only the live E.G.O cutscene can extend a press. Portrait / card holds
    // and the deadline for starting any input keep their existing limits.
    public static final int ANIMATION_LIMIT_MS = 15000;
    private long animationLeaseAt;
    public int nextAnimation(long now,long currentFrame,int expected,int live) {
        if(finished||dragging||holdMillis<=0||expected==0||live!=expected||
                now<at||frame<0||currentFrame<frame||now-at>=TIMEOUT_MS) {
            finished=true;
            return CANCEL;
        }
        if(currentFrame>frame){frame=currentFrame;at=now;}
        if(now-started<ANIMATION_LIMIT_MS)return WAIT;
        finished=true;
        return UP;
    }
    // Refresh only a bounded frame observation, never the task / foreground lease.
    public boolean renewAnimation(long now) {
        if(finished||now-Math.max(started,animationLeaseAt)<1000||now-at>=500)return false;
        animationLeaseAt=now;
        return true;
    }
    public static boolean receiptExpired(long created,long expires,long now,boolean dragging,String purpose) {
        if(!dragging&&"battle_ego_speed".equals(purpose))
            return now>Math.min(expires,created+START_WINDOW_MS)+ANIMATION_LIMIT_MS+RECEIPT_GRACE_MS;
        return receiptExpired(created,expires,now,dragging);
    }
    // At the background CPU cap Unity produces just five frames per second.
    // A drag needs a pressed frame, actual motion and a release. Keep taps short.
    public static final int DRAG_TIMEOUT_MS = 3000;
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

    // The portrait is shared by tap-to-guard and hold-to-open-E.G.O.
    // A throttled renderer can take hundreds of ms to deliver two frames.
    public static boolean guardTap(String purpose, String role, int holdMillis, double dx, double dy) {
        return holdMillis == 0 && dx == 0 && dy == 0 && "battle_defense_portrait".equals(role)
                && ("battle_defense".equals(purpose) || "battle_smart".equals(purpose));
    }

    /** The request deadline admits DOWN; a started gesture has its own bounded clock. */
    public static boolean canBegin(long created, long expires, long now) {
        return now >= created && expires >= created && expires - created <= START_WINDOW_MS && now <= expires;
    }

    public static boolean receiptExpired(long created, long expires, long now) {
        return receiptExpired(created, expires, now, false);
    }

    public static boolean receiptExpired(long created, long expires, long now, boolean dragging) {
        return now > Math.min(expires, created + START_WINDOW_MS)
                + (dragging ? DRAG_TIMEOUT_MS : TIMEOUT_MS) + RECEIPT_GRACE_MS;
    }

    private long firstGamePress=-1;
    public int next(long now, long currentFrame) {
        return next(now,currentFrame,false);
    }
    public int next(long now, long currentFrame, boolean backgroundHold) {
        if (finished || now < at || now - started >= (dragging ? DRAG_TIMEOUT_MS : TIMEOUT_MS) || frame < 0 || currentFrame < frame) {
            finished = true;
            return CANCEL;
        }
        // A private display can run at 5 fps. Android accepting DOWN does not
        // mean Unity started its long-press timer. Budget one real frame of
        // dispatch latency, still bounded by the original input watchdog.
        if(backgroundHold&&holdMillis>0&&!dragging) {
            if(firstGamePress<0&&currentFrame>frame)firstGamePress=now;
            if(firstGamePress<0||now-firstGamePress<holdMillis)return WAIT;
        }
        // The first callback can belong to the frame already in flight at DOWN.
        // Two distinct game frames ensure a pressed frame precedes MOVE / UP.
        if (now - at < (dragging ? 28 : Math.max(45,holdMillis)) || currentFrame - frame < (step == 0 ? 2 : 1)) return WAIT;
        frame = currentFrame;
        at = now;
        if (dragging) {
            // Coalesce intermediate points on a slow renderer. Never jump from
            // DOWN to UP, invent frames, or release a scroll with residual speed.
            int progress = (int)((now - started) / 80);
            if (step == 0) step = 1;
            else if (settleScroll && step >= 8) step = Math.min(12, step + (progress >= 12 ? 2 : 1));
            else step = Math.min(settleScroll ? 8 : 12, Math.min(step + 3, Math.max(step + 1, progress)));
            if (step < 12) return MOVE;
        }
        finished = true;
        return UP;
    }

    // Deck sorting needs a stationary long press before the first MOVE.
    // A regular scroll must never enter this path. Sample actual rendered frames.
    public int nextFormationOrder(long now,long currentFrame) {
        if(finished || !dragging || holdMillis!=0 || frame<0 || currentFrame<frame ||
           now<at || now-started>=DRAG_TIMEOUT_MS) {
            finished=true;
            return CANCEL;
        }
        if(firstGamePress<0 && currentFrame>frame)firstGamePress=now;
        if(firstGamePress<0 || now-firstGamePress<1050 || currentFrame==frame || now-at<36)return WAIT;
        frame=currentFrame;
        at=now;
        if(++step<12)return MOVE;
        finished=true;
        return UP;
    }

    // A battle link is not an inertial scroll. Let the game receive DOWN,
    // leave the source, enter the target and hold its centre for a frame.
    private float slotX,slotY;
    public float slotX(){return slotX;}
    public float slotY(){return slotY;}
    public int followSlot(long now,long currentFrame,long point,int width,int height) {
        return nextSlotLink(now,currentFrame,true,point,width,height);
    }

    public int nextSlotLink(long now,long currentFrame) {
        return nextSlotLink(now,currentFrame,false,0,0,0);
    }
    private int nextSlotLink(long now,long currentFrame,boolean follow,long point,int width,int height) {
        // A moving, valid pair can span more than a tap window under a 5 FPS
        // cap. Still abort on a stalled clock or an invalid/rebound endpoint.
        if(finished||!dragging||settleScroll||frame<0||currentFrame<frame||now<at||
                now-at>=TIMEOUT_MS||now-started>=DRAG_TIMEOUT_MS) {
            finished=true;
            return CANCEL;
        }
        if(currentFrame-frame<(step==0?2:1))return WAIT;
        frame=currentFrame;
        at=now;
        if(follow) {
            float x=(point>>>32)/256f, y=(point&0xffffffffL)/256f;
            if(point<=0 || !(x>0 && y>0 && x<width && y<height)) {
                finished=true;
                return CANCEL;
            }
            // Require a full game frame inside the same moving target before UP.
            boolean drift=step==12 && (Math.abs(x-slotX)>width*.003f || Math.abs(y-slotY)>height*.003f);
            slotX=x;
            slotY=y;
            if(drift)return MOVE;
        }
        if(step==12){finished=true;return UP;}
        step=step==0?2:step==2?7:12;
        return MOVE;
    }

    public float fraction() {
        if(!settleScroll)return step/12f;
        // Ease out, then keep the endpoint through several rendered frames before
        // releasing. A fling would move the next target after its geometry was read.
        float t=Math.min(1f,step/8f);
        return 1f-(1f-t)*(1f-t)*(1f-t);
    }
}
