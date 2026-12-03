package com.lody.virtual.client.automation;

import org.json.JSONObject;

/** A loading/login observation must not erase the last complete inventory. */
public final class LimbusInventoryCache {
    private LimbusInventoryCache() { }
    public static boolean canSave(JSONObject inventory) {
        return inventory != null && inventory.optBoolean("ready") && inventory.optBoolean("complete")
            && !inventory.optString("session").isEmpty() && inventory.optLong("sampledAt") > 0
            && inventory.optJSONArray("identities") != null && inventory.optJSONArray("egos") != null;
    }
}
