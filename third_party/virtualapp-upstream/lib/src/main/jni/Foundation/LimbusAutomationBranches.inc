// Read only the active game's typed Sapling of Light controls. This is an
// opt-in part of an existing tactical observation. No worker, timer, or game
// method that spends an ability is used here.
constexpr int32_t kHelmBranches=1024;
namespace branches {
bool id(int32_t n) {
    switch(n) {case 90101:case 80101:case 70101:case 60101:case 50101:return true;default:return false;}
}
void *model(void *slot) {
    void *value=get_ref(slot,"GetAbilityModel","DanteAbilityModel");
    return value?value:model_field(slot,"_danteAbilityModel","DanteAbilityModel");
}
void properties(std::ostringstream &s,void *m){
    int32_t key=0;
    if(!m||!get_int(m,"GetID",key)||!id(key))return;
    s<<",\"key\":"<<key;
    add_get_bool(s,m,"CanUseAbility","allowed");
    add_get_bool(s,m,"IsActivatedStatus","used");
    add_get_int(s,m,"get_SUsedCount","usedToday");
    add_get_int(s,m,"GetRemainedBonusCount","bonus");
}
// A preflight avoids opening a popup for an unavailable ability. Absence
// is unknown, never a positive authorization to spend a daily charge.
void catalogue(std::ostringstream &s,void *mgr) {
    void *list=nullptr;
    for(auto type:{"System.Collections.Generic.List<DanteAbilityModel>","System.Collections.Generic.List`1<DanteAbilityModel>"}) {
        list=get_ref(mgr,"GetDanteAbilities",type);if(list)break;
    }
    Root hold(list);
    int32_t count=0;
    if(!hold.valid()||!get_int(list,"get_Count",count)||count<0||count>32)return;
    auto at=api.method(api.object_class(list),"get_Item","System.Int32","DanteAbilityModel",false,true);
    if(!at)return;
    s<<",\"book\":[";
    for(int32_t i=0;i<count;++i){
        void *args[]={&i};void *item=api.call(at,list,args);
        if(i)s<<',';
        s<<"{\"index\":"<<i;
        if(item&&api.assignable(api.klass("DanteAbilityModel"),api.object_class(item)))properties(s,item);
        s<<'}';
    }
    s<<']';
}
void *one(const char *name,bool &ambiguous){
    auto values=objects(api.klass(name));Root keep(values);
    if(!keep.valid())return nullptr;
    int count=length(values);if(count<0||count>12){ambiguous=true;return nullptr;}
    void *found=nullptr;
    for(int i=0;i<count;++i){
        void *item=element(values,i);if(!item||!visible(item))continue;
        if(found){ambiguous=true;return nullptr;}
        found=item;
    }
    return found;
}
template<class Draw> void children(std::ostringstream &s,const char *key,const char *type,void *owner,Draw draw){
    auto array=objects(api.klass(type));Root keep(array);
    if(!keep.valid())return;
    int n=length(array);if(n<0||n>64)return;
    s<<",\""<<key<<"\":[";
    bool comma=false;
    for(int i=0;i<n;++i){
        void *o=element(array,i);
        if(!o||!visible(o)||!owned_by(o,owner))continue;
        if(comma)s<<',';
        comma=true;
        s<<"{\"instance\":"<<id_of(o);
        draw(s,o);s<<'}';
    }
    s<<']';
}
std::string capture(){
    void *stage=defense_stage();Root keep(stage);
    int32_t turn=0;
    if(!keep.valid()||!get_int(stage,"GetCurrentRound",turn)||turn<1)return "";
    void *mgr=get_ref(stage,"get_DanteAbilityManager","DanteAbilityManager");Root hm(mgr);
    if(!hm.valid())return "";
    std::ostringstream s;
    s<<",\"sapling\":{\"turn\":"<<turn;
    add_get_bool(s,mgr,"CanUseAbility","canUse");
    add_get_bool(s,mgr,"IsEgoSkillFree","free");
    add_get_int(s,mgr,"GetSUsedAbilityID","last");
    auto left=api.method(api.object_class(mgr),"GetRemainedCount","System.Boolean","System.Int32",false,true);
    if(left)for(bool total:{false,true}){
        int32_t count=-1;void *args[]={&total};
        if(api.value(left,mgr,count,args)&&count>=0&&count<=99)s<<(total?",\"total\":":",\"remaining\":")<<count;
    }
    catalogue(s,mgr);
    bool ambiguous=false;
    void *entry=one("BattleUI.DanteAbilityButton",ambiguous);Root he(entry);
    if(he.valid()){
        add_bool(s,entry,"_isLocked","locked");
        add_get_bool(s,entry,"get_IsActive","active");
        add_button(s,entry,"_danteAbilityButton","open");
    }
    void *ctrl=one("BattleUI.DanteAbilityUIController",ambiguous);Root hc(ctrl);
    bool menu=false;
    if(hc.valid()) {
        s<<",\"owner\":"<<id_of(ctrl);
        add_bool(s,ctrl,"_isProduceActive","animating");
        add_int(s,ctrl,"_newlyUsedDanteAbilityId","applied");
        if(get_bool(ctrl,"IsPopupActive",menu)||bool_field(ctrl,"_isPopupActive",menu))
            s<<",\"menu\":"<<(menu?"true":"false");
        if(menu) {
            int32_t number=0;
            if(formation_number(ctrl,"_remainCount",number))s<<",\"displayed\":"<<number;
            add_button(s,ctrl,"_cancleButton","cancel");
            add_button(s,ctrl,"_confirmButton","confirm");
            void *selected=model_field(ctrl,"_currentSelectDanteAbilitySlot","BattleUI.DanteAbilitySlot");
            if(selected&&visible(selected)&&owned_by(selected,ctrl)) {
                int32_t choice=0;
                if(get_int(model(selected),"GetID",choice)&&id(choice))s<<",\"selected\":"<<choice;
            }
            // The vertical list is clipped by a scroll viewport: the centre
            // of the third row can be on Cancel, even with a visible component.
            // Pair a slot with its stationary tree button by the live SEPIRA
            // enum on both objects, never by index, colour or coordinates.
            auto icons=objects(api.klass("BattleUI.GoldenBranchSepiraIcon"));
            Root hold_icons(icons);
            const int nn=hold_icons.valid()?length(icons):0;
            children(s,"slots","BattleUI.DanteAbilitySlot",ctrl,[&](std::ostringstream &r,void *slot){
                properties(r,model(slot));
                int32_t expected=0;
                if(nn>0&&nn<=32&&api.value(api.method(api.object_class(slot),"GetSepira","","SEPIRA",false,true),slot,expected)) {
                    void *icon=nullptr;int matches=0;
                    for(int j=0;j<nn;++j){
                        void *possible=element(icons,j);
                        if(!possible||!visible(possible)||!owned_by(possible,ctrl))continue;
                        int32_t sepira=0;
                        if(!api.value(api.method(api.object_class(possible),"GetSepira","","SEPIRA",false,true),possible,sepira)||
                           expected!=sepira)continue;
                        ++matches;icon=possible;
                    }
                    if(matches==1){
                        add_button(r,icon,"_button","icon");
                        add_bool(r,icon,"_isSelect","iconSelected");
                    }
                }
                add_get_bool(r,slot,"GetActive","active");
                add_get_bool(r,slot,"GetSelect","selected");
                add_button(r,slot,"_mainBtn","pick");
            });
        }
    }
    void *dialog=one("BattleUI.DanteAbilityTargetSelectionUIPopup",ambiguous);Root hd(dialog);
    if(hd.valid()){
        s<<",\"target\":{\"instance\":"<<id_of(dialog);
        void *slot=get_ref(dialog,"GetAbilitySlot","BattleUI.DanteAbilitySlot");
        if(!slot)slot=model_field(dialog,"_danteAbilitySlot","BattleUI.DanteAbilitySlot");
        properties(s,model(slot));
        add_bool(s,dialog,"_isUsingOption","options");
        add_get_bool(s,dialog,"IsPersonalitySelected","selected");
        add_get_bool(s,dialog,"IsOptionSelected","optionSet");
        add_int(s,dialog,"_selectedId","unit");add_int(s,dialog,"_selectedOptionIndex","face");
        add_button(s,dialog,"btn_cancel","cancel");
        add_button(s,dialog,"btn_confirm","confirm");
        children(s,"units","BattleUI.DanteAbilityUnitSelectionButton",dialog,[](std::ostringstream &r,void *button){
            add_get_int(r,button,"GetId","unit");
            add_get_bool(r,button,"IsActive","active");
            add_button(r,button,"_button","pick");
            int32_t order=0;
            if(formation_number(button,"tmp_participateOrder",order)&&order>0)r<<",\"order\":"<<order;
        });
        children(s,"faces","BattleUI.DanteAbilityOptionSelectionButton",dialog,[](std::ostringstream &r,void *button){
            add_get_int(r,button,"GetIndex","face");
            add_get_bool(r,button,"IsActive","active");
            add_button(r,button,"_button","pick");
        });
        void *confirm=model_field(dialog,"_confirmPopup","ModalUI");
        if(confirm&&visible(confirm)){
            s<<",\"ask\":"<<id_of(confirm);
            add_bool(s,confirm,"_isOpened","asked");
            add_button(s,confirm,"btn_confirm","apply");
            add_button(s,confirm,"btn_cancel","decline");
        }
        s<<'}';
    }
    if(ambiguous)s<<",\"ambiguous\":true";
    s<<'}';
    return s.str();
}
}
