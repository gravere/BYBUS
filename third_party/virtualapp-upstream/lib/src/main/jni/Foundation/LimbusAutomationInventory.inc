// Bounded read-only catalogues. This is enabled only by the private cruise gate.
bool inventory_ids(void *owner,std::ostringstream &out) {
    void *list=formation_list(owner,"GetIDList","System.Int32");Root hold(list);
    int32_t n=0;if(!hold.valid()||!get_int(list,"get_Count",n)||n<1||n>4096)return false;
    auto get=api.method(api.object_class(list),"get_Item","System.Int32","System.Int32");
    if(!get)return false;
    out<<'[';
    for(int32_t i=0;i<n;++i) {int32_t id=0;void *args[]={&i};
        if(!api.value(get,list,id,args)||id<=0)return false;
        if(i)out<<',';out<<id;
    }
    out<<']';return true;
}
bool inventory_count(void *items,const char *name,int32_t &count) {
    void *type=api.klass("ITEM_ID");auto field=type?api.field(type,name):nullptr;
    int32_t id=0;uint32_t alignment=0;
    if(!items||!field||!(api.field_flags(field)&0x10u)||api.type(api.field_type(field))!="ITEM_ID"||
        api.value_size(type,&alignment)!=sizeof(id))return false;
    api.static_value(field,&id);void *args[]={&id};
    return api.value(api.method(api.object_class(items),"GetItemNumber","System.Int32","System.Int32"),items,count,args)&&count>=0;
}
void add_inventory_training(std::ostringstream &out,void *personalities) {
    void *list=formation_list(personalities,"GetIDList","System.Int32");Root hold(list);
    int32_t count=0;
    if(!hold.valid()||!get_int(list,"get_Count",count)||count<1||count>4096)return;
    auto at=api.method(api.object_class(list),"get_Item","System.Int32","System.Int32");
    auto userData=api.method(api.object_class(personalities),"GetUserData","System.Int32","Personality");
    if(!at||!userData)return;
    std::ostringstream rows;bool first=true;
    for(int32_t i=0;i<count;++i) {
        int32_t id=0;void *index[]={&i};if(!api.value(at,list,id,index)||id<=0)continue;
        void *args[]={&id};void *person=api.call(userData,personalities,args);Root keep(person);
        int32_t actual=0,level=0,sync=-1;
        if(!keep.valid()||!get_int(person,"GetID",actual)||actual!=id||!get_int(person,"GetLevel",level)||
            !get_int(person,"GetSyncLevel",sync)||level<1||level>1000||sync<0||sync>20)continue;
        if(!first)rows<<',';first=false;
        rows<<"{\"id\":"<<id<<",\"level\":"<<level<<",\"sync\":"<<sync<<'}';
    }
    out<<",\"identityTraining\":["<<rows.str()<<']';
}
std::string capture_inventory() {
    static int64_t last=0,account=0;static uint64_t epoch=0;static bool ready=false;
    static std::string cached="{\"ready\":false}";
    void *user=initialized_user_data();int64_t current=0;
    void *info=get_ref(user,"get_UserInfo","UserInfoData");
    if(!info||!api.value(api.method(api.object_class(info),"get_UID","","System.Int64"),info,current)||current<=0) {
        ready=false;last=0;return "{\"ready\":false}";
    }
    // The account number stays in memory only; a process-local epoch scopes receipts.
    if(!ready||account!=current){++epoch;last=0;account=current;ready=true;}
    if(last&&millis()-last<2500)return cached;
    std::ostringstream identities,egos;
    void *personalities=get_ref(user,"get_Personalities","UserPersonalityData");
    bool complete=inventory_ids(personalities,identities)&&
        inventory_ids(get_ref(user,"get_Egos","UserEgoListData"),egos);
    std::ostringstream out;out<<"{\"ready\":true,\"session\":\""<<getpid()<<'-'<<epoch<<"\",\"complete\":"<<(complete?"true":"false");
    if(complete){out<<",\"identities\":"<<identities.str()<<",\"egos\":"<<egos.str();add_inventory_training(out,personalities);}
    void *items=get_ref(user,"get_Items","UserItemData");int32_t count=0;
    if(items)add_starlight_inventory(out,user,items);
    out<<",\"sampledAt\":"<<millis();
    for(auto entry:{std::make_pair("ENKEPHALIN_MODULE","modules"),std::make_pair("TWINE","thread")})
        if(inventory_count(items,entry.first,count))out<<",\""<<entry.second<<"\":"<<count;
    const char *tickets[]={"PERSONALITY_EXP_TICKET_1","PERSONALITY_EXP_TICKET_2","PERSONALITY_EXP_TICKET_3","PERSONALITY_EXP_TICKET_4"};
    int64_t total=0;bool counted=true;
    for(auto name:tickets){if(!inventory_count(items,name,count)){counted=false;break;}total+=count;}
    if(counted)out<<",\"experienceTickets\":"<<total;
    void *pass=get_ref(user,"get_BattlePass","UserBattlePassData");
    add_get_int(out,pass,"get_Level","passLevel");add_get_int(out,pass,"get_EXP","passExp");
    out<<'}';last=millis();cached=out.str();return cached;
}
