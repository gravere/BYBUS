// Visible interruption UI only. Reading a delegate's method never invokes its action.
void *popup_unwrap_action(void *callback) {
    void *base=api.klass("System.Delegate");
    void *seen[4]{};
    for(int depth=0;depth<4;++depth) {
        if(!callback||!base||!api.assignable(base,api.object_class(callback)))return nullptr;
        for(int i=0;i<depth;++i)if(seen[i]==callback)return nullptr;
        seen[depth]=callback;
        // Do not classify one member of a multicast action as the whole confirmation.
        void *list=get_ref(callback,"GetInvocationList","System.Delegate[]");Root hold_list(list);
        if(!hold_list.valid()||length(list)!=1)return nullptr;
        void *method=get_ref(callback,"get_Method","System.Reflection.MethodInfo");Root hold_method(method);
        if(!hold_method.valid())return nullptr;
        if(managed_json(get_ref(method,"get_Name","System.String"),160)!="\"Invoke\"")return callback;
        // TextOkPopup wraps an Action in UnityAction(Action.Invoke). Follow only an
        // actual Delegate target; never invoke it or traverse arbitrary object fields.
        void *target=get_ref(callback,"get_Target","System.Object");
        if(!target||!api.assignable(base,api.object_class(target)))return callback;
        callback=target;
    }
    return nullptr;
}
void add_popup_text(std::ostringstream &s,void *o,const char *field,const char *key) {
    void *label=model_field(o,field,"TMPro.TMP_Text");
    void *text=label&&visible(label)?api.call(tmp_text,label):nullptr;
    if(text&&api.string_length(text)<=1024)s<<','<<quote(key)<<':'<<managed_json(text,1024);
}
void add_popup_description_identity(std::ostringstream &s,void *o) {
    if(!api.string_new)return;
    void *label=model_field(o,"tmp_description","TMPro.TMP_Text");
    void *actual=label&&visible(label)?api.call(tmp_text,label):nullptr;Root hold_actual(actual);
    if(!hold_actual.valid()||api.string_length(actual)<16||api.string_length(actual)>1024)return;
    void *data=ready_formation_texts();
    void *table=get_ref(data,"get_UIList","JsonDataList<TextData_UI>");
    if(!table)table=get_ref(data,"get_UIList","JsonDataList`1<TextData_UI>");
    auto lookup=table?api.method(api.object_class(table),"GetData","System.String","TextData_UI"):nullptr;
    if(!lookup)return;
    const auto displayed=managed_json(actual,1024);
    // Stable game resource identities, resolved in the game's current language and
    // translation source. No fuzzy caption matching or per-page callback allowlist.
    for(const char *id:{"stage_recommend_level_popup_battle_participant_desc",
            "stage_recommend_level_popup_dungeon_entrance_desc",
            "mirror_hard_recommended_level_popup_desctiption"}) {
        void *key=api.string_new(id);Root hold_key(key);if(!hold_key.valid())return;
        void *args[]={key};void *entry=api.call(lookup,table,args);Root hold_entry(entry);
        void *content=hold_entry.valid()?ref_field(entry,"content","System.String"):nullptr;
        if(content&&api.string_length(content)>=16&&api.string_length(content)<=1024&&
                managed_json(content,1024)==displayed) {
            s<<",\"descriptionId\":"<<quote(id);return;
        }
    }
}
void add_popup_confirmation(std::ostringstream &s,void *o) {
    s<<",\"confirmReachable\":"<<(control_reachable(button_field(o,"btn_ok"))?"true":"false")
     <<",\"cancelReachable\":"<<(control_reachable(button_field(o,"btn_cancel"))?"true":"false");
    add_popup_description_identity(s,o);
    const void *field=api.field(api.object_class(o),"_confirmEvent");
    void *base=api.klass("System.Delegate");
    if(!field||!base||(api.field_flags(field)&0x10u)||!api.assignable(base,api.class_from_type(api.field_type(field))))return;
    void *callback=nullptr;api.field_value(o,field,&callback);
    s<<",\"hasConfirmAction\":"<<(callback?"true":"false");
    if(!callback)return;
    callback=popup_unwrap_action(callback);
    if(!callback)return;
    void *method=get_ref(callback,"get_Method","System.Reflection.MethodInfo");
    Root hold_method(method);
    void *type=get_ref(method,"get_DeclaringType","System.Type");
    Root hold_type(type);
    s<<",\"confirmMethod\":"<<managed_json(get_ref(method,"get_Name","System.String"),160)
     <<",\"confirmDeclaringType\":"<<managed_json(get_ref(type,"get_FullName","System.String"),240);
}
void *network_button_field(void *o,const char *field) {
    // The game's current NetworkingUI uses UISlot, like AskAfterDefeatBattlePopup.
    // Support the exact serialized field as either known button class, never by label.
    if(void *slot=model_field(o,field,"UISlot"))return slot;
    return model_field(o,field,"UnityEngine.UI.Button");
}
void *network_button(void *o,const char *field) {
    void *button=network_button_field(o,field);
    return button&&owned_by(button,o)?button:nullptr;
}
void add_network_button(std::ostringstream &s,void *o,const char *field,const char *key) {
    void *button=network_button(o,field);
    if(button&&visible(button))s<<','<<quote(key)<<':'<<id_of(button);
}
template<typename Emit> void capture_network_controls(Emit emit) {
    auto array=objects(api.klass("NetworkingUI"));Root hold(array);
    if(!hold.valid()||length(array)>4)return;
    for(int i=0;i<length(array);++i) {
        void *o=element(array,i);if(!o||!visible(o))continue;
        void *retry=network_button(o,"btn_retry");bool enabled=false;
        if(retry&&get_bool(retry,"get_interactable",enabled))emit(retry,enabled,"network_retry",nullptr,nullptr);
    }
}
void capture_interruptions(std::ostringstream &out) {
    visible_models(out,"NetworkingUI",[](std::ostringstream &s,void *o){
        add_active_object(s,o,"errorUI","errorActive");add_active_object(s,o,"_connectingRoot","connecting");
        add_active_object(s,o,"reportPopup","reportActive");add_bool(s,o,"_isAutoQuit","autoQuit");
        add_popup_text(s,o,"tmp_error","description");
        add_network_button(s,o,"btn_retry","retry");add_network_button(s,o,"btn_update","update");
        auto timer=model_field(o,"tmp_retry_sec","TMPro.TMP_Text");
        auto quit=network_button(o,"btn_quit");
        s<<",\"retryTimer\":"<<(timer&&visible(timer)?"true":"false")
         <<",\"quitVisible\":"<<(quit&&visible(quit)?"true":"false");
        s<<",\"retryReachable\":"<<(control_reachable(network_button(o,"btn_retry"))?"true":"false")
         <<",\"updateReachable\":"<<(control_reachable(network_button(o,"btn_update"))?"true":"false");
        void *retry=network_button(o,"btn_retry");bool enabled=false;
        if(retry&&get_bool(retry,"get_interactable",enabled))s<<",\"retryEnabled\":"<<(enabled&&visible(retry)?"true":"false");
    });
    visible_models(out,"GlobalPopupUI",[](std::ostringstream &s,void *o){
        add_popup_text(s,o,"text_alarm","description");add_button(s,o,"button_close","confirm");
        s<<",\"confirmReachable\":"<<(control_reachable(button_field(o,"button_close"))?"true":"false");
    });
    visible_models(out,"MainUI.AlarmUIPopup",[](std::ostringstream &s,void *o){
        add_popup_text(s,o,"_text","description");add_button(s,o,"_okButton","confirm");
        s<<",\"confirmReachable\":"<<(control_reachable(button_field(o,"_okButton"))?"true":"false");
    });
    visible_models(out,"MainUI.MinimalTextOkUIPopup",[](std::ostringstream &s,void *o){
        add_popup_text(s,o,"tmp_title","title");add_popup_text(s,o,"tmp_description","description");
        add_button(s,o,"btn_ok","confirm");add_button(s,o,"btn_cancel","cancel");add_popup_confirmation(s,o);
    });
}
