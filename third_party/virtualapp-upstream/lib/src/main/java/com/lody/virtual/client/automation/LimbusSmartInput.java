package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** Recheck the live hand before DOWN. Pooled slots reuse the same view and path. */
public final class LimbusSmartInput {
    private LimbusSmartInput() {}

    private static JSONObject unique(JSONObject parent, String list, String key, int id) {
        JSONArray values=parent.optJSONArray(list);
        if (values==null || id==0) return null;
        JSONObject match=null;
        for (int i=0;i<values.length();i++) {
            JSONObject value=values.optJSONObject(i);
            if (value!=null && value.optInt(key)==id) {
                if (match!=null) return null;
                match=value;
            }
        }
        return match;
    }

    /** A fresh proof of the exact, fully linked ordinary guard chain. */
    public static String guardChain(JSONObject battle) {
        if (battle == null || battle.optBoolean("focused", true) ||
                !battle.optBoolean("defenseComplete") || !battle.optBoolean("tactics") ||
                !battle.optBoolean("selectedAll") || !battle.optBoolean("endEnabled")) return null;
        JSONArray slots = battle.optJSONArray("defenseSlots");
        if (slots == null || slots.length() < 2 || slots.length() != battle.optInt("slotCount")) return null;
        StringBuilder key = new StringBuilder();
        int linked = 0;
        for (int i=0; i<slots.length(); i++) {
            JSONObject row = slots.optJSONObject(i);
            if (row == null || row.optInt("identity") <= 0 ||
                    !row.has("picked") || unique(battle, "defenseSlots", "action", row.optInt("action")) != row)
                return null;
            if (row.optBoolean("unableToAct")) {
                if (row.optBoolean("playable", true) || row.optBoolean("selectedDefense") || row.optInt("picked") != 0) return null;
                key.append('x');
            } else if (row.optBoolean("selectedDefense")) linked++;
            else return null;
            key.append(row.optInt("action")).append('/').append(row.optInt("identity")).append('/')
               .append(row.optInt("picked")).append(';');
        }
        return linked > 0 ? key.toString() : null;
    }

    static boolean matches(JSONObject task, JSONObject frame, JSONObject request, JSONObject hit) {
        JSONObject opts=task.optJSONObject("battleOptions");
        JSONObject smart=opts==null?null:opts.optJSONObject("smart");
        JSONObject desired=task.optJSONObject("smartInput"), input=request.optJSONObject("smartInput");
        JSONObject battle=frame.optJSONObject("battle");
        if (smart==null || !smart.optBoolean("enabled") || desired==null || input==null ||
            battle==null || !battle.optBoolean("active") || !battle.optBoolean("supported") ||
            !battle.optBoolean("turnKnown") || !battle.optBoolean("tactics") || !battle.optBoolean("defenseComplete") ||
            !request.has("battleRound") || battle.optInt("round",-1)!=request.optInt("battleRound") ||
            request.optInt("battleController")==0 || battle.optInt("controllerId")!=request.optInt("battleController") ||
            battle.optJSONObject("ego")!=null && battle.optJSONObject("ego").optBoolean("open")) return false;
        String stage=input.optString("stage"), role=hit.optString("role");
        if (!stage.equals(desired.optString("stage")) || desired.optBoolean("quick")!=input.optBoolean("quick")) return false;
        if (desired.optBoolean("rearm")!=input.optBoolean("rearm")) return false;
        if (input.optBoolean("quick") && (!stage.equals("card") || !battle.has("focused") ||
            battle.optBoolean("focused"))) return false;
        if (input.optBoolean("quick") && (battle.optBoolean("selectedAll")
                ? input.optInt("picked")==0
                : !battle.has("selectedAll") || input.optInt("picked")!=0 || input.optInt("skill",-1)!=0)) return false;
        for(String key:new String[]{"action","identity","picked","skill","control","target"})
            if (!desired.has(key) || !input.has(key) || input.optInt(key)!=desired.optInt(key)) return false;
        int id=input.optInt("control");
        JSONObject row=unique(battle,"defenseSlots","action",input.optInt("action"));
        if (id==0 || id!=hit.optInt("id") || row==null || !row.optBoolean("playable") ||
            input.optInt("identity")<=0 || input.optInt("identity")!=row.optInt("identity")) return false;
        if (stage.equals("target")) {
            // A late target tap must not redirect a newly confirmed defense.
            if (input.optInt("skill")==0 && (!row.optBoolean("equipped") ||
                row.optInt("targetAction")!=0 && row.optBoolean("selectedDefense"))) return false;
            JSONObject target=unique(battle,"defenseTargets","action",input.optInt("target"));
            return target!=null && target.optInt("control")==id && role.equals("battle_defense_target") &&
                battle.optBoolean("focused") && !battle.optBoolean("selectedAll");
        }
        if (!row.has("picked") || row.optInt("picked")!=input.optInt("picked") || row.optBoolean("selectedDefense")) return false;
        if (stage.equals("open")) return input.optInt("skill")==0 && role.equals("battle_defense_portrait")
            && id==row.optInt("portrait") && !row.optBoolean("equipped");
        if (!stage.equals("card")) return false;
        if (input.optBoolean("rearm")) {
            JSONArray slots=battle.optJSONArray("defenseSlots");
            if (input.optInt("skill",-1)!=0 || !battle.optBoolean("focused") ||
                    battle.optBoolean("selectedAll",true) || !Boolean.FALSE.equals(battle.opt("guardDrawing")) ||
                    row.optInt("picked",-1)!=0 || row.optInt("targetAction",-1)!=0 ||
                    frame.optBoolean("touchActive") || slots==null || slots.length()!=battle.optInt("slotCount") ||
                    unique(battle,"defenseTargets","action",input.optInt("target"))==null) return false;
            for(int i=0;i<slots.length();i++) {
                JSONObject other=slots.optJSONObject(i);
                if (other==null || unique(battle,"defenseSlots","action",other.optInt("action"))!=other ||
                        other!=row && other.optBoolean("playable",true) &&
                        !other.optBoolean("selectedDefense") && other.optInt("picked")==0) return false;
            }
        }
        if (input.optInt("skill")==0) return role.equals("battle_defense_skill") &&
            id==row.optInt("defense") && row.optBoolean("equipped");
        JSONObject card=unique(row,"hand","id",id);
        return card!=null && (role.equals("battle_smart_skill") || role.equals("battle_ego_slot"))
            && card.optInt("skill")==input.optInt("skill");
    }
}
