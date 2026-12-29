// Optional, read-only E.G.O observations. Skills are equipped by ordinary pointer input only.
std::atomic<int32_t> battle_features{0},ego_animation_id{0};
std::mutex ego_rules_lock;
std::vector<int32_t> ego_requested_rules;
limbus_managed::Ref ego_animation;
// The full E.G.O selector hides/disables the normal operation layer. Bind its
// live action back to its controller instead of treating hidden UI as combat end.
void *ego_window_action() {
    if(!(battle_features.load()&1))return nullptr;
    auto panels=objects(api.klass("BattleUI.EGOSelectUIController"));Root hold(panels);void *action=nullptr;
    if(!hold.valid()||length(panels)>2)return nullptr;
    for(int i=0;i<length(panels);++i) {
        void *panel=element(panels,i);bool open=false;
        if(!panel||!visible(panel)||!get_bool(panel,"GetIsActiveUI",open)||!open)continue;
        void *candidate=get_ref(panel,"GetPortraitSlotSinActionModel","SinActionModel");
        if(!candidate||action)return nullptr;
        action=candidate;
    }
    return action;
}
bool ego_controller_owns(void *controller,void *action) {
    if(!controller||!action)return false;
    void *slots=list_field(controller,"_sinActionSlotList","BattleUI.Operation.NewOperationSinActionSlot");int32_t n=0;
    if(!get_int(slots,"get_Count",n)||n<1||n>64)return false;
    int matches=0;
    for(int32_t i=0;i<n;++i) {
        void *slot=formation_item(slots,i,"BattleUI.Operation.NewOperationSinActionSlot");
        if(slot&&get_ref(slot,"get_SinAction","SinActionModel")==action)++matches;
    }
    return matches==1;
}
bool ego_animating(void *view) {
    bool started=false,done=true,animated=false,ended=true;int32_t phase=0;
    void *stage=defense_stage();Root stage_root(stage);
    void *viewer=get_ref(view,"get_SkillsViewer","BattleSkillViewer");
    return view&&visible(view)&&bool_field(view,"_isStartView",started)&&started&&
        get_bool(view,"get_IsSkillEGOComplete",done)&&!done&&viewer&&
        get_bool(viewer,"get_IsAnimated",animated)&&animated&&get_bool(viewer,"get_IsEnd",ended)&&!ended&&
        stage_root.valid()&&api.value(api.method(api.object_class(stage),"get_Phase","","STAGE_PHASE",false,true),stage,phase)&&
        enum_is(phase,"STAGE_PHASE","RUN_BATTLE");
}
void refresh_ego_hold() {
    // Called on Unity's thread, including during a hold. Never retain an unrooted managed pointer.
    if(!(battle_features.load()&2)||!ego_animation||!ego_animating(ego_animation->get())) {
        ego_animation_id=0;ego_animation.reset();
    }
}
template<typename Emit> std::string capture_ego_animation(Emit emit) {
    refresh_ego_hold();
    if(!(battle_features.load()&2))return "";
    if(!ego_animation) {
        auto views=objects(api.klass("BattleSkillViewEGOBase"));Root hold(views);void *found=nullptr;
        if(hold.valid()&&length(views)<=16)for(int i=0;i<length(views);++i) {
            void *candidate=element(views,i);if(!ego_animating(candidate))continue;
            if(found){found=nullptr;break;}found=candidate;
        }
        if(found)ego_animation=std::make_shared<limbus_managed::Reference>(api.gc,found,true);
    }
    void *view=ego_animation?ego_animation->get():nullptr;
    const int id=view?id_of(view):0;ego_animation_id=id;
    if(id)emit(view,true,"battle_ego_hold");
    return ",\"egoAnimation\":"+std::to_string(id);
}
int ego_hold_millis(void *owner,const char *name,int minimum=0) {
    if(!owner)return 0;void *klass=api.object_class(owner);const void *f=api.field(klass,name);float seconds=0;
    if(!f||api.type(api.field_type(f))!="System.Single")return 0;
    if(api.field_flags(f)&0x10u)api.static_value(f,&seconds);else api.field_value(owner,f,&seconds);
    return std::isfinite(seconds)&&seconds>=.1f&&seconds<=1.f?std::max(minimum,int(seconds*1000)+100):0;
}
void ego_candidate(std::ostringstream &out,void *unit,void *action,void *ego,bool overclock) {
    bool available=false,equip=false,stable=!overclock,unstable=false,predicted_unstable=false,forecast_ok=false;int32_t changed=-1,mp=0,cost=0,expected=0;
    bool erode=overclock;
    void *availability_args[]={&overclock,&erode};void *equip_args[]={ego,&overclock,&erode};
    bool availability_known=
        api.value(api.method(api.object_class(ego),"IsAvailableEgo","System.Boolean,System.Boolean","System.Boolean",false,true),ego,available,availability_args)&&
        api.value(api.method(api.object_class(action),"CanEquipEgo","BattleEgoModel,System.Boolean,System.Boolean","System.Boolean",false,true),action,equip,equip_args);
    void *skill=get_ref(ego,overclock?"get_CorrosionSkillModel":"get_AwakeningSkillModel","SkillModel");
    bool friendly=true;
    bool sanity_known=skill&&get_int(unit,"get_Mp",mp)&&get_int(skill,"GetMpUsage",cost)&&cost>=0;
    bool friendly_known=skill&&get_bool(skill,"CanTeamKill",friendly);
    const bool base_team_kill=friendly;
    bool stable_team_kill=true,missing_action=false;
    // This game API takes a nullable override in some builds. Resolve only an exact supported
    // signature; an unknown cost blocks the sanity policy only when that policy is enabled.
    bool usage_known=!overclock;
    if(overclock) {
    Method usage=api.method(api.object_class(unit),"GetExepctedOverClockMpUsage","BattleEgoModel,System.Boolean","System.Int32",false,true);
    if(!usage)usage=api.method(api.object_class(unit),"GetExepctedOverClockMpUsage","BattleEgoModel,System.Boolean&","System.Int32",false,true);
    void *usage_args[]={ego,&overclock};usage_known=usage&&api.value(usage,unit,expected,usage_args);
    if(!usage) {
        for(const char *signature:{"BattleEgoModel,System.Nullable<System.Boolean>","BattleEgoModel,System.Nullable`1<System.Boolean>"}) {
            usage=api.method(api.object_class(unit),"GetExepctedOverClockMpUsage",signature,"System.Int32",false,true);
            if(!usage)continue;
            void *nullable=api.class_from_type(api.param(usage,1));void *boxed=nullable?api.object_new(nullable):nullptr;Root boxed_root(boxed);
            void *args[]={&overclock};
            if(boxed_root.valid()&&api.perform(api.method(nullable,".ctor","System.Boolean","System.Void"),boxed,args)) {
                void *actual[]={ego,api.unbox(boxed)};if(actual[1])usage_known=api.value(usage,unit,expected,actual);
            }
            break;
        }
    }
    }
    // Awakening uses the awakening skill cost. An unavailable overclock-cost
    // API must not disable awakening or the user's explicit policy opt-outs.
    sanity_known=sanity_known&&(!overclock||(usage_known&&expected>=0&&expected<=200));
    if(overclock) {
        bool possible=false;void *args[]={action,&changed};
        bool stable_known=api.value(api.method(api.object_class(ego),"GetExpectedOverClockStateIfOverClock","SinActionModel,SKILL_TYPE&","System.Boolean",false,true),ego,possible,args);
        availability_known=availability_known&&stable_known;
        stable=stable_known&&possible&&enum_is(changed,"SKILL_TYPE","EGO_EROSION_STABLE");
        forecast_ok=stable_known&&possible;
        predicted_unstable=stable_known&&enum_is(changed,"SKILL_TYPE","EGO_EROSION_UNSTABLE");
        unstable=forecast_ok&&predicted_unstable;
        bool team_kill=true;void *current=get_ref(action,"get_CurrentBattleAction","BattleActionModel");void *kill_args[]={current};
        // The target picker detaches the old action. Distinguish this state from
        // a failed safety query; the latter must never authorize a pending aim.
        missing_action=friendly_known&&!current;
        friendly_known=friendly_known&&current&&api.value(api.method(api.object_class(skill),"CanTeamKillOnStableOverclock","BattleActionModel","System.Boolean",false,true),skill,team_kill,kill_args);
        stable_team_kill=team_kill;
        // CanTeamKill describes the base corrosion, including [Indiscriminate].
        // Only the live stable forecast can substitute the per-action check. An
        // unknown forecast, missing action or unstable loan cannot clear risk.
        friendly=!(availability_known&&stable&&friendly_known)||stable_team_kill;
    }
    out<<",\""<<(overclock?"overclock":"awakening")<<"\":{\"known\":"<<(availability_known&&sanity_known&&friendly_known?"true":"false")
        <<",\"availabilityKnown\":"<<(availability_known?"true":"false")
        <<",\"available\":"<<(availability_known&&skill&&available&&equip&&stable?"true":"false")
        <<",\"resourceAvailable\":"<<(available?"true":"false")<<",\"canEquip\":"<<(equip?"true":"false")
        <<",\"unstableAvailable\":"<<(availability_known&&skill&&equip&&unstable?"true":"false")
        <<",\"stable\":"<<(stable?"true":"false")
        <<",\"sanityKnown\":"<<(sanity_known?"true":"false")<<",\"friendlyFireKnown\":"<<(friendly_known?"true":"false");
    // Manual overclock borrows the delta above the awakening cost. On b509
    // CanEquipEgo(true,true) alone may reject a selectable unstable card.
    // Keep the direct probe intact and report the independent prediction.
    if(overclock)out<<",\"forecastOk\":"<<(forecast_ok?"true":"false")
        <<",\"missingAction\":"<<(missing_action?"true":"false")
        <<",\"predictedUnstable\":"<<(predicted_unstable&&skill?"true":"false");
    if(sanity_known)out<<",\"sanityAfter\":"<<(mp-(overclock?std::max(cost,expected):cost));
    if(friendly_known)out<<",\"friendlyFire\":"<<(friendly?"true":"false");
    // Unstable overclock can borrow affinities. The host also checks the ordinary cost for solo borrowing. Solo proof is needed even without Helm enabled.
    if(overclock&&friendly_known)out<<",\"baseTeamKill\":"<<(base_team_kill?"true":"false")
        <<",\"stableTeamKill\":"<<(stable_team_kill?"true":"false");
    // Preserve solo-only policy even if the stable form loses indiscriminate targeting.
    if(overclock&&skill&&(unstable||friendly||base_team_kill||!friendly_known||smart_observation.load())&&tactics_alone(unit))out<<",\"confirmedSolo\":true";
    const int32_t helm=smart_observation.load();
    if(helm&&!(helm&kHelmLinksOnly)&&skill) {
        int32_t id=0;get_int(ego,"get_ID",id);
        // capture_ego has already scoped the list to the requested identity
        // and equipped E.G.O. An awakening requested by a recovery rule also
        // needs its real roll. A second whitelist here dropped all healers.
        if(id>0 && (!overclock||id==20211||id==20510||id==20107||id/100==204)) {
            auto other=get_ref(get_ref(action,"get_CurrentBattleAction","BattleActionModel"),"GetMainTargetSinAction","SinActionModel");
            out<<",\"roll\":{\"ego\":"<<id;
            tactics_roll(out,skill,unit,get_ref(other,"get_UnitModel","BattleUnitModel"));
            out<<'}';
        }
    }
    out<<'}';
}
template<typename Emit> std::string capture_ego(void *controller,Emit emit,void *popup_action=nullptr) {
    if(!(battle_features.load()&1))return "";
    std::vector<int32_t> rules;{std::lock_guard<std::mutex> lock(ego_rules_lock);rules=ego_requested_rules;}
    std::ostringstream out;bool focused=false,open=false;
    out<<",\"ego\":{\"encounterKnown\":"<<(get_bool(controller,"IsAbnormalityBattle",focused)?"true":"false")
        <<",\"focused\":"<<(focused?"true":"false");
    if(void *user=initialized_user_data())add_get_int(out,get_ref(user,"get_MirrorDungeonSaveData","UserMirrorDungeonSaveData"),"GetCurrentThemeId","theme");
    get_bool(controller,"IsOpenEgoSelectUI",open);open=open||popup_action;
    out<<",\"open\":"<<(open?"true":"false");
    out<<",\"slots\":[";int emitted=0;
    void *list=list_field(controller,"_sinActionSlotList","BattleUI.Operation.NewOperationSinActionSlot");int32_t count=0;
    if(get_int(list,"get_Count",count)&&count>0&&count<=64)for(int32_t i=0;i<count;++i) {
        void *slot=formation_item(list,i,"BattleUI.Operation.NewOperationSinActionSlot");bool usable=false;
        if(!slot)continue;
        void *action=get_ref(slot,"get_SinAction","SinActionModel");
        if(action!=popup_action&&(!visible(slot)||!get_bool(slot,"IsPossiblePointerCommon",usable)||!usable))continue;
        void *unit=get_ref(action,"get_UnitModel","BattleUnitModel");
        int32_t action_id=0,identity=0;
        if(!get_int(action,"get_InstanceID",action_id)||!get_int(unit,"GetUnitID",identity))continue;
        std::vector<int32_t> requested;
        for(size_t r=0;r+1<rules.size();r+=2)if(rules[r]==identity)requested.push_back(rules[r+1]);
        if(requested.empty())continue;
        void *portrait=get_ref(slot,"get_PortraitSlot","BattleUI.Operation.NewOperationPortraitSlot");
        void *selected=get_ref(slot,"GetSelectedSlot","BattleUI.Operation.NewOperationParentSlot");
        void *current=get_ref(action,"get_CurrentBattleAction","BattleActionModel");
        void *sin=get_ref(current,"get_Sin","UnitSinModel"),*skill=get_ref(current,"get_Skill","SkillModel");
        void *selected_ego=get_ref(sin,"GetEgoModel","BattleEgoModel");int32_t selected_id=0,skill_type=0;
        get_int(selected_ego,"get_ID",selected_id);
        const bool type_known=skill&&api.value(api.method(api.object_class(skill),"GetSkillEgoType","","SKILL_TYPE",false,true),skill,skill_type);
        // The model and the portrait have separate, typed control state. A
        // failed binding is unknown, not a reason to call the unit forced.
        bool unit_uncontrollable=false,portrait_uncontrollable=false;
        const bool unit_control_known=get_bool(unit,"IsUncontrollable",unit_uncontrollable);
        const bool portrait_control_known=portrait&&bool_field(portrait,"_isUncontrollable",portrait_uncontrollable);
        void *first=get_ref(slot,"get_FirstSinSlot","BattleUI.Operation.NewOperationSinSlot");
        void *second=get_ref(slot,"get_SecondSinSlot","BattleUI.Operation.NewOperationSinSlot");
        // Preserve the ordinary skill chosen by the game's auto-selector if resources change.
        // Keep both controls observable while the popup is open so an existing intent can restore it.
        void *ordinary=(selected==first||selected==second)?selected:first;
        if(emitted++)out<<',';
        int32_t selected_skill=0,unit_id=0;get_int(sin,"get_SkillID",selected_skill);
        get_int(unit,"get_InstanceID",unit_id);
        out<<"{\"action\":"<<action_id<<",\"identity\":"<<identity<<",\"unit\":"<<unit_id
            <<",\"portrait\":"<<id_of(portrait)<<",\"selectedSkill\":"<<selected_skill
            // Focused-battle pointer handling can consume part of the initial hold.
            // 600ms delivered successfully but did not open; 850ms does on the same live control.
            <<",\"holdMs\":"<<ego_hold_millis(portrait,"TOUCHDOWN_OPENEGOPOPUP_TIME",850)<<",\"restore\":"<<id_of(ordinary)
            <<",\"selected\":"<<selected_id<<",\"mode\":"<<quote(type_known&&enum_is(skill_type,"SKILL_TYPE","EGO_AWAKEN")?"Awakening":
                type_known&&enum_is(skill_type,"SKILL_TYPE","EGO_EROSION_STABLE")?"StableOverclock":
                    type_known&&enum_is(skill_type,"SKILL_TYPE","EGO_EROSION_UNSTABLE")?"UnstableOverclock":"Unknown");
        if(unit_control_known)out<<",\"unitUncontrollable\":"<<(unit_uncontrollable?"true":"false");
        if(portrait_control_known)out<<",\"portraitUncontrollable\":"<<(portrait_uncontrollable?"true":"false");
        out<<",\"candidates\":[";
        void *egos=get_ref(unit,"GetEgoModelList","System.Collections.Generic.List<BattleEgoModel>");
        if(!egos)egos=get_ref(unit,"GetEgoModelList","System.Collections.Generic.List`1<BattleEgoModel>");
        int32_t n=0;int e=0;
        if(get_int(egos,"get_Count",n)&&n<=10)for(int32_t j=0;j<n;++j) {
            void *ego=formation_item(egos,j,"BattleEgoModel");int32_t id=0;if(!get_int(ego,"get_ID",id))continue;
            if(std::find(requested.begin(),requested.end(),id)==requested.end())continue;
            bool equipped=false;void *ego_args[]={ego};
            const bool equipped_known=api.value(api.method(api.object_class(action),"HasEgoModelInShownSins","BattleEgoModel","System.Boolean",false,true),action,equipped,ego_args);
            void *equipped_slot=api.call(api.method(api.object_class(slot),"GetEgoSlot","BattleEgoModel","BattleUI.Operation.NewOperationSinSlot",false,true),slot,ego_args);
            void *equipped_sin=get_ref(equipped_slot,"get_UnitSin","UnitSinModel");int32_t equipped_skill=0,equipped_type=0;
            get_int(equipped_sin,"get_SkillID",equipped_skill);
            void *equipped_model=get_ref(equipped_sin,"GetSkill","SkillModel");
            const bool equipped_type_known=equipped_model&&api.value(api.method(api.object_class(equipped_model),"GetSkillEgoType","","SKILL_TYPE",false,true),equipped_model,equipped_type);
            // The inventory SkillModel can report a generic erosion type. Read this E.G.O's
            // actual two skill ids so the host can verify a confirmed preview without guessing.
            int32_t awake_id=0,erosion_id=0;
            if(equipped_known&&equipped&&equipped_skill>0) {
                get_int(get_ref(ego,"get_AwakeningSkillModel","SkillModel"),"GetID",awake_id);
                get_int(get_ref(ego,"get_CorrosionSkillModel","SkillModel"),"GetID",erosion_id);
            }
            if(e++)out<<',';out<<"{\"id\":"<<id<<",\"awakeId\":"<<awake_id<<",\"erosionId\":"<<erosion_id<<",\"equippedKnown\":"<<(equipped_known?"true":"false")
                <<",\"equipped\":"<<(equipped?"true":"false")<<",\"equippedSlot\":"<<id_of(equipped_slot)<<",\"equippedSkill\":"<<equipped_skill
                <<",\"equippedMode\":"<<quote(equipped_type_known&&enum_is(equipped_type,"SKILL_TYPE","EGO_AWAKEN")?"Awakening":
                    equipped_type_known&&enum_is(equipped_type,"SKILL_TYPE","EGO_EROSION_STABLE")?"StableOverclock":
                    equipped_type_known&&enum_is(equipped_type,"SKILL_TYPE","EGO_EROSION_UNSTABLE")?"UnstableOverclock":"Unknown");
            ego_candidate(out,unit,action,ego,false);ego_candidate(out,unit,action,ego,true);out<<'}';
        }
        out<<"]}";
    }
    // Ordinary battles clear the rest of the chain when an earlier skill changes.
    // Expose live skill slots so the original auto-selection can be restored by taps.
    out<<"],\"chain\":[";int chains=0;
    if(count>0&&count<=64)for(int32_t i=0;i<count;++i) {
        void *slot=formation_item(list,i,"BattleUI.Operation.NewOperationSinActionSlot");
        if(!slot||!visible(slot))continue;
        void *action=get_ref(slot,"get_SinAction","SinActionModel");int32_t action_id=0;
        if(!get_int(action,"get_InstanceID",action_id))continue;
        if(chains++)out<<',';
        void *selected=get_ref(slot,"GetSelectedSlot","BattleUI.Operation.NewOperationParentSlot");
        void *unit=get_ref(action,"get_UnitModel","BattleUnitModel");
        int32_t uid=0,picked_skill=0;
        get_int(unit,"get_InstanceID",uid);
        out<<"{\"action\":"<<action_id<<",\"unit\":"<<uid<<",\"selectedControl\":"<<id_of(selected);
        // A linked view can leave the two-card drawer. Keep its skill even
        // when neither visible choice currently represents that view.
        if(selected&&get_int(get_ref(selected,"get_UnitSin","UnitSinModel"),"get_SkillID",picked_skill)&&picked_skill>0)
            out<<",\"selectedSkill\":"<<picked_skill;
        // Visible rows include staggered allies. A moving card alone must not
        // qualify as an empty link: verify the actor as well as its pointer state.
        bool usable=false;
        const bool pointer_known=!selected&&action_id&&get_bool(slot,"IsPossiblePointerCommon",usable);
        if(pointer_known)out<<",\"pointerReady\":"<<(usable?"true":"false");
        bool guard=false;
        if(get_bool(action,"IsAlreadyEquipedDefense",guard))out<<",\"guardEquipped\":"<<(guard?"true":"false");
        if(pointer_known&&!usable) {
            int32_t hp=0;bool flag=false;
            if(unit&&uid&&
               ((get_bool(unit,"IsBreak",flag)&&flag)||(get_bool(unit,"IsUncontrollable",flag)&&flag)||
                (get_bool(unit,"IsErodedThisTurn",flag)&&flag)||(get_int(unit,"get_Hp",hp)&&hp==0)))
                out<<",\"inactiveUnit\":"<<uid;
        }
        out<<",\"choices\":[";
        int entries=0;
        void *first=get_ref(slot,"get_FirstSinSlot","BattleUI.Operation.NewOperationSinSlot");
        void *second=get_ref(slot,"get_SecondSinSlot","BattleUI.Operation.NewOperationSinSlot");
        void *defense=get_ref(slot,"GetDefSlot","BattleUI.Operation.NewOperationSinSlot");
        for(void *item:{first,second!=first?second:nullptr,defense!=first&&defense!=second?defense:nullptr}) {
            if(!item)continue;
            void *sin=get_ref(item,"get_UnitSin","UnitSinModel");int32_t skill_id=0;
            if(!item||!visible(item)||!get_int(sin,"get_SkillID",skill_id)||skill_id<=0)continue;
            if(entries++)out<<',';
            out<<"{\"control\":"<<id_of(item)<<",\"skill\":"<<skill_id;
            // An obscured follow-up may only be replaced by a verified ordinary
            // attack in that very same action. Fail closed on missing metadata.
            void *model=get_ref(sin,"GetSkill","SkillModel");bool flag=true;int32_t actual=0,special=-1;
            if(item==defense&&model&&get_bool(model,"IsDefense",flag)&&flag)
                out<<",\"defense\":true";
            else if(item!=defense&&model&&get_int(model,"GetID",actual)&&actual==skill_id&&
               get_bool(model,"IsDefense",flag)&&!flag&&get_bool(model,"IsEgoSkill",flag)&&!flag&&
               get_bool(model,"CanTeamKill",flag)&&!flag&&get_bool(model,"IsSupportSkill",flag)&&!flag&&
               int_field(get_ref(model,"get_skillData","SkillDataModel"),"specialDuelIndex",special)&&special<=0)
                out<<",\"ordinaryAttack\":true";
            out<<'}';
            // The defense observer already emits GetDefSlot. A second id/path
            // would make one and the same guard impossible to validate at dispatch.
            if(item!=defense)emit(item,true,"battle_ego_slot");
        }
        out<<"]}";
    }
    out<<"],\"choices\":[";int choices=0;
    if(open) {
        auto panels=objects(api.klass("BattleUI.EGOSelectUIController"));Root hold(panels);
        if(hold.valid()&&length(panels)<=2)for(int p=0;p<length(panels);++p) {
            void *panel=element(panels,p);bool active=false;
            if(!panel||!visible(panel)||!get_bool(panel,"GetIsActiveUI",active)||!active)continue;
            void *action=get_ref(panel,"GetPortraitSlotSinActionModel","SinActionModel");int32_t action_id=0;
            if(!get_int(action,"get_InstanceID",action_id))continue;
            void *slots=list_field(panel,"_egoSlotList","BattleUI.SelectUIEgoSlot");int32_t n=0;
            if(get_int(slots,"get_Count",n)&&n<=10)for(int32_t i=0;i<n;++i) {
                void *slot=formation_item(slots,i,"BattleUI.SelectUIEgoSlot");bool enabled=false;
                // A card can become disabled while its picker opens. Keep read-only
                // eligibility evidence without ever emitting a touch for a disabled slot.
                if(!slot||!visible(slot)||!bool_field(slot,"_isInteract",enabled))continue;
                void *ego=get_ref(slot,"GetEgoModel","BattleEgoModel");int32_t ego_id=0;
                if(!get_int(ego,"get_ID",ego_id))continue;
                // The centre of _mainRect overlaps the skill-description area. That
                // descendant can own pointer events; use the actual E.G.O image instead.
                void *rect=ref_field(slot,"_egoSprite","UnityEngine.UI.Image");
                if(!rect||!owned_by(rect,slot))continue;
                if(choices++)out<<',';out<<"{\"action\":"<<action_id<<",\"ego\":"<<ego_id<<",\"control\":"<<(enabled?id_of(slot):0)
                    <<",\"holdMs\":"<<ego_hold_millis(slot,"TOUCHDOWN_EGOSELECT_LONGCLICK_TIME",1000);
                bool ready=false;int32_t state=0,type=0;
                if(bool_field(slot,"_isEquipReady",ready))out<<",\"equipReady\":"<<(ready?"true":"false");
                bool overclock=false;
                if(bool_field(slot,"_currentIsOverClock",overclock))out<<",\"previewOverclock\":"<<(overclock?"true":"false");
                if(api.value(api.method(api.object_class(slot),"GetCurrentSkillType","","SKILL_TYPE",false,true),slot,type))
                    out<<",\"skillType\":"<<type<<",\"mode\":"<<quote(enum_is(type,"SKILL_TYPE","EGO_AWAKEN")?"Awakening":
                        enum_is(type,"SKILL_TYPE","EGO_EROSION_STABLE")?"StableOverclock":
                    enum_is(type,"SKILL_TYPE","EGO_EROSION_UNSTABLE")?"UnstableOverclock":"Unknown");
                const void *state_field=api.field(api.object_class(slot),"_currentBattleEgoState");
                if(state_field&&api.type(api.field_type(state_field))=="BATTLE_EGO_STATE"){api.field_value(slot,state_field,&state);out<<",\"equipState\":"<<state;}
                void *unit=get_ref(action,"get_UnitModel","BattleUnitModel");
                if(unit){ego_candidate(out,unit,action,ego,false);ego_candidate(out,unit,action,ego,true);}
                out<<'}';
                if(enabled)emit(slot,true,"battle_ego_choice",rect);
            }
        }
    }
    out<<"]}";return out.str();
}
