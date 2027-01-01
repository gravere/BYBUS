package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Classify one rejected first-hit probe without saving any live paths, names or text. */
public final class LimbusSmartOcclusionEvidence {
    private LimbusSmartOcclusionEvidence() {}

    private static String role(String role) {
        switch(role) {
            case "battle_smart_skill": case "battle_ego_slot": case "battle_defense_skill":
            case "battle_defense_portrait": case "battle_defense_target": return role;
            default: return "other";
        }
    }

    private static String relation(String value) {
        switch(value) {
            case "none": case "ambiguous": case "target_path": case "same_slot_selected_card":
            case "same_slot_other_card": case "other_battle_control":
            case "network": case "notice": case "popup": return value;
            default: return "other";
        }
    }

    private static boolean hasPrefix(JSONArray path,JSONArray hit) {
        if(path==null || path.length()==0 || path.length()>hit.length() || path.length()>24) return false;
        for(int i=0;i<path.length();++i) {
            Object part=path.opt(i);
            if(!(part instanceof String) || !part.equals(hit.opt(i)))return false;
        }
        return true;
    }

    private static JSONObject actionSlot(JSONObject frame,JSONObject input) {
        JSONObject battle=frame.optJSONObject("battle");
        JSONArray slots=battle==null?null:battle.optJSONArray("defenseSlots");
        if(slots==null || slots.length()>64 || input.optInt("action")==0 || input.optInt("identity")<=0)return null;
        JSONObject found=null;
        for(int i=0;i<slots.length();++i) {
            JSONObject row=slots.optJSONObject(i);
            if(row==null || row.optInt("action")!=input.optInt("action"))continue;
            if(found!=null || row.optInt("identity")!=input.optInt("identity"))return null;
            found=row;
        }
        return found;
    }

    private static String hitOwner(JSONObject frame,JSONObject target,JSONObject slot,JSONArray hit) {
        if(hit==null || hit.length()==0)return "none";
        JSONArray controls=frame.optJSONArray("controls");
        int owner=0,depth=0;boolean ambiguous=false;
        if(controls!=null && controls.length()<=240) for(int i=0;i<controls.length();++i) {
            JSONObject control=controls.optJSONObject(i);
            if(control==null || control.optInt("id")==0 || role(control.optString("role")).equals("other"))continue;
            JSONArray path=control.optJSONArray("path");
            if(!hasPrefix(path,hit))continue;
            int id=control.optInt("id"), size=path.length();
            if(size>depth) {depth=size;owner=id;ambiguous=false;}
            else if(size==depth && owner!=id)ambiguous=true;
        }
        if(ambiguous)return "ambiguous";
        if(owner==target.optInt("id"))return "target_path";
        if(owner!=0 && slot!=null) {
            JSONArray hand=slot.optJSONArray("hand");
            if(hand!=null && hand.length()<=8) for(int i=0;i<hand.length();++i) {
                JSONObject card=hand.optJSONObject(i);
                if(card!=null && card.optInt("id")==owner)
                    return slot.optInt("picked")==owner?"same_slot_selected_card":"same_slot_other_card";
            }
        }
        return owner!=0?"other_battle_control":relation(LimbusShopOcclusionEvidence.category(hit));
    }

    static JSONObject capture(JSONObject frame,JSONObject request,JSONObject target) throws JSONException {
        JSONObject input=request.optJSONObject("smartInput");
        int id=target.optInt("id");
        if(!"battle_smart".equals(request.optString("purpose")) || input==null || id==0 ||
                frame.optInt("hitTestTarget")!=id || request.optInt("control")!=id || input.optInt("control")!=id ||
                !Boolean.FALSE.equals(target.opt("hittable")))return null;
        JSONObject slot=actionSlot(frame,input);
        JSONObject result = new JSONObject().put("kind","battle_smart").put("generation",frame.optLong("generation"))
                .put("displayEpoch",frame.optLong("displayEpoch",-1))
                .put("hitSamples",Math.max(0,Math.min(32,target.optInt("hitSamples"))))
                .put("targetRole",role(target.optString("role"))).put("hittable",false)
                .put("slotMatches",slot!=null)
                .put("centreOwner",hitOwner(frame,target,slot,target.optJSONArray("centreHitPath")))
                .put("lastReportedOwner",hitOwner(frame,target,slot,target.optJSONArray("hitPath")))
                .put("centreComponents",LimbusShopOcclusionEvidence.componentTypes(target.optJSONArray("centreHitComponents")));
        // Only a two-card, empty action has an unambiguous sibling. Bind this
        // to the rejected control; paths and card IDs never enter exported logs.
        JSONArray cards = slot == null ? null : slot.optJSONArray("hand");
        if (cards != null && cards.length()==2 && slot.optInt("unit")!=0 &&
                slot.optInt("unit")==input.optInt("unit") && slot.optInt("picked",-1)==0 &&
                Boolean.FALSE.equals(slot.opt("equipped")) && Boolean.FALSE.equals(slot.opt("selectedDefense")) &&
                "same_slot_other_card".equals(result.optString("centreOwner")) &&
                "same_slot_other_card".equals(result.optString("lastReportedOwner"))) {
            for (int i=0;i<2;i++) {
                JSONObject original=cards.optJSONObject(i), other=cards.optJSONObject(1-i);
                if (original==null || other==null || original.optInt("id")!=id ||
                        original.optInt("skill")!=input.optInt("skill") || other.optInt("id")==0 ||
                        other.optInt("id")==id || other.optInt("skill")<=0) continue;
                result.put("blockedControl",id).put("coverControl",other.getInt("id"))
                        .put("coverSkill",other.getInt("skill"));
            }
        }
        return result;
    }

    public static JSONObject sanitized(JSONObject source) throws JSONException {
        if(source==null || !"battle_smart".equals(source.optString("kind")) || !Boolean.FALSE.equals(source.opt("hittable")))return null;
        return new JSONObject().put("kind","battle_smart").put("generation",source.optLong("generation"))
                .put("displayEpoch",source.optLong("displayEpoch",-1))
                .put("hitSamples",Math.max(0,Math.min(32,source.optInt("hitSamples"))))
                .put("targetRole",role(source.optString("targetRole"))).put("hittable",false)
                .put("slotMatches",source.optBoolean("slotMatches"))
                .put("centreOwner",relation(source.optString("centreOwner")))
                .put("lastReportedOwner",relation(source.optString("lastReportedOwner")))
                .put("centreComponents",LimbusShopOcclusionEvidence.componentTypes(source.optJSONArray("centreComponents")));
    }
}
