package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** Semantic identity of an ordinary mixed hand that the game has fully linked.
 * Used only to re-check a delivered Start, never to infer a missing selection. */
public final class LimbusBattleStartEvidence {
    private LimbusBattleStartEvidence() {}

    /** A retry must retain the first Start's manual-input cutoff, not its new enqueue time. */
    public static long unchangedSince(JSONObject request) {
        if(request==null)return 0;
        long created=request.optLong("createdAt");
        if(!request.optBoolean("guardStartRetry"))return created;
        long original=request.optLong("selectionUnchangedSince");
        return original>0&&original<=created ? original : 0;
    }

    public static String mixedChain(JSONObject battle) {
        if (battle == null || !battle.optBoolean("active") || !battle.optBoolean("supported") ||
                battle.optBoolean("focused", true) || !battle.optBoolean("turnKnown") ||
                !battle.optBoolean("defenseComplete") || !battle.optBoolean("tactics") ||
                !battle.optBoolean("selectedAll") || !battle.optBoolean("endEnabled") ||
                battle.optBoolean("guardDrawing") || battle.optInt("egoAnimation") != 0 ||
                battle.optJSONObject("ego") != null && battle.optJSONObject("ego").optBoolean("open")) return null;
        JSONArray slots = battle.optJSONArray("defenseSlots");
        if (slots == null || slots.length() < 2 || slots.length() > 64 ||
                slots.length() != battle.optInt("slotCount")) return null;
        java.util.HashSet<Integer> actions = new java.util.HashSet<>();
        StringBuilder key = new StringBuilder();
        int guards = 0, attacks = 0;
        for (int i=0; i<slots.length(); i++) {
            JSONObject row = slots.optJSONObject(i);
            if (row == null || row.optInt("action") == 0 || !actions.add(row.optInt("action")) ||
                    row.optInt("unit") == 0 || row.optInt("identity") <= 0 || !row.has("picked")) return null;
            int skill = 0;
            if (row.optBoolean("unableToAct")) {
                if (row.optBoolean("playable", true) || row.optBoolean("selectedDefense") ||
                        row.optInt("picked") != 0) return null;
                key.append('x');
            } else if (row.optBoolean("selectedDefense")) {
                if (row.optInt("defense") == 0 || row.optInt("picked") == 0 || !row.optBoolean("equipped")) return null;
                guards++;
                key.append('d');
            } else {
                if (!row.optBoolean("playable") || row.optInt("picked") == 0) return null;
                skill = LimbusSmartInput.pickedOrdinarySkill(row);
                if (skill <= 0) return null;
                attacks++;
                key.append('a');
            }
            key.append(row.optInt("action")).append('/').append(row.optInt("identity")).append('/')
               .append(row.optInt("unit")).append('/').append(row.optInt("picked")).append('/')
               .append(skill).append('/').append(row.optInt("defense")).append('/')
               .append(row.optBoolean("evade")).append(';');
        }
        return guards > 0 && attacks > 0 ? key.toString() : null;
    }
}