package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Locale;

/** Fixed route categories only. Never copy runtime paths, names, displayed text or input coordinates. */
public final class LimbusShopOcclusionEvidence {
    private LimbusShopOcclusionEvidence() {}

    static JSONObject capture(JSONObject frame, JSONObject target) throws JSONException {
        JSONArray targetPath = target.optJSONArray("path");
        JSONArray hitPath = target.optJSONArray("hitPath");
        JSONArray centrePath = target.optJSONArray("centreHitPath");
        return new JSONObject().put("generation", frame.getLong("generation"))
                .put("displayEpoch", frame.optLong("displayEpoch", -1))
                .put("hitSamples", Math.max(0, Math.min(32, target.optInt("hitSamples"))))
                .put("hittableKnown", target.opt("hittable") instanceof Boolean)
                .put("hittable", target.optBoolean("hittable"))
                .put("targetRole", role(target.optString("role")))
                .put("targetCategory", category(targetPath)).put("hitCategory", category(hitPath))
                .put("centreCategory", category(centrePath))
                .put("targetPart", part(targetPath)).put("hitPart", part(hitPath))
                .put("centrePart", part(centrePath));
    }

    private static String role(String role) {
        switch (role) {
            case "shop_personality": case "shop_scroll": case "shop_upgrade_scroll":
            case "network_retry": return role;
            case "": return "none";
            default: return "other";
        }
    }

    static String category(JSONArray path) {
        if (path == null || path.length() == 0) return "none";
        String result = "other";
        for (int i = 0; i < Math.min(path.length(), 24); ++i) {
            switch (component(path.optString(i))) {
                case "networkingui": result = "network"; break;
                case "textokuipopup": case "minimaltextokuipopup": case "alarmuipopup":
                case "globalpopupui": result = "notice"; break;
                case "mirrordungeonshopskillchangepopupui": case "skillchangepopup":
                    result = "skill_exchange"; break;
                case "dungeonshoppersonalitychoicebuttonui": case "personalitychoicebutton":
                    result = "shop_personality"; break;
                case "egogiftpurchasepopupui": case "egogiftpurchasepopup":
                    result = "gift_purchase"; break;
                case "egogiftcombinepanelui": case "egogiftcombineconfirmui":
                    result = "gift_fusion"; break;
                case "egogiftupgradepanelui": case "egogiftupgradeconfirmui":
                    result = "gift_upgrade"; break;
                case "egogiftsellpanelui": case "egogiftsellconfirmui":
                    result = "gift_sell"; break;
                case "mirrordungeonshopuicontroller": case "mirrordungeonshop":
                case "mirrordungeonshopui": result = "shop"; break;
                case "popuproot": result = "popup"; break;
                default: break;
            }
        }
        return result;
    }

    static String part(JSONArray path) {
        if (path == null || path.length() == 0) return "none";
        if (path.length() > 24) return "other";
        switch (component(path.optString(path.length() - 1))) {
            case "close": case "btn_close": case "closebutton": return "close";
            case "cancel": case "btn_cancel": return "cancel";
            case "back": case "btn_back": case "backbutton": return "back";
            case "ok": case "confirm": case "btn_ok": case "btn_confirm": return "confirm";
            case "blocker": case "raycastblocker": case "screenblocker": return "blocker";
            default: return "other";
        }
    }

    private static String component(String value) {
        if (value.length() > 96) return "";
        if (value.startsWith("[")) {
            int close = value.indexOf(']');
            if (close < 0) return "";
            value = value.substring(close + 1);
        }
        if (value.endsWith("(Clone)")) value = value.substring(0, value.length() - 7);
        return value.toLowerCase(Locale.ROOT);
    }
}
