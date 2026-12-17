package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** One observation contract for both the guest snapshot and the host planner. */
public final class LimbusHelmCapture {
    private LimbusHelmCapture() {}
    private static final int HAND = 4, GIFT = 8, FLOOR = 16, LINKS_ONLY = 64;

    // Omitted rules are the built-in policy. An explicit empty list means
    // only the user's guard/E.G.O orders apply, with no automatic substitutions.
    public static boolean needsHand(JSONObject helm) {
        if (helm == null || !helm.optBoolean("enabled")) return false;
        JSONArray rules = helm.optJSONArray("rules");
        return helm.optInt("guardTurns") != 0 || rules == null || rules.length() != 0;
    }

    public static boolean usesOrders(JSONObject task) {
        if (task == null || !task.has("mirrorGuide") || task.has("egoIntent")) return true;
        JSONObject opts=task.optJSONObject("battleOptions");
        JSONObject smart=opts==null?null:opts.optJSONObject("smart");
        return smart!=null && smart.optBoolean("enabled");
    }

    public static int flags(JSONObject task, JSONObject helm) {
        if (helm == null || !helm.optBoolean("enabled")) return 0;
        boolean scripted = helm.optInt("guardTurns") != 0;
        boolean floor = helm.has("floors") || (task != null && task.has("helmBase")) ||
                (scripted && helm.optInt("guardFloor") > 0);
        boolean hand = needsHand(helm);
        if (!floor && !hand) return 0;
        int flags = HAND;
        if (scripted || !hand) flags |= LINKS_ONLY;
        if (scripted && helm.optInt("guardGift") > 0) flags |= GIFT;
        if (floor) flags |= FLOOR;
        return flags;
    }
}
