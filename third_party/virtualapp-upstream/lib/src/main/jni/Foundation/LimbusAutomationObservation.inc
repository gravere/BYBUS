// Opening observation is a separate, quoted starlight transaction. Read only its own UI.
void add_observation_number(std::ostringstream &s,void *owner,const char *field,const char *key,bool debit=false) {
    void *label=model_field(owner,field,"TMPro.TMP_Text");int32_t value=0;
    void *text=label&&visible(label)?api.call(tmp_text,label):nullptr;
    const bool valid=text&&limbus_observation_number::parse(api.string_chars(text),api.string_length(text),debit,value);
    s<<','<<quote(std::string(key)+"Readable")<<':'<<(valid?"true":"false");
    if(valid)s<<','<<quote(key)<<':'<<value;
}
void *observation_scroll(void *panel) {
    void *list=model_field(panel,"_egogiftList","ObservationEgoGiftList");
    void *arrow=model_field(list,"_arrowScrollView","ArrowScrollView");
    void *scroll=model_field(arrow,"_scrollView","UnityEngine.UI.ScrollRect");
    bool vertical=false;
    return scroll&&owned_by(scroll,panel)&&get_bool(scroll,"get_vertical",vertical)&&vertical?scroll:nullptr;
}
void add_observation_bool(std::ostringstream &s,void *owner,const char *field,const char *key) {
    if(!owner)return;const void *f=api.field(api.object_class(owner),field);
    if(!f||(api.field_flags(f)&0x10u))return;
    // Includes Nullable<bool>: IL2CPP boxes a present value as System.Boolean, absent as null.
    void *value=api.field_object(f,owner);Root hold(value);
    if(!hold.valid()||api.object_class(value)!=api.klass("System.Boolean"))return;
    bool b=false;memcpy(&b,api.unbox(value),sizeof(b));s<<','<<quote(key)<<':'<<(b?"true":"false");
}
void add_observation_data(std::ostringstream &s,void *data) {
    void *value=model_field(data,"egoGiftUIDatauiData","Dungeon.UI.EgoGift.EgoGiftUIData");Root hold(value);
    // EgoGiftUIData is a boxed value type; IL2CPP instance invocation needs its payload.
    void *gift=hold.valid()?api.call(api.method(api.object_class(value),"get_staticData","","EGOGiftStaticData"),value):nullptr;
    add_gift(s,gift);
    add_observation_bool(s,data,"isOwned","owned");add_observation_bool(s,data,"unobservable","unobservable");
    add_observation_bool(s,data,"isSelect","selected");
}
void add_observation_list(std::ostringstream &s,void *owner,const char *field,const char *key) {
    void *list=list_field(owner,field,"ObservationEgoGiftUIData");Root hold(list);int32_t n=0;
    if(!hold.valid()||!get_int(list,"get_Count",n)||n<0||n>2000)return;
    auto item=api.method(api.object_class(list),"get_Item","System.Int32","ObservationEgoGiftUIData");if(!item)return;
    s<<','<<quote(key)<<":[";
    for(int32_t i=0;i<n;++i){void *args[]={&i};void *data=api.call(item,list,args);if(i)s<<',';
        s<<"{\"index\":"<<i;add_observation_data(s,data);s<<'}';}
    s<<']';
    if(!strcmp(key,"catalog"))s<<",\"catalogComplete\":true";
}
bool observation_confirm_owned(void *popup,void *panel,const char *origin="<OnClickConfirmBtn>") {
    void *callback=popup_unwrap_action(model_field(popup,"_confirmEvent","System.Delegate"));
    void *target=get_ref(callback,"get_Target","System.Object");
    if(!target||(target!=panel&&unique_model(target,"MainUI.ObservationEgoGiftUI")!=panel))return false;
    void *method=get_ref(callback,"get_Method","System.Reflection.MethodInfo");
    void *name=get_ref(method,"get_Name","System.String");
    if(!name)return false;
    const auto json=managed_json(name,120);
    return json.find(origin)!=std::string::npos;
}
void add_observation_panel(std::ostringstream &s,void *o) {
    add_button(s,o,"_confirmBtn","confirm");add_button(s,o,"_cancleBtn","cancel");add_bool(s,o,"_canObservation","canObserve");
    const void *limit=api.field(api.object_class(o),"SELECTABLECOUNT");int32_t maximum=0;
    if(limit&&api.type(api.field_type(limit))=="System.Int32") {
        if(api.field_flags(limit)&0x10u)api.static_value(limit,&maximum);else api.field_value(o,limit,&maximum);
        if(maximum>0&&maximum<=16)s<<",\"maximum\":"<<maximum;
    }
    add_observation_number(s,o,"_currentStarlightText","starlight");add_observation_number(s,o,"_expectedStarlightText","remaining");
    add_observation_number(s,o,"_currentStarlightCostText","cost",true);
    // The cached popup can refer to a hidden pooled instance. Resolve
    // the one visible callback actually owned by this panel, once per read.
    auto *button=button_field(o,"_confirmBtn");
    void *popup=model_field(o,"_askOkUIPopup","MainUI.TextOkUIPopup");
    if(popup&&!visible(popup))popup=nullptr;
    auto popups=objects(api.klass("MainUI.TextOkUIPopup"));Root holdPopups(popups);
    const bool complete=holdPopups.valid()&&length(popups)<=16;
    bool ambiguous=false;
    if(complete)for(int i=0;i<length(popups);++i) {
        void *candidate=element(popups,i);
        if(!candidate||!visible(candidate))continue;
        if(popup&&id_of(candidate)!=id_of(popup)){ambiguous=true;break;}
        popup=candidate;
    }
    const bool freeToReview=complete&&!popup&&button&&visible(button)&&owned_by(button,o)&&
        control_reachable(button,true);
    s<<",\"reviewReachable\":"<<(freeToReview?"true":"false");
    if(popup&&!ambiguous) {
        auto *ok=button_field(popup,"btn_ok");
        if(ok&&visible(ok)&&owned_by(ok,popup)&&control_reachable(ok,true)) {
            if(observation_confirm_owned(popup,o)) {
                add_button(s,popup,"btn_ok","purchaseConfirm");add_text(s,popup,"tmp_description","confirmText");
            } else if(observation_confirm_owned(popup,o,"<OnClickGiveUpBtn>"))add_button(s,popup,"btn_ok","cancelConfirm");
        }
    }
    add_observation_list(s,o,"_selectEgoGiftUIData","selected");
    void *list=model_field(o,"_egogiftList","ObservationEgoGiftList");
    add_button(s,list,"_filterResetBtn","resetFilter");
    void *filters=list_field(list,"_filterList","ObservationEgoGiftFilter");Root filterHold(filters);int32_t filterCount=0;
    void *statics=existing_singleton("StaticDataManager");
    void *common=get_ref(statics,"get_MirrorDungeonCommon","MirrorDungeonCommonStaticData");int32_t dungeon=0;
    void *table=get_ref(statics,"get_ObservationEgoGiftStaticDataList","MirrorDungeonObservationEgoGiftStaticDataList");
    void *catalog=nullptr;void *dungeonArgs[]={&dungeon};
    if(get_int(common,"GetCurrentDungeonId",dungeon)&&dungeon>0&&table)
        catalog=api.call(api.method(api.object_class(table),"GetDataByMirrorDungeonId","System.Int32","MirrorDungeonObservationEgoGiftStaticData"),table,dungeonArgs);
    Root catalogHold(catalog);
    auto getCategoryGifts=catalog?api.method(api.object_class(catalog),"GetObservationEgoGiftIdList","OBSERVATION_UI_EGOGIFT_TYPE","System.Collections.Generic.List<System.Int32>"):nullptr;
    if(catalog&&!getCategoryGifts)getCategoryGifts=api.method(api.object_class(catalog),"GetObservationEgoGiftIdList","OBSERVATION_UI_EGOGIFT_TYPE","System.Collections.Generic.List`1<System.Int32>");
    if(filterHold.valid()&&get_int(filters,"get_Count",filterCount)&&filterCount>=0&&filterCount<=16) {
        s<<",\"filters\":[";bool comma=false;
        for(int32_t i=0;i<filterCount;++i){void *filter=formation_item(filters,i,"ObservationEgoGiftFilter");
            if(!filter||!visible(filter)||!owned_by(filter,o))continue;
            if(comma)s<<',';comma=true;s<<"{\"index\":"<<i;add_bool(s,filter,"_isSelect","selected");
            add_button(s,filter,"_uiBtton","select");add_fusion_keyword(s,filter,"keyword");
            int32_t category=0;
            if(getCategoryGifts&&api.value(api.method(api.object_class(filter),"GetFilterType","","OBSERVATION_UI_EGOGIFT_TYPE",false,true),filter,category)) {
                void *args[]={&category};void *ids=api.call(getCategoryGifts,catalog,args);Root idsHold(ids);
                if(idsHold.valid()){const auto json=int_list(ids,2000);if(json!="null")s<<",\"gifts\":"<<json;}
            }
            s<<'}';}
        s<<']';
    }
    add_observation_list(s,list,"_currentObservationEgoGiftUIDataList","catalog");
    void *slots=list_field(list,"_showEgoGiftUISlotList","ObservationEgoGiftIconPrefabUI");Root hold(slots);int32_t n=0;
    if(hold.valid()&&get_int(slots,"get_Count",n)&&n>=0&&n<=2000) {
        auto item=api.method(api.object_class(slots),"get_Item","System.Int32","ObservationEgoGiftIconPrefabUI");
        if(item){s<<",\"slots\":[";bool comma=false;
            for(int32_t i=0;i<n;++i){void *args[]={&i};void *slot=api.call(item,slots,args);
                if(!slot||!visible(slot)||!owned_by(slot,o))continue;
                if(comma)s<<',';comma=true;s<<"{\"index\":"<<i;
                add_get_int(s,slot,"GetEgoGiftID","gift");add_bool(s,slot,"_isOn","selected");
                add_active_object(s,slot,"_ownedObj","owned");add_active_object(s,slot,"_unovservableObj","unobservable");
                void *icon=model_field(slot,"_egoGiftIconPrefab","EGOGift.EgoGiftIconPrefabUI");
                add_button(s,icon,"btn_main","select");add_fusion_slot_center(s,slot);s<<'}';}
            s<<']';}
    }
    void *scroll=observation_scroll(o),*view=get_ref(scroll,"get_viewport","UnityEngine.RectTransform");
    Vector2 low{},high{};bool a=false,b=false;int32_t height=0;float pos=0;
    if(view&&position(view,low,a,0,0)&&position(view,high,b,1,1)&&a&&b&&api.value(screen_height,nullptr,height)&&
        height>0&&high.x>low.x&&high.y>low.y) {
        s<<",\"scroll\":"<<id_of(scroll)<<",\"scrollLeft\":"<<low.x<<",\"scrollRight\":"<<high.x
            <<",\"scrollTop\":"<<(height-high.y)<<",\"scrollBottom\":"<<(height-low.y);
        if(api.value(api.method(api.object_class(scroll),"get_verticalNormalizedPosition","","System.Single"),scroll,pos)&&std::isfinite(pos))
            s<<",\"scrollPosition\":"<<pos;
    }
}
