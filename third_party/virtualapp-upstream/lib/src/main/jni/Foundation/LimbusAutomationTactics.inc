// Optional read-only operation data. A hand belongs to a live action, not the
// position of a portrait in the saved team. Never invoke a selector or a skill.
extern std::atomic<int32_t> battle_features;
std::atomic<int32_t> smart_observation{0};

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

void tactics_threats(std::ostringstream &out,void *action) {
    add_get_int(out,action,"GetCurrentSpeed","speed");
    add_get_int(out,action,"NumberOfAttackActionTargetingThisAsMainByOnlyEnemy","incoming");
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
        add_get_bool(out,skill,"HasSuperCoin","red");
        add_get_int(out,skill,"GetStaticCoinNum","coins");
        add_get_int(out,skill,"GetCoinScale","scale");
        add_get_int(out,skill,"GetSkillDefaultPower","power");
        add_get_int(out,get_ref(source,"get_UnitModel","BattleUnitModel"),"get_Mp","sanity");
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

template<typename Emit> void tactics_hand(std::ostringstream &out,void *slot,void *unit,void *selected,void *portrait,Emit emit) {
    add_get_int(out,unit,"GetUnitID","identity");
    add_get_int(out,unit,"get_Mp","sanity");
    add_get_int(out,unit,"get_Hp","hp");
    add_get_int(out,unit,"get_MaxHp","maxHp");
    bool forced=true,locked=true,eroded=false;
    tactics_threats(out,get_ref(slot,"get_SinAction","SinActionModel"));
    bool known=get_bool(unit,"IsErodedThisTurn",eroded)&&!eroded&&get_bool(unit,"IsUncontrollable",forced)&&portrait&&bool_field(portrait,"_isUncontrollable",locked);
    out<<",\"playable\":"<<(known&&!forced&&!locked?"true":"false")<<",\"picked\":"<<id_of(selected);
    auto current=get_ref(get_ref(selected,"get_UnitSin","UnitSinModel"),"GetSkill","SkillModel");
    int32_t selected_color=0;
    if(current&&api.value(api.method(api.object_class(current),"GetAttributeType","","ATTRIBUTE_TYPE",false,true),current,selected_color)&&
       enum_is(selected_color,"ATTRIBUTE_TYPE","VIOLET"))out<<",\"pickedColor\":7";
    tactics_status(out,unit);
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
        out<<"{\"id\":"<<id_of(card)<<",\"skill\":"<<skill_id<<",\"tier\":"<<tier;
        if(api.value(api.method(api.object_class(skill),"GetAttributeType","","ATTRIBUTE_TYPE",false,true),skill,attr)) {
            int key=0;
            for(auto color:{"CRIMSON","SCARLET","AMBER","SHAMROCK","AZURE","INDIGO","VIOLET"}) {
                ++key;
                if(enum_is(attr,"ATTRIBUTE_TYPE",color)){out<<",\"color\":"<<key;break;}
            }
        }
        add_get_int(out,skill,"GetStaticCoinNum","coins");
        add_get_int(out,skill,"GetCoinScale","scale");
        add_get_int(out,skill,"GetSkillDefaultPower","power");
        add_get_int(out,skill,"GetOriginAttackWeight","weight");
        bool marked=false;
        if(tactics_order(sin,marked))out<<",\"ordered\":"<<(marked?"true":"false");
        out<<'}';
        // capture_ego publishes the same two Unity objects for chain restoration.
        // A second entry with an identical ID and path makes hit testing ambiguous.
        if(!(battle_features.load()&1))emit(card,true,"battle_smart_skill");
    }
    out<<']';
}
