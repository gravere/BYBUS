package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/** Logical actions, not pooled view ids. An incomplete read is never a shorter hand. */
public final class LimbusBattleSlots {
    private LimbusBattleSlots() {}

    private static boolean number(JSONObject obj, String field) { return obj.opt(field) instanceof Number; }

    public static String layout(JSONObject battle) {
        return layout(battle, false);
    }

    /** This proof is only for the game's initial auto-select, never for Start or a retry. */
    public static boolean readyForAutoSelect(JSONObject battle) {
        return battle != null && Boolean.FALSE.equals(battle.opt("selectedAll")) &&
                !battle.optBoolean("guardDrawing") && layout(battle, true) != null;
    }

    public static boolean forcedAction(JSONObject row) {
        return row != null && Boolean.FALSE.equals(row.opt("playable")) && !row.optBoolean("unableToAct") &&
                (Boolean.TRUE.equals(row.opt("erodedThisTurn")) || Boolean.TRUE.equals(row.opt("controlLocked")));
    }

    private static String layout(JSONObject battle, boolean autoSelect) {
        if (battle==null || !battle.optBoolean("active") || !battle.optBoolean("turnKnown") ||
                battle.optInt("controllerId")==0 || battle.optInt("round")<1 ||
                !(battle.opt("focused") instanceof Boolean) || !battle.optBoolean("tactics") ||
                !battle.optBoolean("defenseComplete") || battle.optInt("egoAnimation")!=0) return null;
        JSONObject ego=battle.optJSONObject("ego");
        if (ego!=null && ego.optBoolean("open")) return null;
        JSONArray rows=battle.optJSONArray("defenseSlots");
        int n=battle.optInt("slotCount");
        if (rows==null || n<1 || n>64 || n!=rows.length()) return null;
        Set<Integer> actions=new HashSet<>();
        StringBuilder key=new StringBuilder(battle.optBoolean("focused")?"F:":"O:");
        for (int i=0;i<n;i++) {
            JSONObject row=rows.optJSONObject(i);
            if (row==null || !number(row,"action") || !number(row,"unit") || !number(row,"identity") ||
                    row.optInt("action")==0 || row.optInt("unit")==0 || row.optInt("identity")<=0 ||
                    !actions.add(row.optInt("action")) || !number(row,"picked") ||
                    !(row.opt("playable") instanceof Boolean) || !(row.opt("selectedDefense") instanceof Boolean)) return null;
            boolean inactive=row.optBoolean("unableToAct");
            boolean playable=row.optBoolean("playable");
            if (inactive && (playable || row.optInt("picked")!=0 || row.optBoolean("selectedDefense"))) return null;
            if (!inactive && !playable && row.optInt("picked")==0 && !row.optBoolean("selectedDefense") &&
                    !(autoSelect && forcedAction(row))) return null;
            // U still occupies a slot. Pointer/metadata uncertainty doesn't justify
            // treating it as gone or submitting an unlinked hand.
            key.append(row.optInt("action")).append('/').append(row.optInt("unit")).append('/')
                    .append(row.optInt("identity")).append('/').append(inactive?'I':playable?'A':'U').append(';');
        }
        return key.toString();
    }

    private static JSONObject unique(JSONArray rows, String field, int id) {
        if (rows==null || rows.length()>64 || id==0) return null;
        JSONObject result=null;
        for (int i=0;i<rows.length();i++) {
            JSONObject row=rows.optJSONObject(i);
            if (row!=null && row.optInt(field)==id) {
                if (result!=null) return null;
                result=row;
            }
        }
        return result;
    }

    private static boolean knownMode(String mode) {
        return "Awakening".equals(mode) || "StableOverclock".equals(mode) || "UnstableOverclock".equals(mode);
    }

    public static JSONObject selectedEgo(JSONObject battle, JSONObject row) {
        return selectedEgo(battle,row,true);
    }

    public static JSONObject selectedEgo(JSONObject battle, JSONObject row, boolean requireKnownMode) {
        if (battle==null || row==null || row.optBoolean("selectedDefense")) return null;
        JSONObject ego=battle.optJSONObject("ego");
        if (ego==null || !ego.optBoolean("encounterKnown") || !Boolean.FALSE.equals(ego.opt("open"))) return null;
        JSONObject slot=unique(ego.optJSONArray("slots"),"action",row.optInt("action"));
        JSONObject chain=unique(ego.optJSONArray("chain"),"action",row.optInt("action"));
        if (slot==null || chain==null || row.optInt("unit")==0 || row.optInt("unit")!=chain.optInt("unit") ||
                slot.optInt("identity")!=row.optInt("identity") || slot.optInt("selected")<=0 ||
                slot.optInt("selectedSkill")<=0 || slot.optInt("selectedSkill")!=chain.optInt("selectedSkill") ||
                chain.optInt("selectedControl")==0 || chain.optInt("selectedControl")!=row.optInt("picked") ||
                chain.optInt("inactiveUnit")!=0 ||
                requireKnownMode && !knownMode(slot.optString("mode"))) return null;
        return slot;
    }

    /** A rebuilt hand needs positive selection evidence for every remaining slot. */
    public static String selections(JSONObject battle) {
        if (battle==null || !battle.optBoolean("selectedAll") || battle.optBoolean("guardDrawing")) return null;
        return selectionsExcept(battle,0);
    }

    /** Stable identity of every other pick. Never an authorization to start a turn. */
    public static String focusedPeers(JSONObject battle,int action) {
        if (action==0 || battle==null || !battle.optBoolean("focused")) return null;
        JSONObject row=unique(battle.optJSONArray("defenseSlots"),"action",action);
        if (row==null || !row.optBoolean("playable") || row.optBoolean("selectedDefense") ||
                !Boolean.FALSE.equals(row.opt("equipped")) || row.optBoolean("erodedThisTurn") ||
                row.optBoolean("controlLocked") || selectedEgo(battle,row,false)!=null) return null;
        return selectionsExcept(battle,action);
    }

    private static String selectionsExcept(JSONObject battle,int except) {
        String shape=layout(battle);
        if (shape==null) return null;
        StringBuilder key=new StringBuilder(shape).append('|');
        JSONArray rows=battle.optJSONArray("defenseSlots");
        for (int i=0;i<rows.length();i++) {
            JSONObject row=rows.optJSONObject(i);
            if(row.optBoolean("unableToAct") || row.optInt("action")==except) continue;
            if (except!=0 && (!row.optBoolean("playable") || row.optInt("targetAction")==0)) return null;
            key.append(row.optInt("action")).append('/');
            if (row.optBoolean("selectedDefense")) {
                if (!row.optBoolean("equipped") || row.optInt("defense")==0 || row.optInt("picked")==0) return null;
                key.append('D').append('/').append(row.optInt("defense")).append('/').append(row.optBoolean("evade"));
            } else {
                int selected=LimbusSmartInput.pickedOrdinarySkill(row);
                JSONObject ego=selectedEgo(battle,row);
                if (ego!=null) key.append('E').append('/').append(ego.optInt("selected")).append('/')
                        .append(ego.optInt("selectedSkill")).append('/').append(ego.optString("mode"));
                else if (selected>0)
                    key.append('S').append('/').append(selected).append('/').append(row.optInt("picked"));
                else return null;
            }
            // Target zero is legal in an ordinary battle. A focused attack must
            // actually have a target rather than just a card sitting in the slot.
            if (battle.optBoolean("focused") && !row.optBoolean("selectedDefense") && row.optInt("targetAction")==0) return null;
            key.append('/').append(row.optInt("targetAction")).append(';');
        }
        return key.toString();
    }

    /** Recheck on the guest's actual DOWN frame, after UI pooling and hit testing. */
    public static boolean matches(JSONObject frame, JSONObject request) {
        if (!request.has("slotTopology")) return !request.has("slotSelections");
        JSONObject battle=frame.optJSONObject("battle");
        return battle!=null && !frame.optBoolean("truncated") && !frame.optBoolean("touchActive") &&
            !frame.optBoolean("displayTransition") && battle.optInt("controllerId")==request.optInt("battleController") &&
            battle.optInt("round")==request.optInt("battleRound",-1) &&
            (!request.has("battleWave") || (battle.opt("waveIndex") instanceof Number &&
                battle.optInt("waveIndex")==request.optInt("battleWave"))) &&
            request.optString("slotTopology").equals(layout(battle)) &&
            (!request.has("slotSelections") || request.optString("slotSelections").equals(selections(battle)));
    }
}
