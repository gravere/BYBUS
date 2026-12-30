// Included inside the observer namespace. Read visible game panels on the Unity thread only.
// No business methods, server requests, managed offsets or locally inferred currency balances.
const void *typed_field(void *owner,const char *name,const char *type) {
    if(!owner)return nullptr;
    void *klass=api.object_class(owner);
    const void *f=api.field(klass,name);
    return f&&(api.field_flags(f)&0x10u)==0&&api.type(api.field_type(f))==type?f:nullptr;
}
void *ref_field(void *owner,const char *name,const char *type) {
    const void *f=typed_field(owner,name,type);void *value=nullptr;
    if(f)api.field_value(owner,f,&value);
    return value;
}
// Generic list-item fields are read through IL2CPP boxing, then checked against the concrete model.
void *model_field(void *owner,const char *name,const char *type) {
    if(!owner)return nullptr;
    const void *f=api.field(api.object_class(owner),name);void *expected=api.klass(type);
    if(!f||(api.field_flags(f)&0x10u)||!expected)return nullptr;
    void *value=api.field_object(f,owner);
    return value&&api.assignable(expected,api.object_class(value))?value:nullptr;
}
// Only resolve a unique field of the expected concrete UI model, including closed generic bases.
void *unique_model(void *owner,const char *type) {
    if(!owner)return nullptr;
    void *expected=api.klass(type),*found=nullptr;if(!expected)return nullptr;
    void *c=api.object_class(owner);int total=0;
    for(int depth=0;c&&depth<6;++depth,c=api.parent(c)) {
        void *iter=nullptr;
        while(const void *f=api.fields(c,&iter)) {
            if(++total>128)return nullptr;
            if(api.field_flags(f)&0x10u)continue;
            void *declared=api.class_from_type(api.field_type(f));
            if(!declared||!api.assignable(expected,declared))continue;
            void *value=api.field_object(f,owner);
            if(value&&api.assignable(expected,api.object_class(value))) {
                if(found&&found!=value)return nullptr;found=value;
            }
        }
    }
    return found;
}
bool int_field(void *owner,const char *name,int32_t &value) {
    const void *f=typed_field(owner,name,"System.Int32");if(!f)return false;
    api.field_value(owner,f,&value);return true;
}
bool bool_field(void *owner,const char *name,bool &value) {
    const void *f=typed_field(owner,name,"System.Boolean");if(!f)return false;
    api.field_value(owner,f,&value);return true;
}
int32_t id_of(void *o) {int32_t id=0;if(o)api.value(instance_id,o,id);return id;}
bool get_int(void *owner,const char *name,int32_t &out) {
    return owner&&api.value(api.method(api.object_class(owner),name,"","System.Int32",false,true),owner,out);
}
bool get_bool(void *owner,const char *name,bool &out) {
    return owner&&api.value(api.method(api.object_class(owner),name,"","System.Boolean",false,true),owner,out);
}
bool login_input_ready(void *login) {
    // The blocker GameObject remains active after initialization. Its Graphic's
    // enabled/raycast state, not the object's presence, decides whether a title tap can land.
    void *block=model_field(login,"img_blockInput","UnityEngine.UI.Image");
    bool enabled=false,raycast=false;
    if(!block||!owned_by(block,login)||!get_bool(block,"get_enabled",enabled)||
        !get_bool(block,"get_raycastTarget",raycast))return false;
    return !visible(block)||!enabled||!raycast;
}
void *get_ref(void *owner,const char *name,const char *type) {
    return owner?api.call(api.method(api.object_class(owner),name,"",type,false,true),owner):nullptr;
}
void add_int(std::ostringstream &out,void *owner,const char *field,const char *key) {
    int32_t value;if(int_field(owner,field,value))out<<','<<quote(key)<<':'<<value;
}
void add_get_int(std::ostringstream &out,void *owner,const char *method,const char *key) {
    int32_t value;if(get_int(owner,method,value))out<<','<<quote(key)<<':'<<value;
}
void add_get_bool(std::ostringstream &out,void *owner,const char *method,const char *key) {
    bool value;if(get_bool(owner,method,value))out<<','<<quote(key)<<':'<<(value?"true":"false");
}
void add_bool(std::ostringstream &out,void *owner,const char *field,const char *key) {
    bool value;if(bool_field(owner,field,value))out<<','<<quote(key)<<':'<<(value?"true":"false");
}
bool enum_is(int32_t value,const char *type,const char *literal);
void add_daily_currency(std::ostringstream &out,void *data,const char *getter="get_RequiredItem") {
    void *item=get_ref(data,getter,"Element");int32_t type=0,id=0;
    if(!item)return;
    add_get_int(out,item,"get_Num","unitCost");
    if(api.value(api.method(api.object_class(item),"get_Type","","ELEMENT_TYPE"),item,type)&&get_int(item,"get_Id",id))
        out<<",\"usesModules\":"<<((enum_is(type,"ELEMENT_TYPE","ITEM")&&enum_is(id,"ITEM_ID","ENKEPHALIN_MODULE"))?"true":"false");
}
void *button_field(void *owner,const char *field) {
    if(!owner)return nullptr;
    const void *f=api.field(api.object_class(owner),field);
    void *slot=api.klass("UISlot");void *button=nullptr;
    if(!f || (api.field_flags(f)&0x10u) || !slot || !api.assignable(slot,api.class_from_type(api.field_type(f))))return nullptr;
    api.field_value(owner,f,&button);
    return button;
}
void add_button(std::ostringstream &out,void *owner,const char *field,const char *key) {
    void *button=button_field(owner,field);
    if(button&&visible(button))out<<','<<quote(key)<<':'<<id_of(button);
}
void add_selected(std::ostringstream &out,void *owner,const char *field,const char *key) {
    void *button=button_field(owner,field);bool selected=false;
    if(button&&api.value(api.method(api.object_class(button),"get_IsFoucused","","System.Boolean",false,true),button,selected))
        out<<','<<quote(key)<<':'<<(selected?"true":"false");
}
void add_active_object(std::ostringstream &out,void *owner,const char *field,const char *key) {
    void *object=ref_field(owner,field,"UnityEngine.GameObject");bool value=false;
    if(object&&api.value(active,object,value))out<<','<<quote(key)<<':'<<(value?"true":"false");
}
bool enum_is(int32_t value,const char *type,const char *literal) {
    void *c=api.klass(type);const void *f=c?api.field(c,literal):nullptr;int32_t known=0;uint32_t align=0;
    if(!f||!(api.field_flags(f)&0x10u)||api.type(api.field_type(f))!=type||api.value_size(c,&align)!=sizeof(known))return false;
    api.static_value(f,&known);return value==known;
}
// Read the bound phase, not the GameObject name or the bottom-bar index.
const char *lower_menu_phase(void *o) {
    const char *type="MainUI.MAINUI_PHASE_TYPE";
    auto f=typed_field(o,"_phaseType",type);int32_t phase=0;uint32_t alignment=0;
    if(!f||api.value_size(api.klass(type),&alignment)!=sizeof(phase))return nullptr;
    api.field_value(o,f,&phase);
    for(const char *v:{"Lobby","Stage","Personality"})
        if(enum_is(phase,type,v))return v;
    return nullptr;
}
void add_mirror_theme_difficulty(std::ostringstream &s,int32_t difficulty) {
    const char *type="Dungeon.Mirror.MIRROR_DUNGEON_DIFFICULTY_TYPEINDEX";
    const bool hard=enum_is(difficulty,type,"HARD");
    const bool infinity=enum_is(difficulty,type,"INFINITY")||enum_is(difficulty,type,"EXTREME");
    s<<",\"difficulty\":"<<difficulty<<",\"hard\":"<<(hard||infinity?"true":"false")
        <<",\"hardOnly\":"<<(hard?"true":"false")<<",\"infinity\":"<<(infinity?"true":"false")
        <<",\"normal\":"<<(enum_is(difficulty,type,"NORMAL")?"true":"false");
}
void add_mirror_save(std::ostringstream &s,void *save) {
    add_get_bool(s,save,"IsRunnginMirrorDungeon","running");
    // IsHardMode becomes false after entering Infinity/Extreme. Every consumer
    // uses "hard" as the plan's difficulty family, including resume and rewards.
    add_get_bool(s,save,"IsHardModeOrHigher","hard");
    add_get_bool(s,save,"IsHardMode","hardOnly");
    add_get_bool(s,save,"IsInfinityOrHigher","infinity");add_get_bool(s,save,"IsClearDungeon","cleared");
    add_get_bool(s,save,"get_IsEndDungeon","ended");
    add_get_bool(s,save,"CanEnter_InfinityFloor","canExtend");
    add_get_bool(s,save,"CanEnter_ExtremeFloor","canExtendExtreme");
    add_get_int(s,save,"GetCurrentThemeId","theme");add_get_int(s,save,"get_DungeonId","dungeon");
    add_get_bool(s,save,"IsHardAllFloor","hardAllFloors");add_get_int(s,save,"GetMaxFloorCount","floors");
    void *current=ref_field(save,"currentInfo","MirrorDungeonCurrentInfo");
    add_get_int(s,current,"GetCurrentFloorIndex","floor");add_get_int(s,current,"GetLastClearedFloorIndex","clearedFloor");
    add_get_int(s,current,"get_Cost","cost");
}
// Additional read-only directory provenance for interrupted tasks. The main tile
// and the side Enter button are distinct controls. Never invoke either callback.
void *popup_unwrap_action(void *callback);
struct MirrorDirectoryRun {
    int32_t dungeon=0,floor=-1,cleared=-2,theme=0;
    bool hard=false,infinity=false;
    bool read(void *save) {
        bool running=false,ended=true,cleared_run=true;
        Root current(ref_field(save,"currentInfo","MirrorDungeonCurrentInfo"));
        return current.valid()&&get_bool(save,"IsRunnginMirrorDungeon",running)&&running&&
            get_bool(save,"get_IsEndDungeon",ended)&&!ended&&
            get_bool(save,"IsClearDungeon",cleared_run)&&!cleared_run&&
            get_bool(save,"IsHardModeOrHigher",hard)&&get_bool(save,"IsInfinityOrHigher",infinity)&&
            get_int(save,"get_DungeonId",dungeon)&&dungeon>0&&get_int(save,"GetCurrentThemeId",theme)&&theme>0&&
            get_int(current.reference->get(),"GetCurrentFloorIndex",floor)&&floor>=0&&floor<=14&&
            get_int(current.reference->get(),"GetLastClearedFloorIndex",cleared)&&cleared>=-1&&cleared<=floor;
    }
    bool same(const MirrorDirectoryRun &other) const {
        return dungeon==other.dungeon&&floor==other.floor&&cleared==other.cleared&&theme==other.theme&&
            hard==other.hard&&infinity==other.infinity;
    }
};
// Read the single bound UnityAction; never run it or follow arbitrary fields.
// Keep a bounded passive trace so a missing binding is not misreported as a missing save.
struct MirrorDirectoryButtonTrace {
    const char *status="missing_button";
    int32_t button=0, main=0, invocation_count=-1, runtime_count=-1, persistent_count=-1, cached_persistent_count=-1;
    bool target_matches=false,value_model=false,declaring_matches=false,model_class_matches=false;
    bool ask_checked=false,ask_scenario=false,ask_panel=false,reentry_event_owner=false,reentry_event_declaring=false;
    const char *owner_proof="none";
    std::string slot_type, field_type, method, target_type, invokable_type, reentry_event_method;
    void append(std::ostringstream &out) const {
        out<<",\"controlProof\":{\"status\":"<<quote(status)<<",\"button\":"<<button
            <<",\"main\":"<<main<<",\"invocationCount\":"<<invocation_count
            <<",\"targetMatches\":"<<(target_matches?"true":"false")
            <<",\"ownerProof\":"<<quote(owner_proof)
            <<",\"valueModel\":"<<(value_model?"true":"false")
            <<",\"declaringMatches\":"<<(declaring_matches?"true":"false")
            <<",\"modelClassMatches\":"<<(model_class_matches?"true":"false");
        if(ask_checked)
            out<<",\"askScenario\":"<<(ask_scenario?"true":"false")
                <<",\"askPanel\":"<<(ask_panel?"true":"false")
                <<",\"reentryEventOwner\":"<<(reentry_event_owner?"true":"false")
                <<",\"reentryEventDeclaring\":"<<(reentry_event_declaring?"true":"false");
        if(!reentry_event_method.empty())out<<",\"reentryEventMethod\":"<<reentry_event_method;
        if(!slot_type.empty())out<<",\"slotType\":"<<quote(slot_type.substr(0,100));
        if(!field_type.empty())out<<",\"fieldType\":"<<quote(field_type.substr(0,100));
        if(!method.empty())out<<",\"method\":"<<method;
        if(!target_type.empty())out<<",\"targetType\":"<<quote(target_type.substr(0,100));
        if(!invokable_type.empty())out<<",\"invokableType\":"<<quote(invokable_type.substr(0,100));
        if(runtime_count>=0)out<<",\"runtimeCount\":"<<runtime_count;
        if(persistent_count>=0)out<<",\"persistentCount\":"<<persistent_count;
        if(cached_persistent_count>=0)out<<",\"cachedPersistentCount\":"<<cached_persistent_count;
        out<<'}';
    }
};
// UnityClickEvent is the game's concrete UnityEvent subclass. Read only the exact
// reference fields of Unity's listener containers; no preparation, invocation or
// arbitrary wrapper traversal. Both serialized and materialized persistent lists
// must be empty so one valid runtime listener cannot mask a second action.
void *mirror_directory_runtime_list(void *calls,const char *field,const char *element_type) {
    if(!calls)return nullptr;
    const auto f=api.field(api.object_class(calls),field);
    if(!f||(api.field_flags(f)&0x10u))return nullptr;
    const auto declared=api.field_type(f);
    const auto name=api.type(declared);
    if(name!="System.Collections.Generic.List<"+std::string(element_type)+">"&&
       name!="System.Collections.Generic.List`1<"+std::string(element_type)+">")return nullptr;
    void *list=nullptr;api.field_value(calls,f,&list);
    return list&&api.object_class(list)==api.class_from_type(declared)?list:nullptr;
}
void *mirror_directory_single_runtime_action(void *event,MirrorDirectoryButtonTrace &trace) {
    void *event_class=api.klass("UnityClickEvent");
    void *unity_event=api.klass("UnityEngine.Events.UnityEvent");
    if(!event||!event_class||!unity_event||api.object_class(event)!=event_class||api.parent(event_class)!=unity_event) {
        trace.status="unknown_click_event";return nullptr;
    }
    Root calls(ref_field(event,"m_Calls","UnityEngine.Events.InvokableCallList"));
    Root group(ref_field(event,"m_PersistentCalls","UnityEngine.Events.PersistentCallGroup"));
    Root serialized(group.valid()?mirror_directory_runtime_list(group.reference->get(),"m_Calls","UnityEngine.Events.PersistentCall"):nullptr);
    Root cached(calls.valid()?mirror_directory_runtime_list(calls.reference->get(),"m_PersistentCalls","UnityEngine.Events.BaseInvokableCall"):nullptr);
    Root runtime(calls.valid()?mirror_directory_runtime_list(calls.reference->get(),"m_RuntimeCalls","UnityEngine.Events.BaseInvokableCall"):nullptr);
    if(!serialized.valid()||!cached.valid()||!runtime.valid()) {
        trace.status="unreadable_click_event_lists";return nullptr;
    }
    if(!get_int(serialized.reference->get(),"get_Count",trace.persistent_count)||
       !get_int(cached.reference->get(),"get_Count",trace.cached_persistent_count)||
       !get_int(runtime.reference->get(),"get_Count",trace.runtime_count)) {
        trace.status="unreadable_listener_counts";return nullptr;
    }
    if(trace.persistent_count!=0||trace.cached_persistent_count!=0||trace.runtime_count!=1) {
        trace.status="ambiguous_click_event_listeners";return nullptr;
    }
    const auto at=api.method(api.object_class(runtime.reference->get()),"get_Item","System.Int32","UnityEngine.Events.BaseInvokableCall");
    int32_t index=0;void *args[]={&index};
    Root row(api.call(at,runtime.reference->get(),args));
    void *invokable=api.klass("UnityEngine.Events.InvokableCall");
    void *row_class=row.valid()?api.object_class(row.reference->get()):nullptr;
    if(row_class)trace.invokable_type=api.type(api.class_type(row_class));
    if(!row_class||!invokable||row_class!=invokable) {
        trace.status="unknown_runtime_invokable";return nullptr;
    }
    void *listener=ref_field(row.reference->get(),"Delegate","UnityEngine.Events.UnityAction");
    if(!listener)trace.status="missing_runtime_delegate";
    return listener;
}
// The observed Model is a nested CLR value type. The field getter boxes one
// copy and the UnityAction target boxes another. Verify its complete known
// instance shape and the actual reference-valued fields, not object headers,
// offsets, a name-only match, or equality code supplied by the game.
bool mirror_directory_value_owner(void *actual,void *live,void *klass,MirrorDirectoryButtonTrace &trace) {
    if(!actual||!live||!klass)return false;
    trace.model_class_matches=api.object_class(actual)==klass&&api.object_class(live)==klass;
    void *value_type=api.klass("System.ValueType");
    trace.value_model=api.is_value_type(klass)&&value_type&&api.parent(klass)==value_type;
    if(!trace.model_class_matches||!trace.value_model)return false;
    const void *save=api.field(klass,"_userData"),*config=api.field(klass,"_defaultStaticData"),*event=api.field(klass,"_enterEvent");
    if(!save||!config||!event||save==config||save==event||config==event)return false;
    if(api.type(api.field_type(save))!="UserMirrorDungeonSaveData"||
       api.type(api.field_type(config))!="MirrorDungeonStaticData")return false;
    void *base=api.klass("System.Delegate");
    void *event_class=api.class_from_type(api.field_type(event));
    if(!base||!event_class||event_class==base||api.is_value_type(event_class)||!api.assignable(base,event_class))return false;
    unsigned known=0;int total=0;void *iter=nullptr;
    while(const void *f=api.fields(klass,&iter)) {
        if(++total>8)return false;
        if(api.field_flags(f)&0x10u)continue;  // Ignore type-wide statics, never read them.
        unsigned bit=f==save?1u:f==config?2u:f==event?4u:0u;
        if(!bit||known&bit)return false;
        known|=bit;
    }
    if(known!=7u)return false;
    auto identical=[&](const void *field,bool required) {
        auto ref=[&](void *o) {void *value=nullptr;api.field_value(o,field,&value);return value;};
        void *raw_a=ref(actual);Root a(raw_a);
        void *raw_b=ref(live);Root b(raw_b);
        if(!raw_a||!raw_b)return !required&&!raw_a&&!raw_b;
        return a.valid()&&b.valid()&&a.reference->get()==b.reference->get();
    };
    // A missing default configuration can be an equal optional field; the
    // positively identified running save must itself resolve the active config.
    return identical(save,true)&&identical(config,false)&&identical(event,true);
}
bool mirror_directory_method_identity(void *method,void *klass,const std::string &reported,bool &owner_matches) {
    if(!method||!klass||reported.size()<3||reported.front()!='"'||reported.back()!='"')return false;
    // Keep the runtime name exact; a truncated or escaped name is not proof.
    const std::string expected=reported.substr(1,reported.size()-2);
    if(expected.find('\\')!=std::string::npos)return false;
    Root declaring(get_ref(method,"get_DeclaringType","System.Type"));
    Root type(api.type_object(api.class_type(klass)));
    owner_matches=declaring.valid()&&type.valid()&&declaring.reference->get()==type.reference->get();
    if(!owner_matches||!api.method(klass,expected.c_str(),"","System.Void"))return false;
    int candidates=0;void *iter=nullptr;
    while(Method m=api.methods(klass,&iter)) {
        const char *name=api.method_name(m);
        if(name&&expected==name&&++candidates>1)return false;
    }
    return candidates==1;
}
bool mirror_directory_callback(void *button,void *expected,const char *method_name,MirrorDirectoryButtonTrace &trace,
        void *boxed_model=nullptr,bool strict_ask=false) {
    const auto field=api.field(api.object_class(button),"_onClick");
    if(field)trace.field_type=api.type(api.field_type(field));
    Root event(trace.field_type=="UnityClickEvent"?ref_field(button,"_onClick","UnityClickEvent"):nullptr);
    Root action(trace.field_type=="UnityClickEvent"?
        mirror_directory_single_runtime_action(event.valid()?event.reference->get():nullptr,trace):
        ref_field(button,"_onClick","UnityEngine.Events.UnityAction"));
    if(!action.valid()){
        if(trace.field_type!="UnityClickEvent")trace.status="missing_unity_action";
        return false;
    }
    Root callback(popup_unwrap_action(action.reference->get()));
    if(!callback.valid()) {
        Root list(get_ref(action.reference->get(),"GetInvocationList","System.Delegate[]"));
        if(list.valid())trace.invocation_count=length(list.reference->get());
        Root raw_method(get_ref(action.reference->get(),"get_Method","System.Reflection.MethodInfo"));
        if(raw_method.valid())trace.method=managed_json(get_ref(raw_method.reference->get(),"get_Name","System.String"),80);
        Root raw_target(get_ref(action.reference->get(),"get_Target","System.Object"));
        if(raw_target.valid())trace.target_type=api.type(api.class_type(api.object_class(raw_target.reference->get())));
        trace.status="unreadable_single_action";return false;
    }
    trace.invocation_count=1;
    Root target(get_ref(callback.reference->get(),"get_Target","System.Object"));
    if(target.valid())if(void *k=api.object_class(target.reference->get()))trace.target_type=api.type(api.class_type(k));
    trace.target_matches=target.valid()&&target.reference->get()==expected;
    Root method(get_ref(callback.reference->get(),"get_Method","System.Reflection.MethodInfo"));
    if(method.valid())trace.method=managed_json(get_ref(method.reference->get(),"get_Name","System.String"),80);
    if(method_name&&trace.method!=quote(method_name)){trace.status="wrong_action_method";return false;}
    if((boxed_model||strict_ask)&&!mirror_directory_method_identity(method.valid()?method.reference->get():nullptr,
            boxed_model?boxed_model:api.object_class(expected),trace.method,trace.declaring_matches)) {
        trace.status="wrong_confirm_declaration";return false;
    }
    if(trace.target_matches)trace.owner_proof="same_instance";
    else if(boxed_model&&target.valid()&&mirror_directory_value_owner(target.reference->get(),expected,boxed_model,trace)) {
        trace.target_matches=true;trace.owner_proof="same_boxed_value";
    }
    if(!trace.target_matches){trace.status="wrong_action_owner";return false;}
    return true;
}
bool mirror_directory_button(void *button,void *main,void *owner,void *target,const char *method,
        MirrorDirectoryButtonTrace &trace,void *boxed_model=nullptr,bool strict_ask=false) {
    trace.button=id_of(button);trace.main=id_of(main);
    if(!button){trace.status="missing_button";return false;}
    if(button==main){trace.status="same_as_dungeon_tile";return false;}
    if(!owned_by(button,owner)){trace.status="outside_owner";return false;}
    if(!mirror_directory_callback(button,target,method,trace,boxed_model,strict_ask))return false;
    if(!control_reachable(button)){trace.status="blocked_pointer_hit";return false;}
    trace.status="bound";return true;
}
bool mirror_directory_descendant(void *o,void *ancestor) {
    int32_t parent_id=0;
    if(!ancestor||!api.value(instance_id,ancestor,parent_id)||parent_id==0)return false;
    for(int depth=0;o&&depth<20;++depth,o=api.call(transform_parent,o)) {
        int32_t id=0;
        if(!api.value(instance_id,o,id))return false;
        if(id==parent_id)return true;
    }
    return false;
}
bool mirror_directory_ask_state(void *ask,void *panel,void *button,MirrorDirectoryButtonTrace &trace) {
    trace.ask_checked=true;
    const char *state_type="MIRROR_DUNGEON_ASK_POPUP_UI_SCENARIO";
    const auto state=typed_field(ask,"_status",state_type);
    void *scenario=api.klass(state_type);
    uint32_t align=0;int32_t current=0;
    if(!state||!scenario||api.value_size(scenario,&align)!=sizeof(current))return false;
    api.field_value(ask,state,&current);
    trace.ask_scenario=enum_is(current,state_type,"RE_ENTRY");
    if(!trace.ask_scenario)return false;
    trace.status="ask_reentry_panel_not_owned";
    Root reentry(ref_field(ask,"_reEntryPanel","UnityEngine.GameObject"));
    bool shown=false;
    if(!button||!reentry.valid()||!api.value(active,reentry.reference->get(),shown)||!shown||!game_object_transform)return false;
    Root reentry_transform(api.call(game_object_transform,reentry.reference->get()));
    Root ask_transform(api.call(get_transform,ask));
    Root button_transform(api.call(get_transform,button));
    trace.ask_panel=reentry_transform.valid()&&ask_transform.valid()&&button_transform.valid()&&
        mirror_directory_descendant(reentry_transform.reference->get(),ask_transform.reference->get())&&
        mirror_directory_descendant(button_transform.reference->get(),reentry_transform.reference->get());
    if(!trace.ask_panel)return false;
    for(const char *name:{"_entryConfirmButton","_entryCancelButton","_giveUpConfirmButton","_startOtherConfirmButton"}) {
        void *other=button_field(ask,name);
        if(other&&(other==button||visible(other))) {trace.status="ask_conflicting_panel";return false;}
    }
    // The inner action may legitimately be a compiler closure, so this
    // trace does not grant or withhold clicks. The typed visible RE_ENTRY
    // branch, same save, and exact sole button callback own authorization.
    Root event(ref_field(ask,"_reEnterEvent","DelegateEvent"));
    Root d(event.valid()?popup_unwrap_action(event.reference->get()):nullptr);
    if(!d.valid())return true;
    Root target(get_ref(d.reference->get(),"get_Target","System.Object"));
    trace.reentry_event_owner=target.valid()&&target.reference->get()==panel;
    Root method(get_ref(d.reference->get(),"get_Method","System.Reflection.MethodInfo"));
    if(method.valid())trace.reentry_event_method=managed_json(get_ref(method.reference->get(),"get_Name","System.String"),80);
    mirror_directory_method_identity(method.valid()?method.reference->get():nullptr,
        api.object_class(panel),trace.reentry_event_method,trace.reentry_event_declaring);
    return true;
}
void add_existing_mirror_directory(std::ostringstream &out,void *panel,void *entry,void *ask) {
    if(!entry||!visible(entry)||!owned_by(entry,panel)||!api.declaring_type)return;
    void *entry_class=api.klass("MainUI.MirrorDungeonEntranceUIObject");
    const void *field=api.field(api.object_class(entry),"_model");
    void *declared=field?api.class_from_type(api.field_type(field)):nullptr;
    const char *name=declared?api.class_name(declared):nullptr;
    if(!field||!entry_class||!name||std::strcmp(name,"Model")!=0||
        (api.field_flags(field)&0x10u)||api.declaring_type(declared)!=entry_class)return;
    Root model(api.field_object(field,entry));
    if(!model.valid()||api.object_class(model.reference->get())!=declared)return;
    bool running=false,ended=true;
    if(!get_bool(model.reference->get(),"IsRunning",running)||!get_bool(model.reference->get(),"IsEndDungeon",ended))return;
    out<<",\"directoryModelRunning\":"<<(running?"true":"false");
    if(!running||ended)return;
    Root save(ref_field(model.reference->get(),"_userData","UserMirrorDungeonSaveData"));
    Root config(get_ref(model.reference->get(),"GetStaticData","MirrorDungeonStaticData"));
    int32_t static_dungeon=0;
    MirrorDirectoryRun live;
    if(!save.valid()||!config.valid()||!live.read(save.reference->get())||
        !get_int(config.reference->get(),"GetID",static_dungeon)||static_dungeon!=live.dungeon)return;
    int32_t review=0,confirm=0;
    MirrorDirectoryButtonTrace trace;
    if(ask&&visible(ask)&&owned_by(ask,panel)) {
        void *button=button_field(ask,"_reEntryConfirmButton");
        int32_t ask_dungeon=0;
        Root own_save(get_ref(ask,"GetSaveData","UserMirrorDungeonSaveData"));MirrorDirectoryRun own;
        trace.status="ask_save_mismatch";
        if(ref_field(ask,"_entrancePanel","MainUI.MirrorDungeonEntranceScrollUIPanel")==panel&&
            int_field(ask,"_dungeonId",ask_dungeon)&&ask_dungeon==live.dungeon&&
            own_save.valid()&&own.read(own_save.reference->get())&&live.same(own)) {
            trace.status="ask_wrong_scenario";
            if(mirror_directory_ask_state(ask,panel,button,trace)&&
                mirror_directory_button(button,nullptr,ask,ask,nullptr,trace,nullptr,true))confirm=id_of(button);
        }
    } else {
        if(const auto field=api.field(api.object_class(entry),"btn_sub"))trace.slot_type=api.type(api.field_type(field));
        void *button=button_field(entry,"btn_sub");
        if(mirror_directory_button(button,button_field(entry,"btn_main"),panel,model.reference->get(),"Confirm",trace,declared))
            review=id_of(button);
    }
    const int32_t panel_id=id_of(panel),item_id=id_of(entry);
    if(!panel_id||!item_id)return;
    out<<",\"existingDirectory\":{\"schema\":1,\"panel\":"<<panel_id
        <<",\"item\":"<<item_id<<",\"dungeon\":"<<live.dungeon
        <<",\"floor\":"<<live.floor<<",\"clearedFloor\":"<<live.cleared<<",\"theme\":"<<live.theme
        <<",\"hard\":"<<(live.hard?"true":"false")<<",\"infinity\":"<<(live.infinity?"true":"false")
        <<",\"running\":true,\"ended\":false,\"cleared\":false,\"review\":"<<review<<",\"confirm\":"<<confirm;
    trace.append(out);out<<'}';
}
void add_text(std::ostringstream &out,void *owner,const char *field,const char *key) {
    if(!owner)return;
    const void *f=api.field(api.object_class(owner),field);void *t=nullptr;
    void *base=api.klass("TMPro.TMP_Text");
    if(!f || (api.field_flags(f)&0x10u) || !base || !api.assignable(base,api.class_from_type(api.field_type(f))))return;
    api.field_value(owner,f,&t);
    if(t&&visible(t))out<<','<<quote(key)<<':'<<managed_json(api.call(tmp_text,t),160);
}
// Read one bounded numeric label, not a localized caption or arbitrary screen text.
// TMP's parsed text removes formatting tags without changing the displayed number.
bool formation_number_text(const uint16_t *chars,int n,int32_t &value,int32_t expected_total=-1) {
    if(!chars||n<1||n>24)return false;
    int first=0,second=0,digits=0,second_digits=0;bool slash=false;
    for(int i=0;i<n;++i) {
        const auto ch=chars[i];
        if(ch==' '||ch=='\t'||ch=='\n'||ch=='\r'||ch==0xa0)continue;
        if(ch=='/'&&!slash&&digits>0&&expected_total>=0){slash=true;continue;}
        if(ch<'0'||ch>'9')return false;
        int &count=slash?second_digits:digits;int &number=slash?second:first;
        if(++count>2)return false;number=number*10+ch-'0';
    }
    if(!digits||first>12||(slash&&second_digits&&second!=expected_total))return false;
    value=first;return true;
}
bool formation_number(void *owner,const char *field,int32_t &value,int32_t expected_total=-1) {
    void *label=model_field(owner,field,"TMPro.TMP_Text");
    if(!label||!visible(label))return false;
    void *text=get_ref(label,"GetParsedText","System.String");
    return text&&formation_number_text(api.string_chars(text),api.string_length(text),value,expected_total);
}
template<typename F> void visible_models(std::ostringstream &out,const char *name,F build) {
    auto array=objects(api.klass(name));Root hold(array);
    if(!hold.valid())return;
    const int n=length(array);if(n>160)return;
    for(int i=0;i<n;++i) {
        void *o=element(array,i);if(!o||!visible(o))continue;
        out<<"{\"type\":"<<quote(name)<<",\"instance\":"<<id_of(o);
        build(out,o);out<<"},";
    }
}
// Closed, typed managed lists only: read through getters rather than array/layout offsets.
void *list_field(void *owner,const char *name,const char *element_type) {
    if(!owner)return nullptr;
    const void *f=api.field(api.object_class(owner),name);
    if(!f||(api.field_flags(f)&0x10u))return nullptr;
    const std::string type=api.type(api.field_type(f));
    if(type!="System.Collections.Generic.List<"+std::string(element_type)+">"&&
       type!="System.Collections.Generic.List`1<"+std::string(element_type)+">")return nullptr;
    return api.field_object(f,owner);
}
template<typename F> std::string displayed_reward_items(F visit) {
    constexpr int32_t MAX_ROWS=64;
    void *element_class=api.klass("Element");
    const auto type_get=api.method(element_class,"get_Type","","ELEMENT_TYPE");
    if(!element_class||!type_get)return "null";
    int32_t written=0;std::ostringstream result;result<<'[';
    const auto started=millis();
    auto append=[&](void *e) {
        Root hold(e);int32_t type=0,id=-1,amount=0;
        if(++written>MAX_ROWS||millis()-started>12||!hold.valid()||api.object_class(e)!=element_class||
            !api.value(type_get,e,type)||type<=0||!get_int(e,"get_Id",id)||id<0||
            !get_int(e,"get_Num",amount)||amount<=0)return false;
        if(written>1)result<<',';
        const bool inventory=enum_is(type,"ELEMENT_TYPE","ITEM")||enum_is(type,"ELEMENT_TYPE","EVENT_ITEM");
        const char *kind=inventory?"item":enum_is(type,"ELEMENT_TYPE","BATTLEPASS_POINT")?"battlepass":nullptr;
        result<<"{\"type\":";
        if(kind)result<<quote(kind);else result<<type;
        result<<",\"id\":"<<id<<",\"amount\":"<<amount<<",\"inventoryItem\":"<<(inventory?"true":"false");
        const auto name=managed_json(get_ref(e,"GetNameOfElement","System.String"),96);
        if(name!="null"&&name!="\"\"")result<<",\"name\":"<<name;
        result<<'}';return true;
    };
    if(!visit(append,written)||written==0)return "null";
    result<<']';return result.str();
}
// A typed, bounded read of the exact reward popup's displayed element data.
std::string reward_receipt_items(void *view) {
    constexpr int32_t MAX_ROWS=64;
    const std::string inner="System.Collections.Generic.List<Element>";
    const std::string inner_arity="System.Collections.Generic.List`1<Element>";
    void *rows=list_field(view,"dataList","Element");
    bool grouped=false;
    if(!rows) {
        rows=list_field(view,"dataList",inner.c_str());
        if(!rows)rows=list_field(view,"dataList",inner_arity.c_str());
        grouped=rows!=nullptr;
    }
    Root pinned(rows);int32_t count=0;
    if(!pinned.valid()||!get_int(rows,"get_Count",count)||count<1||count>MAX_ROWS)return "null";
    auto at=api.method(api.object_class(rows),"get_Item","System.Int32",grouped?inner.c_str():"Element");
    if(!at&&grouped)at=api.method(api.object_class(rows),"get_Item","System.Int32",inner_arity.c_str());
    if(!at)return "null";
    return displayed_reward_items([&](const std::function<bool(void*)> &append,int32_t &written) {
        for(int32_t i=0;i<count;++i) {
            void *args[]={&i};void *value=api.call(at,rows,args);Root group(value);
            if(!group.valid())return false;
            if(!grouped) {if(!append(value))return false;continue;}
            int32_t n=0;
            auto at_element=api.method(api.object_class(value),"get_Item","System.Int32","Element");
            if(!at_element||!get_int(value,"get_Count",n)||n<1||n>MAX_ROWS-written)return false;
            for(int32_t j=0;j<n;++j) {
                void *index[]={&j};
                if(!append(api.call(at_element,value,index)))return false;
            }
        }
        int32_t checked=0;
        if(written<1||!get_int(rows,"get_Count",checked)||checked!=count)return false;
        return true;
    });
}
// Read only active slots owned by the final result panel, including items
// outside its scroll viewport. Other reward previews can share this prefab.
std::string battle_reward_items(void *panel) {
    auto slots=objects(api.klass("MainUI.BattleResultUIRewardSlot"));Root pin(slots);
    if(!pin.valid()||length(slots)>160)return "null";
    return displayed_reward_items([&](const std::function<bool(void*)> &append,int32_t &) {
        for(int i=0;i<length(slots);++i) {
            void *slot=element(slots,i);
            if(!slot||!visible(slot)||!owned_by(slot,panel))continue;
            void *reward=model_field(slot,"_elementData","Element");
            if(reward&&!append(reward))return false;
        }
        return true;
    });
}
std::string int_list(void *list,int maximum=200) {
    int32_t count=0;if(!get_int(list,"get_Count",count)||count<0||count>maximum)return "null";
    auto item=api.method(api.object_class(list),"get_Item","System.Int32","System.Int32");
    if(!item)return "null";
    std::ostringstream out;out<<'[';
    for(int32_t i=0;i<count;++i){void *args[]={&i};int32_t value=0;
        void *boxed=api.call(item,list,args);if(!boxed||api.object_class(boxed)!=api.klass("System.Int32"))return "null";
        memcpy(&value,api.unbox(boxed),sizeof(value));if(i)out<<',';out<<value;}
    out<<']';return out.str();
}
void add_gift(std::ostringstream &out,void *gift) {
    if(!gift)return;
    add_get_int(out,gift,"get_ID","gift");add_get_int(out,gift,"GetTier","tier");
    add_get_bool(out,gift,"IsNotForCombineIngredient","noCombine");
    add_get_bool(out,gift,"IsConstraint","constraint");add_get_bool(out,gift,"IsHardShip","hardship");
    int32_t keyword=0;
    if(api.value(api.method(api.object_class(gift),"get_Keyword","","MIRRORDUNGEON_EGOGIFT_KEYWORD",false,true),gift,keyword))
        for(const char *key:{"None","Combustion","Laceration","Vibration","Burst","Sinking","Breath","Charge","Slash","Penetrate","Hit","Random"})
            if(enum_is(keyword,"MIRRORDUNGEON_EGOGIFT_KEYWORD",key))out<<",\"keyword\":"<<quote(key);
}
void add_pool_keyword(std::ostringstream &out,void *pool) {
    const char *type="MIRRORDUNGEON_EGOGIFT_KEYWORD";
    const void *field=typed_field(pool,"keyword",type);uint32_t align=0;void *c=api.klass(type);
    if(!field||!c||api.value_size(c,&align)!=sizeof(int32_t))return;
    int32_t value=0;api.field_value(pool,field,&value);
    for(const char *key:{"None","Combustion","Laceration","Vibration","Burst","Sinking","Breath","Charge","Slash","Penetrate","Hit","Random"})
        if(enum_is(value,type,key))out<<",\"keyword\":"<<quote(key);
}
void add_fusion_keyword(std::ostringstream &out,void *owner,const char *key) {
    const char *type="MIRRORDUNGEON_EGOGIFT_KEYWORD";
    const void *field=typed_field(owner,"_keyword",type);uint32_t align=0;void *c=api.klass(type);
    if(!field||!c||api.value_size(c,&align)!=sizeof(int32_t))return;
    int32_t value=0;api.field_value(owner,field,&value);
    for(const char *name:{"None","Combustion","Laceration","Vibration","Burst","Sinking","Breath","Charge","Slash","Penetrate","Hit","Random"})
        if(enum_is(value,type,name))out<<','<<quote(key)<<':'<<quote(name);
}
void add_recipes(std::ostringstream &out,void *owner) {
    void *handler=model_field(owner,"_handler","Dungeon.Logics.EgoGiftCombine.EgoGiftCombine_MirrorDungeon5");
    Root handler_hold(handler);
    if(!handler_hold.valid())return;
    out<<",\"poolIds\":"<<int_list(list_field(handler,"_combinePoolList","System.Int32"),3000);
    void *tiers=model_field(handler,"_egoGiftCombineTierTable","EGOGift.StaticData.EgoGiftCombineTierTable");Root tiers_hold(tiers);
    auto tier_rows=[&](const char *field,const char *type,const char *key,const std::vector<std::pair<const char*,const char*>> &columns) {
        void *list=list_field(tiers,field,type);Root list_hold(list);int32_t count=0;
        if(!list_hold.valid()||!get_int(list,"get_Count",count)||count<1||count>30)return;
        const void *get=api.method(api.object_class(list),"get_Item","System.Int32",type);
        if(!get)return;
        out<<','<<quote(key)<<":[";
        for(int32_t i=0;i<count;++i){void *args[]={&i};void *entry=api.call(get,list,args);Root entry_hold(entry);
            if(i)out<<',';out<<"{\"index\":"<<i;
            if(entry_hold.valid())for(const auto &column:columns)add_get_int(out,entry,column.first,column.second);
            out<<'}';}
        out<<']';
    };
    if(tiers_hold.valid()) {
        tier_rows("combineScoreByEgoGiftTier","EGOGift.StaticData.EgoGiftCombineScoreByEgoGiftTier","fusionScores",
            {{"get_EgoGiftTier","tier"},{"get_CombineScore","points"}});
        int32_t category=0;
        if(api.value(api.method(api.object_class(handler),"GetEgoGiftCombineCategory","","EGOGift.COMBINE_CATEGORY"),handler,category)) {
            const bool normal=enum_is(category,"EGOGift.COMBINE_CATEGORY","NORMAL"),enhanced=enum_is(category,"EGOGift.COMBINE_CATEGORY","UPGRADE_5");
            if(normal||enhanced)tier_rows(enhanced?"enhancedCombineTierResultByCombineScore":"combineTierResultByCombineScore",
                "EGOGift.StaticData.EgoGiftCombineTierResultByCombineScore","fusionTiers",
                {{"get_CombineScoreRangeMin","min"},{"get_CombineScoreRangeMax","max"},{"get_TierResult","tier"}});
        }
    }
    void *table=model_field(handler,"_egoGiftCombineFixedTable","EGOGift.StaticData.EgoGiftCombineFixedTable");
    void *list=list_field(table,"combineFixed","EGOGift.StaticData.EgoGiftCombine_Fixed");
    int32_t count=0;if(!get_int(list,"get_Count",count)||count<0||count>300)return;
    auto item=api.method(api.object_class(list),"get_Item","System.Int32","EGOGift.StaticData.EgoGiftCombine_Fixed");
    if(!item)return;
    out<<",\"recipes\":[";
    for(int32_t i=0;i<count;++i){void *args[]={&i};void *recipe=api.call(item,list,args);
        if(i)out<<',';out<<"{\"ingredients\":"<<int_list(list_field(recipe,"requiredEgoGiftIds","System.Int32"));
        add_get_int(out,recipe,"get_ResultEgoGiftId","result");out<<'}';}
    out<<']';
}
// Saved presets are plain game data. Read existing singleton only; never initialize it or query account fields.
void *existing_singleton(const char *name,const char *value_type=nullptr) {
    void *type=api.klass(name),*expected=value_type?api.klass(value_type):type,*owner=nullptr;
    if(!type||!expected)return nullptr;
    for(void *c=type;c&&!owner;c=api.parent(c)) {
        for(const char *name:{"_instance","instance"}) {
            const void *f=api.field(c,name);
            if(!f||!(api.field_flags(f)&0x10u))continue;
            void *declared=api.class_from_type(api.field_type(f));
            if(!declared||!api.assignable(expected,declared))continue;
            api.static_value(f,&owner);
            if(owner&&!api.assignable(expected,api.object_class(owner)))owner=nullptr;
        }
    }
    return owner;
}
void *initialized_user_data() {
    void *owner=existing_singleton("UserDataManager");bool initialized=false;
    if(!owner||!get_bool(owner,"get_IsInited",initialized)||!initialized)return nullptr;
    // IsInited also becomes true for the empty login-screen defaults. Never export
    // those defaults as the player's formations/resources. The UID is not persisted.
    void *info=get_ref(owner,"get_UserInfo","UserInfoData");int64_t uid=0;
    return info&&api.value(api.method(api.object_class(info),"get_UID","","System.Int64"),info,uid)&&uid>0?owner:nullptr;
}
#include "LimbusAutomationFormations.inc"
#include "LimbusAutomationStarlight.inc"
#include "LimbusAutomationInventory.inc"
#include "LimbusAutomationShop.inc"
#include "LimbusOpeningCategory.inc"
#include "LimbusAutomationPopups.inc"
#include "LimbusAutomationObservation.inc"
#include "LimbusAutomationGiftRegistry.inc"

// First three values pay for Hollow. The remaining colors are needed to
// decide which sins a "least stock" reward may target. Negative balances
// are real debt; an unseen color is never treated as an empty one.
struct MirrorSinStock {
    int32_t amount[7]={};
    unsigned seen=0;
    bool read(void *current) {
        void *stocks=list_field(current,"<EgoSkillStockList>k__BackingField","DungeonEgoSkillStock");
        int32_t count=0;
        if(!get_int(stocks,"get_Count",count)||count<3||count>7)return false;
        const char *names[]={"AZURE","INDIGO","VIOLET","CRIMSON","SCARLET","AMBER","SHAMROCK"};
        for(int32_t i=0;i<count;++i) {
            void *entry=formation_item(stocks,i,"DungeonEgoSkillStock");
            auto type=typed_field(entry,"type","ATTRIBUTE_TYPE");
            int32_t color=0,number=0;
            if(!type||!int_field(entry,"number",number)||number< -9999||number>9999)return false;
            api.field_value(entry,type,&color);
            int j=0;
            while(j<7&&!enum_is(color,"ATTRIBUTE_TYPE",names[j]))++j;
            if(j==7||(seen&(1u<<j)))return false;
            seen|=1u<<j;
            amount[j]=number;
        }
        return (seen&7u)==7u;
    }
};

// Read the exact reward card, not a tier guessed from the floor. The
// least-stock descriptor is a value type, so box it before reading fields.
bool least_stock_offer(void *model,int32_t &kinds,int32_t &gain) {
    void *data=model_field(model,"_rewardStaticData","MirrorDungeonBattleRewardStaticData");
    void *params=model_field(data,"rewardParams","MirrorDungeonBattleRewardParams");
    void *least=model_field(params,"leastEgoStock","MirrorDungeonBattleRewardRandomEgoStockDesc");
    int32_t k=0,n=0;
    if(!int_field(least,"kind",k)||!int_field(least,"num",n)||k<=0||k>7||n<=0||n>999)return false;
    kinds=k;gain=n;
    return true;
}

// A Thread card can be enabled and on screen but clipped by the picker mask.
// Follow a live, listed row up to its own ScrollRect. The page behind the
// popup has another scroll view and must never receive this gesture.
struct ThreadPickerView { int32_t owner; void *scroll,*view; };
ThreadPickerView thread_picker_view() {
    auto pickers=objects(api.klass("MainUI.ThreadDungeonCheckPopup"));Root keep(pickers);
    if(!keep.valid()||length(pickers)>8||!get_component)return {};
    void *picker=nullptr;
    for(int i=0;i<length(pickers);++i) {
        void *candidate=element(pickers,i);
        if(!candidate||!visible(candidate))continue;
        if(picker)return {};
        picker=candidate;
    }
    if(!picker)return {};
    void *panel=ref_field(picker,"_panel","MainUI.ThreadDungeonCheckPanel");
    void *rows=list_field(panel,"_buttonList","MainUI.ThreadDungeonSelectStageButton");
    int32_t count=0;
    if(!get_int(rows,"get_Count",count)||count<1||count>50)return {};
    void *klass=api.klass("UnityEngine.UI.ScrollRect");
    if(!klass)return {};
    void *type=api.type_object(api.class_type(klass)),*args[]={type};
    if(!type)return {};
    void *scroll=nullptr,*content=nullptr;
    for(int i=0;i<count;++i) {
        void *row=formation_item(rows,i,"MainUI.ThreadDungeonSelectStageButton");
        if(!row||!visible(row))continue;
        if(!scroll) {
            void *node=api.call(get_transform,row);
            for(int depth=0;node&&depth<10;++depth,node=api.call(transform_parent,node)) {
                scroll=api.call(get_component,node,args);
                if(scroll)break;
            }
            bool vertical=false;
            if(!scroll||!visible(scroll)||!owned_by(scroll,picker)||
               !get_bool(scroll,"get_vertical",vertical)||!vertical)return {};
            content=get_ref(scroll,"get_content","UnityEngine.RectTransform");
            if(!content||!owned_by(content,scroll))return {};
        }
        if(!owned_by(row,content))return {};
    }
    if(!scroll)return {};
    // Unity uses the ScrollRect's own rectangle when viewport is unassigned.
    void *view=get_ref(scroll,"get_viewport","UnityEngine.RectTransform");
    if(view&&(!owned_by(view,scroll)||!owned_by(content,view)))return {};
    return {id_of(picker),scroll,view?view:scroll};
}

std::string capture_models(const std::string &paths,const ThreadPickerView &thread) {
    std::ostringstream out;
    capture_interruptions(out);
    capture_localization_state(out);
    gift_registry::capture(out,paths);
    if(paths.find("GachaUIPanel")!=std::string::npos) {
        visible_models(out,"MainUI.GachaUIPanel",[](std::ostringstream &s,void *o){
            add_int(s,o,"_lastSettingId","gachaId");
            add_int(s,o,"_displayCharacterIdx","displayIndex");
            add_text(s,o,"tmp_subNotice","subNotice");
            add_active_object(s,o,"_subNoticeRoot","subNoticeVisible");
            void *data=ready_formation_texts();
            void *table=get_ref(data,"get_GachaNotice","JsonDataList<TextData_UI>");
            if(!table)table=get_ref(data,"get_GachaNotice","JsonDataList`1<TextData_UI>");
            void *records=formation_list(table,"GetList","TextData_UI");int32_t count=0;
            if(get_int(records,"get_Count",count)&&count>=0&&count<=32) {
                s<<",\"noticeRecords\":[";
                for(int32_t i=0;i<count;++i){void *r=formation_item(records,i,"TextData_UI");
                    if(i)s<<',';s<<"{\"id\":"<<managed_json(get_ref(r,"get_ID","System.String"),80);
                    add_get_bool(s,r,"IsValid","valid");
                    s<<",\"text\":"<<managed_json(ref_field(r,"content","System.String"),160)<<'}';
                }
                s<<']';
            }
        });
    }
    if(paths.find("LoginSceneManager")!=std::string::npos)
        visible_models(out,"LoginSceneManager",[](std::ostringstream &s,void *o){
            s<<",\"inputReady\":"<<(login_input_ready(o)?"true":"false");
        });
    if(paths.find("ObservationEgoGift")!=std::string::npos)
        visible_models(out,"MainUI.ObservationEgoGiftUI",add_observation_panel);
    visible_models(out,"MainUI.LowerMenuButtonSlot",[](std::ostringstream &s,void *o){
        const char *phase=lower_menu_phase(o);
        if(!phase)return;
        if(std::strcmp(phase,"Personality")==0)s<<",\"formation\":"<<id_of(o);
        else {
            s<<",\"navigationPhase\":"<<quote(phase);
            add_bool(s,o,"_isSelected","navigationSelected");
        }
    });
    if(void *user=initialized_user_data()) {
        void *mirror=get_ref(user,"get_MirrorDungeonSaveData","UserMirrorDungeonSaveData");
        if(mirror) {
            out<<"{\"type\":\"Cruise.MirrorSave\"";add_mirror_save(out,mirror);
            // Observation is reserved in the live dungeon ledger; UserItemData is
            // settled later. Read the accepted gift set and its dedicated debit.
            const bool observing=paths.find("ObservationEgoGift")!=std::string::npos||
                paths.find("SelectTheme")!=std::string::npos||paths.find("ThemeListUI")!=std::string::npos;
            // A review can hide the list and a player can already have entered
            // the map. Only the balance is needed to reconcile those frames.
            if(observing||paths.find("TextOkPopup")!=std::string::npos||paths.find("MirrorDungeonNodeUI")!=std::string::npos) {
                void *current=ref_field(mirror,"currentInfo","MirrorDungeonCurrentInfo");
                add_get_int(out,current,"GetTotalStarlight","totalStarlight");
            }
            if(observing) {
                void *current=ref_field(mirror,"currentInfo","MirrorDungeonCurrentInfo");
                add_get_int(out,current,"GetOwnedStarlightPoint","ownedStarlight");
                add_get_int(out,current,"GetReservedStarlightPoint","reservedStarlight");
                add_get_int(out,current,"GetConsumedStarlightToDetectEgogift","observationConsumed");
                add_shop_inventory(out,current);
            }
            out<<"},";
        }
        out<<"{\"type\":\"Cruise.UserResources\"";
        add_get_int(out,get_ref(user,"get_UserInfo","UserInfoData"),"get_Stamina","energy");
        void *items=get_ref(user,"get_Items","UserItemData");add_get_int(out,items,"GetTotalLunacy","lunacy");
        void *idType=api.klass("ITEM_ID");
        auto idField=idType?api.field(idType,"ENKEPHALIN_MODULE"):nullptr;int32_t moduleId=0,owned=0;uint32_t alignment=0;
        if(items&&idField&&(api.field_flags(idField)&0x10u)&&api.type(api.field_type(idField))=="ITEM_ID"&&api.value_size(idType,&alignment)==sizeof(moduleId)) {
            api.static_value(idField,&moduleId);void *args[]={&moduleId};
            if(api.value(api.method(api.object_class(items),"GetItemNumber","System.Int32","System.Int32"),items,owned,args))out<<",\"modules\":"<<owned;
        }
        auto boxField=idType?api.field(idType,"ENKEPHALIN_BOX"):nullptr;int32_t boxId=0;
        if(items&&boxField&&(api.field_flags(boxField)&0x10u)&&api.type(api.field_type(boxField))=="ITEM_ID"&&api.value_size(idType,&alignment)==sizeof(boxId)) {
            api.static_value(boxField,&boxId);void *args[]={&boxId};
            if(api.value(api.method(api.object_class(items),"GetItemNumber","System.Int32","System.Int32"),items,owned,args))out<<",\"boxes\":"<<owned;
        }
        out<<"},";
    }
    if(paths.find("Manual")!=std::string::npos)visible_models(out,"Manual.ManualPanelBase",[](std::ostringstream &s,void *o){
        add_button(s,o,"btn_close","close");
    });
    if(paths.find("EgoGiftInfoPopup")!=std::string::npos)visible_models(out,"MainUI.EgoGiftPopup",[](std::ostringstream &s,void *o){
        add_active_object(s,o,"_titleAcquiredObject","acquired");
        add_int(s,o,"_index","index");add_text(s,o,"tmp_name","name");add_button(s,o,"btn_cancel","close");
        s<<",\"closeReachable\":"<<(control_reachable(button_field(o,"btn_cancel"))?"true":"false");
    });
    if(paths.find("Enkephalin")!=std::string::npos || paths.find("Enkaphalin")!=std::string::npos) {
        for(const char *type:{"MainUI.ChargeEnkephalinSuccessPanel","MainUI.ChargeEnkephalinBoxSuccessPanel"})
            visible_models(out,type,[](std::ostringstream &s,void *o){add_button(s,o,"btn_ok","confirm");});
        visible_models(out,"MainUI.ChargeEnkephalinByEnkephalinBoxPanel",[](std::ostringstream &s,void *o){
            add_int(s,o,"_ownedBoxCount","owned");add_int(s,o,"_useBoxCount","quantity");
            add_int(s,o,"_enkephalinPerEnkephalinBox","unitEnergy");add_int(s,o,"_maxEnkephalinCount","maxEnergy");
            add_get_int(s,o,"GetMaxCount","maximum");add_button(s,o,"btn_confirm","confirm");
            void *counter=ref_field(o,"_counterUI","MainUI.CounterUI");add_button(s,counter,"btn_front","minimum");
        });
        visible_models(out,"MainUI.ChargeEnkephalinByLunacyPanel",[](std::ostringstream &s,void *o){
            add_int(s,o,"_purchaseCountToday","purchasedToday");add_int(s,o,"_limitationPerDay","dailyLimit");
            add_int(s,o,"_totalLunacy","lunacy");add_int(s,o,"_afterEnkephalin","energyAfter");
            add_button(s,o,"btn_confirm","confirm");add_text(s,o,"tmp_usingLunacy","priceText");
            void *price=ref_field(o,"_priceInfo","EnkephalinPriceTable");int32_t used=0,cost=0;
            if(price&&int_field(o,"_purchaseCountToday",used)&&used>=0&&used<100) {
                // Price table uses purchase ordinal, while the panel stores completed purchases.
                // The host also checks this value against the rendered price before any input.
                int32_t ordinal=used+1;void *args[]={&ordinal};
                if(api.value(api.method(api.object_class(price),"GetPrice","System.Int32","System.Int32"),price,cost,args)&&cost>0)
                    s<<",\"price\":"<<cost;
            }
            void *energy=ref_field(o,"_enkephalinText","MainUI.EnkephalinChangeText");
            add_get_int(s,energy,"get_CurrentEnkephalin","energyBefore");
        });
        visible_models(out,"MainUI.PurchaseEnkephalinModulePanel",[](std::ostringstream &s,void *o){
            add_int(s,o,"_currentCount","owned");add_int(s,o,"_additionalCount","quantity");
            add_int(s,o,"_enkephalinUsagePerOneModule","unitEnergy");add_button(s,o,"btn_purchase","confirm");
            void *energy=ref_field(o,"_enkephalinText","MainUI.EnkephalinChangeText");
            add_get_int(s,energy,"get_CurrentEnkephalin","energy");
            void *counter=ref_field(o,"_counterUI","MainUI.CounterUI");
            add_button(s,counter,"btn_front","minimum");add_button(s,counter,"btn_add","increase");
            add_button(s,counter,"btn_minus","decrease");
            add_button(s,counter,"btn_end","maximumButton");add_get_int(s,o,"GetMaxCount","maximum");
        });
    }
    if(paths.find("ExpDungeon")!=std::string::npos)visible_models(out,"MainUI.ExpDungeonUIPanel",[](std::ostringstream &s,void *o){
        void *scroll=ref_field(o,"_scrollRect","UnityEngine.UI.ScrollRect");float position=0;
        if(scroll&&api.value(api.method(api.object_class(scroll),"get_horizontalNormalizedPosition","","System.Single"),scroll,position)&&std::isfinite(position))s<<",\"position\":"<<position;
    });
    if(paths.find("ExpDungeon")!=std::string::npos)visible_models(out,"MainUI.ExpDungeonItem",[](std::ostringstream &s,void *o){
        void *data=ref_field(o,"_dungeonData","ExpDungeonStaticData");
        add_button(s,o,"btn_entrance","enter");add_get_int(s,data,"get_StageId","stage");
        add_button(s,o,"btn_skip","skipButton");
        s<<",\"skipData\":{";
        void *skip=ref_field(o,"_skip_requiredItem","RequiredItemUI");
        s<<"\"schema\":1";add_int(s,skip,"_requiredItemCount","cost");add_text(s,skip,"tmp_count","costText");
        add_daily_currency(s,data,"get_SkipRequiredItem");s<<'}';
        add_text(s,o,"tmp_number","numberText");
        // Some cards render a title sprite, so their TMP title is inactive. Use the same
        // read-only title getter as the game's card rather than requiring that TMP to be visible.
        bool opened=false;void *title=nullptr;
        if(get_bool(data,"IsOpened",opened)) {void *args[]={&opened};title=api.call(api.method(api.object_class(data),"GetTitle","System.Boolean","System.String"),data,args);}
        if(title)s<<",\"name\":"<<managed_json(title,160);else add_text(s,o,"tmp_title","name");
        add_get_int(s,data,"get_RecommendedLevel","level");
        s<<",\"transform\":"<<id_of(api.call(get_transform,o));
        add_get_bool(s,data,"IsOpened","unlocked");add_int(s,o,"_dungeonProgressCount","count");
        void *required=ref_field(o,"_entrance_requiredItem","RequiredItemUI");
        add_int(s,required,"_requiredItemCount","cost");
        add_text(s,required,"tmp_count","costText");
        add_daily_currency(s,data);
        add_get_int(s,data,"get_ProgressCountMin","minCount");add_get_int(s,data,"get_ProgressCountMax","maxCount");
        void *counter=ref_field(o,"_contMineIndicator","MainUI.ContMineCounterUI");s<<",\"counter\":"<<id_of(counter);
    });
    if(paths.find("ThreadDungeon")!=std::string::npos) {
        visible_models(out,"MainUI.ThreadDungeonItem",[](std::ostringstream &s,void *o){
            add_button(s,o,"btn_skip","skipButton");
            add_button(s,o,"btn_entrance","enter");add_int(s,o,"_dungeonProgressCount","count");
            add_text(s,o,"tmp_title","name");add_get_int(s,o,"get_Index","index");
            void *data=ref_field(o,"_dungeonData","ThreadDungeonStaticData");
            add_get_int(s,data,"get_ID","dungeon");
            add_get_int(s,data,"get_ProgressCountMin","minCount");add_get_int(s,data,"get_ProgressCountMax","maxCount");
            void *counter=ref_field(o,"_contMineIndicator","MainUI.ContMineCounterUI");s<<",\"counter\":"<<id_of(counter);
        });
        visible_models(out,"MainUI.ThreadDungeonCheckPopup",[&](std::ostringstream &s,void *o){
            if(thread.scroll&&thread.owner==id_of(o))add_scroll_viewport(s,thread.scroll,thread.view);
            void *counter=ref_field(o,"_contMineIndicator","MainUI.ContMineCounterUI");s<<",\"counter\":"<<id_of(counter);
            void *panel=ref_field(o,"_panel","MainUI.ThreadDungeonCheckPanel");
            void *buttons=list_field(panel,"_buttonList","MainUI.ThreadDungeonSelectStageButton");int32_t n=0;
            s<<",\"stages\":[";
            if(get_int(buttons,"get_Count",n)&&n>=0&&n<=50)for(int32_t i=0;i<n;++i){
                if(i)s<<',';s<<id_of(formation_item(buttons,i,"MainUI.ThreadDungeonSelectStageButton"));}
            s<<']';
        });
        visible_models(out,"MainUI.ThreadDungeonSelectStageButton",[&](std::ostringstream &s,void *o){
            if(!thread.scroll) {
                void *button=model_field(o,"btn_main","UnityEngine.UI.Button");
                s<<",\"enterReachable\":"<<(control_reachable(button)?"true":"false");
            }
            void *data=ref_field(o,"_dungeonData","ThreadDungeonSelectStageStaticData");
            add_button(s,o,"btn_main","enter");add_get_int(s,data,"get_StageId","stage");
            add_int(s,o,"_index","index");
            add_int(s,o,"_dungeonId","dungeon");add_text(s,o,"tmp_name","name");add_get_int(s,data,"get_RecommendedLevel","level");
            add_get_bool(s,data,"IsOpened","unlocked");add_bool(s,o,"_isSkip","skip");
            add_int(s,o,"_progressCount","count");
            void *required=ref_field(o,"_requiredItem","RequiredItemUI");
            add_int(s,required,"_requiredItemCount","cost");
            add_text(s,required,"tmp_count","costText");
            bool skip=false;bool_field(o,"_isSkip",skip);
            add_daily_currency(s,data,skip?"get_SkipRequiredItem":"get_RequiredItem");
        });
    }
    if(paths.find("CheckSkip")!=std::string::npos)visible_models(out,"MainUI.RewardDungeon.RewardDungeonCheckSkipPopup",[](std::ostringstream &s,void *o){
        add_button(s,o,"btn_confirm","confirm");add_button(s,o,"btn_cancel","cancel");
        // This popup describes a currency and multiplier, not a RequiredItemUI.
        // The actual charged amount remains on the selected dungeon card.
        const void *field=typed_field(o,"_consumptionItem","ITEM_ID");
        void *type=api.klass("ITEM_ID");uint32_t alignment=0;int32_t currency=0;
        if(field&&type&&api.value_size(type,&alignment)==sizeof(currency)) {
            api.field_value(o,field,&currency);
            s<<",\"usesModules\":"<<(enum_is(currency,"ITEM_ID","ENKEPHALIN_MODULE")?"true":"false");
        }
        add_int(s,o,"_consumptionMultiples","multiplier");
    });
    if(paths.find("ContMine")!=std::string::npos||paths.find("ExpDungeon")!=std::string::npos||paths.find("ThreadDungeon")!=std::string::npos)visible_models(out,"MainUI.ContMineCounterUI",[](std::ostringstream &s,void *o){
        void *t=api.call(get_transform,o);s<<",\"ancestors\":[";
        for(int depth=0;t&&depth<8;++depth){if(depth)s<<',';s<<id_of(t);t=api.call(transform_parent,t);}s<<']';
        add_int(s,o,"_currentProgressCount","count");add_button(s,o,"_mainBtn","open");
        s<<",\"toggle\":"<<id_of(ref_field(o,"_dropDownArrow","UnityEngine.RectTransform"));
        add_bool(s,o,"_currentOpenState","openState");
        add_int(s,o,"_progressMinCount","minCount");add_int(s,o,"_progressMaxCount","maxCount");
        void *counter=ref_field(o,"_counterUI","MainUI.CounterUI");add_button(s,counter,"btn_front","minimum");
        add_button(s,counter,"btn_add","increase");add_button(s,counter,"btn_minus","decrease");add_button(s,counter,"btn_end","maximum");
    });
    const bool map_nodes=paths.find("MirrorDungeonNodeUI")!=std::string::npos;
    bool normal_map=false;int mirror_managers=0;
    if(paths.find("MirrorDungeon")!=std::string::npos)visible_models(out,"Dungeon.Mirror.MirrorDungeonUIManager",[&](std::ostringstream &s,void *o){
        void *save=get_ref(o,"GetSaveData","UserMirrorDungeonSaveData");
        add_mirror_save(s,save);
        if(map_nodes) {
            ++mirror_managers;
            bool running=false,hard=true,cleared=true;
            normal_map=get_bool(save,"IsRunnginMirrorDungeon",running)&&running&&
                get_bool(save,"IsHardModeOrHigher",hard)&&!hard&&get_bool(save,"IsClearDungeon",cleared)&&!cleared;
        }
    });
    if(map_nodes)visible_models(out,"Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI",[&](std::ostringstream &s,void *o){
        void *data=get_ref(o,"GetData","Dungeon.Mirror.Map.UI.MirrorDungeonNodeUIModel");
        add_button(s,o,"btn_node","enter");add_get_int(s,data,"GetNodeId","node");
        add_get_int(s,data,"GetSectorIndex","sector");add_get_int(s,data,"GetRoomIndex","room");
        add_get_bool(s,data,"IsNextable","next");add_get_bool(s,data,"IsShowNode","shown");
        add_get_bool(s,data,"IsInteractable","interactable");
        add_get_bool(s,data,"IsCameBefore","visited");
        // Read only graph edges for nodes revealed by the normal-mode UI. The
        // metadata return type is the same List<Int32> as observation gift IDs.
        bool shown=false;
        if(normal_map&&mirror_managers==1&&get_bool(data,"IsShowNode",shown)&&shown) {
            void *node=get_ref(data,"GetNode","MirrorDungeonMapNodeInfo");
            int32_t floor=-1;
            if(get_int(node,"get_floorNumber",floor)&&floor>=0) {
                const auto edges=int_list(formation_list(data,"GetNextNodes","System.Int32"),32);
                bool no_next=false;
                // A null collection is not evidence of a terminal unless the game says so.
                if(edges!="null"||(get_bool(node,"IsNoneOfNextNodes",no_next)&&no_next))
                    s<<",\"nodeFloor\":"<<floor<<",\"routeNext\":"<<(edges=="null"?"[]":edges);
            }
        }
        int32_t encounter=0;auto m=data?api.method(api.object_class(data),"GetEncounterType","","Dungeon.Map.ENCOUNTER"):nullptr;
        if(api.value(m,data,encounter)) {
            s<<",\"encounter\":"<<encounter;
            for(const char *name:{"START","BATTLE","HARD_BATTLE","EVENT","SAVE","AB_BATTLE","BOSS","EVENT_BATTLE","EVENT_HARD_BATTLE","EVENT_AB_BATTLE","MIRROR_SHOP","MIRROR_SELECT_EVENT","STAIRS","STORY","HARD_AB_BATTLE","HIDDEN_BATTLE"})
                if(enum_is(encounter,"Dungeon.Map.ENCOUNTER",name))s<<",\"encounterName\":"<<quote(name);
        }
    });
    if(paths.find("SelectConstraint")!=std::string::npos) {
        visible_models(out,"MirrorDungeonSelectConstraintUIPanel",[](std::ostringstream &s,void *o){
            add_get_int(s,o,"GetSelectedConstraintScore","selectedScore");add_get_int(s,o,"GetSelectedCount","selectedCount");
            add_get_int(s,o,"GetSelectableCount","selectableCount");add_button(s,o,"btn_confirm","confirm");
            void *data=ref_field(o,"_data","MirrorDungeonSelectConstraintUIPanelData");
            add_get_int(s,data,"get_AccumulatedConstraintScore","accumulated");
        });
        visible_models(out,"MirrorDungeonSelectConstraintUISlot",[](std::ostringstream &s,void *o){
            add_get_int(s,o,"get_Index","index");add_get_int(s,o,"GetConstraintScore","score");
            add_text(s,o,"tmp_name","name");
            void *toggle=button_field(o,"btn_slot");
            if(toggle) {s<<",\"select\":"<<id_of(toggle);add_get_bool(s,toggle,"get_IsFoucused","selected");}
        });
    }
    if(paths.find("SelectTheme")!=std::string::npos) {
        visible_models(out,"MirrorDungeonSelectThemeItemUI",[](std::ostringstream &s,void *o){
            add_get_int(s,o,"GetId","theme");s<<",\"select\":"<<id_of(o);
            add_bool(s,o,"_isPinOn","pinOn");
            int32_t mode=0;
            if(const void *field=typed_field(o,"_currentViewButtonType","MIRROR_DUNGEON_THEME_PACK_VIEW_BUTTON_TYPE")) {
                api.field_value(o,field,&mode);
                if(enum_is(mode,"MIRROR_DUNGEON_THEME_PACK_VIEW_BUTTON_TYPE","CHANGE_PACK"))
                    add_button(s,o,"btn_viewEgogifts","changePack");
            }
            void *view=ref_field(o,"_viewport","UnityEngine.RectTransform");
            Vector2 low{},high{};bool a=false,b=false;Rect rect{};
            const void *distanceField=typed_field(o,"_viewportDownYPosMax","System.Single");float distance=0;
            if(distanceField)api.field_value(o,distanceField,&distance);
            if(view&&position(view,low,a,0,0)&&position(view,high,b,1,1)&&a&&b&&
                api.value(rect_value,view,rect)&&rect.height>0&&high.y>low.y&&std::isfinite(distance)) {
                s<<",\"cardHeight\":"<<(high.y-low.y);
                if(distanceField&&std::abs(distance)>1&&std::abs(distance)<rect.height*3)
                    s<<",\"dragDistance\":"<<((std::abs(distance)+rect.height*.12f)*(high.y-low.y)/rect.height);
            }
            int32_t difficulty=0;
            if(api.value(api.method(api.object_class(o),"GetDifficulty","","Dungeon.Mirror.MIRROR_DUNGEON_DIFFICULTY_TYPEINDEX"),o,difficulty)) {
                add_mirror_theme_difficulty(s,difficulty);
            }
        });
        visible_models(out,"MirrorDungeonSelectThemeUIPanel",[](std::ostringstream &s,void *o){
            add_button(s,o,"btn_settings","settings");
            add_button(s,o,"btn_changeDifficulty","difficultyToggle");add_text(s,o,"tmp_difficulty","difficultyText");
            add_button(s,o,"btn_refresh","refresh");add_text(s,o,"tmp_refreshCount","refreshCount");
            add_button(s,o,"btn_detectThemePack","detect");
            add_bool(s,o,"_isDetectingThemePack","detecting");
            // Nested Model names are not unique in the global class-name map.
            // Resolve only this panel's declared nested model, never an arbitrary Model.
            const void *field=api.field(api.object_class(o),"_data");
            if(field&&!(api.field_flags(field)&0x10u)) {
                auto name=api.type(api.field_type(field));
                std::replace(name.begin(),name.end(),'+','.');std::replace(name.begin(),name.end(),'/','.');
                if(name=="MirrorDungeonSelectThemeUIPanel.Model") {
                    void *data=api.field_object(field,o);Root hold(data);
                    if(hold.valid()&&api.object_class(data)==api.class_from_type(api.field_type(field))) {
                        add_get_bool(s,data,"IsRecreateable","refreshAvailable");
                        s<<",\"refreshDataText\":"<<managed_json(get_ref(data,"GetRecreateableText","System.String"),80);
                        void *progress=model_field(data,"_recreate","BaseStructures.Progress");Root progress_hold(progress);
                        if(progress_hold.valid()) {
                            add_int(s,progress,"_currentCount","refreshCurrent");
                            add_int(s,progress,"_totalCount","refreshTotal");
                        }
                    }
                }
            }
        });
    }
    // The collection viewer shares this prefab but must never accept payment.
    if(paths.find("ThemeListUI")!=std::string::npos||paths.find("SelectTheme")!=std::string::npos) {
        visible_models(out,"MainUI.MirrorDungeonThemeListUIPopup",[](std::ostringstream &s,void *o){
            int32_t mode=0;
            const void *field=typed_field(o,"_popupType","MIRROR_DUNGEON_THEME_PACK_LIST_POPUP_TYPE");
            if(!field)return;
            api.field_value(o,field,&mode);
            if(!enum_is(mode,"MIRROR_DUNGEON_THEME_PACK_LIST_POPUP_TYPE","CHANGE_PACK"))return;
            s<<",\"change\":true";
            add_button(s,o,"btn_ok","review");add_button(s,o,"btn_cancel","cancel");
            add_text(s,o,"tmp_starlightLeft","before");add_text(s,o,"tmp_starlightRight","after");
            void *list=model_field(o,"_cardList","MirrorDungeonThemeListUI");
            if(!list||!owned_by(list,o))return;
            void *scroll=ref_field(list,"_scroll","UnityEngine.UI.ScrollRect");
            if(scroll&&owned_by(scroll,list))add_scroll_viewport(s,scroll);
            void *selected=model_field(list,"_selectedItem","MirrorDungeonThemeListItemUI");
            if(selected&&owned_by(selected,list)) {
                add_get_int(s,selected,"get_GetThemePackId","selected");
                s<<",\"selectedInstance\":"<<id_of(selected);
            }
            auto rows=objects(api.klass("MirrorDungeonThemeListItemUI"));Root hold(rows);
            if(!hold.valid()||length(rows)>240)return;
            bool first=true;s<<",\"offers\":[";
            for(int i=0;i<length(rows);i++){
                void *row=element(rows,i);
                if(!row||!visible(row)||!owned_by(row,list))continue;
                if(!first)s<<',';first=false;
                s<<"{\"instance\":"<<id_of(row);
                add_get_int(s,row,"get_GetThemePackId","theme");add_get_bool(s,row,"IsSelectable","available");
                add_get_bool(s,row,"IsSelected","chosen");add_button(s,row,"btn_main","choose");
                Vector2 p{};bool valid=false;
                if(position(row,p,valid)&&valid)s<<",\"centerY\":"<<p.y;
                s<<'}';
            }
            s<<']';
        });
    }
    if(paths.find("ThemeListUI")!=std::string::npos||paths.find("SelectTheme")!=std::string::npos||
        paths.find("TextOkPopup")!=std::string::npos) {
        visible_models(out,"MirrorDungeonSelectThemeTextOkUIPopup",[](std::ostringstream &s,void *o){
            add_text(s,o,"tmp_detailLeft","before");add_text(s,o,"tmp_detailRight","after");
            add_button(s,o,"btn_ok","confirm");add_button(s,o,"btn_cancel","cancel");
        });
    }
    if(paths.find("StartBuffCard")!=std::string::npos) {
        visible_models(out,"MirrorDungeonStartBuffCardUIPanel",[](std::ostringstream &s,void *o){
            add_button(s,o,"btn_confirm","confirm");
            add_get_bool(s,o,"IsChargeToggleOn","charged");
            void *charge=model_field(o,"_starlightChargeToggle","MirrorDungeonStarlightChargeToggle");
            if(charge&&owned_by(charge,o))add_button(s,charge,"_button","chargeToggle");
            add_get_bool(s,o,"IsPurchasable","purchasable");
            add_get_int(s,o,"GetOwnedStarlight","ownedStarlight");
            void *charge_modal=model_field(o,"_chargeModalUI","MirrorDungeonStartBuffChargeModal");
            if(charge_modal&&visible(charge_modal)&&owned_by(charge_modal,o))s<<",\"chargeModalVisible\":true";
            void *cost=get_ref(o,"GetCostUIData","MirrorDungeonRestBuffCostUIData");
            add_get_int(s,cost,"GetDefaultConsumablePoint","points");
            add_get_int(s,cost,"GetConsumedPoint","spent");
            add_get_int(s,cost,"GetChargedCost","starlightCost");
            void *modal=model_field(o,"_purchaseModalUI","MirrorDungeonRestBuffPurchaseModalUI");
            if(modal&&visible(modal)&&owned_by(modal,o)) {
                add_button(s,modal,"btn_confirm","purchaseConfirm");
                add_get_bool(s,modal,"GetToggleState","convertRemainingPoints");
                void *toggle=ref_field(modal,"_changeToCostToggle","UnityEngine.UI.Toggle");
                if(toggle&&visible(toggle)&&owned_by(toggle,modal))s<<",\"convertToggle\":"<<id_of(toggle);
                void *quote=model_field(modal,"_costUIData","MirrorDungeonRestBuffCostUIData");
                add_get_int(s,quote,"GetDefaultConsumablePoint","quotePoints");
                add_get_int(s,quote,"GetConsumedPoint","quoteSpent");
                add_get_int(s,quote,"GetChargedCost","quoteStarlightCost");
            }
        });
        auto level_class=api.klass("MirrorDungeonStartBuffCardLevelUIButton");
        auto level_buttons=objects(level_class);Root hold_level_buttons(level_buttons);
        visible_models(out,"MirrorDungeonStartBuffCardUI",[&](std::ostringstream &s,void *o){
            add_button(s,o,"btn_slot","select");add_get_bool(s,o,"IsSelected","selected");
            void *data=get_ref(o,"GetBuffUIData","MirrorDungeonRestBuffUIBaseData");
            add_get_int(s,data,"GetBuffIdForCurrentLevel","buff");
            add_get_int(s,data,"GetCostForCurrentLevel","cost");
            int32_t data_level=0,card_level=0;
            const bool data_level_known=get_int(data,"GetCurrentSelectedBuffLevel",data_level)&&data_level>=1&&data_level<=3;
            const bool card_level_known=get_int(o,"GetSelectedLevel",card_level)&&card_level>=1&&card_level<=3;
            if(data_level_known&&(!card_level_known||data_level==card_level))s<<",\"level\":"<<data_level;
            else if(card_level_known&&!data_level_known)s<<",\"level\":"<<card_level;
            void *level_ui=model_field(o,"_cardLevelUI","MirrorDungeonStartBuffCardLevelUI");
            if(level_ui&&level_class&&owned_by(level_ui,o)&&hold_level_buttons.valid()) {
                const int count=length(level_buttons);
                int ids[4]={},matches[4]={};
                if(count>0&&count<=64)for(int i=0;i<count;++i) {
                    void *button=element(level_buttons,i);
                    int32_t index=-1,level=0;
                    if(!button||!visible(button)||!owned_by(button,level_ui)||!get_int(button,"get_Index",index)||index<0||index>3)continue;
                    void *args[]={&index};
                    if(!api.value(api.method(level_class,"GetLevelByIndex","System.Int32","System.Int32",true,true),nullptr,level,args)
                        ||level<1||level>3)continue;
                    ids[level]=id_of(button);++matches[level];
                }
                for(int level=1;level<=3;++level)if(matches[level]==1&&ids[level]!=0)s<<",\"level"<<level<<"\":"<<ids[level];
            }
            void *info=get_ref(data,"GetStartBuffStaticData","MirrorDungeonStartBuffStaticData");
            void *key=ref_field(info,"localizeId","System.String");
            if(key)s<<",\"key\":"<<managed_json(key,128);
        });
    }
    if(paths.find("SelectEgoGift")!=std::string::npos) {
        visible_models(out,"MainUI.SelectEgoGiftCategorySetUIPanel",[](std::ostringstream &s,void *o){
            add_button(s,o,"btn_select","confirm");add_int(s,o,"_selectedableCount","maximum");
            auto category=opening_category_view(o);
            // Capture off-screen active rows, including their projected centres, without
            // treating activeInHierarchy as proof that a clipped Selectable can be clicked.
            add_scroll_viewport(s,category.scroll);
            s<<",\"categories\":[";
            for(size_t i=0;i<category.rows.size();++i) {
                if(i)s<<',';
                void *row=category.rows[i];
                s<<"{\"select\":"<<id_of(row);
                add_pool_keyword(s,get_ref(row,"get_RegisteredData","MirrorDungeonEgoGiftPoolSetInfo"));
                add_fusion_slot_center(s,row);
                s<<'}';
            }
            s<<']';
            void *counter=model_field(o,"tmp_currentSelected","TMPro.TMP_Text");
            void *countText=counter&&visible(counter)?api.call(tmp_text,counter):nullptr;
            int32_t selectedCount=0,displayMaximum=0;
            if(countText&&limbus_observation_number::selection(api.string_chars(countText),api.string_length(countText),selectedCount,displayMaximum))
                s<<",\"selectedCount\":"<<selectedCount<<",\"displayMaximum\":"<<displayMaximum;
            s<<",\"dismissDescription\":"<<id_of(o);
            void *observation=model_field(o,"_observationEgoGIftEnableToggle","ObservationEgoGiftEnableToggle");
            if(observation&&visible(observation)&&owned_by(observation,o)) {
                add_bool(s,observation,"_isEnableEgoGiftDetectToggle","observationEnabled");
                add_button(s,observation,"_mainButton","observationToggle");
            }
            void *pool=get_ref(o,"get_SelectedData","MirrorDungeonEgoGiftPoolSetInfo");
            add_pool_keyword(s,pool);
            void *poolIds=ref_field(pool,"pool","System.Collections.ObjectModel.ReadOnlyCollection<System.Int32>");
            Root poolHold(poolIds);int32_t poolCount=0;
            const bool knownPool=poolHold.valid()&&get_int(poolIds,"get_Count",poolCount)&&poolCount>0&&poolCount<=12;
            auto poolItem=knownPool?api.method(api.object_class(poolIds),"get_Item","System.Int32","System.Int32"):nullptr;
            void *list=list_field(o,"_egoGiftDescriptionItems","EgoGiftUIWithDescriptionObject");Root hold(list);int32_t count=0;
            if(hold.valid()&&get_int(list,"get_Count",count)&&count>0&&count<=12) {
                auto item=api.method(api.object_class(list),"get_Item","System.Int32","EgoGiftUIWithDescriptionObject");
                if(item){s<<",\"gifts\":[";
                    for(int32_t i=0;i<count;++i){void *args[]={&i};void *gift=api.call(item,list,args);if(i)s<<',';
                        s<<"{\"index\":"<<i;add_get_bool(s,gift,"get_IsOn","selected");add_button(s,gift,"btn_main","select");
                        add_active_object(s,gift,"_descObject","descriptionVisible");
                        int32_t giftId=0;
                        if(poolCount==count&&poolItem&&api.value(poolItem,poolIds,giftId,args)&&giftId>0)
                            s<<",\"gift\":"<<giftId;
                        s<<'}';}
                    s<<']';
                }
            }
        });
        visible_models(out,"MainUI.EgoGiftCategorySetUIToggleButton",[](std::ostringstream &s,void *o){
            s<<",\"select\":"<<id_of(o);add_get_bool(s,o,"get_IsFoucused","selected");
            add_pool_keyword(s,get_ref(o,"get_RegisteredData","MirrorDungeonEgoGiftPoolSetInfo"));
        });
        visible_models(out,"MainUI.SelectEgoGiftPanel",[](std::ostringstream &s,void *o){
            add_get_int(s,o,"GetMaxSelectableCount","maximum");add_get_int(s,o,"GetSelectedItemCount","selectedCount");
            add_button(s,o,"btn_confirm","confirm");add_button(s,o,"btn_giveUp","giveUp");
        });
        visible_models(out,"MainUI.SelectEgoGiftScrollViewItem",[](std::ostringstream &s,void *o){
            add_get_int(s,o,"get_EgoGiftId","gift");add_bool(s,o,"_isSelected","selected");s<<",\"select\":"<<id_of(o);
        });
    }
    if(paths.find("MirrorDungeon")!=std::string::npos) {
        visible_models(out,"MirrorDungeonAskPopup",[](std::ostringstream &s,void *o){
            add_button(s,o,"_reEntryStopButton","stop");add_button(s,o,"_reEntryConfirmButton","resume");
            add_button(s,o,"_giveUpConfirmButton","giveUpConfirm");add_button(s,o,"_giveUpCancelButton","giveUpCancel");
            add_text(s,o,"tmp_giveUpDescription","giveUpText");add_text(s,o,"tmp_giveUpWarning","giveUpWarning");
        });
        visible_models(out,"MirrorDungeonProgressPopup",[](std::ostringstream &s,void *o){
            add_button(s,o,"btn_giveUp","giveUp");add_button(s,o,"btn_continue","resume");
        });
        visible_models(out,"MirrorDungeonExitPopup",[](std::ostringstream &s,void *o){
            add_button(s,o,"btn_confirm","confirm");add_button(s,o,"btn_cancel","cancel");
            auto field=api.field(api.object_class(o),"_currentExitType");
            void *type=field?api.class_from_type(api.field_type(field)):nullptr;
            auto literal=type?api.field(type,"GIVE_UP_DUNGEON"):nullptr;uint32_t align=0;
            int32_t value=0,expected=0;
            if(field&&!(api.field_flags(field)&0x10u)&&literal&&(api.field_flags(literal)&0x10u)&&
                api.type(api.field_type(field))==api.type(api.field_type(literal))&&api.value_size(type,&align)==sizeof(value)) {
                api.field_value(o,field,&value);api.static_value(literal,&expected);
                s<<",\"giveUp\":"<<(value==expected?"true":"false");
            }
        });
    }
    if(paths.find("MirrorDungeonEntranceScrollUIPanel")!=std::string::npos)visible_models(out,"MainUI.MirrorDungeonEntranceScrollUIPanel",[](std::ostringstream &s,void *o){
        add_mirror_save(s,get_ref(o,"GetSaveData","UserMirrorDungeonSaveData"));
        // This counter is a weekly balance, not the award for the current run.
        void *limit=model_field(o,"tmp_weeklyRewardLimit","TMPro.TMP_Text");
        if(limit&&visible(limit)) {
            void *label=get_ref(limit,"GetParsedText","System.String");
            if(label&&api.string_length(label)>0&&api.string_length(label)<=32)
                s<<",\"weeklyProjection\":"<<managed_json(label,32);
        }
        void *entry=model_field(o,"_entranceButton","MainUI.MirrorDungeonEntranceUIObject");
        add_button(s,entry,"btn_main","enter");
        void *mode=model_field(o,"_infinityFloorModBtn","InfinityFloorModButton");
        if(mode&&owned_by(mode,o)) {add_bool(s,mode,"_isOnMod","infinityMode");add_button(s,mode,"_button","infinityToggle");}
        void *ask=model_field(o,"_checkPopup","MirrorDungeonAskPopup");
        // The directory record is passive and separate from the ordinary Start/enter model.
        add_existing_mirror_directory(s,o,entry,ask);
        if(ask&&visible(ask)&&owned_by(ask,o)) {
            add_button(s,ask,"_entryConfirmButton","entryConfirm");add_button(s,ask,"_entryCancelButton","entryCancel");
            add_button(s,ask,"_reEntryConfirmButton","resumeConfirm");add_button(s,ask,"_reEntryCancelButton","resumeCancel");
        }
    });
    if(paths.find("LevelUp")!=std::string::npos)visible_models(out,"MainUI.BattleResult.PlayerLevelUpUIPopup",[](std::ostringstream &s,void *o){
        add_button(s,o,"btn_ok","confirm");
        s<<",\"confirmReachable\":"<<(control_reachable(button_field(o,"btn_ok"))?"true":"false");
    });
    if(paths.find("BattlePassLevelExpPopup")!=std::string::npos)visible_models(out,"MainUI.BattlePassLevelExpPopup",[](std::ostringstream &s,void *o){
        add_button(s,o,"btn_ok","confirm");
        s<<",\"confirmReachable\":"<<(control_reachable(button_field(o,"btn_ok"))?"true":"false");
    });
    if(paths.find("BattleResult")!=std::string::npos)visible_models(out,"MainUI.BattleResultUIPanel",[](std::ostringstream &s,void *o){
        void *result=get_ref(existing_singleton("GlobalGameManager"),"GetStageResult","StageResultData");
        bool valid=false;
        if(result&&get_bool(result,"get_IsVaild",valid)&&valid) {
            add_get_int(s,result,"GetProgressCount","progressCount");
            add_get_int(s,get_ref(result,"get_StageData","StageStaticData"),"get_ID","stage");
        }
        add_button(s,o,"button_ok","confirm");add_active_object(s,o,"_victoryInfoObj","victory");
        add_active_object(s,o,"_defeatInfoObj","defeat");
        auto *confirm=button_field(o,"button_ok");
        if(confirm&&visible(confirm)&&owned_by(confirm,o))s<<",\"items\":"<<battle_reward_items(o);
    });
    if(paths.find("Formation")!=std::string::npos)visible_models(out,"MainUI.FormationUIPanel",[](std::ostringstream &s,void *o){
        add_button(s,o,"btn_deckCode","deckCode");
        void *data=model_field(o,"_panelData","MainUI.IFormationPanelData");
        add_get_int(s,data,"GetSelectedCount","dataSelectedCount");
        add_get_int(s,data,"GetCurrentFormationId","formationId");
        void *enter=model_field(o,"_enterManager","MainUI.FormationUIEnterManager");
        if(enter&&visible(enter)) {
            add_int(s,enter,"_currentCount","cachedSelectedCount");
            void *participants=model_field(enter,"_participants","MainUI.FormationUIParticipantsLabel");
            add_text(s,participants,"tmp_count","countLabel");
            add_text(s,participants,"tmp_total","totalLabel");
            int32_t count=0,total=0,maximum=0;
            if(formation_number(participants,"tmp_total",total)&&total>0&&
               get_int(data,"GetParticipantCountForLabel",maximum)&&
               formation_number(participants,"tmp_count",count,total)) {
                int32_t active=0;
                if(maximum==total)s<<",\"selectedCount\":"<<count;
                else if(maximum>total&&get_int(data,"GetParticipantCount",active)&&active==total)
                    s<<",\"frontSelectedCount\":"<<count;
            }
            void *start=button_field(enter,"_gameStartButton");bool enabled=false;
            if(start&&visible(start)&&api.value(interactable,start,enabled)) {
                s<<",\"start\":"<<id_of(start)<<",\"canStart\":"<<(enabled?"true":"false");
            }
        } else {
            bool battle=true;
            if(get_bool(data,"IsBattle",battle)&&!battle) {
                add_get_int(s,data,"GetSelectedCount","selectedCount");
                add_get_bool(s,data,"IsConfirmClickable","canStart");
            }
        }
        // Preserve over-limit counts too: importing a seven-person roster into a
        // six-person stage must allow the planner to deselect the extra member.
        // Reinforcement battles distinguish active front-line slots from total selectable members.
        add_get_int(s,data,"GetParticipantCount","activeMaximum");
        add_get_int(s,data,"GetParticipantCountForLabel","maximum");
        add_get_bool(s,data,"IsBattle","battle");
        add_get_bool(s,data,"IsShowDeckPanel","showDeck");
        int32_t entry_type=0;
        bool mirror_formation=false;
        bool daily_formation=false;
        if(data&&api.value(api.method(api.object_class(data),"GetStageType","","ENTER_STAGE_TYPE",false,true),data,entry_type)) {
            if(enum_is(entry_type,"ENTER_STAGE_TYPE","EXP_DUNGEON")){s<<",\"dailyKind\":\"exp\"";daily_formation=true;}
            if(enum_is(entry_type,"ENTER_STAGE_TYPE","THREAD_DUNGEON")){s<<",\"dailyKind\":\"thread\"";daily_formation=true;}
            mirror_formation=enum_is(entry_type,"ENTER_STAGE_TYPE","MIRROR_DUNGEON");
        }
        int32_t dungeon_type=0;
        if(data&&api.value(api.method(api.object_class(data),"GetDungeonTypes","","Dungeon.DUNGEON_TYPES",false,true),data,dungeon_type))
            mirror_formation=mirror_formation||enum_is(dungeon_type,"Dungeon.DUNGEON_TYPES","MIRROR_DUNGEON");
        if(mirror_formation)s<<",\"mirrorFormation\":true";
        void *stage=get_ref(data,"GetStageStaticData","StageStaticData");
        add_get_int(s,stage,"get_ID","stage");add_get_int(s,stage,"get_StaminaCost","cost");
        // The daily stage may cap the deployed front line, but allow a full chain roster.
        if(daily_formation&&stage)add_get_bool(s,stage,"IsPlayerBatonPassOn","dailyBatonPass");
        // Only the battle formation screen can authorize a reduced lineup.
        // Use the current save, never the previous map click or account stock.
        if(mirror_formation&&stage) {
            // StageStaticData.includeBoss is an Int32. Unknown or nonzero
            // never permits single deployment.
            int32_t include_boss=-1;
            if(get_int(stage,"get_IncludeBoss",include_boss))s<<",\"hasBoss\":"<<(include_boss==0?"false":"true");
            add_get_int(s,stage,"GetMaxWaveCount","waveCount");
            void *save=get_ref(initialized_user_data(),"get_MirrorDungeonSaveData","UserMirrorDungeonSaveData");
            void *current=ref_field(save,"currentInfo","MirrorDungeonCurrentInfo");
            int32_t encounter=0;
            const bool node_known=current&&api.value(api.method(api.object_class(save),"GetCurrentEncounter","","Dungeon.Map.ENCOUNTER",false,true),save,encounter);
            static int64_t formation_sample=0;
            if(millis()-formation_sample>5000) {
                formation_sample=millis();
                __android_log_print(ANDROID_LOG_INFO,"BybusCruise","Mirror lineup current=%d encounter=%d boss=%d",
                    current!=nullptr,node_known?encounter:-1,include_boss);
            }
            if(node_known&&(enum_is(encounter,"Dungeon.Map.ENCOUNTER","HARD_BATTLE")||
                enum_is(encounter,"Dungeon.Map.ENCOUNTER","EVENT_HARD_BATTLE")))s<<",\"eliteBattle\":true";
            if(node_known&&enum_is(encounter,"Dungeon.Map.ENCOUNTER","BATTLE")) {
                s<<",\"ordinaryNode\":true";
                int32_t id=10212,actual=0;void *args[]={&id};
                void *unit=api.call(api.method(api.object_class(current),"GetUnitByPersonalityId","System.Int32","MirrorDungeonSaveUnitInfo",false,true),current,args);
                if(get_int(unit,"GetPersonalityId",actual)&&actual==id) {
                    int32_t hp=-1,mp=-100;
                    if(get_int(unit,"GetHpRatioInt",hp))s<<",\"rabbitHp\":"<<hp;
                    if(get_int(unit,"get_CurrentMp",mp))s<<",\"rabbitSp\":"<<mp;
                    MirrorSinStock stock;
                    if(stock.read(current)&&stock.amount[0]>=0&&stock.amount[1]>=0&&stock.amount[2]>=0)
                        s<<",\"hollowStock\":["<<stock.amount[0]<<','<<stock.amount[1]<<','<<stock.amount[2]<<']';
                }
            }
        }
        int32_t currency=0;
        if(stage&&api.value(api.method(api.object_class(stage),"get_StaminaType","","REQUIRED_ITEM_TYPES_FOR_STAGE"),stage,currency))
            s<<",\"usesModules\":"<<(enum_is(currency,"REQUIRED_ITEM_TYPES_FOR_STAGE","ENKEPHALIN_MODULE")?"true":"false");
    });
    if(paths.find("Formation")!=std::string::npos)visible_models(out,"MainUI.FormationPersonalityUI",[](std::ostringstream &s,void *o){
        add_get_int(s,o,"get_Index","index");add_get_bool(s,o,"IsDataExist","hasData");
        add_get_bool(s,o,"get_IsNonClickable","blocked");add_button(s,o,"_portraitEventUI","select");
        void *unit=get_ref(o,"get_Info","PlayerUnitData");
        add_get_bool(s,unit,"get_IsParticipated","selected");
        add_get_int(s,unit,"get_ParticipateOrder","order");
        add_get_int(s,unit,"get_PersonalityId","identity");
        void *egos=get_ref(unit,"GetEgos","System.Int32[]");Root ego_root(egos);
        if(ego_root.valid()&&length(egos)<=6) {
            std::ostringstream values;bool valid=true;values<<'[';
            for(int i=0;i<length(egos);++i) {
                void *boxed=element(egos,i);if(!boxed||api.object_class(boxed)!=api.klass("System.Int32")){valid=false;break;}
                int32_t id=0;memcpy(&id,api.unbox(boxed),sizeof(id));if(i)values<<',';values<<id;
            }
            if(valid)s<<",\"egos\":"<<values.str()<<']';
        }
    });
    if(paths.find("Formation")!=std::string::npos) {
        capture_formation_edit_models(out);
        visible_models(out,"MainUI.FormationUIDeckToggle",[](std::ostringstream &s,void *o){
            add_int(s,o,"_index","index");add_get_int(s,o,"get_FormationId","formationId");add_get_bool(s,o,"IsOn","selected");
            void *toggle=ref_field(o,"_toggle","UnityEngine.UI.Toggle");s<<",\"select\":"<<id_of(toggle);
            Vector2 point{};bool centered=false;int32_t height=0;
            if(toggle&&position(toggle,point,centered)&&centered&&api.value(screen_height,nullptr,height)&&height>0)
                s<<",\"centerX\":"<<point.x<<",\"centerY\":"<<(height-point.y);
        });
        visible_models(out,"LimbusCompany.Formation.DeckCode.FormationDeckCodeUIPopup",[](std::ostringstream &s,void *o){
            add_button(s,o,"btn_paste","paste");add_button(s,o,"btn_confirm","confirm");add_button(s,o,"btn_cancel","close");
            add_bool(s,o,"_isPasting","pasting");
            void *input=ref_field(o,"_inputField","TMPro.TMP_InputField");
            if(input&&visible(input)&&owned_by(input,o))s<<",\"input\":"<<id_of(input);
            void *text=get_ref(input,"get_text","System.String");if(text)s<<",\"code\":"<<managed_json(text,8192);
        });
    }
    if(paths.find("ChoiceEvent")!=std::string::npos) {
        visible_models(out,"TutorialUIManager",[](std::ostringstream &s,void *o){
            add_get_bool(s,o,"get_IsUsedTutorial","used");add_get_bool(s,o,"get_EndTutorialUI","ended");
            add_get_bool(s,o,"get_BlockChoiceEventProgress","blocksEvent");
            add_get_bool(s,o,"get_PauseTutorialProcess","paused");
            add_bool(s,o,"_endWait","endWait");add_bool(s,o,"_canSkip","canSkip");
            add_text(s,o,"_descText","description");add_button(s,o,"_faustCloseBtn","close");
            add_button(s,o,"_popupApplyButton","confirm");
        });
        visible_models(out,"ChoiceEvent.ChoiceEventController",[](std::ostringstream &s,void *o){
            s<<",\"root\":"<<path(o);
            add_get_bool(s,o,"get_IsActivated","active");add_get_int(s,o,"GetCurrentEventID","event");
            bool active_event=false;
            if(get_bool(o,"get_IsActivated",active_event)&&active_event) {
                void *user=initialized_user_data();
                void *save=get_ref(user,"get_MirrorDungeonSaveData","UserMirrorDungeonSaveData");
                bool running=false,ended=false;
                if(get_bool(save,"IsRunnginMirrorDungeon",running)&&running&&
                   get_bool(save,"get_IsEndDungeon",ended)&&!ended)
                    add_get_int(s,save,"GetCurrentThemeId","mirrorPack");
            }
            void *progress=ref_field(o,"_eventProgressData","ChoiceEvent.ChoiceEventProgressData");
            int32_t event_type=0;
            if(progress&&api.value(api.method(api.object_class(progress),"get_CurrentEventType","","CHOICE_EVENT_TYPE"),progress,event_type)) {
                for(const char *name:{"NONE","EVENT","COIN_EVENT"})
                    if(enum_is(event_type,"CHOICE_EVENT_TYPE",name))s<<",\"eventType\":"<<quote(name);
            }
            void *section=ref_field(o,"_choiceSectionUI","ChoiceEvent.ChoiceSectionUI");
            add_active_object(s,section,"_personalityFieldObject","judgementVisible");
            void *result=model_field(o,"_resultSectionUI","ChoiceEvent.ResultSectionUI");
            void *result_data=get_ref(progress,"get_ResultData","ChoiceEvent.ChoiceResultData");
            s<<",\"resultVisible\":"<<(result_data&&result&&visible(result)?"true":"false");
            // This getter assumes a coin judgement; calling it during ordinary dialogue throws.
            if(enum_is(event_type,"CHOICE_EVENT_TYPE","COIN_EVENT")) {
                void *manager=ref_field(o,"_personalityChoiceButtonManager","ChoiceEvent.PersonalityChoiceButtonManager");
                add_get_bool(s,manager,"IsPossibleToAddNewSelection","canSelectPersonality");
                add_get_bool(s,manager,"IsPossibleEnableJudgementButton","judgementReady");
                add_get_int(s,manager,"GetWholeSelectedCount","selectedPeople");
                add_int(s,manager,"_currentButtonInUseCount","participantCount");
                if(manager) {
                    s<<",\"participantsVisible\":"<<(visible(manager)?"true":"false");
                    void *group=ref_field(manager,"cg_self","UnityEngine.CanvasGroup");float alpha=0;
                    if(group&&api.value(canvas_group_alpha,group,alpha)&&std::isfinite(alpha))s<<",\"participantsAlpha\":"<<alpha;
                }
            }
        });
        visible_models(out,"ChoiceEvent.ChoiceSectionUI",[](std::ostringstream &s,void *o){
            add_button(s,o,"btn_skip","skip");
            for(const char *field:{"_topPanelScrollBox","_behaveScrollBox"}) {
                void *scroll=model_field(o,field,"ChoiceScrollViewBox");
                if(scroll) {
                    s<<",\""<<(strcmp(field,"_topPanelScrollBox")==0?"scenario":"judgement")<<"\":{";
                    s<<"\"visible\":"<<(visible(scroll)?"true":"false");
                    add_get_bool(s,scroll,"IsInputBlocked","blocked");
                    void *text=model_field(scroll,"tmp_content","TMPro.TMP_Text");
                    s<<",\"textVisible\":"<<(event_text_visible(text)?"true":"false");
                    add_text(s,scroll,"tmp_content","text");s<<'}';
                }
            }
        });
        visible_models(out,"ChoiceEvent.ResultSectionUI",[](std::ostringstream &s,void *o){
            add_get_bool(s,o,"IsInputBlocked","blocked");
            for(const char *field:{"_scenarioScrollBox","_activeResultDesc"}) {
                void *scroll=model_field(o,field,"ChoiceScrollViewBox");
                if(scroll&&visible(scroll)) {
                    s<<",\""<<(strcmp(field,"_scenarioScrollBox")==0?"scenario":"result")<<"\":{";
                    s<<"\"visible\":true";add_get_bool(s,scroll,"IsInputBlocked","blocked");add_text(s,scroll,"tmp_content","text");s<<'}';
                }
            }
        });
        visible_models(out,"ChoiceEvent.ChoiceConfirmButton",[](std::ostringstream &s,void *o){
            add_get_bool(s,o,"IsOpened","opened");add_button(s,o,"btn_confirm","confirm");
            add_text(s,o,"tmp_buttonContent","text");
        });
        visible_models(out,"ActionChoiceButton",[](std::ostringstream &s,void *o){
            s<<",\"select\":"<<id_of(o);add_int(s,o,"_buttonIdx","index");add_text(s,o,"tmp_button","text");
        });
        visible_models(out,"ChoiceEvent.PersonalityChoiceButton",[](std::ostringstream &s,void *o){
            float rate=0;
            if(api.value(api.method(api.object_class(o),"get_SuccessRate","","System.Single"),o,rate)&&std::isfinite(rate))s<<",\"success\":"<<rate;
            add_get_bool(s,o,"IsSelected","selected");add_get_bool(s,o,"CantSelectButton","blocked");
            s<<",\"select\":"<<id_of(o);
        });
    }
    if(paths.find("MirrorDungeonSelectBuffsPopup")!=std::string::npos) {
        visible_models(out,"Dungeon.Mirror.MirrorDungeonSelectBuffsPopup",[](std::ostringstream &s,void *o){
            s<<",\"root\":"<<path(o);
            add_button(s,o,"btn_ok","confirm");
            add_int(s,o,"_selectedHiddenEgoGiftId","selectedGift");
            add_get_bool(s,o,"get_IsNotSelected","notSelected");
        });
        visible_models(out,"Dungeon.Mirror.MirrorDungeonSelectBuffsButton",[](std::ostringstream &s,void *o){
            s<<",\"root\":"<<path(o);
            add_button(s,o,"_button","select");add_get_int(s,o,"get_EgoGiftId","gift");
            add_text(s,o,"tmp_title","title");add_text(s,o,"tmp_desc","description");
        });
    }
    if(paths.find("SelectEgoGiftWithEnemyBuff")!=std::string::npos) {
        visible_models(out,"MainUI.SelectEgoGiftWithEnemyBuffPanel",[](std::ostringstream &s,void *o){
            add_text(s,o,"tmp_count","countText");add_button(s,o,"btn_confirm","confirm");
        });
        visible_models(out,"MainUI.SelectEgoGiftWithEnemyBuffScrollViewItem",[](std::ostringstream &s,void *o){
            add_get_bool(s,o,"IsFocused","selected");add_button(s,o,"btn_main","select");
            void *data=model_field(o,"_data","MainUI.SelectEgoGiftWithEnemyBuffData");
            add_get_int(s,data,"get_Index","index");add_get_int(s,data,"get_AdditionalLevel","enemyLevels");
            add_get_int(s,data,"get_EgoGiftId","gift");
            add_get_int(s,data,"get_EnemyBuffId","enemyBuff");
            add_text(s,o,"tmp_enemyBuffName","enemyBuffName");add_text(s,o,"tmp_enemyBuffDesc","enemyBuffDescription");
        });
    }
    if(paths.find("MirrorDungeonBattleReward")!=std::string::npos) {
        visible_models(out,"MirrorDungeonBattleRewardPopup",[](std::ostringstream &s,void *o){
            add_get_int(s,o,"GetCurrentSelectedCount","selectedCount");add_int(s,o,"_maxSelectableCount","maximum");
            add_button(s,o,"btn_confirm","confirm");
            void *list=list_field(o,"_rewardDataModelList","MirrorDungeonBattleRewardDataModelBase");Root hold(list);
            int32_t count=0;
            if(hold.valid()&&get_int(list,"get_Count",count)&&count>=0&&count<=12) {
                auto item=api.method(api.object_class(list),"get_Item","System.Int32","MirrorDungeonBattleRewardDataModelBase");
                if(item) {
                    int32_t kinds[12]={},gains[12]={};bool least=false;
                    s<<",\"rewardTypes\":[";
                    for(int32_t i=0;i<count;++i) {
                        void *args[]={&i};void *model=api.call(item,list,args);int32_t value=0;const char *kind="UNKNOWN";
                        if(model&&api.value(api.method(api.object_class(model),"GetRewardType","","MIRROR_DUNGEON_BATTLE_REWARD_TYPE",false,true),model,value))
                            for(const char *name:{"COST","COST_EGOGIFT","EGOGIFT","STARLIGHT_MIN_MAX","EGOSTOCK","COST_EGOGIFT_START_CATEGORY"})
                                if(enum_is(value,"MIRROR_DUNGEON_BATTLE_REWARD_TYPE",name)){kind=name;break;}
                        if(std::string(kind)=="EGOSTOCK"&&least_stock_offer(model,kinds[i],gains[i]))least=true;
                        if(i)s<<',';s<<quote(kind);
                    }
                    s<<']';
                    if(least) {
                        void *save=get_ref(initialized_user_data(),"get_MirrorDungeonSaveData","UserMirrorDungeonSaveData");
                        MirrorSinStock stock;
                        if(stock.read(ref_field(save,"currentInfo","MirrorDungeonCurrentInfo"))&&stock.seen==127u) {
                            s<<",\"rewardStock\":[";
                            for(int j=0;j<7;++j){if(j)s<<',';s<<stock.amount[j];}
                            s<<"],\"leastStockOffers\":[";
                            for(int32_t i=0;i<count;++i) {
                                if(i)s<<',';
                                if(!kinds[i])s<<"null";
                                else s<<"{\"kinds\":"<<kinds[i]<<",\"gain\":"<<gains[i]<<'}';
                            }
                            s<<']';
                        }
                    }
                }
            }
        });
        visible_models(out,"MirrorDungeonBattleRewardCardUI",[](std::ostringstream &s,void *o){
            add_button(s,o,"btn_slot","select");add_selected(s,o,"btn_slot","selected");add_int(s,o,"_index","index");
        });
    }
    if(paths.find("Shop")!=std::string::npos)visible_models(out,"Dungeon.Shop.MirrorDungeonShopUIController",[](std::ostringstream &s,void *o){
        void *main=model_field(o,"btn_main","MainUI.DungeonShopConfirmButtonUI");
        add_button(s,main,"btn_confirm","main");add_text(s,main,"tmp_buttonContent","mainText");
        add_bool(s,o,"_isShopMode","shopMode");
        void *popup=model_field(o,"_textOkPopup","MainUI.TextOkUIPopup");
        if(popup&&visible(popup)) {
            add_text(s,popup,"tmp_description","confirmText");
            add_button(s,popup,"btn_ok","confirm");
        }
        void *model=model_field(o,"_model","Dungeon.Shop.MirrorDungeonShopUIControllerModel");add_get_int(s,model,"GetCost","cost");
        add_get_int(s,model,"GetRefreshCount","refreshCount");add_shop_inventory(s,model);
        void *shopInfo=get_ref(model,"GetUserShopInfo","UserDungeonShopData");
        add_get_int(s,shopInfo,"get_FreeRefreshCount","freeRefreshCount");
        add_get_int(s,shopInfo,"get_FreeKeywordRefreshCount","freeKeywordRefreshCount");
        add_text(s,o,"tmp_name","title");add_text(s,o,"tmp_desc","description");
        add_shop_treatment(s,o);
        add_shop_skill_state(s,model);
        add_shop_viewport(s,o);
    });
    if(paths.find("Shop")!=std::string::npos) {
        visible_models(out,"Dungeon.Shop.MirrorDungeonShopItemSlot",[](std::ostringstream &s,void *o){
            void *item=model_field(o,"_item","Dungeon.Shop.DungeonShopProductBase");
            add_get_bool(s,item,"get_IsSoldOut","sold");add_get_bool(s,item,"get_IsClickable","clickable");
            add_shop_product_price(s,o,item);add_get_int(s,item,"GetId","product");add_button(s,o,"btn_main","select");
            add_shop_currency(s,item,"GetProductType");
            if(item&&api.object_class(item)==api.klass("Dungeon.Shop.DungeonShopProduct_EgoGift")) {
                s<<",\"kind\":\"gift\"";add_gift(s,get_ref(item,"get_EgoGiftData","EGOGiftStaticData"));
                add_fusion_slot_center(s,o);
            }else if(item) {
                for(const auto &entry:std::initializer_list<std::pair<const char*,const char*>>{
                    {"Dungeon.Shop.DungeonShopProduct_EgoGift_Composite","fusion"},
                    {"LimbusCompany.MirrorDungeon.ShopLibs.HealLibs.DungeonShopProductForHeal","heal"},
                    {"Dungeon.Shop.DungeonShopProduct_EgoGift_Upgrade","enhance"},
                    {"Dungeon.Shop.DungeonShopProduct_EgoGift_Sell","sell"},
                    {"Dungeon.Shop.DungeonShopProduct_RefreshShop_Cost","refresh"},
                    {"Dungeon.Shop.DungeonShopProduct_KeyWordRefreshShop_Cost","keywordRefresh"},
                    {"Dungeon.Shop.DungeonShopProduct_PersonalitySkill","skill"},
                    {"Dungeon.Shop.DungeonShopProduct_DetectPersonalitySkill","skillSearch"}})
                    if(api.object_class(item)==api.klass(entry.first))s<<",\"kind\":"<<quote(entry.second);
                if(button_field(o,"btn_main"))add_fusion_slot_center(s,button_field(o,"btn_main"));
                add_get_int(s,model_field(item,"_personalityData","PersonalityStaticData"),"get_ID","personality");
            }
        });
        visible_models(out,"Dungeon.Shop.EgoGiftPurchasePopupUI",[](std::ostringstream &s,void *o){
            add_button(s,o,"btn_purchase","confirm");
            add_purchase_binding(s,o);
        });
    }
    if(paths.find("Shop")!=std::string::npos||paths.find("EgoGiftUpgrade")!=std::string::npos||paths.find("EgoGiftSell")!=std::string::npos)
        capture_shop_services(out);
    if(paths.find("Combine")!=std::string::npos||paths.find("KeywordRefresh")!=std::string::npos)
        visible_models(out,"MirrorDungeonKeywordButton",[](std::ostringstream &s,void *o){
            add_fusion_keyword(s,o,"keyword");add_int(s,o,"_idx","index");s<<",\"select\":"<<id_of(o);
        });
    if(paths.find("Combine")!=std::string::npos) {
        visible_models(out,"EGOGift.EgoGiftCombinePanelUI",[](std::ostringstream &s,void *o){
            add_button(s,o,"btn_combine","combine");add_button(s,o,"btn_close","close");
            add_fusion_viewport(s,o);
            // This is the combine panel's own intermediate confirmation. It is
            // different from the receipt dialog for actually consuming materials.
            void *ask=model_field(o,"_modalUI","ModalUI");
            if(ask&&visible(ask)&&owned_by(ask,o)) {
                s<<",\"starAskVisible\":true";
                add_bool(s,ask,"_isOpened","starAskOpen");
                add_text(s,ask,"tmp_desc","starAskText");
                add_text(s,ask,"tmp_title","starAskTitle");
                add_button(s,ask,"btn_confirm","starAskConfirm");
                add_button(s,ask,"btn_cancel","starAskCancel");
            }
            add_button(s,o,"btn_enableStarlight","starToggle");
            add_text(s,o,"_enableStarlightReqText","starPrice");
            add_text(s,o,"_currentStarlightText","starBalance");
            void *save=get_ref(initialized_user_data(),"get_MirrorDungeonSaveData","UserMirrorDungeonSaveData");
            void *current=ref_field(save,"currentInfo","MirrorDungeonCurrentInfo");
            add_get_int(s,current,"GetTotalStarlight","starAvailable");
            add_get_int(s,current,"GetStarlightCombineCount","starCount");
            void *m=model_field(o,"_combineModel","EGOGift.EgoGiftCombineModel");
            add_get_int(s,m,"GetCurrentSelectedEgoGiftCount","selectedCount");add_get_int(s,m,"GetMaxSelectableCount","maximum");
            s<<",\"selectedIds\":"<<int_list(get_ref(m,"GetSelectedEgoGiftIdList","System.Collections.Generic.List<System.Int32>"));
            void *modern=api.klass("EGOGift.EgoGiftCombinePanelUIForMirror4");
            if(modern&&api.assignable(modern,api.object_class(o))) {
                s<<",\"keywordRequired\":true";add_fusion_keyword(s,o,"keyword");
                add_button(s,o,"btn_keywordSelect","keywordSelect");
                add_button(s,o,"btn_cover4KeywordSelect","keywordCover");
            }
            const void *flag=api.field(api.object_class(o),"_enableStarlight");
            void *boxed=flag?api.field_object(flag,o):nullptr;
            if(boxed&&api.object_class(boxed)==api.klass("System.Boolean")){bool v=false;memcpy(&v,api.unbox(boxed),sizeof(v));s<<",\"starlight\":"<<(v?"true":"false");}
            add_recipes(s,o);
            // The visible Mirror4-derived panel stores a boxed CombineResultData value, not
            // the fixed-recipe graph's EgoGiftCombineResult. Do not call Predict/Combine handlers.
            void *result=model_field(o,"_resultData","EGOGift.CombineResultData");Root result_hold(result);
            if(result_hold.valid()) {
                add_get_int(s,result,"get_expectedTier","resultTier");
                add_get_bool(s,result,"get_EnableStarlight","starApplied");
                bool fixed=false;
                if(bool_field(result,"_isFixedCombineGift",fixed)) {
                    s<<",\"fixedResult\":"<<(fixed?"true":"false");
                    if(fixed)add_int(s,result,"_fixedCombineGiftId","resultId");
                }
                const void *keyword_field=typed_field(result,"_outputKeyword","MIRRORDUNGEON_EGOGIFT_KEYWORD");
                void *enum_class=api.klass("MIRRORDUNGEON_EGOGIFT_KEYWORD");uint32_t align=0;
                if(keyword_field&&enum_class&&api.value_size(enum_class,&align)==sizeof(int32_t)) {
                    int32_t value=0;api.field_value(result,keyword_field,&value);
                    for(const char *key:{"None","Combustion","Laceration","Vibration","Burst","Sinking","Breath","Charge","Slash","Penetrate","Hit","Random"})
                        if(enum_is(value,"MIRRORDUNGEON_EGOGIFT_KEYWORD",key))s<<",\"resultKeyword\":"<<quote(key);
                }
            }
        });
        visible_models(out,"EGOGift.EgoGiftCombineKeywordSelectUI",[](std::ostringstream &s,void *o){
            add_fusion_keyword(s,o,"keyword");add_button(s,o,"btn_ok","confirm");add_button(s,o,"btn_close","close");
            s<<",\"root\":"<<path(o);
        });
        visible_models(out,"EGOGift.EgoGiftCombineSlot_Owned",[](std::ostringstream &s,void *o){
            // Combinable recipe previews derive from Owned, but are not material slots.
            // Unknown future subclasses must not acquire ownership by inheritance alone.
            const bool owned=api.object_class(o)==api.klass("EGOGift.EgoGiftCombineSlot_Owned");
            s<<",\"owned\":"<<(owned?"true":"false");
            if(owned)add_fusion_slot_center(s,o);
            add_get_bool(s,o,"get_AllowCombine","allowed");add_get_bool(s,o,"IsEmpty","empty");add_get_bool(s,o,"IsSelected","selected");
            add_get_int(s,o,"get_UpgradeLevel","upgrade");s<<",\"select\":"<<id_of(o);
            add_gift(s,get_ref(o,"get_Data","EGOGiftStaticData"));
        });
        visible_models(out,"EGOGift.EgoGiftCombineConfirmUI",[](std::ostringstream &s,void *o){
            add_button(s,o,"btn_ok","confirm");add_button(s,o,"btn_close","close");add_bool(s,o,"_enableStarlight","starlight");
            add_int(s,o,"_resultTier","resultTier");
        });
    }
    if(paths.find("FloorCheckModal")!=std::string::npos) {
        for(const char *type:{"InfinityFloorCheckModal","InfinityExtremeFloorCheckModal"})visible_models(out,type,[](std::ostringstream &s,void *o){
            add_bool(s,o,"_isOpened","opened");
            void *confirm=button_field(o,"btn_confirm");
            if(confirm&&visible(confirm)&&owned_by(confirm,o))s<<",\"confirm\":"<<id_of(confirm);
            void *cancel=button_field(o,"btn_cancel");
            if(cancel&&visible(cancel)&&owned_by(cancel,o))s<<",\"cancel\":"<<id_of(cancel);
        });
    }
    if(paths.find("AskAfterDefeatBattlePopup")!=std::string::npos) {
        visible_models(out,"AskAfterDefeatBattlePopup",[](std::ostringstream &s,void *o){
            add_button(s,o,"btn_exit","exit");add_button(s,o,"btn_retry","retry");add_button(s,o,"btn_ok","confirm");
            if(const void *field=typed_field(o,"_status","AskAfterDefeatBattlePopupStatus")) {
                int32_t status=0;api.field_value(o,field,&status);
                for(const char *name:{"None","Exit","Retry","Accept"})
                    if(enum_is(status,"AskAfterDefeatBattlePopupStatus",name))s<<",\"selection\":"<<quote(name);
            }
        });
    }
    if(paths.find("MirrorDungeonRewardPopup")!=std::string::npos) {
        visible_models(out,"MainUI.MirrorDungeonRewardPopup_Season4",[](std::ostringstream &s,void *o){
            void *save=get_ref(o,"get_CurrentData","UserMirrorDungeonSaveData");
            add_mirror_save(s,save);
            // Observation debits are reserved during exploration and settled here,
            // together with earned starlight. They are not a second purchase.
            void *current=ref_field(save,"currentInfo","MirrorDungeonCurrentInfo");
            add_get_int(s,current,"GetConsumedStarlightToDetectEgogift","observationConsumed");
            add_get_int(s,current,"GetConsumedStarlightToDetectPack","packStarlightConsumed");
            add_get_int(s,current,"GetConsumedStarlightToDetectPersonalitySkill","skillStarlightConsumed");
            add_get_int(s,current,"GetConsumedStarlightToRefreshEgoGift","refreshStarlightConsumed");
            add_get_int(s,current,"GetReservedStarlightPoint","reservedStarlight");
            add_get_int(s,current,"GetTotalStarlight","totalStarlight");
            void *data=unique_model(o,"MainUI.MirrorDungeonRewardPopup_Season4_Model");
            add_get_int(s,data,"GetRemainChanceCount","remainingBonus");
            add_get_int(s,data,"GetTotalChanceCount","totalBonus");
            add_get_int(s,data,"GetUseChanceCount","selectedBonus");
            void *reward=get_ref(data,"GetRewardData","MirrorDungeonRewardData");
            add_get_int(s,reward,"get_ModuleConsumption","moduleCost");
            add_get_int(s,reward,"get_useChanceCount","rewardBonus");
            // The acquired count already excludes the amount lost to the weekly cap.
            // Never substitute the nominal reward, a prediction, or the current balance.
            add_get_int(s,reward,"get_AcquiredMdPassCount","projectionGain");
            add_get_int(s,reward,"get_battlePassCount","passGain");
            add_get_int(s,reward,"get_userExpCount","accountGain");
            add_get_int(s,reward,"get_StarlightConsumption","starlightCost");
            add_get_bool(s,reward,"IsConfirmable","confirmable");
            void *expected=get_ref(data,"GetAskingBeforeReceiveText","System.String");
            if(expected&&api.string_length(expected)>0&&api.string_length(expected)<=1024)
                s<<",\"receiveExpectedText\":"<<managed_json(expected,1024);
            add_button(s,o,"btn_confirm","confirm");add_button(s,o,"btn_close","close");
            add_button(s,o,"btn_cancel","cancel");
            void *confirm=model_field(o,"_textPopup","MainUI.TextOkUIPopup");
            // In newer builds this field is Func<TextOkUIPopup>, not its result.
            // Record the type, but never invoke a factory while observing the game.
            if(!confirm) {
                const void *binding=api.field(api.object_class(o),"_textPopup");
                if(binding&&!(api.field_flags(binding)&0x10u)) {
                    s<<",\"receiveBindingType\":"<<quote(api.type(api.field_type(binding)));
                }
            }
            if(confirm&&visible(confirm)) {
                add_button(s,confirm,"btn_ok","receive");
                add_text(s,confirm,"tmp_description","receiveText");
            }
        });
        visible_models(out,"MirrorDungeonRewardCheckChanceButtonUI",[](std::ostringstream &s,void *o){
            void *data=unique_model(o,"MirrorDungeonRewardCheckChanceButtonUIModel");
            add_get_int(s,data,"GetUseChanceCount","count");add_get_bool(s,data,"IsOn","selected");
            add_get_bool(s,data,"IsClickable","clickable");add_button(s,o,"btn_main","select");
        });
    }
        if(paths.find("TextOkPopup")!=std::string::npos)
            visible_models(out,"MainUI.TextOkUIPopup",[](std::ostringstream &s,void *o){
                add_popup_text(s,o,"tmp_title","title");
                add_button(s,o,"btn_ok","confirm");add_button(s,o,"btn_cancel","cancel");
                add_popup_confirmation(s,o);
                void *label=model_field(o,"tmp_description","TMPro.TMP_Text");
                void *text=label&&visible(label)?api.call(tmp_text,label):nullptr;
                if(text&&api.string_length(text)>0&&api.string_length(text)<=1024) {
                    s<<",\"description\":"<<managed_json(text,1024);
                    add_button(s,o,"btn_ok","receive");
                    // Ownership of the actual confirmation callback, not a translated word match.
                    const void *binding=api.field(api.object_class(o),"_confirmEvent");void *callback=nullptr;
                    void *delegate_class=api.klass("System.Delegate");
                    if(binding&&delegate_class&&!(api.field_flags(binding)&0x10u)&&
                        api.assignable(delegate_class,api.class_from_type(api.field_type(binding)))) {
                        api.field_value(o,binding,&callback);callback=popup_unwrap_action(callback);
                        void *target=callback?api.call(api.method(api.klass("System.Delegate"),"get_Target","","System.Object"),callback):nullptr;
                        void *owner=target&&api.object_class(target)==api.klass("MainUI.MirrorDungeonRewardPopup_Season4")?target:
                            model_field(target,"<>4__this","MainUI.MirrorDungeonRewardPopup_Season4");
                        if(owner)s<<",\"confirmationOwner\":"<<id_of(owner);
                    }
                }
            });
    const bool element_receipt=paths.find("ElementListPopup")!=std::string::npos||paths.find("ElementListUIPopup")!=std::string::npos;
    if(element_receipt)visible_models(out,"ElementListUIPopup",[](std::ostringstream &s,void *o){
        auto *view=model_field(o,"scrollView","ElementListScrollView");Root hold(view);
        auto *ok=button_field(o,"btn_ok");
        if(!ok||!visible(ok)||!owned_by(ok,o))return;
        s<<",\"root\":"<<path(o)<<",\"confirm\":"<<id_of(ok)
         <<",\"confirmReachable\":"<<(control_reachable(ok,true)?"true":"false");
        // A one-item receipt may not use its scroll view. Its own OK is
        // still identifiable, but never estimate item counts from the title.
        if(hold.valid()&&visible(view)&&owned_by(view,o))
            s<<",\"items\":"<<reward_receipt_items(view);
    });
    if(paths.find("Finished")!=std::string::npos||element_receipt) {
        visible_models(out,"MainUI.MirrorDungeonFinishedPanel",[](std::ostringstream &s,void *o){
            // SetDataOpen consumes UIData without retaining it. The active save may
            // already be reset here; neither is a contract of this visible panel.
            add_int(s,o,"_currentPage","page");add_get_bool(s,o,"IsNextAble","nextAvailable");
            add_get_int(s,o,"get_LastPage","lastPage");
            add_button(s,o,"btn_next","next");add_button(s,o,"btn_confirm","confirm");
        });
        visible_models(out,"MirrorDungeonFinishedPanelPage_Constraint",[](std::ostringstream &s,void *o){
            add_text(s,o,"tmp_totalSelectedConstraintScore","scoreText");
        });
    }
    // The mailbox prefab hierarchy need not match its managed class name.
    // Use the exact typed model from the current frame's shared behaviour query.
    visible_models(out,"MainUI.MailUIPopup",[](std::ostringstream &s,void *o){
        add_button(s,o,"btn_receiveAll","claim");add_button(s,o,"btn_close","close");
        add_text(s,o,"tmp_empty_mailbox_notice","empty");
        s<<",\"mailRoot\":"<<path(o);
        auto close=button_field(o,"btn_close");
        if(close&&visible(close)&&owned_by(close,o))
            s<<",\"closeReachable\":"<<(control_reachable(close,true)?"true":"false");
    });
    // Login events use several yearly prefabs. Inspect only the inherited
    // close button. The paid make-up panel is a separate, blocking owner.
    if(element_receipt || paths.find("Attendance")!=std::string::npos ||
       paths.find("DailyLogin")!=std::string::npos || paths.find("PopupRoot")!=std::string::npos) {
        bool attendance=false;
        auto capture=[&attendance](std::ostringstream &s,void *o){
            attendance=true;
            s<<",\"attendanceRoot\":"<<path(o);
            auto close=button_field(o,"btn_close");
            if(close&&visible(close)&&owned_by(close,o))
                s<<",\"close\":"<<id_of(close)<<",\"closeReachable\":"<<(control_reachable(close,true)?"true":"false");
            add_active_object(s,o,"_rewardClaimBlocker","claimBlocked");
        };
        visible_models(out,"MainUI.DailyLoginEventPopupBase",capture);
        visible_models(out,"MainUI.DailyLoginCumulativeEventPopup",capture);
        if(attendance)visible_models(out,"MainUI.Xmas26AttendanceMakeupPopup",[](std::ostringstream &,void *){});
    }
    if(paths.find("BattlePass")!=std::string::npos)visible_models(out,"MainUI.BattlePassUIPopup",[](std::ostringstream &s,void *o){
        add_active_object(s,o,"passMissionRoot","missionsVisible");add_active_object(s,o,"battlePassInfoRoot","passVisible");
        add_button(s,o,"btn_getAllReward","claim");add_button(s,o,"backButton","close");
        s<<",\"passRoot\":"<<path(o);
        // A visible but disabled button is filtered out of CruiseFrame.controls.
        // Keep explicit proof separate from a missing, offscreen or covered control.
        bool claim_enabled=false;
        void *claim=button_field(o,"btn_getAllReward");
        if(claim&&visible(claim)&&api.value(interactable,claim,claim_enabled))
            s<<",\"claimEnabled\":"<<(claim_enabled?"true":"false");
        add_bool(s,o,"_isWaitingCloseExRewardPopup","waitingExtraReward");
        add_get_bool(s,o,"get_IsUsingReceiveAllButton","usingReceiveAll");
        add_button(s,o,"missionInfoButton","missions");add_button(s,o,"passInfoButton","pass");
        add_button(s,o,"dailyMissionButton","daily");add_button(s,o,"weeklyMissionButton","weekly");
        add_button(s,o,"seasonMissionButton","season");
        add_selected(s,o,"dailyMissionButton","dailySelected");add_selected(s,o,"weeklyMissionButton","weeklySelected");
        add_selected(s,o,"seasonMissionButton","seasonSelected");
        if(const void *field=typed_field(o,"currentMissionType","BATTLE_PASS_MISSION_TYPE")) {
            int32_t value=0;api.field_value(o,field,&value);
            for(const char *name:{"DAILY","WEEKLY","SEASON"})if(enum_is(value,"BATTLE_PASS_MISSION_TYPE",name))s<<",\"missionTab\":"<<quote(name);
        }
    });
    if(paths.find("PassMissionRoot")!=std::string::npos)visible_models(out,"MainUI.BattlePassUIMissionSlot",[](std::ostringstream &s,void *o){
        void *data=nullptr;
        for(const char *field:{"_data","_model","<Data>k__BackingField"}) {data=model_field(o,field,"BattlePassMissionUIData");if(data)break;}
        if(!data)data=unique_model(o,"BattlePassMissionUIData");
        add_get_int(s,data,"get_MissionId","mission");add_get_bool(s,data,"IsAbleToReceive","ready");
        add_get_bool(s,data,"get_IsAlreadyAcquried","claimed");s<<",\"claim\":"<<id_of(o);
    });
    std::string body=out.str();if(!body.empty())body.pop_back();return '['+body+']';
}
