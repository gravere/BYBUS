package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** Recheck the current game observation at DOWN, after the host decision and raycast. */
public final class LimbusEgoInput {
    private LimbusEgoInput() {}
    private static JSONObject single(JSONArray rows,String key,int value) {
        JSONObject result=null;
        if(rows==null||rows.length()>64)return null;
        for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);
            if(row!=null&&row.optInt(key)==value){if(result!=null)return null;result=row;}}
        return result;
    }
    private static JSONObject candidateMode(JSONObject candidate,JSONObject rule) {
        return candidate==null?null:candidate.optJSONObject(rule.optString("mode").equals("StableOverclock")?"overclock":"awakening");
    }
    private static boolean usable(JSONObject candidate,JSONObject rule) {
        JSONObject mode=candidateMode(candidate,rule);
        return usableMode(mode,rule.optInt("minSanityAfter"),rule.optBoolean("ignoreSanityThreshold"),rule.optBoolean("allowFriendlyFire"));
    }
    public static boolean usableMode(JSONObject mode,int minSanityAfter,boolean ignoreSanityThreshold,boolean allowFriendlyFire) {
        return mode!=null&&mode.optBoolean("available")&&passesPolicy(mode,minSanityAfter,ignoreSanityThreshold,allowFriendlyFire);
    }
    /** Both game objects must positively report this exact action as forced. */
    public static boolean isForcedSlot(JSONObject slot) {
        return slot!=null&&Boolean.TRUE.equals(slot.opt("unitUncontrollable"))&&
            Boolean.TRUE.equals(slot.opt("portraitUncontrollable"));
    }
    private static boolean passesPolicy(JSONObject mode,int minSanityAfter,boolean ignoreSanityThreshold,boolean allowFriendlyFire) {
        return mode!=null&&mode.optBoolean("availabilityKnown",mode.optBoolean("known"))&&
            (ignoreSanityThreshold||(mode.optBoolean("sanityKnown",mode.optBoolean("known"))&&
                mode.opt("sanityAfter") instanceof Number&&mode.optInt("sanityAfter")>=minSanityAfter))&&
            (allowFriendlyFire||(mode.optBoolean("friendlyFireKnown",mode.optBoolean("known"))&&
                Boolean.FALSE.equals(mode.opt("friendlyFire"))));
    }
    public static boolean previewMatches(JSONObject choice,String mode) {
        if(choice==null||!choice.optBoolean("equipReady"))return false;
        String actual=choice.optString("mode");
        if(!actual.isEmpty()&&!actual.equals("Unknown"))return actual.equals(mode);
        // Before equipping, Unity keeps SKILL_TYPE at its unassigned value. The
        // preview's explicit overclock switch still identifies the intended form.
        return choice.has("previewOverclock")&&
            (mode.equals("Awakening")&&!choice.optBoolean("previewOverclock")||
             mode.equals("StableOverclock")&&choice.optBoolean("previewOverclock"));
    }
    /** The next live slot in the original ordinary-battle chain, with only the requested E.G.O replaced. */
    public static int nextSlot(JSONObject intent,JSONObject ego,JSONObject rule) {
        if(intent==null||ego==null||rule==null||ego.optBoolean("open"))return 0;
        JSONObject slot=single(ego.optJSONArray("slots"),"action",intent.optInt("action"));
        if(slot==null||slot.optInt("identity")!=rule.optInt("identity"))return 0;
        String phase=intent.optString("phase");
        boolean restoring=phase.equals("restoring");
        JSONObject candidate=single(slot.optJSONArray("candidates"),"id",rule.optInt("ego"));
        if(!restoring&&(candidate==null||!candidate.optBoolean("equippedKnown")||!candidate.optBoolean("equipped")||
            !candidate.optString("equippedMode").equals(rule.optString("mode"))))return 0;
        boolean selected=slot.optInt("selected")==rule.optInt("ego")&&slot.optString("mode").equals(rule.optString("mode"));
        if(!restoring&&!selected&&!usable(candidate,rule)) {
            // Confirming an E.G.O can reserve its affinity resources before
            // the now-equipped skill is linked. The remaining stock is a
            // pre-equip gate, not evidence against that exact native slot.
            JSONObject mode=candidateMode(candidate,rule);
            if(!intent.optBoolean("confirmDelivered")||!(phase.equals("confirming")||phase.equals("chaining"))||
                candidate.optInt("equippedSlot")<=0||candidate.optInt("equippedSkill")<=0||
                mode==null||!Boolean.FALSE.equals(mode.opt("available"))||!passesPolicy(mode,rule.optInt("minSanityAfter"),
                    rule.optBoolean("ignoreSanityThreshold"),rule.optBoolean("allowFriendlyFire")))return 0;
        }
        if(ego.optBoolean("focused"))return restoring||selected?0:candidate.optInt("equippedSlot");
        JSONArray saved=intent.optJSONArray("chain"),live=ego.optJSONArray("chain");
        if(!ego.optBoolean("encounterKnown")||saved==null||live==null||saved.length()==0||saved.length()!=live.length()||saved.length()>64)return 0;
        int next=0;
        for(int i=0;i<saved.length();i++) {
            JSONObject prior=saved.optJSONObject(i),now=live.optJSONObject(i);
            if(prior==null||now==null||prior.optInt("action")!=now.optInt("action"))return 0;
            int control=prior.optInt("selectedControl"),skill=0;
            JSONObject original=single(prior.optJSONArray("choices"),"control",control);
            if(original==null)return 0;
            skill=original.optInt("skill");
            if(!restoring&&now.optInt("action")==intent.optInt("action")){control=candidate.optInt("equippedSlot");skill=candidate.optInt("equippedSkill");}
            JSONObject choice=single(now.optJSONArray("choices"),"control",control);
            if(control==0||skill<=0||choice==null||choice.optInt("skill")!=skill)return 0;
            if(next==0&&now.optInt("selectedControl")!=control)next=control;
        }
        return next;
    }
    public static boolean allowed(JSONObject task,JSONObject frame,JSONObject request) {
        String purpose=request.optString("purpose");
        if(!purpose.startsWith("battle_ego_"))return true;
        JSONObject battle=frame.optJSONObject("battle"),options=task.optJSONObject("battleOptions");
        if(battle==null||options==null)return false;
        if(purpose.equals("battle_ego_speed"))return options.optBoolean("accelerateEgo")&&battle.optInt("egoAnimation")!=0&&
            battle.optInt("egoAnimation")==request.optInt("control")&&request.optInt("holdMs")==900;
        if(!battle.optBoolean("active")||!battle.optBoolean("turnKnown")||battle.optInt("controllerId")!=request.optInt("battleController")||
            battle.optInt("round")!=request.optInt("battleRound"))return false;
        JSONObject intent=task.optJSONObject("egoIntent"),ego=battle.optJSONObject("ego");
        JSONArray rules=options.optJSONArray("egoRules");
        if(intent==null||ego==null||rules==null)return false;
        JSONObject rule=rules.optJSONObject(intent.optInt("rule",-1));if(rule==null)return false;
        int control=request.optInt("control"),hold=request.optInt("holdMs");
        if(purpose.equals("battle_ego_slot"))return hold==0&&control!=0&&control==nextSlot(intent,ego,rule);
        JSONObject owner=single(ego.optJSONArray("slots"),"action",intent.optInt("action"));
        boolean forced=owner!=null&&owner.optInt("identity")==rule.optInt("identity")&&isForcedSlot(owner);
        if(purpose.equals("battle_ego_open")) {
            return !forced&&!ego.optBoolean("open")&&owner!=null&&owner.optInt("identity")==rule.optInt("identity")&&
                owner.optInt("portrait")==control&&owner.optInt("selected")==0&&hold>=200&&hold==owner.optInt("holdMs")&&
                usable(single(owner.optJSONArray("candidates"),"id",rule.optInt("ego")),rule);
        }
        if(purpose.equals("battle_ego_confirm")) {
            JSONObject choice=single(ego.optJSONArray("choices"),"control",control);
            return !forced&&hold==0&&ego.optBoolean("open")&&choice!=null&&choice.optInt("action")==intent.optInt("action")&&
                choice.optInt("ego")==rule.optInt("ego")&&choice.optBoolean("equipReady")&&
                previewMatches(choice,rule.optString("mode"))&&usable(choice,rule);
        }
        if(purpose.equals("battle_ego_select")) {
            JSONObject choice=single(ego.optJSONArray("choices"),"control",control);
            return !forced&&ego.optBoolean("open")&&choice!=null&&choice.optInt("action")==intent.optInt("action")&&
                choice.optInt("ego")==rule.optInt("ego")&&usable(choice,rule)&&
                (rule.optString("mode").equals("StableOverclock")?hold>=200&&hold==choice.optInt("holdMs"):hold==0);
        }
        if(purpose.equals("battle_ego_restore"))return control==intent.optInt("restore")&&hold==0&&intent.optString("phase").equals("restoring");
        if(purpose.equals("battle_ego_target")) {
            JSONObject target=single(battle.optJSONArray("defenseTargets"),"action",intent.optInt("target"));
            return target!=null&&target.optInt("control")==control&&hold==0&&
                (intent.optString("phase").equals("selecting")||intent.optString("phase").equals("confirming")||intent.optString("phase").equals("chaining")||intent.optString("phase").equals("restoring"));
        }
        return false;
    }
}
