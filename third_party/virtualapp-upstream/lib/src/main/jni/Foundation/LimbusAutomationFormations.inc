// Typed, read-only formation catalogue. Only ordinary UI input changes game formations.
void *formation_list(void *owner,const char *getter,const char *element) {
    std::string t="System.Collections.Generic.List<"+std::string(element)+">";
    void *v=get_ref(owner,getter,t.c_str());
    if(!v){t="System.Collections.Generic.List`1<"+std::string(element)+">";v=get_ref(owner,getter,t.c_str());}
    return v;
}
void *formation_item(void *list,int32_t index,const char *type) {
    void *args[]={&index};return list?api.call(api.method(api.object_class(list),"get_Item","System.Int32",type),list,args):nullptr;
}
// The name model can expose an interface instead of a concrete List. The
// independent count also works before the game materializes an empty list.
void *formation_tags(void *data,void *formation=nullptr) {
    constexpr auto element="Server.FormationNameElement";
    void *list=formation_list(data,"get_KeywordsList",element);
    if(!list)list=list_field(data,"_keywordsList",element);
    if(!list)list=formation_list(formation,"GetNameTagList",element);
    if(!list)for(const char *type:{
        "System.Collections.Generic.IReadOnlyList<Server.FormationNameElement>",
        "System.Collections.Generic.IReadOnlyList`1<Server.FormationNameElement>",
        "System.Collections.Generic.IList<Server.FormationNameElement>",
        "System.Collections.Generic.IList`1<Server.FormationNameElement>"}) {
        list=get_ref(data,"get_KeywordsList",type);
        if(!list)list=get_ref(formation,"GetNameTagList",type);
        if(list)break;
    }
    return list;
}
std::string formation_name_parts(void *data,void *formation=nullptr) {
    int32_t declared=-1,n=-1;
    const bool counted=get_int(data,"KeywordCounts",declared);
    if(counted&&(declared<0||declared>12))return "null";
    void *list=formation_tags(data,formation);
    if(!get_int(list,"get_Count",n))return counted&&declared==0?"[]":"null";
    if(n<0||n>12||(counted&&declared!=n))return "null";
    std::ostringstream out;out<<'[';
    for(int32_t i=0;i<n;++i){void *entry=formation_item(list,i,"Server.FormationNameElement");int32_t k=0,v=0;
        if(!int_field(entry,"k",k)||!int_field(entry,"v",v))return "null";
        if(i)out<<',';out<<"{\"k\":"<<k<<",\"v\":"<<v<<'}';}
    out<<']';return out.str();
}
std::string formation_names="null";
int64_t formations_sampled_at=0;
// Read-only readiness evidence. TextDataManager inherits Singleton<TextDataSet>,
// so its existing static value is a TextDataSet, not a TextDataManager instance.
int localization_table_count(void *data,const char *field) {
    if(!data)return -1;
    auto f=api.field(api.object_class(data),field);
    if(!f||(api.field_flags(f)&0x10u))return -1;
    const auto declared=api.type(api.field_type(f));
    if(declared!="JsonDataList<TextData_UI>"&&declared!="JsonDataList`1<TextData_UI>")return -1;
    void *table=nullptr;api.field_value(data,f,&table);if(!table)return -1;
    // Count the owned dictionary without GetList: that method allocates a list
    // and prepares translations. Readiness polling must not run a text loader.
    void *entries=ref_field(table,"_dic","System.Collections.Generic.Dictionary<System.String,TextData_UI>");
    if(!entries)entries=ref_field(table,"_dic","System.Collections.Generic.Dictionary`2<System.String,TextData_UI>");
    int32_t count=-1;
    return get_int(entries,"get_Count",count)&&count>=0&&count<=100000?count:-1;
}
void *ready_formation_texts() {
    void *data=existing_singleton("TextDataManager","TextDataSet");bool remote=false;
    return data&&get_bool(data,"get_IsLoadedRemote",remote)&&remote&&
        localization_table_count(data,"_uiList")>0?data:nullptr;
}
void capture_localization_state(std::ostringstream &out) {
    void *data=existing_singleton("TextDataManager","TextDataSet");if(!data)return;
    out<<"{\"type\":\"Cruise.Localization\"";
    add_get_bool(out,data,"get_IsLoadedRemote","remoteReady");
    for(const char *field:{"_loginUIList","_errorCodeMsgList","_uiList","_gachaTitle","_gachaNotice"})
        out<<','<<quote(field)<<':'<<localization_table_count(data,field);
    out<<"},";
}
void capture_formation_names(void *formatter) {
    void *system=ref_field(formatter,"_filterSystem","FormationNameFilterSystem");
    void *groups=list_field(system,"_filterList","FormationNameFilterData");int32_t n=0,maximum=0;
    if(!get_int(groups,"get_Count",n)||n<1||n>12||!get_int(formatter,"GetTagMaxCount",maximum)||maximum<1||maximum>12)return;
    std::ostringstream out;out<<"{\"maximum\":"<<maximum;
    void *builder=ref_field(formatter,"_nameBuilder","FormationNameTextBuilder");
    void *delimiter=ref_field(builder,"_delimiter","System.String");
    out<<",\"delimiter\":"<<(delimiter?managed_json(delimiter,12):quote(" · "))<<",\"groups\":[";
    for(int32_t i=0;i<n;++i) {
        void *group=formation_item(groups,i,"FormationNameFilterData");int32_t k=0,count=0;
        if(!group||!api.value(api.method(api.object_class(group),"get_Type","","FormationNameKeywordTypes",false,true),group,k)||k!=i)return;
        void *items=formation_list(group,"get_FilterList","MainUI.Filter");
        if(!get_int(items,"get_Count",count)||count<1||count>300)return;
        if(i)out<<',';out<<"{\"key\":"<<k<<",\"title\":"<<managed_json(get_ref(group,"get_Title","System.String"),160)<<",\"choices\":[";
        for(int32_t j=0;j<count;++j){void *entry=formation_item(items,j,"MainUI.Filter");int32_t id=0;
            if(!get_int(entry,"get_ID",id))return;
            if(j)out<<',';out<<"{\"id\":"<<id<<",\"text\":"<<managed_json(get_ref(entry,"get_FilterText","System.String"),160)<<'}';}
        out<<"]}";
    }
    out<<"]}";formation_names=out.str();
}
// FormationDetailInfo is the same list passed to the game encoder. Bind by
// sinner, not list order, rank or a BYBUS catalogue of released identities.
std::string equipped_identities(void *units) {
    int32_t slots[12]={};
    for(int32_t i=0;i<12;++i) {
        void *detail=formation_item(units,i,"FormationDetailInfo");
        int32_t id=0;
        if(!detail || (!int_field(detail,"personalityId",id) &&
           !get_int(detail,"get_PersonalityId",id)))return {};
        int32_t slot=id/100-101;
        if(slot<0||slot>=12||id%100<=0||slots[slot])return {};
        slots[slot]=id;
    }
    std::ostringstream ids;
    ids<<'[';
    for(int i=0;i<12;++i){if(i)ids<<',';ids<<slots[i];}
    ids<<']';
    return ids.str();
}
std::string capture_formations() {
    static int64_t checked=0;static std::string cached="null";
    // A fresh frame can still contain a cached roster. Stamp the actual encode, not the frame.
    static uintptr_t last_owner=0;
    void *owner=initialized_user_data();
    auto identity=reinterpret_cast<uintptr_t>(owner);
    if(owner&&last_owner==identity&&checked&&millis()-checked<2500)return cached;
    last_owner=identity;checked=millis();cached="null";formation_names="null";formations_sampled_at=0;
    if(!owner)return cached;
    const auto sampled=std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::system_clock::now().time_since_epoch()).count();
    const bool textsReady=ready_formation_texts()!=nullptr;
    void *data=get_ref(owner,"get_Formations","UserFormationListData");int32_t current=-1;
    get_int(data,"GetCurrentFormationId",current);
    void *listOwner=get_ref(data,"GetFormationList","FormationList");
    void *list=list_field(listOwner,"_formationList","Formation");
    int32_t count=0;if(!get_int(list,"get_Count",count)||count<1||count>40)return cached;
    auto encoder=api.klass("LimbusCompany.Formation.DeckCode.FormationDeckCode");
    auto encode=api.method(encoder,"Encode","System.Collections.Generic.List<FormationDetailInfo>","System.String",true);
    if(!encode)encode=api.method(encoder,"Encode","System.Collections.Generic.List`1<FormationDetailInfo>","System.String",true);
    if(!encode)return cached;
    void *nameType=api.klass("FormationNameDataManager");
    auto ctor=api.method(nameType,".ctor","","System.Void");
    auto nameMethod=api.method(nameType,"GetNameString","FormationNameData","System.String");
    void *formatter=textsReady&&ctor&&nameMethod?api.object_new(nameType):nullptr;Root formatRoot(formatter);
    if(!formatRoot.valid()||!api.perform(ctor,formatter))formatter=nullptr;
    if(formatter)capture_formation_names(formatter);
    auto defaults=api.method(api.klass("Formation"),"GetDefaultFormation","System.Int32,System.Collections.Generic.List<Server.FormationNameElement>","Formation",true);
    if(!defaults)defaults=api.method(api.klass("Formation"),"GetDefaultFormation","System.Int32,System.Collections.Generic.List`1<Server.FormationNameElement>","Formation",true);
    std::ostringstream out;out<<'[';int emitted=0;
    for(int32_t i=0;i<count;++i) {
        void *formation=formation_item(list,i,"Formation");int32_t id=-1;
        if(!get_int(formation,"get_FormationId",id)||id<0||id>=40)continue;
        void *units=formation_list(formation,"GetFormationDetailInfos","FormationDetailInfo");
        int32_t members=0;if(!get_int(units,"get_Count",members)||members!=12)continue;
        Root keep_units(units);if(!keep_units.valid())continue;
        void *args[]={units};void *code=api.call(encode,nullptr,args);Root root(code);
        if(!root.valid()||api.string_length(code)<1||api.string_length(code)>8192)continue;
        auto codeJson=managed_json(code,8192);
        if(emitted++)out<<',';
        out<<"{\"id\":"<<id<<",\"code\":"<<codeJson<<",\"current\":"<<(id==current?"true":"false");
        // A typed, null backing field denotes an unnamed formation. A missing
        // field or a failed list read is unknown and must never authorize a write.
        const auto nameField=typed_field(formation,"_nameData","FormationNameData");
        void *nameData=nullptr;
        if(nameField)api.field_value(formation,nameField,&nameData);
        auto parts=formation_name_parts(nameData,formation);
        if(nameField&&!nameData&&textsReady&&parts=="null")parts="[]";
        out<<",\"nameParts\":"<<parts<<",\"namesReady\":"<<(formatter?"true":"false");
        if(formatter&&nameData) {
            void *nameArgs[]={nameData};void *text=api.call(nameMethod,formatter,nameArgs);Root nameRoot(text);
            if(nameRoot.valid()&&api.string_length(text)<=160)out<<",\"name\":"<<managed_json(text,160);
        }
        // Compare the actual game-generated default; no identity IDs or slot contents guessed.
        bool empty=false;
        if(defaults) {
            // GetDefaultFormation takes List<T>, so do not pass it an
            // arbitrary interface implementation returned by a read-only getter.
            void *tags=formation_list(nameData,"get_KeywordsList","Server.FormationNameElement");
            if(!tags)tags=list_field(nameData,"_keywordsList","Server.FormationNameElement");
            void *defaultArgs[]={&id,tags};void *base=api.call(defaults,nullptr,defaultArgs);Root baseRoot(base);
            void *baseUnits=formation_list(base,"GetFormationDetailInfos","FormationDetailInfo");
            if(baseRoot.valid()&&baseUnits){void *baseArgs[]={baseUnits};void *baseCode=api.call(encode,nullptr,baseArgs);Root codeRoot(baseCode);
                if(codeRoot.valid()) {
                    const auto stock=managed_json(baseCode,8192);
                    empty=parts=="[]"&&stock==codeJson;
                    out<<",\"defaultCode\":"<<stock<<",\"empty\":"<<(empty?"true":"false");
                }
            }
        } else if(parts!="null")out<<",\"empty\":false";
        if(!empty || id==current) {
            const auto ids=equipped_identities(units);
            if(!ids.empty())out<<",\"equippedIds\":"<<ids;
        }
        out<<'}';
    }
    out<<']';
    // Never treat an in-progress login or partial Encode as a full sync.
    if(emitted==count){formations_sampled_at=sampled;cached=out.str();}
    return cached;
}

// Unity defaults ScrollRect.viewRect to its own RectTransform if no viewport was assigned.
void *formation_viewport(void *scroll) {
    if(!scroll)return nullptr;
    void *view=get_ref(scroll,"get_viewport","UnityEngine.RectTransform");
    return view?view:api.call(get_transform,scroll);
}
bool formation_scroll_usable(void *scroll,void *panel) {
    bool vertical=false;
    return scroll&&visible(scroll)&&owned_by(scroll,panel)&&
        get_bool(scroll,"get_vertical",vertical)&&vertical&&formation_viewport(scroll);
}
void *formation_team_scroll(void *panel) {
    void *cached=ref_field(panel,"_reorderScrollRect","UnityEngine.UI.ScrollRect");
    if(formation_scroll_usable(cached,panel))return cached;
    // The game initializes its reorder cache only after a drag begins. The actual
    // scrolling component already exists; require one visible owned vertical view.
    auto all=objects(api.klass("UnityEngine.UI.ScrollRect"));Root hold(all);
    if(!hold.valid()||length(all)>128)return nullptr;
    void *match=nullptr;
    for(int i=0;i<length(all);++i) {
        void *candidate=element(all,i);
        if(!formation_scroll_usable(candidate,panel))continue;
        if(match)return nullptr;
        match=candidate;
    }
    return match;
}

// A deck toggle selects on pointer-down and also owns long-press reordering.
// Its RectTransform includes transparent padding: use the actual EventSystem
// hit and reject every nested input handler before the owning ScrollRect.
bool formation_scroll_point(void *scroll,void *viewport,Vector2 &point) {
    Vector2 low{},high{};bool a=false,b=false;
    if(!scroll||!position(viewport,low,a,0,0)||!position(viewport,high,b,1,1)||!a||!b||
       high.x<=low.x||high.y<=low.y)return false;
    // Render scale varies with the private display. Probe inside the actual
    // gutters, including row gaps, without a fixed minimum viewport width.
    const float width=high.x-low.x,height=high.y-low.y;
    if(width<5.f||height<20.f)return false;
    const float inset=std::min(8.f,std::max(1.5f,width*.02f));
    for(float row:{.5f,.4f,.6f})for(float x:{low.x+inset,high.x-inset}) {
        Vector2 candidate{x,low.y+height*row};std::string hit;
        if(hit_test(scroll,candidate,hit,false,nullptr,false,true)) {point=candidate;return true;}
    }
    return false;
}

void capture_formation_edit_models(std::ostringstream &out) {
    visible_models(out,"MainUI.FormationUIDeckPanel",[](std::ostringstream &s,void *o){
        add_button(s,o,"btn_changeName","rename");add_text(s,o,"tmp_currentText","name");
        void *scroll=formation_team_scroll(o);s<<",\"scroll\":"<<id_of(scroll);
        void *view=formation_viewport(scroll);
        Vector2 low{},high{};bool a=false,b=false;int32_t height=0;
        if(view&&position(view,low,a,0,0)&&position(view,high,b,1,1)&&a&&b&&
           api.value(screen_height,nullptr,height)&&height>0&&high.x>low.x&&high.y>low.y)
            s<<",\"scrollLeft\":"<<low.x<<",\"scrollRight\":"<<high.x
             <<",\"scrollTop\":"<<(height-high.y)<<",\"scrollBottom\":"<<(height-low.y);
    });
    visible_models(out,"MainUI.FormationNameSettingsPopup",[](std::ostringstream &s,void *o){
        add_button(s,o,"btn_confirm","confirm");add_button(s,o,"btn_cancel","close");
        void *panel=ref_field(o,"_settingsPanel","MainUI.FormationNameSettingsPanel");
        add_button(s,panel,"btn_removeAll","clear");add_int(s,panel,"_maxCount","maximum");
        s<<",\"nameParts\":"<<formation_name_parts(get_ref(panel,"get_NameData","FormationNameData"));
        void *scroll=ref_field(panel,"_scrollRect","UnityEngine.UI.ScrollRect");s<<",\"scroll\":"<<id_of(scroll);
        void *groups=list_field(panel,"_filterContents","FormationFilterContentUI");int32_t n=0;
        if(!get_int(groups,"get_Count",n)||n<1||n>12)return;
        s<<",\"choices\":[";int emitted=0;
        for(int32_t k=0;k<n;++k) {
            void *group=formation_item(groups,k,"FormationFilterContentUI");
            void *toggles=list_field(group,"_toggles","FormationListFilterToggleUI");int32_t count=0;
            if(!get_int(toggles,"get_Count",count)||count<0||count>300)continue;
            for(int32_t j=0;j<count;++j){void *entry=formation_item(toggles,j,"FormationListFilterToggleUI");int32_t id=0;bool selected=false;
                if(!get_int(entry,"get_ID",id)||!get_bool(entry,"get_IsOn",selected))continue;
                if(emitted++)s<<',';
                s<<"{\"k\":"<<k<<",\"v\":"<<id<<",\"selected\":"<<(selected?"true":"false")
                    <<",\"select\":"<<id_of(ref_field(entry,"toggle_self","UnityEngine.UI.Toggle"))<<'}';}
        }
        s<<']';
    });
}
