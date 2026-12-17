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

    /** Cards can move to the other hand view when the drawer closes.
     * The Unity view id is only a control, not proof of the selected skill. */
    public static boolean orderedSkill(JSONObject row, JSONObject order) {
        if (row==null || order==null || row.optInt("action")==0 || row.optInt("action")!=order.optInt("action") ||
                row.optInt("identity")<=0 || row.optInt("identity")!=order.optInt("identity") ||
                order.optInt("skill")<=0 || row.optBoolean("selectedDefense")) return false;
        JSONObject card=unique(row,"hand","id",row.optInt("picked"));
        return card!=null && card.optInt("skill")==order.optInt("skill");
    }

    public static boolean ordersMatch(JSONObject battle, JSONObject hand) {
        if (hand==null || hand.optInt("orders")==0) return true;
        JSONArray links=hand.optJSONArray("links");
        if (links==null || battle==null || !battle.optBoolean("selectedAll") || !battle.optBoolean("defenseComplete") ||
                battle.optBoolean("focused")!=hand.optBoolean("focused")) return false;
        int count=0;
        for(int i=0;i<links.length();i++) {
            JSONObject order=links.optJSONObject(i);
            if (order==null || !order.optBoolean("ordered")) continue;
            JSONObject row=unique(battle,"defenseSlots","action",order.optInt("action"));
            if (!orderedSkill(row,order)) return false;
            if (battle.optBoolean("focused") && order.optInt("preferred")!=0 &&
                    row.optInt("targetAction")!=order.optInt("preferred")) return false;
            count++;
        }
        return count==hand.optInt("orders");
    }

    /** Re-resolve both slots on the same frame. Never turn a missing target
     * into a drag towards a screen coordinate or attack from another hand. */
    public static boolean canLink(JSONObject frame, JSONObject input) {
        JSONObject b=frame.optJSONObject("battle");
        if (b==null || input==null || !b.optBoolean("active") || !b.optBoolean("turnKnown") ||
                !b.optBoolean("tactics") || !b.optBoolean("defenseComplete") || !b.optBoolean("focused") ||
                frame.optBoolean("truncated") || frame.optBoolean("touchActive") || frame.optBoolean("displayTransition") ||
                !"card".equals(input.optString("stage")) || input.optInt("skill")<=0 || input.optBoolean("quick")) return false;
        int start=input.optInt("control"), end=input.optInt("slotEnd");
        JSONObject row=unique(b,"defenseSlots","action",input.optInt("action"));
        JSONObject target=unique(b,"defenseTargets","action",input.optInt("target"));
        if (start==0 || end==0 || start==end || row==null || !row.optBoolean("playable") ||
                row.optBoolean("selectedDefense") || row.optInt("identity")!=input.optInt("identity") ||
                row.optInt("picked",-1)!=input.optInt("picked",-2) ||
                target==null || unique(b,"defenseTargets","control",end)!=target) return false;
        JSONObject card=unique(row,"hand","id",start);
        if (card==null || card.optInt("skill")!=input.optInt("skill")) return false;
        JSONObject source=unique(frame,"controls","id",start), dest=unique(frame,"controls","id",end);
        if (source==null || dest==null || !"battle_defense_target".equals(dest.optString("role")) ||
                !("battle_smart_skill".equals(source.optString("role")) || "battle_ego_slot".equals(source.optString("role")))) return false;
        for (JSONObject slot : new JSONObject[]{source,dest}) {
            double x=slot.optDouble("x"), y=slot.optDouble("y");
            if (!slot.optBoolean("enabled") || !slot.optBoolean("located") || !slot.optBoolean("centered") ||
                    !(x>=0 && y>=0 && x<frame.optInt("width") && y<frame.optInt("height"))) return false;
        }
        return source.optDouble("x")!=dest.optDouble("x") || source.optDouble("y")!=dest.optDouble("y");
    }

    static JSONObject linkEndpoint(JSONObject frame, JSONObject request) {
        JSONObject input=request.optJSONObject("smartInput");
        if (!"battle_smart".equals(request.optString("purpose")) || !canLink(frame,input) ||
                request.optInt("control")!=input.optInt("control") || request.optInt("slotEnd")!=input.optInt("slotEnd") ||
                frame.optInt("hitTestTarget")!=input.optInt("control") || frame.optInt("hitTestEnd")!=input.optInt("slotEnd")) return null;
        JSONObject source=unique(frame,"controls","id",input.optInt("control"));
        JSONObject dest=unique(frame,"controls","id",input.optInt("slotEnd"));
        return source.optBoolean("hittable") && dest.optBoolean("hittable") ? dest : null;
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
        if (desired.optInt("sourceControl")!=input.optInt("sourceControl") ||
                desired.optInt("slotEnd")!=input.optInt("slotEnd") || request.optInt("slotEnd")!=input.optInt("slotEnd") ||
                input.optInt("slotEnd")!=0 && !canLink(frame,input)) return false;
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
            if(input.optInt("sourceControl")!=0) {
                JSONObject source=unique(row,"hand","id",input.optInt("sourceControl"));
                if(input.optInt("skill")<=0 || source==null || source.optInt("skill")!=input.optInt("skill") ||
                        row.optBoolean("selectedDefense") || !row.has("picked") || row.optInt("picked")!=input.optInt("picked") ||
                        row.optInt("targetAction")!=0 || frame.optBoolean("touchActive")) return false;
            }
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
