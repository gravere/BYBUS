package com.lody.virtual.client.automation;

import org.json.JSONObject;

/** Multi-resume can leave a visible, playable game without keyboard focus.
 * Never claim that it owns focus. The guest rechecks the actual View on DOWN. */
public final class LimbusPlayWindow {
    private LimbusPlayWindow() {}

    public static boolean multi(JSONObject frame) {
        if(frame==null || !Boolean.TRUE.equals(frame.opt("multiWindowReady")) ||
           !Boolean.FALSE.equals(frame.opt("privateDisplay")) || frame.optBoolean("displayTransition") ||
           frame.optBoolean("truncated") || !"observing".equals(frame.optString("status")))return false;
        long observed=frame.optLong("multiWindowAt"), captured=frame.optLong("capturedElapsed");
        return frame.optInt("pid")>0 && frame.optLong("generation")>0 && observed>0 && captured>0 &&
            captured-observed>=-1500L && captured-observed<=1500L &&
            frame.optLong("displayEpoch",-1)>=0 && frame.optLong("multiWindowEpoch",-2)==frame.optLong("displayEpoch");
    }
    public static boolean playable(JSONObject frame) {
        return frame!=null && (frame.optBoolean("focused") || frame.optBoolean("privateDisplay") || multi(frame));
    }
}
