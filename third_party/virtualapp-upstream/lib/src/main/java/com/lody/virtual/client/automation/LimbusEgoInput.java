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
    private static boolean known(JSONObject row) {
        return row!=null&&row.optBoolean("availabilityKnown",row.optBoolean("known"))&&row.opt("available") instanceof Boolean;
    }
    // A solo decision is never permission to hit an ally. Recheck the full
    // roster at preview, confirmation and dispatch, including assistant units.
    private static boolean needsSolo(JSONObject rule,String actual,JSONObject mode) {
        if(rule.optBoolean("soloOnly"))return true;
        if(!Boolean.TRUE.equals(rule.opt("soloUnstable")))return false;
        if("UnstableOverclock".equals(actual))return true;
        // A stable corrosion may be tagged indiscriminate, too. A solo fallback
        // never changes the policy for a targeted, ally-safe cast in a group.
        return "StableOverclock".equals(actual)&&!rule.optBoolean("allowFriendlyFire")&&
            (mode==null||!Boolean.FALSE.equals(mode.opt("friendlyFire"))||
             !mode.optBoolean("friendlyFireKnown",mode.optBoolean("known")));
    }
    private static boolean soloReady(JSONObject mode,JSONObject rule) {
        if(mode==null||!Boolean.TRUE.equals(mode.opt("confirmedSolo")))return false;
        if(!rule.optBoolean("soloOnly"))return Boolean.TRUE.equals(rule.opt("soloUnstable"));
        return (rule.optInt("ego")==20211&&rule.optInt("identity")==10212||
            rule.optInt("identity")==10415&&rule.optInt("ego")/100==204&&rule.optBoolean("soloUnstable"))&&
            "StableOverclock".equals(rule.optString("mode"))&&Boolean.TRUE.equals(mode.opt("confirmedSolo"))&&
            !rule.optBoolean("allowFriendlyFire")&&
            !rule.optBoolean("allowUnstableOverclock")&&!rule.optBoolean("ignoreSanityThreshold")&&
            rule.optInt("minSanityAfter",-1)>=0;
    }
    // Never infer a loan from a negative resource test alone. The same sin
    // action must be able to equip the base form and the game must predict
    // unstable corrosion. An enabled card and matching preview are still
    // checked by the input dispatcher, including a fresh solo observation.
    private static boolean canBorrowSolo(JSONObject candidate,JSONObject over,JSONObject rule) {
        JSONObject normal=candidate.optJSONObject("awakening");
        return Boolean.TRUE.equals(rule.opt("soloUnstable"))&&soloReady(over,rule)&&
            Boolean.TRUE.equals(over.opt("predictedUnstable"))&&Boolean.FALSE.equals(over.opt("stable"))&&
            Boolean.FALSE.equals(over.opt("resourceAvailable"))&&known(normal)&&
            Boolean.TRUE.equals(normal.opt("resourceAvailable"))&&Boolean.TRUE.equals(normal.opt("canEquip"))&&
            Boolean.TRUE.equals(normal.opt("available"));
    }
    private static String check(JSONObject mode,JSONObject rule,String wanted,boolean borrowed) {
        if(!known(mode))return "Unknown";
        boolean sanity=rule.optBoolean("ignoreSanityThreshold"),friendly=rule.optBoolean("allowFriendlyFire");
        if(needsSolo(rule,wanted,mode)) {
            if(!soloReady(mode,rule))return "Policy";
            if("StableOverclock".equals(wanted)) {
                if(!Boolean.TRUE.equals(mode.opt("stable")))return "Policy";
            } else if(!"UnstableOverclock".equals(wanted)||!Boolean.TRUE.equals(rule.opt("soloUnstable"))||
                (!borrowed&&!Boolean.TRUE.equals(mode.opt("unstableAvailable"))))return "Policy";
            friendly=true; // count including assistants was exactly one
        }
        if(!sanity&&(!mode.optBoolean("sanityKnown",mode.optBoolean("known"))||!(mode.opt("sanityAfter") instanceof Number)) ||
           !friendly&&(!mode.optBoolean("friendlyFireKnown",mode.optBoolean("known"))||!(mode.opt("friendlyFire") instanceof Boolean)))return "Unknown";
        return passesPolicy(mode,rule.optInt("minSanityAfter"),sanity,friendly)?wanted:"Policy";
    }
    // A summoned assistant can invalidate a solo overclock after the first turn.
    // Re-evaluate the ordinary card, never relax the safety test on the original.
    private static String saferForm(JSONObject candidate,JSONObject rule,String previous) {
        if(!"SafeAwakening".equals(rule.optString("shortage"))||rule.optBoolean("soloOnly"))return previous;
        JSONObject base=candidate.optJSONObject("awakening");
        if(!known(base)||!Boolean.TRUE.equals(base.opt("available"))||
           !Boolean.TRUE.equals(base.opt("canEquip"))||!Boolean.TRUE.equals(base.opt("resourceAvailable"))||
           !base.optBoolean("friendlyFireKnown",base.optBoolean("known"))||
           !Boolean.FALSE.equals(base.opt("friendlyFire")))return previous;
        return "Awakening".equals(check(base,rule,"Awakening",false))?"Awakening":previous;
    }
    // One decision for planning, live card and DOWN. Only a positive game prediction can authorize unstable.
    public static String resolveMode(JSONObject candidate,JSONObject rule) {
        if(candidate==null||rule==null)return "Unknown";
        if("StableOverclock".equals(rule.optString("mode"))) {
            JSONObject over=candidate.optJSONObject("overclock");
            if(!known(over))return "Unknown";
            if(over.optBoolean("available")) {
                String result=check(over,rule,"StableOverclock",false);
                if("Policy".equals(result)&&!rule.optBoolean("allowFriendlyFire")&&
                   over.optBoolean("friendlyFireKnown",over.optBoolean("known"))&&
                   Boolean.TRUE.equals(over.opt("friendlyFire"))&&!soloReady(over,rule))
                    return saferForm(candidate,rule,result);
                return result;
            }
            if(canBorrowSolo(candidate,over,rule))return check(over,rule,"UnstableOverclock",true);
            if(Boolean.TRUE.equals(over.opt("unstableAvailable"))&&
                (Boolean.TRUE.equals(rule.opt("soloUnstable"))&&soloReady(over,rule)||
                 !rule.optBoolean("soloUnstable")&&rule.optBoolean("allowUnstableOverclock")&&rule.optBoolean("allowFriendlyFire")))
                return check(over,rule,"UnstableOverclock",false);
            if(!over.optBoolean("unstableAvailable")&&!Boolean.FALSE.equals(over.opt("resourceAvailable")))return "Unavailable";
            if(!"Awakening".equals(rule.optString("shortage")))return saferForm(candidate,rule,"Shortage");
        } else if(!"Awakening".equals(rule.optString("mode","Awakening")))return "Unavailable";
        JSONObject awake=candidate.optJSONObject("awakening");
        if(!known(awake))return "Unknown";
        if(!awake.optBoolean("available"))return Boolean.FALSE.equals(awake.opt("resourceAvailable"))?"Shortage":"Unavailable";
        return check(awake,rule,"Awakening",false);
    }
    public static boolean playable(String mode) {
        return "StableOverclock".equals(mode)||"UnstableOverclock".equals(mode)||"Awakening".equals(mode);
    }
    private static String requested(JSONObject intent,JSONObject rule) {
        String base=rule.optString("mode","Awakening"),actual=intent.optString("mode",base);
        if(base.equals(actual)&&("Awakening".equals(base)||"StableOverclock".equals(base)))return actual;
        if("StableOverclock".equals(base)&&(
            "UnstableOverclock".equals(actual)&&(Boolean.TRUE.equals(rule.opt("soloUnstable"))||rule.optBoolean("allowUnstableOverclock")&&rule.optBoolean("allowFriendlyFire")) ||
            "Awakening".equals(actual)&&("Awakening".equals(rule.optString("shortage"))||
            "SafeAwakening".equals(rule.optString("shortage"))&&!rule.optBoolean("soloOnly"))))return actual;
        return "";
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
    public static boolean ordinaryPreview(JSONObject choice) {
        return choice!=null&&Boolean.TRUE.equals(choice.opt("equipReady"))&&
            Boolean.FALSE.equals(choice.opt("previewOverclock"))&&
            ("Awakening".equals(choice.optString("mode"))||"Unknown".equals(choice.optString("mode")));
    }
    public static boolean previewMatches(JSONObject choice,String mode) {
        if(choice==null||!choice.optBoolean("equipReady"))return false;
        String actual=choice.optString("mode");
        if(!actual.isEmpty()&&!actual.equals("Unknown"))return actual.equals(mode);
        // Before equipping, Unity keeps SKILL_TYPE at its unassigned value. The
        // preview's explicit overclock switch still identifies the intended form.
        return choice.has("previewOverclock")&&
            (mode.equals("Awakening")&&!choice.optBoolean("previewOverclock")||
             (mode.equals("StableOverclock")||mode.equals("UnstableOverclock"))&&choice.optBoolean("previewOverclock"));
    }
    // START and a successful UP prove neither which skill was selected nor whether
    // the rest of the hand survived equipping the card. Only fall back if every
    // original action still selects its original skill and the model agrees.
    public static boolean originalHand(JSONObject intent,JSONObject ego,JSONObject rule) {
        if(intent==null||ego==null||rule==null||ego.optBoolean("open")||!ego.optBoolean("encounterKnown")||
                ego.optBoolean("focused",true))return false;
        int action=intent.optInt("action");
        JSONObject slot=single(ego.optJSONArray("slots"),"action",action);
        if(slot==null||isForcedSlot(slot)||slot.optInt("identity")!=rule.optInt("identity")||
                slot.optInt("selected",-1)!=0||slot.optInt("selectedSkill")<=0)return false;
        JSONArray saved=intent.optJSONArray("chain"),live=ego.optJSONArray("chain");
        if(saved==null||live==null||saved.length()==0||saved.length()!=live.length()||saved.length()>64)return false;
        boolean found=false;
        for(int i=0;i<saved.length();i++){
            JSONObject prior=saved.optJSONObject(i),now=live.optJSONObject(i);
            if(prior==null||now==null||prior.optInt("action")==0||prior.optInt("action")!=now.optInt("action"))return false;
            int control=prior.optInt("selectedControl");
            if(control==0||now.optInt("selectedControl")!=control)return false;
            JSONObject old=single(prior.optJSONArray("choices"),"control",control);
            JSONObject current=single(now.optJSONArray("choices"),"control",control);
            if(old==null||current==null||old.optInt("skill")<=0||current.optInt("skill")!=old.optInt("skill"))return false;
            if(now.optInt("action")==action){
                if(found||slot.optInt("selectedSkill")!=current.optInt("skill"))return false;
                found=true;
            }
        }
        return found;
    }
    // Some clients expose a generic corrosion type after equipping. Require a confirmed
    // preview and the distinct live skill ids. A delivered hold or id suffix is not proof.
    private static boolean provenForm(JSONObject intent,JSONObject slot,JSONObject rule,JSONObject card,String actual) {
        if(card==null||!card.optBoolean("equippedKnown")||!card.optBoolean("equipped")||
           !intent.optBoolean("confirmDelivered")||!actual.equals(intent.optString("confirmedPreview"))||
           !("confirming".equals(intent.optString("phase"))||"chaining".equals(intent.optString("phase")))||
           slot.optInt("identity")!=rule.optInt("identity")||slot.optInt("action")!=intent.optInt("action")||
           card.optInt("id")!=rule.optInt("ego")||card.optInt("equippedSlot")==0)return false;
        int awake=card.optInt("awakeId"),erosion=card.optInt("erosionId"),skill=card.optInt("equippedSkill");
        if(awake<=0||erosion<=0||awake==erosion||skill<=0)return false;
        if(!actual.equals(card.optString("equippedMode"))&&!"Unknown".equals(card.optString("equippedMode")))return false;
        if(slot.optInt("selected")!=0&&(slot.optInt("selected")!=rule.optInt("ego")||
           slot.optInt("selectedSkill")!=skill||(!actual.equals(slot.optString("mode"))&&!"Unknown".equals(slot.optString("mode")))))return false;
        return actual.equals("Awakening")?skill==awake:
            (actual.equals("StableOverclock")||actual.equals("UnstableOverclock"))&&skill==erosion;
    }
    public static boolean selectedAsRequested(JSONObject intent,JSONObject slot,JSONObject rule) {
        if(intent==null||slot==null||rule==null||slot.optInt("selected")!=rule.optInt("ego"))return false;
        String actual=requested(intent,rule);
        if(actual.isEmpty())return false;
        if(actual.equals(slot.optString("mode")))return true;
        JSONObject card=single(slot.optJSONArray("candidates"),"id",rule.optInt("ego"));
        return provenForm(intent,slot,rule,card,actual);
    }
    /** The next live slot in the original ordinary-battle chain, with only the requested E.G.O replaced. */
    public static int nextSlot(JSONObject intent,JSONObject ego,JSONObject rule) {
        if(intent==null||ego==null||rule==null||ego.optBoolean("open"))return 0;
        String actual=requested(intent,rule);
        if(actual.isEmpty())return 0;
        JSONObject slot=single(ego.optJSONArray("slots"),"action",intent.optInt("action"));
        if(slot==null||slot.optInt("identity")!=rule.optInt("identity")||isForcedSlot(slot))return 0;
        String phase=intent.optString("phase");
        boolean restoring=phase.equals("restoring");
        JSONObject candidate=single(slot.optJSONArray("candidates"),"id",rule.optInt("ego"));
        if(!restoring&&(candidate==null||!candidate.optBoolean("equippedKnown")||!candidate.optBoolean("equipped")||
            !(candidate.optString("equippedMode").equals(actual)||provenForm(intent,slot,rule,candidate,actual))))return 0;
        boolean selected=selectedAsRequested(intent,slot,rule);
        if(!restoring&&!selected&&!actual.equals(resolveMode(candidate,rule))) {
            // Confirming an E.G.O can reserve its affinity resources before
            // the now-equipped skill is linked. The remaining stock is a
            // pre-equip gate, not evidence against that exact native slot.
            JSONObject mode=candidate.optJSONObject(actual.equals("Awakening")?"awakening":"overclock");
            if(!intent.optBoolean("confirmDelivered")||!(phase.equals("confirming")||phase.equals("chaining"))||
                candidate.optInt("equippedSlot")==0||candidate.optInt("equippedSkill")<=0||
                mode==null||!Boolean.FALSE.equals(mode.opt("available"))||!passesPolicy(mode,rule.optInt("minSanityAfter"),
                    rule.optBoolean("ignoreSanityThreshold"),rule.optBoolean("allowFriendlyFire")||
                        needsSolo(rule,actual,mode)&&soloReady(mode,rule)))return 0;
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
            if(prior.optInt("replacement")!=0){
                // Saved before opening the card, re-read on the decision frame
                // and again at DOWN. Never substitute for the E.G.O itself.
                if(!selected||restoring||now.optInt("action")==intent.optInt("action"))return 0;
                control=prior.optInt("replacement");
                JSONObject known=single(prior.optJSONArray("choices"),"control",control);
                JSONObject other=single(now.optJSONArray("choices"),"control",control);
                if(known==null||other==null||!known.optBoolean("ordinaryAttack")||!other.optBoolean("ordinaryAttack")||
                   known.optInt("skill")<=0||known.optInt("skill")!=other.optInt("skill"))return 0;
            }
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
        if((rule.optBoolean("soloOnly")||rule.optBoolean("soloUnstable"))&&
           !purpose.equals("battle_ego_restore")&&!"restoring".equals(intent.optString("phase"))) {
            JSONObject current=single(ego.optJSONArray("slots"),"action",intent.optInt("action"));
            JSONObject card=current==null?null:single(current.optJSONArray("candidates"),"id",rule.optInt("ego"));
            JSONObject mode=card==null?null:card.optJSONObject("overclock");
            if(needsSolo(rule,requested(intent,rule),mode)&&
               (current==null||current.optInt("identity")!=rule.optInt("identity")||!soloReady(mode,rule)))return false;
        }
        int control=request.optInt("control"),hold=request.optInt("holdMs");
        String actual=requested(intent,rule);
        if(actual.isEmpty())return false;
        if(purpose.equals("battle_ego_slot"))return hold==0&&control!=0&&control==nextSlot(intent,ego,rule);
        JSONObject owner=single(ego.optJSONArray("slots"),"action",intent.optInt("action"));
        boolean forced=owner!=null&&owner.optInt("identity")==rule.optInt("identity")&&isForcedSlot(owner);
        if(purpose.equals("battle_ego_open")) {
            return !forced&&!ego.optBoolean("open")&&owner!=null&&owner.optInt("identity")==rule.optInt("identity")&&
                owner.optInt("portrait")==control&&owner.optInt("selected")==0&&hold>=200&&hold==owner.optInt("holdMs")&&
                actual.equals(resolveMode(single(owner.optJSONArray("candidates"),"id",rule.optInt("ego")),rule));
        }
        if(purpose.equals("battle_ego_confirm")) {
            JSONObject choice=single(ego.optJSONArray("choices"),"control",control);
            return !forced&&hold==0&&ego.optBoolean("open")&&choice!=null&&choice.optInt("action")==intent.optInt("action")&&
                choice.optInt("ego")==rule.optInt("ego")&&choice.optBoolean("equipReady")&&
                previewMatches(choice,actual)&&actual.equals(resolveMode(choice,rule));
        }
        if(purpose.equals("battle_ego_select")) {
            JSONObject choice=single(ego.optJSONArray("choices"),"control",control);
            return !forced&&ego.optBoolean("open")&&choice!=null&&choice.optInt("action")==intent.optInt("action")&&
                choice.optInt("ego")==rule.optInt("ego")&&actual.equals(resolveMode(choice,rule))&&
                 (!intent.optBoolean("repeatHold")||ordinaryPreview(choice))&&
                (!actual.equals("Awakening")?hold>=200&&hold==choice.optInt("holdMs"):hold==0);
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
