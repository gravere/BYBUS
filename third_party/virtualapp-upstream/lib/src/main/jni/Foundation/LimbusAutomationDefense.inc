// Read-only defense observations. No skill, targeting or turn handler is invoked.
void *defense_stage() {
    void *klass=api.klass("StageController");
    void *instance=api.call(api.method(klass,"get_Instance","","StageController",true,true));
    if(instance&&api.assignable(klass,api.object_class(instance)))return instance;
    void *c=klass;
    for(int depth=0;c&&depth<12;++depth,c=api.parent(c)) {
        void *iter=nullptr;int count=0;
        while(const void *f=api.fields(c,&iter)) {
            if(++count>128)return nullptr;
            if(!(api.field_flags(f)&0x10u)||api.type(api.field_type(f))!="StageController")continue;
            void *value=nullptr;api.static_value(f,&value);
            if(value&&api.assignable(klass,api.object_class(value)))return value;
        }
    }
    return nullptr;
}
// A slot-to-slot gesture outlives the discovery frame. Keep only the
// requested enemy slot, never its last screen position as a fallback.
// Managed references belong exclusively to the Unity thread. Android
// consumes a value snapshot scoped to the observed turn and input frame.
struct LinkSample {
    uint64_t capture=0;
    int32_t controller=0, round=0, action=0, rect=0;
    int64_t frame=-1, point=-1;
};
struct LinkObservation {
    limbus_managed::Ref slot, owner, stage;
    LinkSample key;
    int width=0,height=0;
};
LinkObservation link_observation;
std::mutex link_sample_lock;
LinkSample link_sample;

void reset_link_observation() {
    if(!link_observation.key.capture)return;
    link_observation={};
    std::lock_guard<std::mutex> lock(link_sample_lock);
    link_sample={};
}

void observe_link(void *slot,void *owner,void *stage,int round,int action,int rect,int width,int height) {
    if(!slot||!owner||!stage||round<=0||!action||!rect||width<=0||height<=0)return;
    if(link_observation.key.capture) {
        // Ambiguous binding. Do not choose the first instance in the array.
        link_observation.slot.reset();
        return;
    }
    auto weak=[](void *p){return std::make_shared<limbus_managed::Reference>(api.gc,p,true);};
    auto &obs=link_observation;
    obs.slot=weak(slot);
    obs.owner=weak(owner);
    obs.stage=weak(stage);
    obs.key.capture=generation;
    obs.key.controller=id_of(owner);
    obs.key.round=round;
    obs.key.action=action;
    obs.key.rect=rect;
    obs.width=width;
    obs.height=height;
}

int64_t read_link_point(const LinkObservation &obs) {
    void *slot=obs.slot?obs.slot->get():nullptr;
    void *owner=obs.owner?obs.owner->get():nullptr;
    void *stage=obs.stage?obs.stage->get():nullptr;
    int32_t round=0,action_id=0,w=0,h=0;
    bool active=false;
    if(!slot||!owner||!stage||!obs.key.controller||id_of(owner)!=obs.key.controller||
       !get_int(stage,"GetCurrentRound",round)||round!=obs.key.round||
       !get_bool(slot,"IsActive",active)||!active||!visible(slot))return -1;
    void *action=get_ref(slot,"GetActionSlot","SinActionModel");
    if(!action||!get_int(action,"get_InstanceID",action_id)||action_id!=obs.key.action)return -1;
    void *rect=get_ref(slot,"get_Rect_Slot","UnityEngine.RectTransform");
    Vector2 p{};bool centered=false;
    if(!rect||id_of(rect)!=obs.key.rect||!visible(rect)||
       !api.value(screen_width,nullptr,w)||!api.value(screen_height,nullptr,h)||w!=obs.width||h!=obs.height||
       !position(rect,p,centered)||!centered||!(p.x>0&&p.y>0&&p.x<w&&p.y<h))return -1;
    return (int64_t(p.x*256)<<32)|int64_t((h-p.y)*256);
}

void sample_link(int64_t frame) {
    if(!link_observation.key.capture)return;
    auto sample=link_observation.key;
    sample.frame=frame;
    try { sample.point=read_link_point(link_observation); } catch(...) { sample.point=-1; }
    std::lock_guard<std::mutex> lock(link_sample_lock);
    link_sample=sample;
}

template<typename Emit> std::string capture_defense(void *controller,bool full,int32_t reported,Emit emit,bool checkEgoTargets,
                                                     int32_t follow,int width,int height) {
    std::ostringstream out;int32_t round=0;bool first=false;
    void *stage=defense_stage();Root stage_root(stage);
    const bool turn_known=stage_root.valid()&&get_int(stage,"GetCurrentRound",round)&&get_bool(stage,"IsFirstRound",first);
    // A guard temporarily breaks the attack chain. Its floor and gift conditions
    // still need a live answer until the last slot is linked again.
    const int32_t observation=smart_observation.load();
    if(turn_known&&observation&&(full||(observation&(24|kHelmSpiderVideo))))tactics_stage(out,stage,full,observation,first&&round==1);
    // Mirror continuation verifies the venue and identities even if Helm is off
    // or the chain has not been selected yet. No enemy/hand enumeration here.
    else if(turn_known)tactics_stage(out,stage,false,0,first&&round==1);
    if(turn_known&&!observation&&round>=1&&full&&checkEgoTargets) {
        // A load-then-fire rule needs a body count before its first cast.
        // Keep this read gated on the completed hand and active E.G.O rules.
        bool include=true;void *args[]={&include};int32_t enemies=0;
        auto alive=tactics_units("GetAliveEnemyExceptAbnormalityPart","System.Boolean",args);Root hold(alive);
        if(hold.valid()&&get_int(alive,"get_Count",enemies)&&enemies>0&&enemies<=64)
            out<<",\"enemyCount\":"<<enemies;
    }
    out<<",\"turnKnown\":"<<(turn_known?"true":"false")<<",\"round\":"<<round
        <<",\"firstRound\":"<<(first?"true":"false")<<",\"defenseSlots\":[";
    void *list=list_field(controller,"_sinActionSlotList","BattleUI.Operation.NewOperationSinActionSlot");
    int32_t count=0;bool complete=get_int(list,"get_Count",count)&&count>0&&count<=64;
    Method item=list?api.method(api.object_class(list),"get_Item","System.Int32","BattleUI.Operation.NewOperationSinActionSlot"):nullptr;
    const bool tactics=observation!=0;
    const bool detail=tactics&&full&&!(observation&kHelmLinksOnly);
    TacticsStatusFrame effects;
    int emitted=0,unusable=0,blocked=0,staggered=0;
    bool untouched=true;
    std::ostringstream inactive;
    if(complete&&item)for(int i=0;i<count;++i) {
        void *args[]={&i};void *slot=api.call(item,list,args);if(!slot||!visible(slot))continue;
        bool usable=false;
        if(!get_bool(slot,"IsPossiblePointerCommon",usable)){complete=false;break;}
        void *action=get_ref(slot,"get_SinAction","SinActionModel");
        if(!usable){
            // A moving card and a staggered actor both reject pointer input.
            // Only positive combat-model evidence accounts for an inactive
            // action. Never infer this from a missing control or elapsed time.
            ++unusable;
            if(!tactics||!turn_known||!action)continue;
            void *unit=get_ref(action,"get_UnitModel","BattleUnitModel");
            int32_t aid=0,uid=0,identity=0,hp=0;
            if(!unit||!get_int(action,"get_InstanceID",aid)||!aid||
               !get_int(unit,"get_InstanceID",uid)||!uid||!get_int(unit,"GetUnitID",identity)||identity<=0)continue;
            bool value=false;
            const bool broken=get_bool(unit,"IsBreak",value)&&value;
            // A panic action may be owned by the portrait even while the unit
            // itself reports controllable. Never count an unknown/hidden row.
            void *portrait=get_ref(slot,"get_PortraitSlot","BattleUI.Operation.NewOperationPortraitSlot");
            const bool forced=portrait&&bool_field(portrait,"_isUncontrollable",value)&&value;
            const bool panic=get_bool(unit,"IsPanic",value)&&value;
            const bool hp_known=get_int(unit,"get_Hp",hp);
            if(!broken&&!forced&&!panic&&!(get_bool(unit,"IsUncontrollable",value)&&value)&&
               !(get_bool(unit,"IsErodedThisTurn",value)&&value)&&!(hp_known&&hp==0))continue;
            if(broken)++staggered;
            if(blocked++)inactive<<',';
            inactive<<"{\"action\":"<<aid<<",\"unit\":"<<uid<<",\"identity\":"<<identity;
            // An inactive dashboard slot can be dead, or just staggered. Preserve
            // the observed HP so the planner never has to guess from its icon.
            if(hp_known)inactive<<",\"hp\":"<<hp;
            inactive<<",\"unableToAct\":true,\"staggered\":"<<(broken?"true":"false")
                    <<",\"playable\":false,\"picked\":0,\"selectedDefense\":false,\"hand\":[]}";
            continue;
        }
        void *portrait=get_ref(slot,"get_PortraitSlot","BattleUI.Operation.NewOperationPortraitSlot");
        void *def=get_ref(slot,"GetDefSlot","BattleUI.Operation.NewOperationSinSlot");
        bool equipped=false;int32_t action_id=0;
        if(!get_bool(action,"IsAlreadyEquipedDefense",equipped)||!get_int(action,"get_InstanceID",action_id)){complete=false;break;}
        void *selected=get_ref(slot,"GetSelectedSlot","BattleUI.Operation.NewOperationParentSlot");
        void *sin=get_ref(selected,"get_UnitSin","UnitSinModel");
        void *skill=get_ref(sin,"GetSkill","SkillModel");
        bool defense=false;int32_t kind=0;
        const bool selected_known=!selected || (skill&&get_bool(skill,"IsDefense",defense));
        const bool kind_known=defense&&api.value(api.method(api.object_class(skill),"GetDefenseType","","DEFENSE_TYPE",false,true),skill,kind);
        if(!selected_known){complete=false;break;}
        if(selected||equipped)untouched=false;
        int32_t unit_id=0;get_int(get_ref(action,"get_UnitModel","BattleUnitModel"),"get_InstanceID",unit_id);
        void *battle_action=get_ref(action,"get_CurrentBattleAction","BattleActionModel");
        void *main_target=get_ref(battle_action,"GetMainTargetSinAction","SinActionModel");
        int32_t target_id=0,target_faction=0;
        if(main_target&&api.value(api.method(api.object_class(main_target),"GetFaction","","UNIT_FACTION",false,true),main_target,target_faction)&&
            enum_is(target_faction,"UNIT_FACTION","ENEMY"))get_int(main_target,"get_InstanceID",target_id);
        if(emitted++)out<<',';
        out<<"{\"action\":"<<action_id<<",\"equipped\":"<<(equipped?"true":"false")
            <<",\"selectedDefense\":"<<(defense?"true":"false")
            <<",\"unit\":"<<unit_id<<",\"evade\":"<<(kind_known&&enum_is(kind,"DEFENSE_TYPE","EVADE")?"true":"false")
            <<",\"portrait\":"<<id_of(portrait)<<",\"defense\":"<<id_of(def)
            <<",\"targetAction\":"<<target_id;
        if((observation&kHelmSpiderVideo)&&defense)add_get_int(out,skill,"GetID","selectedDefenseSkill");
        if(tactics)tactics_hand(out,slot,get_ref(action,"get_UnitModel","BattleUnitModel"),selected,portrait,def,full,detail,effects,emit);
        else add_get_int(out,get_ref(action,"get_UnitModel","BattleUnitModel"),"GetUnitID","identity");
        out<<'}';
        // Pointer handlers are resolved as capability checks only. All actions use normal input.
        if(portrait&&api.method(api.object_class(portrait),"OnPointerUp","UnityEngine.EventSystems.PointerEventData","System.Void",false,true))
            emit(portrait,true,"battle_defense_portrait");
        if(def&&visible(def))emit(def,true,"battle_defense_skill");
    }
    // Some modes already exclude inactive slots from the controller count.
    // Only supplement an exact deficit, leaving partial reads incomplete.
    if(complete&&blocked>0&&emitted+blocked==reported) {
        if(emitted)out<<',';
        out<<inactive.str();
    }
    out<<']';
    if(turn_known)out<<",\"selectionEmpty\":"<<(untouched&&complete&&item&&emitted>0&&!unusable?"true":"false");
    out<<",\"unusableSlots\":"<<unusable<<",\"inactiveSlots\":"<<blocked
       <<",\"staggeredSlots\":"<<staggered<<",\"listedSlots\":"<<count
       <<",\"defenseComplete\":"<<(complete&&item&&emitted>0?"true":"false")<<",\"defenseTargets\":[";
    const bool inspect_parts=checkEgoTargets&&(battle_features.load()&32)!=0;
    bool abnormal=false;int targets=0;
    const bool encounter_known=get_bool(controller,"IsAbnormalityBattle",abnormal);
    if(encounter_known&&abnormal) {
        auto array=objects(api.klass("BattleUI.Abnormality.AbnormalityTargetActionSlot"));Root hold(array);
        if(hold.valid()&&length(array)<=128)for(int i=0;i<length(array);++i) {
            void *slot=element(array,i);bool active=false,targetable=false;
            if(!slot||!visible(slot)||!get_bool(slot,"IsActive",active)||!active||
                !get_bool(slot,"IsCanTargetting_ForSlotContent",targetable)||!targetable)continue;
            void *action=get_ref(slot,"GetActionSlot","SinActionModel");int32_t faction=0,action_id=0;
            if(!action||!api.value(api.method(api.object_class(action),"GetFaction","","UNIT_FACTION",false,true),action,faction)||
                !enum_is(faction,"UNIT_FACTION","ENEMY")||!get_int(action,"get_InstanceID",action_id)||!action_id)continue;
            void *rect=get_ref(slot,"get_Rect_Slot","UnityEngine.RectTransform");
            if(!rect||!visible(rect)||!id_of(rect))continue;
            if(targets++)out<<',';
            out<<"{\"action\":"<<action_id<<",\"control\":"<<id_of(rect);
            void *enemy=(tactics||inspect_parts)?get_ref(action,"get_UnitModel","BattleUnitModel"):nullptr;
            if((detail||inspect_parts||(observation&kHelmSpiderVideo))&&enemy)add_get_int(out,enemy,"GetUnitID","enemyUnit");
            if((detail||(observation&kHelmSpiderVideo))&&enemy)add_get_int(out,enemy,"get_InstanceID","enemyActor");
            if(tactics){
                add_get_int(out,enemy,"get_Hp","hp");
                add_get_int(out,action,"GetCurrentSpeed","speed");
                if(detail)effects.append(out,enemy);
                if(full&&detail&&targets<=16&&complete) {
                    auto *move=get_ref(action,"get_CurrentBattleAction","BattleActionModel");
                    tactics_helpers(out,move,list,item,count);
                    // Targetable slots are the actual input endpoints. A boss
                    // support skill can target its own ally and is not an incoming attack.
                    auto *skill=get_ref(move,"get_Skill","SkillModel");
                    int32_t skill_id=0;
                    if(skill&&get_int(skill,"GetID",skill_id)&&skill_id>0) {
                        out<<",\"targetSkill\":"<<skill_id;
                        auto *target_action=get_ref(move,"GetMainTargetSinAction","SinActionModel");
                        auto *recipient=get_ref(target_action,"get_UnitModel","BattleUnitModel");
                        if(recipient)add_get_int(out,recipient,"get_InstanceID","recipient");
                    }
                    add_get_int(out,enemy,"GetShield","shield");
                }
            }
            out<<'}';
            if(follow&&follow==id_of(rect)&&turn_known)observe_link(slot,controller,stage,round,action_id,follow,width,height);
            emit(rect,true,"battle_defense_target");
        }
    }
    out<<']';
    if(detail && effects.reads_reserves) {
        // Distinguish a confirmed usable reserve from a previous formation.
        auto *manager=tactics_object_manager();
        auto *reserves=manager?formation_list(manager,"GetBackupPlayerIdList","System.Int32"):nullptr;
        Root live_reserves(reserves);
        int32_t n=-1;
        if(live_reserves.valid()&&get_int(reserves,"get_Count",n)&&n>=0&&n<=12)
            out<<",\"backupCount\":"<<n;
    }
    if((observation&kHelmSpiderVideo)&&encounter_known)out<<",\"spiderEncounterKnown\":true";
    if(tactics)out<<",\"tactics\":true,\"focused\":"<<(abnormal?"true":"false")
        <<",\"tacticsDetail\":"<<(detail?"true":"false");
    // Selection completeness and pointer ownership are independent. A
    // focused card swap needs the closed-picker proof before DOWN, and a
    // recovered full board needs it again before the next edit.
    if(tactics&&abnormal) {
        bool drawing=false;
        if(bool_field(controller,"_isDrawing",drawing)) {
            out<<",\"guardDrawing\":"<<(drawing?"true":"false");
            if(drawing) {
                // The controller can keep its picker open after the drag's
                // UP. Ask its live line which friendly action started it.
                void *links=get_ref(controller,"get_AbSinLinkLineManager","BattleUI.Operation.AbnormalityOperationSinLinkLineManager");
                void *line=model_field(links,"_linkLine","BattleUI.Operation.OperationSinLinkLine");
                void *from=get_ref(line,"get_StartNewOperationSinSlot","BattleUI.Operation.NewOperationParentSlot");
                if(from&&visible(from)){
                    void *a=get_ref(from,"get_SinAction","SinActionModel");
                    void *unit=get_ref(a,"get_UnitModel","BattleUnitModel");
                    void *card=get_ref(from,"get_UnitSin","UnitSinModel");
                    void *skill=get_ref(card,"GetSkill","SkillModel");
                    out<<",\"drawingFrom\":{\"control\":"<<id_of(from);
                    add_get_int(out,a,"get_InstanceID","action");
                    add_get_int(out,unit,"get_InstanceID","unit");
                    add_get_int(out,unit,"GetUnitID","identity");
                    add_get_int(out,skill,"GetID","skill");
                    out<<'}';
                }
            }
        }
    }
    return out.str();
}
