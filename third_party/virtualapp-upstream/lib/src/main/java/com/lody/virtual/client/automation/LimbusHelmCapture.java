package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** One observation contract for both the guest snapshot and the host planner. */
public final class LimbusHelmCapture {
    private LimbusHelmCapture() {}
    private static final int HAND = 4, GIFT = 8, FLOOR = 16, LINKS_ONLY = 64, SPIDER_VIDEO = 128;
    static final int SPIDER_EXECUTION_TRACE = 256;

    static boolean spiderExecutionQa(JSONObject helm, boolean debugOptIn) {
        if(!debugOptIn || helm==null || !helm.optBoolean("enabled") || helm.optInt("guardTurns")!=0)return false;
        JSONArray rules=helm.optJSONArray("rules");
        if(rules==null || rules.length()>64)return false;
        for(int i=0;i<rules.length();i++) {
            JSONObject rule=rules.optJSONObject(i);
            if(rule==null)continue;
            boolean builtin="Spider".equals(rule.optString("default"));
            if(!builtin&&!"Spider".equals(rule.optString("family")))continue;
            JSONObject options=builtin?rule.optJSONObject("tuning"):rule;
            if(options==null||options.optBoolean("enabled",true))return true;
        }
        return false;
    }

    public static boolean spiderVideo(JSONObject helm) {
        if (helm == null || !helm.optBoolean("enabled") || helm.optInt("guardTurns") != 0) return false;
        JSONArray rules=helm.optJSONArray("rules");
        if (rules==null || rules.length()>64) return false;
        for(int i=0;i<rules.length();i++) {
            JSONObject rule=rules.optJSONObject(i);
            if(rule==null) continue;
            boolean builtin="Spider".equals(rule.optString("default"));
            if(!builtin && !"Spider".equals(rule.optString("family"))) continue;
            JSONObject options=builtin?rule.optJSONObject("tuning"):rule;
            if(options!=null && options.optBoolean("enabled",true) && Boolean.TRUE.equals(options.opt("spiderVideo"))) return true;
        }
        return false;
    }

    // Omitted rules are the built-in policy. An explicit empty list means
    // only the user's guard/E.G.O orders apply, with no automatic substitutions.
    public static boolean needsHand(JSONObject helm) {
        if (helm == null || !helm.optBoolean("enabled")) return false;
        JSONArray rules = helm.optJSONArray("rules");
        return helm.optInt("guardTurns") != 0 || rules == null || rules.length() != 0 || hasBoughs(helm);
    }

    private static boolean hasBoughs(JSONObject helm) {
        JSONArray powers=helm.optJSONArray("boughs");
        return powers!=null&&powers.length()>0&&powers.length()<=5;
    }

    public static boolean usesOrders(JSONObject task) {
        if (task == null || !task.has("mirrorGuide") || task.has("egoIntent")) return true;
        JSONObject opts=task.optJSONObject("battleOptions");
        JSONObject smart=opts==null?null:opts.optJSONObject("smart");
        return smart!=null && smart.optBoolean("enabled");
    }

    public static int flags(JSONObject task, JSONObject helm) {
        JSONObject opts=task==null?null:task.optJSONObject("battleOptions");
        boolean fixed=usesOrders(task) && opts!=null &&
                (opts.optBoolean("firstRoundDefense") || opts.optInt("soloDefenseTurns")>0);
        // Fixed defense also needs the live action/identity/picked/target fields.
        // Reuse this capture's light link data, without enabling skill scoring,
        // effect scans, an additional polling loop or the adaptive policy.
        JSONArray ego=opts==null?null:opts.optJSONArray("egoRules");
        boolean verifyOpening = task != null && task.optBoolean("verifyOpeningHand") && "waiting".equals(task.optString("status"));
        boolean observeEgo=usesOrders(task) && (task!=null&&task.has("egoIntent") || ego!=null&&ego.length()>0);
        if (helm == null || !helm.optBoolean("enabled")) return fixed||observeEgo||verifyOpening ? HAND | LINKS_ONLY : 0;
        boolean scripted = helm.optInt("guardTurns") != 0;
        boolean floor = helm.has("floors") || helm.has("scenes") ||
                (task != null && (task.has("helmBase") || task.optBoolean("autoHelmTeam"))) ||
                (scripted && (helm.optInt("guardFloor") > 0 || helm.optBoolean("guardOpeningBattle")));
        boolean hand = needsHand(helm);
        if (!floor && !hand) return fixed||observeEgo||verifyOpening ? HAND | LINKS_ONLY : 0;
        int flags = HAND;
        if (hasBoughs(helm)) flags |= 1024;
        if (scripted || !hand) flags |= LINKS_ONLY;
        if (scripted && helm.optInt("guardGift") > 0) flags |= GIFT;
        if (floor) flags |= FLOOR;
        if (scripted && helm.optBoolean("guardOpeningBattle")) flags |= 512;
        if (spiderVideo(helm)) flags |= SPIDER_VIDEO;
        return flags;
    }
}
