// Optional read-only operation data. A hand belongs to a live action, not the
// position of a portrait in the saved team. Never invoke a selector or a skill.
extern std::atomic<int32_t> battle_features;
std::atomic<int32_t> smart_observation{0};

// Host scripted turns only consume live hand bindings and link targets.
// Mirrors LimbusHelmCapture.LINKS_ONLY. No Unity reference outlives capture_defense.
constexpr int32_t kHelmLinksOnly=64, kHelmSpiderVideo=128;

void tactics_status(std::ostringstream &out,void *unit) {
    void *list=formation_list(unit,"GetActivatedBuffModels","BuffModel");
    int32_t count=0;
    if(!get_int(list,"get_Count",count)||count<0||count>128)return;
    Root keep(list);if(!keep.valid())return;
    out<<",\"effects\":[";
    int emitted=0;
    for(int i=0;i<count;i++) {
        void *buff=formation_item(list,i,"BuffModel");
        if(!buff)continue;
        auto key=get_ref(buff,"get_localizeID","System.String");
        if(!key)continue;
        auto name=managed_json(key,72);
        if(name.size()<3||name.size()>74||name.front()!='"'||name.back()!='"'||
           name.substr(1,name.size()-2).find_first_not_of("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_")!=std::string::npos)continue;
        if(emitted++)out<<',';
        out<<"{\"key\":"<<name;
        add_get_int(out,buff,"GetCurrentStack","stack");
        add_get_int(out,buff,"GetCurrentTurn","turn");
        out<<'}';
    }
    out<<']';
}

// Read the current skill, not its localized text or a color sampled from the UI.
// Keep the per-coin order. A skill can mix intact, unbreakable and excision coins.
// A unit can own several speed slots. Walk its buff list just once in
// this capture. An incomplete read remains retryable even in the same frame.
struct TacticsStatusFrame {
    bool reads_reserves=false;
    std::vector<std::pair<void*,std::string>> values;
    void append(std::ostringstream &out,void *unit) {
        if(!unit)return;
        for(const auto &row:values)if(row.first==unit){out<<row.second;return;}
        std::ostringstream text;
        tactics_status(text,unit);
        auto encoded=text.str();
        out<<encoded;
        if(!encoded.empty()&&values.size()<64)values.emplace_back(unit,std::move(encoded));
    }
};

bool tactics_enum(void *o,const char *method,const char *type,int32_t &v) {
    return o&&api.value(api.method(api.object_class(o),method,"",type,false,true),o,v);
}

bool tactics_pair(void *action,const char *method,void *opposite,bool &ok) {
    if(!action||!opposite)return false;
    void *args[]={opposite};
    return api.value(api.method(api.object_class(action),method,"BattleActionModel","System.Boolean",false,true),
                     action,ok,args);
}

bool tactics_scale(void *o,const char *operation,const char *scale,int &v) {
    int32_t op=0;
    if(!get_int(o,scale,v)||v< -100||v>100||!tactics_enum(o,operation,"OPERATOR_TYPE",op))return false;
    if(enum_is(op,"OPERATOR_TYPE","SUB"))v=-std::abs(v);
    else if(!enum_is(op,"OPERATOR_TYPE","ADD"))return false;
    return true;
}

// A mirror save can still exist while the active battle is in the story.
void *tactics_object_manager() {
    auto collector=api.klass("SingletonBehaviorCollector");
    return collector?api.call(api.method(collector,"get_BattleObjectManager","","BattleObjectManager",true,true)):nullptr;
}
void *tactics_units(const char *getter,const char *params,void **args) {
    auto manager=tactics_object_manager();
    if(!manager)return nullptr;
    for(const auto *type:{"System.Collections.Generic.List<BattleUnitModel>","System.Collections.Generic.List`1<BattleUnitModel>"}) {
        auto fn=api.method(api.object_class(manager),getter,params,type,false,true);
        if(fn)return api.call(fn,manager,args);
    }
    return nullptr;
}

// A lone visible portrait doesn't rule out supporting allies. Only a list of
// one, including assistants and matching this exact unit, is positive proof.
bool tactics_alone(void *unit) {
    auto faction=api.klass("UNIT_FACTION");
    auto player=faction?api.field(faction,"PLAYER"):nullptr;
    int32_t side=0,n=0;uint32_t align=0;
    if(!unit||!player||!(api.field_flags(player)&0x10u)||api.type(api.field_type(player))!="UNIT_FACTION"||
       api.value_size(faction,&align)!=sizeof(side))return false;
    api.static_value(player,&side);
    bool include=true;void *args[]={&side,&include};
    auto list=tactics_units("GetModelList","UNIT_FACTION,System.Boolean",args);
    Root hold(list);
    return hold.valid()&&get_int(list,"get_Count",n)&&n==1&&formation_item(list,0,"BattleUnitModel")==unit;
}

// Called only on a selectable mirror turn with a conditional guard rule.
// Use the actual visited graph. The current node may already be in the list.
void tactics_opening_battle(std::ostringstream &out,void *save,void *current) {
    int32_t floor=-1,here=0,count=-1;
    if(!get_int(current,"GetCurrentFloorIndex",floor)||floor!=0)return;
    Root live(get_ref(save,"GetCurrentNode","MirrorDungeonMapNodeInfo"));
    if(!live.valid()||!get_int(live.reference->get(),"get_nodeId",here))return;
    Root passed(formation_list(current,"get_Passingnodeids","System.Int32"));
    if(!passed.valid()||!get_int(passed.reference->get(),"get_Count",count)||count<0||count>128)return;
    auto at=api.method(api.object_class(passed.reference->get()),"get_Item","System.Int32","System.Int32");
    Root map(ref_field(save,"dungeonMap","RandomDungeonMapInfo"));
    if(!map.valid()||!at)return;
    auto find=api.method(api.object_class(map.reference->get()),"GetNode","System.Int32","MirrorDungeonMapNodeInfo");
    if(!find)return;
    for(int32_t i=0;i<count;++i){
        void *args[]={&i};void *boxed=api.call(at,passed.reference->get(),args);
        if(!boxed||api.object_class(boxed)!=api.klass("System.Int32"))return;
        int32_t id=0;memcpy(&id,api.unbox(boxed),sizeof(id));if(id==here)continue;
        void *key[]={&id};Root node(api.call(find,map.reference->get(),key));int32_t check=0,type=0;
        if(!node.valid()||!get_int(node.reference->get(),"get_nodeId",check)||check!=id)return;
        auto kind=api.method(api.object_class(node.reference->get()),"GetEncounterType","","Dungeon.Map.ENCOUNTER");
        if(!api.value(kind,node.reference->get(),type))return;
        for(const char *name:{"BATTLE","HARD_BATTLE","AB_BATTLE","BOSS","EVENT_BATTLE","EVENT_HARD_BATTLE","EVENT_AB_BATTLE","HARD_AB_BATTLE","HIDDEN_BATTLE"})
            if(enum_is(type,"Dungeon.Map.ENCOUNTER",name)){out<<",\"openingBattle\":false";return;}
        bool known=false;
        for(const char *name:{"START","EVENT","SAVE","MIRROR_SHOP","MIRROR_SELECT_EVENT","STAIRS","STORY"})
            if(enum_is(type,"Dungeon.Map.ENCOUNTER",name)){known=true;break;}
        if(!known)return;
    }
    out<<",\"openingBattle\":true";
}
void tactics_mirror_guard(std::ostringstream &out,int32_t flags) {
    void *save=get_ref(initialized_user_data(),"get_MirrorDungeonSaveData","UserMirrorDungeonSaveData");
    bool running=false,ended=true;
    if(!get_bool(save,"IsRunnginMirrorDungeon",running)||!running||
       !get_bool(save,"get_IsEndDungeon",ended)||ended)return;
    auto current=ref_field(save,"currentInfo","MirrorDungeonCurrentInfo");
    if(!current)return;
    if(flags&16)add_get_int(out,current,"GetCurrentFloorIndex","guardFloorIndex");
    if(flags&512)tactics_opening_battle(out,save,current);
    if(!(flags&8))return;
    // Use the live run inventory, not an attempted recipe or an old shop snapshot.
    const char *type="DungeonMapEgoGift";
    void *list=formation_list(current,"GetEgoGifts",type);
    const bool mapGift=list!=nullptr;
    if(!list){type="Dungeon.UI.EgoGift.EgoGiftUIData";list=formation_list(current,"GetEgoGifts",type);}
    Root hold(list);
    int32_t count=0;
    if(!hold.valid()||!get_int(list,"get_Count",count)||count<0||count>300)return;
    auto item=api.method(api.object_class(list),"get_Item","System.Int32",type);
    if(!item)return;
    std::ostringstream ids;
    for(int32_t i=0;i<count;++i) {
        void *args[]={&i};
        auto gift=api.call(item,list,args);
        if(!gift)return;
        auto data=get_ref(gift,mapGift?"get_StaticData":"get_staticData","EGOGiftStaticData");
        int32_t id=0;
        if(!data||!get_int(data,"get_ID",id)||id<=0)return;
        if(i)ids<<',';
        ids<<id;
    }
    // Failure is unknown, never an empty inventory.
    out<<",\"guardGifts\":["<<ids.str()<<']';
}
// All samples are typed readbacks, on the same Unity frame as the hand.
#include "LimbusAutomationSpider.inc"

// A venue is not a stage id. Read from this controller's model, never a
// previous GlobalGameManager result. Only an opening hand needs batch proof.
void tactics_daily_batch(std::ostringstream &out,void *stage,void *model,int32_t id) {
    auto result=get_ref(model,"get_StageResult","StageResultData");
    int32_t actual=0,count=0;
    bool valid=false,continuous=true;
    if(get_bool(result,"get_IsVaild",valid)&&valid) {
        if(!get_int(get_ref(result,"get_StageData","StageStaticData"),"get_ID",actual)||actual!=id||
           !get_int(result,"GetProgressCount",count)||count<1||count>1000)return;
        out<<",\"dailyBatch\":"<<count;
    } else if(get_bool(stage,"IsContinuousMineStage",continuous)&&!continuous) {
        out<<",\"dailyBatch\":1";
    }
}

void tactics_stage(std::ostringstream &out,void *stage,bool full,int32_t flags,bool opening) {
    auto model=get_ref(stage,"get_StageModel","StageModel");
    int32_t kind=0,n=0;
    if(tactics_enum(model,"get_StageType","STAGE_TYPE",kind)) {
        if(enum_is(kind,"STAGE_TYPE","MIRROR_DUNGEON")) {
            if(flags&24)tactics_mirror_guard(out,flags);
            if(flags&kHelmSpiderVideo)tactics_spider_run(out,model,full);
        }
        for(auto tag:{"MIRROR_DUNGEON","NORMAL_BATTLE","STORY_DUNGEON","STORY_MIRROR_DUNGEON",
                      "EXP_DUNGEON","THREAD_DUNGEON","RAILWAY_DUNGEON","EVENT_DAWN_OF_GREEN","PROJECT_GS","BOSS_RAID"})
            if(enum_is(kind,"STAGE_TYPE",tag)){
                out<<",\"stageType\":"<<quote(tag);
                int32_t id=0;
                if(get_int(get_ref(model,"get_ClassInfo","StageStaticData"),"get_ID",id)&&id>0) {
                    out<<",\"battleStage\":"<<id;
                    if(opening&&(!strcmp(tag,"THREAD_DUNGEON")||!strcmp(tag,"EXP_DUNGEON")))
                        tactics_daily_batch(out,stage,model,id);
                }
                if(!strcmp(tag,"MIRROR_DUNGEON")) {
                    auto save=get_ref(initialized_user_data(),"get_MirrorDungeonSaveData","UserMirrorDungeonSaveData");
                    add_get_int(out,get_ref(save,"GetCurrentNode","MirrorDungeonMapNodeInfo"),"get_nodeId","battleNode");
                }
                break;
            }
    }
    if(!full)return; // No threat, wave or enemy-list work for a broken chain.
    add_get_int(out,model,"GetWaveMaxCount","waves");
    add_get_int(out,stage,"GetCurrentWaveIndex","waveIndex");
    // Count enemy bodies rather than speed slots or separate boss parts.
    bool include=true;void *args[]={&include};
    auto list=tactics_units("GetAliveEnemyExceptAbnormalityPart","System.Boolean",args);
    Root hold(list);
    if(!hold.valid()||!get_int(list,"get_Count",n)||n<1||n>64)return;
    out<<",\"enemyCount\":"<<n;
    // The fairy, its roots and the main body have different HP bars. The
    // already captured non-part list is the only progress measure used here.
    if(n==1&&(flags&8)) {
        void *body=formation_item(list,0,"BattleUnitModel");
        add_get_int(out,body,"GetUnitID","enemyCoreType");
        add_get_int(out,body,"get_InstanceID","enemyCore");
        add_get_int(out,body,"get_Hp","enemyCoreHp");
        add_get_int(out,body,"get_MaxHp","enemyCoreMax");
    }
}

void tactics_coins(std::ostringstream &out,void *skill) {
    int n=0,scale=0;
    if(!get_int(skill,"GetStaticCoinNum",n)||n<1||n>12)return;
    out<<",\"coins\":"<<n;
    if(tactics_scale(skill,"GetCoinOperatorType","GetCoinScale",scale))out<<",\"scale\":"<<scale;
    void *list=formation_list(skill,"get_CoinList","CoinModel");
    int size=0;
    if(!get_int(list,"get_Count",size)||size!=n)list=formation_list(skill,"get_StaticCoinList","CoinModel");
    Root hold(list);
    if(!hold.valid()||!get_int(list,"get_Count",size)||size!=n)return;
    std::ostringstream grades,scales;
    bool all=true;
    for(int i=0;i<n;++i) {
        void *coin=formation_item(list,i,"CoinModel");
        int grade=0,color=0;
        if(!get_int(coin,"GetCoinGrade",grade))return;
        const bool green=grade==99||(tactics_enum(coin,"GetCoinColor","COIN_COLOR_TYPE",color)&&
            enum_is(color,"COIN_COLOR_TYPE","GREEN"));
        if(!green&&(grade<0||grade>2))return; // New mechanic, do not invent a grade.
        if(i){grades<<',';scales<<',';}
        grades<<(green?99:std::max(1,grade));
        if(tactics_scale(coin,"GetOperatorType","GetScale",scale))scales<<scale;
        else all=false;
    }
    out<<",\"grades\":["<<grades.str()<<']';
    if(all)out<<",\"scales\":["<<scales.str()<<']';
}

void tactics_resist(std::ostringstream &out,void *skill,void *target) {
    if(!skill||!target)return;
    int32_t type=0;float resist=0;
    bool check_break=true;
    void *args[]={&type,&check_break};
    auto klass=api.object_class(target);
    auto valid=[&](){return std::isfinite(resist)&&resist>=0.f&&resist<=10.f;};
    if(tactics_enum(skill,"GetAttributeType","ATTRIBUTE_TYPE",type)&&
       api.value(api.method(klass,"GetAttributeResistValueByType","ATTRIBUTE_TYPE","System.Single",false,true),
                 target,resist,args)&&valid())out<<",\"sinResist\":"<<resist;
    if(!tactics_enum(skill,"GetAttackType","ATK_BEHAVIOUR",type))return;
    for(const char *sig:{"ATK_BEHAVIOUR,System.Boolean","ATK_BEHAVIOUR,System.Boolean&"}) {
        auto fn=api.method(klass,"GetAtkResistValueByType",sig,"System.Single",false,true);
        if(!fn)continue;
        if(api.value(fn,target,resist,args)&&valid())out<<",\"physicalResist\":"<<resist;
        break;
    }
}

void tactics_roll(std::ostringstream &out,void *skill,void *unit,void *target) {
    if(!skill)return;
    auto data=get_ref(skill,"get_skillData","SkillDataModel");
    int32_t special=0;bool clashable=false;
    if(int_field(data,"specialDuelIndex",special)&&special>0)out<<",\"special\":true";
    if(bool_field(data,"canDuel",clashable)&&!clashable)out<<",\"noDuel\":true";
    add_get_int(out,skill,"GetSkillDefaultPower","power");
    add_get_int(out,skill,"GetOriginAttackWeight","weight");
    add_get_bool(out,skill,"HasSuperCoin","red");
    add_get_bool(out,skill,"IsAreaSkill","area");
    add_get_bool(out,skill,"IsSupportSkill","support");
    add_get_bool(out,skill,"CanTeamKill","allyRisk");
    int32_t level=0,correction=0;
    if(get_int(unit,"GetLevel",level)&&level>0&&level<=1000&&
       get_int(skill,"GetSkillLevelCorrection",correction)&&std::abs((int64_t)correction)<=500)
        out<<",\"offense\":"<<level+correction;
    tactics_coins(out,skill);
    tactics_resist(out,skill,target);
}

void tactics_guard(std::ostringstream &out,void *def,void *unit,bool include_roll) {
    void *sin=get_ref(def,"get_UnitSin","UnitSinModel");
    void *skill=get_ref(sin,"GetSkill","SkillModel");
    // Before equip, GetDefSlot may be empty. Only use an unambiguous match.
    bool guard=false;
    if(!get_bool(skill,"IsDefense",guard)||!guard) {
        skill=nullptr;
        auto list=formation_list(unit,"GetSkillList","SkillModel");Root keep(list);int32_t n=0;
        if(!keep.valid()||!get_int(list,"get_Count",n)||n<1||n>48)return;
        for(int32_t i=0;i<n;i++) {
            auto candidate=formation_item(list,i,"SkillModel");
            if(!get_bool(candidate,"IsDefense",guard))return;
            if(!guard)continue;
            if(skill&&skill!=candidate)return;
            skill=candidate;
        }
    }
    int kind=0;
    if(!tactics_enum(skill,"GetDefenseType","DEFENSE_TYPE",kind))return;
    for(auto label:{"EVADE","GUARD","COUNTER"})if(enum_is(kind,"DEFENSE_TYPE",label)){
        out<<",\"guardCard\":{\"kind\":"<<quote(label);
        if(include_roll||(smart_observation.load()&kHelmSpiderVideo))add_get_int(out,skill,"GetID","skill");
        if(include_roll)tactics_roll(out,skill,unit,nullptr);
        out<<'}';return;
    }
}

// Only offer a rescue when both live actions permit the clash, the attacker
// accepts a change of target, and the helper is strictly faster.
void tactics_helpers(std::ostringstream &out,void *enemy,void *slots,Method item,int count) {
    int speed=0;
    bool attack=false;
    if(!enemy||!item||count<1||count>24||!get_bool(enemy,"IsAttack",attack)||!attack||
       !get_int(get_ref(enemy,"get_SinAction","SinActionModel"),"GetCurrentSpeed",speed))return;
    out<<",\"helpers\":[";
    int appended=0;
    for(int i=0;i<count;++i) {
        void *args[]={&i};
        void *slot=api.call(item,slots,args);
        void *sin=get_ref(slot,"get_SinAction","SinActionModel");
        int own=0,id=0;bool permit=false;
        if(!get_int(sin,"GetCurrentSpeed",own)||own<=speed||!get_int(sin,"get_InstanceID",id)||!id)continue;
        void *candidate=get_ref(sin,"get_CurrentBattleAction","BattleActionModel");
        if(!get_bool(candidate,"IsAttack",permit)||!permit||
           !tactics_pair(enemy,"CanBeChangedTarget",candidate,permit)||!permit||
           !tactics_pair(enemy,"CanDuel",candidate,permit)||!permit||
           !tactics_pair(candidate,"CanDuel",enemy,permit)||!permit)continue;
        if(appended++)out<<',';
        out<<id;
    }
    out<<']';
}

void tactics_threats(std::ostringstream &out,void *action,void *unit,bool full,bool detail) {
    add_get_int(out,action,"GetCurrentSpeed","speed");
    add_get_int(out,action,"NumberOfAttackActionTargetingThisAsMainByOnlyEnemy","incoming");
    if(!full)return;
    void *opposite=get_ref(action,"get_CurrentBattleAction","BattleActionModel");
    void *list=formation_list(action,"GetBattleActionListOfTargetingThisAsMain","BattleActionModel");
    int32_t n=0;
    if(!get_int(list,"get_Count",n)||n<0||n>40)return;
    Root keep(list);if(!keep.valid())return;
    out<<",\"threats\":[";
    int emitted=0;
    for(int i=0;i<n;i++) {
        void *enemy=formation_item(list,i,"BattleActionModel");
        void *source=get_ref(enemy,"get_SinAction","SinActionModel");
        int32_t faction=0,id=0;
        bool attack=false;
        if(!source||!get_bool(enemy,"IsAttack",attack)||!attack||
           !api.value(api.method(api.object_class(source),"GetFaction","","UNIT_FACTION",false,true),source,faction)||
           !enum_is(faction,"UNIT_FACTION","ENEMY")||!get_int(source,"get_InstanceID",id)||!id)continue;
        if(emitted++)out<<',';
        out<<"{\"action\":"<<id;
        add_get_int(out,source,"GetCurrentSpeed","speed");
        void *skill=get_ref(enemy,"get_Skill","SkillModel");
        auto actor=get_ref(source,"get_UnitModel","BattleUnitModel");
        add_get_int(out,skill,"GetID","skill");
        add_get_int(out,actor,"get_InstanceID","actor");
        if(!detail){out<<'}';continue;}
        tactics_roll(out,skill,actor,unit);
        add_get_int(out,actor,"get_Mp","sanity");
        add_get_bool(out,actor,"HasMp","hasSanity");
        add_get_bool(out,enemy,"IsMultiTarget","multi");
        add_get_bool(out,enemy,"IsRandomTarget","random");
        bool yes=false;
        if(tactics_pair(enemy,"CanDuel",opposite,yes))out<<",\"duel\":"<<(yes?"true":"false");
        if(tactics_pair(enemy,"CanBeChangedTarget",opposite,yes))out<<",\"redirect\":"<<(yes?"true":"false");
        if(tactics_pair(enemy,"IsDuelExpcted",opposite,yes))out<<",\"clashing\":"<<(yes?"true":"false");
        out<<'}';
    }
    out<<']';
}

bool tactics_order(void *sin,bool &marked) {
    void *action=get_ref(sin,"GetBattleActionModel","BattleActionModel");
    auto type="BATTLE_ACTION_SYSTEM_KEYWORD";
    void *klass=api.klass(type);
    auto field=klass?api.field(klass,"BAS_IndexFingerMissionAction"):nullptr;
    int32_t key=0;uint32_t align=0;
    if(!action||!field||!(api.field_flags(field)&0x10u)||api.type(api.field_type(field))!=type||
       api.value_size(klass,&align)!=sizeof(key))return false;
    api.static_value(field,&key);
    void *args[]={&key};
    return api.value(api.method(api.object_class(action),"HasSystemAbility",type,"System.Boolean",false,true),action,marked,args);
}

template<typename Emit> void tactics_hand(std::ostringstream &out,void *slot,void *unit,void *selected,void *portrait,void *def,bool full,bool detail,TacticsStatusFrame &effects,Emit emit) {
    int32_t identity=0;
    if(unit&&get_int(unit,"GetUnitID",identity)){
        out<<",\"identity\":"<<identity;
        if(identity==10711||identity==10910||identity==11011||identity==10812)effects.reads_reserves=true;
    }
    add_get_int(out,unit,"get_Mp","sanity");
    add_get_int(out,unit,"get_Hp","hp");
    add_get_int(out,unit,"get_MaxHp","maxHp");
    bool forced=true,locked=true,eroded=false;
    auto active=get_ref(slot,"get_SinAction","SinActionModel");
    auto own=get_ref(active,"get_CurrentBattleAction","BattleActionModel");
    auto enemy=full&&detail?get_ref(own,"GetMainTargetSinAction","SinActionModel"):nullptr;
    auto target=get_ref(enemy,"get_UnitModel","BattleUnitModel");
    auto target_move=get_ref(enemy,"get_CurrentBattleAction","BattleActionModel");
    tactics_threats(out,active,unit,full,detail);
    if(full&&detail) {
        add_get_int(out,unit,"GetShield","shield");
        add_get_bool(out,unit,"HasMp","hasSanity");
        add_get_bool(out,target,"IsBreak","targetStaggered");
        add_get_int(out,target,"get_InstanceID","targetUnit");
        add_get_int(out,target,"get_Hp","targetHp");
        add_get_int(out,target,"GetShield","targetShield");
        add_get_bool(out,target_move,"IsDefense","targetDefense");
        int kind=0;
        if(tactics_enum(target_move,"GetDefenseType","DEFENSE_TYPE",kind)) {
            for(auto label:{"EVADE","COUNTER","GUARD","ATTACK"})if(enum_is(kind,"DEFENSE_TYPE",label)){
                out<<",\"targetKind\":"<<quote(label);break;
            }
        }
        auto egos=formation_list(unit,"GetEgoModelList","BattleEgoModel");Root keep_egos(egos);int32_t n=0;
        if(keep_egos.valid()&&get_int(egos,"get_Count",n)&&n>=0&&n<=10) {
            std::ostringstream ids;bool known=true;
            for(int i=0;i<n;i++) {
                int32_t id=0;
                if(!get_int(formation_item(egos,i,"BattleEgoModel"),"get_ID",id)||id<=0){known=false;break;}
                if(i)ids<<',';
                ids<<id;
            }
            if(known)out<<",\"egos\":["<<ids.str()<<']';
        }
    }
    // A confirmed layout change can happen before all slots are relinked.
    // The planner needs the actual stance's defense ID. Link-only samples
    // keep their cheaper existing witness and never walk the whole hand.
    if((full&&detail)||(smart_observation.load()&kHelmSpiderVideo))
        tactics_guard(out,def,unit,full&&detail);
    const bool erosion_known=get_bool(unit,"IsErodedThisTurn",eroded);
    const bool known=erosion_known&&!eroded&&get_bool(unit,"IsUncontrollable",forced)&&portrait&&bool_field(portrait,"_isUncontrollable",locked);
    out<<",\"playable\":"<<(known&&!forced&&!locked?"true":"false");
    // The unit cannot be edited during corrosion, but the game still expects
    // auto-selection to link its action. A missing getter is not a forced turn.
    if(erosion_known&&eroded)out<<",\"erodedThisTurn\":true";
    if(known&&forced&&locked)out<<",\"controlLocked\":true";
    // A pooled selected view can wrap the very same UnitSin as the hand.
    // Match by the live model instance only, never by skill id or card position.
    void *picked_sin=get_ref(selected,"get_UnitSin","UnitSinModel");
    const auto picked_id=id_of(selected);
    int32_t mapped_id=0;
    int mapped_count=0;
    auto current=get_ref(picked_sin,"GetSkill","SkillModel");
    int32_t selected_color=0;
    if(detail&&current&&api.value(api.method(api.object_class(current),"GetAttributeType","","ATTRIBUTE_TYPE",false,true),current,selected_color)&&
       enum_is(selected_color,"ATTRIBUTE_TYPE","VIOLET"))out<<",\"pickedColor\":7";
    if(detail)effects.append(out,unit);
    out<<",\"hand\":[";
    int emitted=0;
    for(const char *getter:{"get_FirstSinSlot","get_SecondSinSlot"}) {
        void *card=get_ref(slot,getter,"BattleUI.Operation.NewOperationSinSlot");
        if(!card||!visible(card)||!id_of(card))continue;
        void *sin=get_ref(card,"get_UnitSin","UnitSinModel");
        void *skill=get_ref(sin,"GetSkill","SkillModel");
        int32_t skill_id=0,tier=0,attr=0;bool defense=false,ego=false;
        if(!skill||!get_int(skill,"GetID",skill_id)||skill_id<=0||
           !get_int(skill,"GetSkillTier",tier)||!get_bool(skill,"IsDefense",defense)||defense||
           !get_bool(skill,"IsEgoSkill",ego)||ego)continue;
        if(emitted++)out<<',';
        if(sin && sin==picked_sin) { mapped_id=id_of(card); ++mapped_count; }
        out<<"{\"id\":"<<id_of(card)<<",\"skill\":"<<skill_id<<",\"tier\":"<<tier;
        if(detail&&api.value(api.method(api.object_class(skill),"GetAttributeType","","ATTRIBUTE_TYPE",false,true),skill,attr)) {
            int key=0;
            for(auto color:{"CRIMSON","SCARLET","AMBER","SHAMROCK","AZURE","INDIGO","VIOLET"}) {
                ++key;
                if(enum_is(attr,"ATTRIBUTE_TYPE",color)){out<<",\"color\":"<<key;break;}
            }
        }
        if(full&&detail) {
            tactics_roll(out,skill,unit,target);
            bool duel=false;
            if(tactics_pair(get_ref(sin,"GetBattleActionModel","BattleActionModel"),"CanDuel",target_move,duel))
                out<<",\"duel\":"<<(duel?"true":"false");
        }
        bool marked=false;
        if(detail&&tactics_order(sin,marked))out<<",\"ordered\":"<<(marked?"true":"false");
        out<<'}';
        // capture_ego publishes the same two Unity objects for chain restoration.
        // A second entry with an identical ID and path makes hit testing ambiguous.
        if(!(battle_features.load()&1))emit(card,true,"battle_smart_skill");
    }
    out<<"],\"picked\":"<<(picked_id && mapped_count==1 ? mapped_id : picked_id);
    // An ordinary linked card can be wrapped by a selected view no longer in
    // the two-card drawer. Only the same UnitSin on both the view and the
    // live action model yields a skill witness, never a target or a view id alone.
    if(mapped_count==0&&picked_id&&picked_sin&&current&&unit&&active&&own&&
       get_ref(own,"GetSin","UnitSinModel")==picked_sin) {
        auto committed=get_ref(own,"GetSkill","SkillModel");
        int32_t view_skill=0,model_skill=0;
        bool defense=false,ego=false;
        if(committed&&get_int(current,"GetID",view_skill)&&view_skill>0&&
           get_int(committed,"GetID",model_skill)&&model_skill==view_skill&&
           get_bool(current,"IsDefense",defense)&&!defense&&
           get_bool(current,"IsEgoSkill",ego)&&!ego)
            out<<",\"linkedOrdinarySkill\":"<<model_skill;
    }
}
