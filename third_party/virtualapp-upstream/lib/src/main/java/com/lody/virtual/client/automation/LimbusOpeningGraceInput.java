package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashSet;
import java.util.Set;

/** Recheck the current game-owned quote and levels before a paid opening input. */
public final class LimbusOpeningGraceInput {
    private LimbusOpeningGraceInput() {}

    public static boolean matches(JSONObject request, JSONObject frame) {
        JSONObject quote = request.optJSONObject("paidOpeningGrace");
        JSONArray models = frame.optJSONArray("models");
        if (quote == null || models == null || models.length() > 512) return false;
        String purpose = request.optString("purpose");
        boolean confirming = "plan_start_buffs_confirm".equals(purpose);
        if (!confirming && !"plan_start_buffs_review".equals(purpose)) return false;
        int extra = quote.optInt("extra"), points = quote.optInt("points", -1), spent = quote.optInt("spent", -1);
        if (points < 0 || extra <= 0 || spent - (long) points != extra) return false;
        Set<String> expected = new HashSet<>();
        for (String level : quote.optString("selection").split(",")) {
            if (!level.matches("10[0-9]:[1-3]") || !expected.add(level)) return false;
        }
        Set<String> selected = new HashSet<>();
        JSONObject panel = null;
        for (int i = 0; i < models.length(); i++) {
            JSONObject row = models.optJSONObject(i);
            if (row == null) continue;
            String type = row.optString("type");
            if ("MirrorDungeonStartBuffCardUIPanel".equals(type)) {
                if (panel != null) return false;
                panel = row;
            } else if ("MirrorDungeonStartBuffCardUI".equals(type) && row.optBoolean("selected")) {
                String key = row.optString("key");
                String prefix = "mirror_dungeon_5_buffs_title_";
                if (!key.startsWith(prefix) ||
                        !selected.add(key.substring(prefix.length()) + ":" + row.optInt("level"))) return false;
            }
        }
        if (!selected.equals(expected) || panel == null || !(panel.opt("charged") instanceof Boolean) ||
                panel.optBoolean("chargeModalVisible") || !panel.optBoolean("purchasable") ||
                panel.optInt("ownedStarlight", -1) < extra || panel.optInt("points", -1) != points ||
                panel.optInt("spent", -1) != spent || panel.optInt("starlightCost", -1) != extra) return false;
        int target = request.optInt("control");
        if (target == 0) return false;
        if (!confirming) {
            if (panel.has("purchaseConfirm") || panel.has("quotePoints") || panel.has("quoteSpent") ||
                    panel.has("quoteStarlightCost") || panel.optInt("confirm") != target) return false;
            // Only opening the preview may use the exact pre-charge quote.
            return panel.optBoolean("charged") ||
                    (Boolean.TRUE.equals(quote.opt("directReview")) && panel.optInt("chargeToggle") == 0);
        }
        return panel.optBoolean("charged") && panel.optInt("purchaseConfirm") == target && panel.optInt("quotePoints", -1) == points &&
                panel.optInt("quoteSpent", -1) == spent && panel.optInt("quoteStarlightCost", -1) == extra &&
                quote.opt("convertRemainingPoints") instanceof Boolean &&
                quote.opt("convertRemainingPoints").equals(panel.opt("convertRemainingPoints"));
    }
}
