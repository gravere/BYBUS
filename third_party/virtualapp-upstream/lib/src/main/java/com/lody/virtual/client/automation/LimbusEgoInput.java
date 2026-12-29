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
    private static boolean sanityAllowed(JSONObject mode,int minSanityAfter,boolean ignoreSanityThreshold) {
        return ignoreSanityThreshold||(mode.optBoolean("sanityKnown",mode.optBoolean("known"))&&
            mode.opt("sanityAfter") instanceof Number&&mode.optInt("sanityAfter")>=minSanityAfter);
    }
    private static boolean passesPolicy(JSONObject mode,int minSanityAfter,boolean ignoreSanityThreshold,boolean allowFriendlyFire) {
        return mode!=null&&mode.optBoolean("availabilityKnown",mode.optBoolean("known"))&&
            sanityAllowed(mode,minSanityAfter,ignoreSanityThreshold)&&
            (allowFriendlyFire||(mode.optBoolean("friendlyFireKnown",mode.optBoolean("known"))&&
                Boolean.FALSE.equals(mode.opt("friendlyFire"))));
    }
    // A display handoff may cancel a hold after DOWN. Use the same live evidence
    // at planning and dispatch. Never repeat a hold on an overclock preview.
    public static String interruptedCard(JSONObject intent,JSONObject ego,JSONObject rule,JSONObject choice) {
        int control=intent.optInt("interruptedControl"),action=intent.optInt("action");
        if(control==0||action==0||choice==null||!Boolean.TRUE.equals(ego.opt("open"))||
            choice.optInt("control")!=control||choice.optInt("action")!=action||choice.optInt("ego")!=rule.optInt("ego")||
            single(ego.optJSONArray("choices"),"control",control)!=choice)return "";
        JSONObject owner=single(ego.optJSONArray("slots"),"action",action);
        if(owner==null||owner.optInt("identity")!=rule.optInt("identity")||owner.optInt("selected",-1)!=0||
            isForcedSlot(owner))return "";
        JSONObject card=single(owner.optJSONArray("candidates"),"id",rule.optInt("ego"));
        String wanted=requested(intent,rule);
        if(card==null||!Boolean.TRUE.equals(card.opt("equippedKnown"))||!Boolean.FALSE.equals(card.opt("equipped"))||
            !playable(wanted)||!wanted.equals(resolveMode(choice,rule)))return "";
        if(previewMatches(choice,wanted))return "confirm";
        if(!"Awakening".equals(wanted)&&ordinaryPreview(choice))return "hold";
        if(!Boolean.FALSE.equals(choice.opt("equipReady"))||!(choice.opt("previewOverclock") instanceof Boolean))return "";
        if(choice.optBoolean("previewOverclock")) {
            String type=choice.optString("mode");
            return !"Awakening".equals(wanted)&&(wanted.equals(type)||"Unknown".equals(type))?"activate":"";
        }
        return "Awakening".equals(wanted)?"tap":"hold";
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
    // Retain the row in the sequence. Only an unchanged, positively inactive
    // non-owner may be passed over, including the guest's final pre-DOWN check.
    private static boolean sameInactive(JSONObject prior,JSONObject live,int owner) {
        int unit=prior.optInt("inactiveUnit"), action=prior.optInt("action");
        return unit!=0&&unit==live.optInt("inactiveUnit")&&action!=0&&action!=owner&&
            action==live.optInt("action")&&prior.optInt("selectedControl",-1)==0&&
            live.optInt("selectedControl",-1)==0&&!prior.has("replacement");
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
            if(sameInactive(prior,now,action))continue;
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
    /** A popup control, action id or identity can survive a reserve replacement.
     * Bind a modern cast to the actual unit; older intents had no unit witness. */
    public static boolean sameSlotOwner(JSONObject intent,JSONObject ego) {
        if(intent==null||ego==null)return false;
        if(!intent.optBoolean("strictSlotOwner"))return true;
        int action=intent.optInt("action"),unit=intent.optInt("slotOwnerUnit"),identity=intent.optInt("slotOwnerIdentity");
        JSONObject slot=single(ego.optJSONArray("slots"),"action",action);
        if(action==0||unit==0||identity<=0||slot==null||slot.optInt("identity")!=identity)return false;
        JSONObject chain=single(ego.optJSONArray("chain"),"action",action);
        int model=slot.optInt("unit"), observed=chain==null?0:chain.optInt("unit");
        return (model==0||model==unit)&&(observed==0||observed==unit)&&(model==unit||observed==unit);
    }
    public static boolean selectedAsRequested(JSONObject intent,JSONObject slot,JSONObject rule) {
        if(intent==null||slot==null||rule==null||slot.optInt("selected")!=rule.optInt("ego"))return false;
        String actual=requested(intent,rule);
        if(actual.isEmpty())return false;
        if(actual.equals(slot.optString("mode")))return true;
        JSONObject card=single(slot.optJSONArray("candidates"),"id",rule.optInt("ego"));
        return provenForm(intent,slot,rule,card,actual);
    }
    /** A component is only an address for one tap. The order belongs to the action and skill. */
    public static final class Link {
        public final int control,action,skill,row;
        public final String reason;
        private Link(int control,int action,int skill,int row,String reason) {
            this.control=control;this.action=action;this.skill=skill;this.row=row;this.reason=reason;
        }
    }
    private static final Link WAIT_FOR_FORM = new Link(0,0,0,0,"form");
    private static final Link COMPLETE = new Link(0,0,0,0,"linked");
    private static Link waitFor(int index,String reason) {
        return new Link(0,0,0,index+1,reason);
    }
    private static Link focusedLink(JSONObject intent,JSONObject card) {
        return new Link(card.optInt("equippedSlot"),intent.optInt("action"),card.optInt("equippedSkill"),0,"focused");
    }
    public static int nextSlot(JSONObject intent,JSONObject ego,JSONObject rule) {
        return nextLink(intent,ego,rule).control;
    }
    public static Link nextLink(JSONObject intent,JSONObject ego,JSONObject rule) {
        if(intent==null||ego==null||rule==null||ego.optBoolean("open")||!sameSlotOwner(intent,ego))return WAIT_FOR_FORM;
        String actual=requested(intent,rule);
        if(actual.isEmpty())return WAIT_FOR_FORM;
        JSONObject slot=single(ego.optJSONArray("slots"),"action",intent.optInt("action"));
        if(slot==null||slot.optInt("identity")!=rule.optInt("identity")||isForcedSlot(slot))return WAIT_FOR_FORM;
        String phase=intent.optString("phase");
        boolean restoring=phase.equals("restoring");
        JSONObject candidate=single(slot.optJSONArray("candidates"),"id",rule.optInt("ego"));
        if(!restoring&&(candidate==null||!candidate.optBoolean("equippedKnown")||!candidate.optBoolean("equipped")||
            !(candidate.optString("equippedMode").equals(actual)||provenForm(intent,slot,rule,candidate,actual))))return WAIT_FOR_FORM;
        boolean selected=selectedAsRequested(intent,slot,rule);
        if(!restoring&&!selected&&!actual.equals(resolveMode(candidate,rule))) {
            // Confirming an E.G.O can reserve its affinity resources before
            // the now-equipped skill is linked. The remaining stock is a
            // pre-equip gate, not evidence against that exact native slot.
            JSONObject mode=candidate.optJSONObject(actual.equals("Awakening")?"awakening":"overclock");
            if(reservedStable(intent,rule,ego,slot,candidate,mode) ||
               reservedSoloSlot(intent,rule,ego,slot,candidate,mode))return focusedLink(intent,candidate);
            if(!intent.optBoolean("confirmDelivered")||!(phase.equals("confirming")||phase.equals("chaining"))||
                candidate.optInt("equippedSlot")==0||candidate.optInt("equippedSkill")<=0||
                mode==null||!Boolean.FALSE.equals(mode.opt("available"))||!passesPolicy(mode,rule.optInt("minSanityAfter"),
                    rule.optBoolean("ignoreSanityThreshold"),rule.optBoolean("allowFriendlyFire")||
                        needsSolo(rule,actual,mode)&&soloReady(mode,rule)))return WAIT_FOR_FORM;
        }
        if(ego.optBoolean("focused"))return restoring||selected?COMPLETE:focusedLink(intent,candidate);
        JSONArray saved=intent.optJSONArray("chain"),live=ego.optJSONArray("chain");
        if(!ego.optBoolean("encounterKnown")||!Boolean.FALSE.equals(ego.opt("focused"))||
            saved==null||live==null||saved.length()==0||saved.length()!=live.length()||saved.length()>64)
            return waitFor(-1,"sequence");
        final int owner=intent.optInt("action");
        boolean ownerFound=false;
        // Validate the entire action sequence, including breaks. Do NOT require
        // every card view to survive the drawer animation. A later card may
        // still be moving while the first empty slot is already actionable.
        for(int i=0;i<live.length();i++) {
            JSONObject prior=saved.optJSONObject(i),now=live.optJSONObject(i);
            int id=now==null?0:now.optInt("action");
            if(prior==null||id==0||prior.optInt("action")!=id||single(live,"action",id)!=now||
                !(now.opt("selectedControl") instanceof Number)||
                prior.optInt("unit")!=now.optInt("unit"))return waitFor(i,"action");
            if(id==owner)ownerFound=true;
            if(prior.has("inactiveUnit")||now.has("inactiveUnit")||prior.optInt("selectedControl")==0) {
                if(!sameInactive(prior,now,owner))return waitFor(i,"inactive");
            }
        }
        if(!ownerFound)return waitFor(-1,"owner");
        for(int i=0;i<live.length();i++) {
            JSONObject prior=saved.optJSONObject(i),now=live.optJSONObject(i);
            if(now.has("inactiveUnit"))continue;
            final int id=now.optInt("action"),picked=now.optInt("selectedControl");
            final boolean cast=id==owner&&!restoring;
            if(cast&&selected) {
                // A collapsed E.G.O is no longer necessarily one of the two
                // exposed cards. The action model already proved its form.
                if(picked==0||slot.optInt("selectedSkill",candidate.optInt("equippedSkill"))!=candidate.optInt("equippedSkill"))
                    return waitFor(i,"ownerPending");
                continue;
            }
            if(!cast&&!restoring&&picked!=0)continue; // Preserve linked attacks, guards and other E.G.O.
            final int savedControl=prior.optInt("selectedControl");
            final int replacement=prior.optInt("replacement");
            if(replacement!=0) {
                JSONObject base=single(prior.optJSONArray("choices"),"control",savedControl);
                if(!selected||restoring||cast||base==null||base.optBoolean("defense"))
                    return waitFor(i,"replacement");
            }
            final int wanted=cast?candidate.optInt("equippedSlot"):replacement!=0?replacement:savedControl;
            final JSONObject original=single(prior.optJSONArray("choices"),"control",wanted);
            final int skill=cast?candidate.optInt("equippedSkill"):
                original!=null?original.optInt("skill"):replacement==0?prior.optInt("selectedSkill"):0;
            if(wanted==0||skill<=0)return waitFor(i,"savedSkill");
            if(!cast&&picked==0&&Boolean.FALSE.equals(now.opt("pointerReady")))return waitFor(i,"moving");
            JSONArray cards=now.optJSONArray("choices");
            JSONObject card=single(cards,"control",wanted);
            // For an ordinary re-created view use only a unique, identical
            // skill of the same kind in this action. Never rebind an E.G.O.
            if(!cast&&replacement==0&&(card==null||card.optInt("skill")!=skill)) {
                JSONObject match=single(cards,"skill",skill);
                boolean sameKind=match!=null&&original!=null&&(
                    original.optBoolean("ordinaryAttack")&&match.optBoolean("ordinaryAttack")||
                    original.optBoolean("defense")&&match.optBoolean("defense"));
                if(!sameKind||match.optInt("control")==wanted)return waitFor(i,"cardChanged");
                card=match;
            }
            if(card==null||card.optInt("skill")!=skill||card.optInt("control")==0||
                single(cards,"control",card.optInt("control"))!=card)return waitFor(i,"card");
            if(replacement!=0&&(original==null||!original.optBoolean("ordinaryAttack")||!card.optBoolean("ordinaryAttack")||
                card.optBoolean("defense")||original.optBoolean("defense")))return waitFor(i,"replacement");
            if(prior.optBoolean("guardRecovery")) {
                JSONObject base=single(prior.optJSONArray("choices"),"control",savedControl);
                if(replacement==0||base==null||!base.optBoolean("ordinaryAttack")||
                    !Boolean.FALSE.equals(prior.opt("guardEquipped"))||!now.optBoolean("guardEquipped")||
                    !now.optBoolean("pointerReady")||prior.optInt("unit")==0||
                    prior.optInt("displacedSkill")!=base.optInt("skill"))return waitFor(i,"guardChanged");
            }
            if(picked==card.optInt("control")) {
                if(cast)return waitFor(i,"modelPending");
                continue;
            }
            return new Link(card.optInt("control"),id,skill,i+1,cast?"cast":replacement!=0?"alternate":
                card.optInt("control")==wanted?"resume":"rebind");
        }
        return COMPLETE;
    }
    // The post-equip quote prices another cast. A previously confirmed solo
    // corrosion can now quote stable while the old ordinary attack is still
    // linked. Only reselect the exact equipped card on that unchanged hand.
    private static boolean reservedSoloSlot(JSONObject intent, JSONObject rule, JSONObject ego,
                                             JSONObject slot, JSONObject card, JSONObject mode) {
        if (!"UnstableOverclock".equals(requested(intent,rule)) || !rule.optBoolean("soloUnstable") ||
            !ego.optBoolean("encounterKnown") || !ego.optBoolean("focused") ||
            !Boolean.FALSE.equals(ego.opt("open")) || !soloReady(mode,rule) ||
            !mode.optBoolean("forecastOk") || !mode.optBoolean("stable") ||
            !Boolean.FALSE.equals(mode.opt("predictedUnstable")) || !mode.optBoolean("available") ||
            !"StableOverclock".equals(resolveMode(card,rule)) || intent.optInt("aimController")==0 ||
            intent.optInt("aimRound")<=0 || intent.optInt("linkedTap")!=0 ||
            slot.optInt("selected",-1)!=0 || slot.optInt("selectedSkill")<=0 ||
            !provenForm(intent,slot,rule,card,"UnstableOverclock"))return false;
        int action=slot.optInt("action");
        JSONObject before=single(intent.optJSONArray("chain"),"action",action);
        JSONObject live=single(ego.optJSONArray("chain"),"action",action);
        return before!=null && live!=null && live.optInt("unit")!=0 && before.optInt("unit")==live.optInt("unit") &&
            live.optInt("selectedControl")!=0 && live.optInt("selectedControl")!=card.optInt("equippedSlot") &&
            before.optInt("selectedControl")==live.optInt("selectedControl") &&
            before.optInt("selectedSkill")==slot.optInt("selectedSkill") &&
            live.optInt("selectedSkill")==slot.optInt("selectedSkill") &&
            (!intent.has("chainSent") || intent.optInt("chainSent")==card.optInt("equippedSlot"));
    }

    // A complete chain can still be the old P selection. A tap on an enemy
    // cannot replace the player's card. Check again at DOWN as well.
    public static boolean ordinaryStillSelected(JSONObject intent,JSONObject slot) {
        return !"restoring".equals(intent.optString("phase")) && slot!=null &&
            slot.optInt("selected",-1)==0 && slot.optInt("selectedSkill")>0;
    }

    // The forecast for an additional cast may become unavailable when the
    // first one reserves its stock. Never use it to re-price an equipped card.
    // The exact confirmed preview, slot and live stable safety are still required.
    private static boolean reservedStable(JSONObject intent, JSONObject rule, JSONObject ego,
                                          JSONObject slot, JSONObject card, JSONObject mode) {
        if (rule.optBoolean("soloOnly") || !rule.optBoolean("soloUnstable") ||
            !"StableOverclock".equals(requested(intent,rule)) ||
            !Boolean.TRUE.equals(intent.opt("safeStablePreview")) ||
            !Boolean.TRUE.equals(ego.opt("focused")) || !Boolean.FALSE.equals(ego.opt("open")) ||
            slot==null || slot.optInt("selected",-1)!=0 || isForcedSlot(slot) ||
            !provenForm(intent,slot,rule,card,"StableOverclock") ||
            (intent.has("chainSent") && intent.optInt("chainSent")!=card.optInt("equippedSlot")) ||
            mode==null || !Boolean.FALSE.equals(mode.opt("available")) ||
            !Boolean.TRUE.equals(mode.opt("friendlyFireKnown")) ||
            !Boolean.FALSE.equals(mode.opt("stableTeamKill"))) return false;
        return sanityAllowed(mode,rule.optInt("minSanityAfter"),rule.optBoolean("ignoreSanityThreshold"));
    }
    private static boolean reservedLink(String purpose,JSONObject intent, JSONObject rule, JSONObject ego,
                                         JSONObject slot, JSONObject card, JSONObject mode) {
        if (!("battle_ego_slot".equals(purpose)||"battle_ego_target".equals(purpose)) ||
            !"chaining".equals(intent.optString("phase")) ||
            !reservedStable(intent,rule,ego,slot,card,mode) ||
            intent.optInt("chainSent")!=card.optInt("equippedSlot"))return false;
        // Don't infer slot delivery from dispatch. The target requires its own receipt.
        return "battle_ego_target".equals(purpose) ?
            intent.optInt("linkedTap")==card.optInt("equippedSlot") : !intent.has("linkedTap");
    }

    // While drawing an arrow the old BattleActionModel is detached. It is not
    // possible to ask that model for a second friendly-fire forecast. Only finish
    // the exact already-confirmed safe cast, never select a card, change its
    // form, repeat the slot tap or infer a solo battle from a missing model.
    private static boolean pendingEnemyAim(String purpose,JSONObject intent,JSONObject rule,
            JSONObject battle,JSONObject ego,JSONObject slot,JSONObject card,JSONObject mode) {
        if (!"battle_ego_target".equals(purpose) || rule.optBoolean("soloOnly") ||
            !rule.optBoolean("soloUnstable") || !"StableOverclock".equals(requested(intent,rule)) ||
            !Boolean.TRUE.equals(intent.opt("safeStablePreview")) || !"chaining".equals(intent.optString("phase")) ||
            intent.optInt("aimController")==0 || intent.optInt("aimController")!=battle.optInt("controllerId") ||
            intent.optInt("aimRound")<=0 || intent.optInt("aimRound")!=battle.optInt("round") ||
            !Boolean.TRUE.equals(ego.opt("encounterKnown")) || !Boolean.TRUE.equals(ego.opt("focused")) ||
            !Boolean.FALSE.equals(ego.opt("open")) || !Boolean.FALSE.equals(battle.opt("selectedAll")) ||
            slot==null || slot.optInt("selected",-1)!=0 || slot.optInt("selectedSkill",-1)!=0 ||
            isForcedSlot(slot) || !provenForm(intent,slot,rule,card,"StableOverclock") ||
            intent.optInt("linkAction")!=slot.optInt("action") || intent.optInt("linkSkill")!=card.optInt("equippedSkill") ||
            intent.optInt("linkedTap")!=card.optInt("equippedSlot") || intent.optInt("chainSent")!=card.optInt("equippedSlot") ||
            intent.optLong("linkedAt")<=0 || mode==null || !Boolean.TRUE.equals(mode.opt("missingAction")) ||
            !Boolean.FALSE.equals(mode.opt("friendlyFireKnown")) || mode.has("friendlyFire") || mode.has("stableTeamKill") ||
            !Boolean.TRUE.equals(mode.opt("availabilityKnown")) || !Boolean.TRUE.equals(mode.opt("stable")) ||
            !Boolean.TRUE.equals(mode.opt("forecastOk")) || !Boolean.FALSE.equals(mode.opt("predictedUnstable")) ||
            !Boolean.FALSE.equals(mode.opt("unstableAvailable"))) return false;
        return sanityAllowed(mode,rule.optInt("minSanityAfter"),rule.optBoolean("ignoreSanityThreshold"));
    }

    // MD8 Line 2 has one Sign of Roses core. Its enemy action slots are
    // attached to the Signpost (BODY, 102601) or Flesh (HEAD, 102602).
    // Never infer a part from slot order, an icon, a translated name or HP.
    public static boolean observeRoseParts(JSONObject task) {
        JSONObject team=task==null?null:task.optJSONObject("rabbitLineup");
        return team!=null&&"Rabbit".equals(task.optString("mirrorGuide"))&&
            team.optInt("stage")==2067035&&team.optInt("verified")==1;
    }
    public static final int ROSE_FLESH=102602;
    public static boolean rosePair(JSONArray targets) {
        if(targets==null||targets.length()<2||targets.length()>64)return false;
        boolean sign=false,flesh=false;
        for(int i=0;i<targets.length();i++) {
            JSONObject t=targets.optJSONObject(i);
            if(t==null||t.optInt("action")==0||t.optInt("control")==0)return false;
            int type=t.optInt("enemyUnit");
            if(type==102601)sign=true;
            else if(type==ROSE_FLESH)flesh=true;
            // The flower can contribute another target after the loading turn.
            // It never qualifies for either part. Reject unbound target rows.
            else if(type<=0)return false;
        }
        return sign&&flesh;
    }

    // A pointer-up receipt can precede the focused picker becoming interactive.
    // Only relink an already equipped, confirmed action that still has no model.
    // Awakenings can replace their original skill (e.g. a loaded shot). Require
    // the observed equipped form AND the exact skill of our delivered slot tap.
    // A reserved cast can report "unavailable" after confirmation. Re-link
    // only the already equipped action, never re-open or pay for a second cast.
    private static boolean confirmedSoloCorrosion(JSONObject intent,JSONObject slot,JSONObject rule,JSONObject card) {
        JSONObject mode=card==null?null:card.optJSONObject("overclock");
        return mode!=null&&"UnstableOverclock".equals(requested(intent,rule))&&
            rule.optBoolean("soloUnstable")&&soloReady(mode,rule)&&
            mode.optBoolean("forecastOk")&&Boolean.TRUE.equals(mode.opt("predictedUnstable"))&&
            Boolean.FALSE.equals(mode.opt("stable"))&&Boolean.TRUE.equals(mode.opt("missingAction"))&&
            passesPolicy(mode,rule.optInt("minSanityAfter"),rule.optBoolean("ignoreSanityThreshold"),true)&&
            provenForm(intent,slot,rule,card,"UnstableOverclock");
    }

    /** Verify both logical ends before resolving their screen-space centres. */
    public static boolean canLinkSlots(JSONObject frame,JSONObject intent,JSONObject rule,int source,int destination) {
        JSONObject battle=frame.optJSONObject("battle");
        JSONObject ego=battle==null?null:battle.optJSONObject("ego");
        if(ego==null||intent==null||rule==null||source==0||destination==0||source==destination||
            frame.optBoolean("truncated")||frame.optBoolean("touchActive")||frame.optBoolean("displayTransition")||
            !battle.optBoolean("active")||!battle.optBoolean("turnKnown")||!Boolean.FALSE.equals(battle.opt("selectedAll"))||
            battle.optInt("controllerId")==0||battle.optInt("controllerId")!=intent.optInt("aimController")||
            battle.optInt("round")<1||battle.optInt("round")!=intent.optInt("aimRound")||
            !ego.optBoolean("encounterKnown")||!ego.optBoolean("focused")||!Boolean.FALSE.equals(ego.opt("open"))||
            !intent.optBoolean("confirmDelivered")||!"chaining".equals(intent.optString("phase"))||
            source!=intent.optInt("chainSent")||intent.optInt("action")==0||intent.optInt("action")!=intent.optInt("linkAction")||
            intent.optInt("target")==0||intent.optBoolean("guideRose"))return false;
        JSONObject slot=single(ego.optJSONArray("slots"),"action",intent.optInt("action"));
        if(slot==null||slot.optInt("identity")!=rule.optInt("identity")||isForcedSlot(slot)||
            slot.optInt("selected",-1)!=0||slot.optInt("selectedSkill",-1)!=0)return false;
        JSONObject card=single(slot.optJSONArray("candidates"),"id",rule.optInt("ego"));
        String actual=requested(intent,rule);
        if(card==null||actual.isEmpty()||!actual.equals(intent.optString("confirmedPreview"))||
           !card.optBoolean("equippedKnown")||!card.optBoolean("equipped")||
           card.optInt("equippedSlot")!=source||card.optInt("equippedSkill")<=0||
           card.optInt("equippedSkill")!=intent.optInt("linkSkill")||
           ("UnstableOverclock".equals(actual)&&!confirmedSoloCorrosion(intent,slot,rule,card)))return false;
        Link link=nextLink(intent,ego,rule);
        if(!"focused".equals(link.reason)||link.control!=source||link.skill!=intent.optInt("linkSkill"))return false;
        JSONArray targets=battle.optJSONArray("defenseTargets");
        JSONObject enemy=single(targets,"action",intent.optInt("target"));
        return enemy!=null&&enemy.optInt("control")==destination&&single(targets,"control",destination)==enemy;
    }

    // Caller has already matched the task, controller, round, action and skill.
    // Recompute both centres from this capture only. No pixel offsets from a
    // previous frame or arbitrary coordinates from the request are accepted.
    public static JSONObject linkEndpoint(JSONObject frame,JSONObject request) {
        int source=request.optInt("control"),end=request.optInt("slotEnd");
        if(source==0||end==0||source==end||!"battle_ego_slot".equals(request.optString("purpose"))||
            frame.optInt("hitTestTarget")!=source||frame.optInt("hitTestEnd")!=end||
            frame.optBoolean("truncated")||frame.optBoolean("touchActive")||frame.optBoolean("displayTransition"))return null;
        JSONArray controls=frame.optJSONArray("controls");
        JSONObject first=single(controls,"id",source),last=single(controls,"id",end);
        if(first==null||last==null||!"battle_ego_slot".equals(first.optString("role"))||
            !"battle_defense_target".equals(last.optString("role")))return null;
        for(JSONObject c:new JSONObject[]{first,last}) {
            double x=c.optDouble("x"),y=c.optDouble("y");
            if(!c.optBoolean("enabled")||!c.optBoolean("located")||!c.optBoolean("centered")||!c.optBoolean("hittable")||
                !(x>=0&&y>=0&&x<frame.optInt("width")&&y<frame.optInt("height")))return null;
        }
        return first.optDouble("x")==last.optDouble("x")&&first.optDouble("y")==last.optDouble("y")?null:last;
    }

    public static boolean sameUnlinkedAim(JSONObject frame, JSONObject intent, JSONObject rule, int control) {
        JSONObject battle=frame.optJSONObject("battle");
        JSONObject ego=battle==null?null:battle.optJSONObject("ego");
        if(ego==null||control==0||intent.optInt("aimControl")!=control||
            !intent.optBoolean("targetSent")||intent.optLong("targetAt")<=0||
            frame.optBoolean("truncated")||frame.optBoolean("displayTransition")||frame.optBoolean("touchActive")||
            !"chaining".equals(intent.optString("phase"))||!intent.optBoolean("confirmDelivered")||
            !battle.optBoolean("active")||!battle.optBoolean("turnKnown")||!Boolean.FALSE.equals(battle.opt("selectedAll"))||
            intent.optInt("aimController")==0||battle.optInt("controllerId")!=intent.optInt("aimController")||
            intent.optInt("aimRound")<1||battle.optInt("round")!=intent.optInt("aimRound")||
            !ego.optBoolean("encounterKnown")||!ego.optBoolean("focused")||!Boolean.FALSE.equals(ego.opt("open")))return false;
        int action=intent.optInt("action"),link=intent.optInt("linkedTap"),skill=intent.optInt("linkSkill");
        if(action==0||action!=intent.optInt("linkAction")||link==0||link!=intent.optInt("chainSent")||
            skill<=0||intent.optLong("linkedAt")<=0||intent.optLong("linkedAt")>intent.optLong("targetAt")||
            (intent.optLong("linkedAt")==intent.optLong("targetAt")&&intent.optInt("slotEnd")!=control))return false;
        JSONObject slot=single(ego.optJSONArray("slots"),"action",action);
        if(slot==null||slot.optInt("identity")!=rule.optInt("identity")||isForcedSlot(slot)||
            slot.optInt("selected",-1)!=0||slot.optInt("selectedSkill",-1)!=0)return false;
        JSONObject card=single(slot.optJSONArray("candidates"),"id",rule.optInt("ego"));
        JSONObject over=card==null?null:card.optJSONObject("overclock");
        if(over==null||!Boolean.TRUE.equals(over.opt("missingAction"))||!card.optBoolean("equippedKnown")||
            !card.optBoolean("equipped")||card.optInt("equippedSlot")!=link||card.optInt("equippedSkill")!=skill)return false;
        String mode=requested(intent,rule);
        if(!mode.equals(intent.optString("confirmedPreview")))return false;
        if("Awakening".equals(mode)) {
            if(!mode.equals(card.optString("equippedMode"))||skill==card.optInt("erosionId"))return false;
        } else if("UnstableOverclock".equals(mode)) {
            if(!confirmedSoloCorrosion(intent,slot,rule,card))return false;
        } else if(!"StableOverclock".equals(mode)||!intent.optBoolean("safeStablePreview")||
                  !provenForm(intent,slot,rule,card,mode))return false;
        JSONArray targets=battle.optJSONArray("defenseTargets");
        JSONObject target=single(targets,"action",intent.optInt("target"));
        return target!=null&&intent.optInt("target")!=0&&target.optInt("action")==intent.optInt("aimAction")&&
               target.optInt("control")==control&&single(targets,"control",control)==target;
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
        if(intent==null||ego==null||rules==null||!sameSlotOwner(intent,ego))return false;
        JSONObject rule=rules.optJSONObject(intent.optInt("rule",-1));if(rule==null)return false;
        JSONObject freePick=task.optJSONObject("boughFreePick");
        if(freePick!=null && freePick.optInt("index",-1)==intent.optInt("rule",-2) &&
            ("battle_ego_open".equals(purpose)||"battle_ego_select".equals(purpose)||"battle_ego_confirm".equals(purpose))){
            JSONObject sapling=battle.optJSONObject("sapling");
            String scope=frame.optInt("pid")+"/"+battle.optInt("controllerId")+"/"+battle.optInt("round");
            if(sapling==null||!Boolean.TRUE.equals(sapling.opt("free"))||!scope.equals(freePick.optString("scope"))||
               rule.optInt("identity")!=freePick.optInt("who")||rule.optInt("ego")!=freePick.optInt("ego")||
               !"Awakening".equals(rule.optString("mode"))||rule.optBoolean("allowFriendlyFire"))return false;
        }
        if((rule.optBoolean("soloOnly")||rule.optBoolean("soloUnstable"))&&
           !purpose.equals("battle_ego_restore")&&!"restoring".equals(intent.optString("phase"))) {
            JSONObject current=single(ego.optJSONArray("slots"),"action",intent.optInt("action"));
            JSONObject card=current==null?null:single(current.optJSONArray("candidates"),"id",rule.optInt("ego"));
            JSONObject mode=card==null?null:card.optJSONObject("overclock");
            if(needsSolo(rule,requested(intent,rule),mode)&&
               (current==null||current.optInt("identity")!=rule.optInt("identity")||!soloReady(mode,rule))&&
               !reservedLink(purpose,intent,rule,ego,current,card,mode)&&
               !pendingEnemyAim(purpose,intent,rule,battle,ego,current,card,mode))return false;
        }
        int control=request.optInt("control"),hold=request.optInt("holdMs");
        String actual=requested(intent,rule);
        if(actual.isEmpty())return false;
        if((purpose.equals("battle_ego_slot")||purpose.equals("battle_ego_target")) &&
           intent.has("aimController") && (intent.optInt("aimController")!=battle.optInt("controllerId") ||
            intent.optInt("aimRound")!=battle.optInt("round")))return false;
        if(purpose.equals("battle_ego_slot")) {
            if(hold!=0||control==0)return false;
            int end=request.optInt("slotEnd");
            if(end!=intent.optInt("slotEnd")||end!=0&&!canLinkSlots(frame,intent,rule,control,end))return false;
            Link link=nextLink(intent,ego,rule);
            return control==link.control&&(!intent.has("linkAction")||
                intent.optInt("linkAction")==link.action&&intent.optInt("linkSkill")==link.skill);
        }
        JSONObject owner=single(ego.optJSONArray("slots"),"action",intent.optInt("action"));
        boolean forced=owner!=null&&owner.optInt("identity")==rule.optInt("identity")&&isForcedSlot(owner);
        if(purpose.equals("battle_ego_open")) {
            return !forced&&!ego.optBoolean("open")&&owner!=null&&owner.optInt("identity")==rule.optInt("identity")&&
                owner.optInt("portrait")==control&&owner.optInt("selected")==0&&hold>=200&&hold==owner.optInt("holdMs")&&
                actual.equals(resolveMode(single(owner.optJSONArray("candidates"),"id",rule.optInt("ego")),rule));
        }
        if(intent.has("recoveryGesture")&&(purpose.equals("battle_ego_confirm")||purpose.equals("battle_ego_select"))) {
            JSONObject choice=single(ego.optJSONArray("choices"),"control",control);
            String gesture=interruptedCard(intent,ego,rule,choice);
            if(forced||gesture.isEmpty()||!gesture.equals(intent.optString("recoveryGesture")))return false;
            if("activate".equals(gesture))return purpose.equals("battle_ego_select")&&hold==0;
            if("confirm".equals(gesture)!=purpose.equals("battle_ego_confirm"))return false;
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
            if(ordinaryStillSelected(intent,owner))return false;
            if(intent.optBoolean("aimRetried")&&!sameUnlinkedAim(frame,intent,rule,control))return false;
            JSONArray targets=battle.optJSONArray("defenseTargets");
            JSONObject target=single(targets,"action",intent.optInt("target"));
            if(intent.optBoolean("aimFlesh")&&(!observeRoseParts(task)||ego.optInt("theme")!=1109||
                rule.optInt("identity")!=10212||rule.optInt("ego")!=20211||
                !intent.optBoolean("guideRose")||!"chaining".equals(intent.optString("phase"))||
                !intent.optBoolean("confirmDelivered")||intent.optInt("chainSent")==0||
                intent.optInt("linkedTap")!=intent.optInt("chainSent")||
                !ego.optBoolean("focused")||ego.optBoolean("open")||owner==null||forced||
                owner.optInt("identity")!=10212||!rosePair(targets)||target==null||
                target.optInt("enemyUnit")!=ROSE_FLESH||single(targets,"control",control)!=target))return false;
            // The native registry only includes visible, targetable ENEMY actions.
            return target!=null&&control!=0&&target.optInt("action")!=0&&
                target.optInt("control")==control&&single(targets,"control",control)==target&&hold==0&&
                (intent.optString("phase").equals("selecting")||intent.optString("phase").equals("confirming")||intent.optString("phase").equals("chaining")||intent.optString("phase").equals("restoring"));
        }
        return false;
    }
}
