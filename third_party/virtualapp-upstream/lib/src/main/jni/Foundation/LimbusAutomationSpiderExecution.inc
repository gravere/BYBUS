// Typed post-execution evidence, independent of the planner. Read the live
// actor's current-turn *completed* records; never derive a turn from a previous
// list (its wave/round ownership is not emitted). No Unity action is invoked.
limbus_managed::Ref spider_execution_actor() {
    int32_t side=0,count=0;uint32_t align=0;
    auto faction=api.klass("UNIT_FACTION");
    auto player=faction?api.field(faction,"PLAYER"):nullptr;
    if(!player||!(api.field_flags(player)&0x10u)||api.type(api.field_type(player))!="UNIT_FACTION"||
       api.value_size(faction,&align)!=sizeof(side))return nullptr;
    api.static_value(player,&side);
    bool include=true;void *args[]={&include,&side};
    Root list(tactics_units("GetAliveList","System.Boolean,UNIT_FACTION",args));
    if(!list.valid()||!get_int(list.reference->get(),"get_Count",count)||count<1||count>24)return nullptr;
    void *ryoshu=nullptr;
    for(int32_t i=0;i<count;++i) {
        auto unit=formation_item(list.reference->get(),i,"BattleUnitModel");
        int32_t identity=0;if(!get_int(unit,"GetUnitID",identity)||identity<=0)return nullptr;
        if(identity!=limbus_spider_execution::kRyoshu)continue;
        if(ryoshu)return nullptr;
        ryoshu=unit;
    }
    return limbus_managed::retain(api.gc,ryoshu);
}

bool spider_completed_action(void *a,void *actor,int32_t actorId,limbus_spider_execution::CompletedAction &out) {
    using namespace limbus_spider_execution;
    if(!a||ref_field(a,"_model","BattleUnitModel")!=actor)return false;
    bool done=false,settled=false,reused=true;
    int32_t reusedCount=-1,actionId=0,skillField=0,skillGetter=0;
    if(!bool_field(a,"_isDone",done)||!done||
       !bool_field(a,"_isDoneWithAction",settled)||!settled||
       !bool_field(a,"_isReusedAction",reused)||reused||
       !int_field(a,"_reusedTimes",reusedCount)||reusedCount!=0||
       !int_field(a,"_actionInstanceID",actionId)||actionId==0)return false;
    Root field(ref_field(a,"_skill","SkillModel"));
    Root getter(get_ref(a,"GetSkill","SkillModel"));
    if(!field.valid()||!getter.valid()||field.reference->get()!=getter.reference->get()||
       !get_int(field.reference->get(),"GetID",skillField)||skillField!=kCelestialCut||
       !get_int(getter.reference->get(),"GetID",skillGetter)||skillGetter!=kCelestialCut)return false;

    // A finished pooled object may now show a different skill. Without
    // provenance for that remap, fail closed instead of crediting its new id.
    auto previous_field=typed_field(a,"_previousSkillBeforeChanged","SkillModel");
    if(!previous_field)return false;
    void *previous=nullptr;api.field_value(a,previous_field,&previous);
    if(previous) {
        Root keep(previous);int32_t previousId=0;
        if(!keep.valid()||!get_int(keep.reference->get(),"GetID",previousId)||previousId!=kCelestialCut)return false;
    }
    // Completed flags alone could describe a retired action. Require a
    // populated actual attack target record; no HP/kill conclusion is made.
    Root targets(list_field(a,"_realAttackedTargetList","BattleUnitModel"));
    int32_t size=0;
    if(!targets.valid()||!get_int(targets.reference->get(),"get_Count",size)||size<1||size>64)return false;
    bool actual=false;
    for(int32_t i=0;i<size;++i) {
        int32_t targetId=0;
        const auto target=formation_item(targets.reference->get(),i,"BattleUnitModel");
        if(!get_int(target,"get_InstanceID",targetId)||targetId==0)return false;
        actual|=targetId!=actorId;
    }
    if(!actual)return false;
    out={actorId,kRyoshu,actionId,skillField,skillGetter,true,true,done,settled,true,actual};
    return true;
}

std::string spider_execution_frame(int32_t controller,bool outro,int64_t now) {
    using namespace limbus_spider_execution;
    // State belongs solely to Unity's capture thread. The stage handle is weak
    // and never used as output identity or to keep a finished battle alive.
    static Latch latch;
    static limbus_managed::Ref stage_model;
    static int32_t owner=0;
    static uint64_t battle=0;
    static int64_t last_bound=0,last_scan=0;
    static bool retiring=false;
    auto clear=[&](){
        latch.clear();stage_model.reset();owner=0;last_bound=last_scan=0;retiring=false;
    };
    if(!(smart_observation.load()&kObserverMask)) {
        if(owner)clear();
        return {};
    }
    auto output=[&]() {
        const auto &w=latch.witness();
        if(!w.known())return std::string{};
        std::ostringstream s;
        s<<",\"spiderExecutionWitness\":{\"pid\":"<<w.scope.pid
         <<",\"controller\":"<<w.scope.controller<<",\"battleGeneration\":"<<w.scope.battle
         <<",\"wave\":"<<w.scope.wave<<",\"turn\":"<<w.scope.turn<<",\"action\":"<<w.action
         <<",\"actor\":"<<w.actor<<",\"identity\":"<<kRyoshu<<",\"skill\":"<<kCelestialCut
         <<",\"at\":"<<w.capturedMs<<",\"source\":\"own_completed_this_turn\"}";
        return s.str();
    };
    if(controller==0&&!outro) {
        if(owner&&now-last_bound>15000)clear();
        return output();
    }
    if(outro)retiring=true;

    Root stage(defense_stage());
    Root model(get_ref(stage.valid()?stage.reference->get():nullptr,"get_StageModel","StageModel"));
    if(!model.valid())return outro?output():std::string{};
    auto world=model.reference->get();
    const bool same=owner&&stage_model&&stage_model->get()==world&&(controller==0||controller==owner);
    if(!same) {
        clear();
        if(controller==0)return {};
        auto weak=std::make_shared<limbus_managed::Reference>(api.gc,world,true);
        if(weak->get()!=world)return {};
        // First attach only within a verified, running normal MD8 fight.
        int32_t kind=0,dungeon=0;bool hard=true,running=false;
        Root save(get_ref(initialized_user_data(),"get_MirrorDungeonSaveData","UserMirrorDungeonSaveData"));
        if(!save.valid()||!tactics_enum(world,"get_StageType","STAGE_TYPE",kind)||
           !enum_is(kind,"STAGE_TYPE","MIRROR_DUNGEON")||
           !get_bool(save.reference->get(),"IsRunnginMirrorDungeon",running)||!running||
           !get_bool(save.reference->get(),"IsHardModeOrHigher",hard)||hard||
           !get_int(save.reference->get(),"get_DungeonId",dungeon)||dungeon!=8)return {};
        owner=controller;stage_model=weak;++battle;
        retiring=outro;
    } else if(retiring&&!outro&&controller!=0) {
        // Reappearance after an outro gap is not authority to reuse a witness.
        clear();
        return {};
    }
    last_bound=now;
    if(latch.witness().known())return output();
    if(!outro&&now-last_scan<250)return {};
    last_scan=now;
    int32_t turn=0,wave=-1,actorId=0,count=0;
    if(!get_int(stage.reference->get(),"GetCurrentRound",turn)||turn<1||
       !get_int(stage.reference->get(),"GetCurrentWaveIndex",wave)||wave<0)return {};
    const Scope scope{getpid(),owner,wave,turn,battle};
    latch.bind(scope);
    const auto actor=spider_execution_actor();
    if(!actor||!get_int(actor->get(),"get_InstanceID",actorId)||actorId==0)return {};
    Root done(list_field(actor->get(),"_doneActionThisTurnList","BattleActionModel"));
    if(!done.valid()||!get_int(done.reference->get(),"get_Count",count)||count<1||count>64)return {};
    for(int32_t i=0;i<count;++i) {
        Root action(formation_item(done.reference->get(),i,"BattleActionModel"));
        CompletedAction evidence{};
        if(!action.valid()||!spider_completed_action(action.reference->get(),actor->get(),actorId,evidence))continue;
        int32_t settledTurn=0,settledWave=-1;
        if(!get_int(stage.reference->get(),"GetCurrentRound",settledTurn)||settledTurn!=turn||
           !get_int(stage.reference->get(),"GetCurrentWaveIndex",settledWave)||settledWave!=wave)return {};
        if(!latch.observe(scope,evidence,now))continue;
        __android_log_print(ANDROID_LOG_INFO,"LimbusAutomation",
            "SpiderExecutionWitness pid=%d controller=%d battle=%llu wave=%d turn=%d action=%d actor=%d identity=%d skill=%d",
            scope.pid,scope.controller,static_cast<unsigned long long>(scope.battle),scope.wave,scope.turn,evidence.action,
            evidence.actor,kRyoshu,kCelestialCut);
        return output();
    }
    return {};
}
