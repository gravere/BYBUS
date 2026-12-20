// Optional MD8 video recipe evidence. No stage setter, combat callback or
// damage API is involved. Omit spans we cannot resolve with typed reads.
void tactics_spider_run(std::ostringstream &out,void *model,bool full) {
    Root save(get_ref(initialized_user_data(),"get_MirrorDungeonSaveData","UserMirrorDungeonSaveData"));
    if(!save.valid())return;
    bool running=false,ended=true,hard=true;
    int32_t dungeon=0,floor=-1,theme=0,stage=0;
    auto data=save.reference->get();
    Root current(ref_field(data,"currentInfo","MirrorDungeonCurrentInfo"));
    auto static_data=ref_field(model,"_classInfo","StageStaticData");
    if(!static_data)static_data=unique_model(model,"StageStaticData");
    Root def(static_data);
    if(!current.valid()||!def.valid()||
       !get_bool(data,"IsRunnginMirrorDungeon",running)||!running||
       !get_bool(data,"get_IsEndDungeon",ended)||ended||
       !get_bool(data,"IsHardModeOrHigher",hard)||hard||
       !get_int(data,"get_DungeonId",dungeon)||dungeon!=8||
       !get_int(data,"GetCurrentThemeId",theme)||theme<=0||
       !get_int(current.reference->get(),"GetCurrentFloorIndex",floor)||floor<0||floor>4||
       !get_int(def.reference->get(),"get_ID",stage)||stage<=0)return;
    out<<",\"spiderRun\":{\"dungeon\":"<<dungeon<<",\"floor\":"<<floor
        <<",\"theme\":"<<theme<<",\"stage\":"<<stage<<",\"hard\":false}";
    Root deck(formation_list(current.reference->get(),"get_DungeonUnitList","MirrorDungeonSaveUnitInfo"));
    int32_t n=0;
    if(!deck.valid()||!get_int(deck.reference->get(),"get_Count",n)||n<1||n>12)return;
    std::ostringstream identities;
    for(int32_t i=0;i<n;i++) {
        int id=0;
        if(!get_int(formation_item(deck.reference->get(),i,"MirrorDungeonSaveUnitInfo"),"GetPersonalityId",id)||id<=0)return;
        if(i)identities<<',';
        identities<<id;
    }
    int32_t side=0;uint32_t align=0;
    auto faction=api.klass("UNIT_FACTION");
    auto player=faction?api.field(faction,"PLAYER"):nullptr;
    if(!player||!(api.field_flags(player)&0x10u)||api.type(api.field_type(player))!="UNIT_FACTION"||
       api.value_size(faction,&align)!=sizeof(side))return;
    api.static_value(player,&side);
    bool include=true;void *args[]={&include,&side};
    auto models=tactics_units("GetAliveList","System.Boolean,UNIT_FACTION",args);
    const bool exact=models!=nullptr;
    if(!models) {
        void *all_args[]={&side,&include};
        models=tactics_units("GetModelList","UNIT_FACTION,System.Boolean",all_args);
    }
    Root alive(models);
    if(!alive.valid()||!get_int(alive.reference->get(),"get_Count",n)||n<1||n>24)return;
    std::ostringstream living;int written=0;
    void *ryoshu=nullptr;
    for(int32_t i=0;i<n;i++) {
        void *unit=formation_item(alive.reference->get(),i,"BattleUnitModel");
        int id=0,instance=0,hp=0;
        if(!get_int(unit,"GetUnitID",id)||id<=0||!get_int(unit,"get_InstanceID",instance)||!instance||
           !get_int(unit,"get_Hp",hp)||hp<0)return;
        if(hp==0){if(exact)return;continue;}
        if(written++)living<<',';
        living<<"{\"identity\":"<<id<<",\"unit\":"<<instance<<",\"hp\":"<<hp<<'}';
        if(id==10415)ryoshu=unit;
    }
    if(!written)return;
    out<<",\"spiderDeck\":["<<identities.str()<<"],\"spiderAlive\":["<<living.str()<<']';
    if(exact)out<<",\"spiderAliveExact\":true";
    if(!full)return;
    // Missing diagnostics must not become proof of zero deaths or no cut.
    Root dead(list_field(tactics_object_manager(),"_deadUnitList","BattleUnitModel"));
    if(dead.valid()&&get_int(dead.reference->get(),"get_Count",n)&&n>=0&&n<=64) {
        std::ostringstream deaths;bool known=true;
        for(int32_t i=0;i<n;i++) {
            int id=0;
            if(!get_int(formation_item(dead.reference->get(),i,"BattleUnitModel"),"GetUnitID",id)||id<=0){known=false;break;}
            if(i)deaths<<',';
            deaths<<id;
        }
        if(known)out<<",\"spiderDead\":["<<deaths.str()<<']';
    }
    Root previous(list_field(ryoshu,"_doneActionPrevTurnList","BattleActionModel"));
    if(previous.valid()&&get_int(previous.reference->get(),"get_Count",n)&&n>=0&&n<=64) {
        for(int32_t i=0;i<n;i++) {
            int id=0;
            auto skill=get_ref(formation_item(previous.reference->get(),i,"BattleActionModel"),"GetSkill","SkillModel");
            if(get_int(skill,"GetID",id)&&id==1041505){out<<",\"spiderCutSeen\":true";break;}
        }
    }
}
