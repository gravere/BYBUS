package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** Search can price the same item in two currencies. Check the live confirmation before DOWN. */
public final class LimbusSkillQuote {
    private LimbusSkillQuote() {}

    private static JSONObject one(JSONArray models, String type) {
        JSONObject result = null;
        if (models == null || models.length() > 512) return null;
        for (int i = 0; i < models.length(); i++) {
            JSONObject item = models.optJSONObject(i);
            if (item == null || !type.equals(item.optString("type"))) continue;
            if (result != null) return null;
            result = item;
        }
        return result;
    }

    public static boolean costOption(JSONObject option) {
        return option != null && option.optBoolean("allowed") && option.optInt("price") > 0 &&
            option.optInt("price") == option.optInt("searchCost") && option.optInt("searchStars", -1) >= 0 &&
            option.optInt("price") != option.optInt("searchStars");
    }

    public static boolean matches(JSONObject tx, JSONObject frame, int control) {
        JSONArray models = frame.optJSONArray("models");
        JSONObject shop = one(models, "Dungeon.Shop.MirrorDungeonShopUIController");
        JSONObject panel = one(models, "Dungeon.Shop.MirrorDungeonShopSkillChangePopupUI");
        JSONObject review = tx.optJSONObject("review");
        if (shop == null || panel == null || review == null || control == 0 ||
            !"sent".equals(tx.optString("phase")) || !panel.optBoolean("confirming") ||
            panel.optInt("confirm") != control || !panel.optBoolean("usesCost") ||
            panel.optInt("instance") == 0 || panel.optInt("instance") != review.optInt("panel") ||
            shop.optInt("instance") == 0 || shop.optInt("instance") != review.optInt("shop") ||
            shop.optInt("refreshCount", -1) != review.optInt("stock", -2) ||
            shop.optInt("skillStarlightConsumed", -1) != review.optInt("stars", -2) ||
            panel.optInt("personality") <= 0 || panel.optInt("personality") != tx.optInt("personality") ||
            tx.optInt("before") < tx.optInt("price") || shop.optInt("cost", -1) != tx.optInt("before") ||
            panel.optInt("cost", -1) != tx.optInt("before") ||
            !review.optString("pool").equals(panel.optString("skillPool"))) return false;
        int index = panel.optInt("selected", -1);
        JSONArray choices = panel.optJSONArray("choices");
        if (choices == null || index < 0 || index != review.optInt("index", -1)) return false;
        JSONObject chosen = choices.optJSONObject(index);
        return costOption(chosen) && chosen.optInt("index", -1) == index &&
            chosen.optInt("price") == tx.optInt("price") && chosen.optInt("from") == tx.optInt("from") &&
            chosen.optInt("to") == tx.optInt("to");
    }
}
