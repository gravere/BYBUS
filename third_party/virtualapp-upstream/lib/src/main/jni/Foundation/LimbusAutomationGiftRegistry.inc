// QA only: raw static gift data, not a proof of current pools or obtainability.
// Called on the observer's Unity render thread; it never starts/loading game data.
namespace gift_registry {
constexpr const char *ELEMENT="EGOGiftStaticData_MirrorDungeon";
constexpr const char *KEYWORD="MIRRORDUNGEON_EGOGIFT_KEYWORD";
constexpr int MAX_ROWS=1500, ROWS_PER_FRAME=32;
constexpr int64_t FRAME_BUDGET_MS=8;
struct Scan {
    limbus_managed::Ref table;
    int32_t count=0, next=0;
    const char *status="reading";
    const char *reason="";
    std::map<int32_t,std::string> rows;
    std::string completed;
};
std::map<int32_t,Scan> scans;
int32_t previous_dungeon=0;
int64_t dungeon_seen_at=0;
bool activated=false;

void emit(std::ostringstream &out,int32_t dungeon,const char *status,int count=0,
          int scanned=0,const char *reason="",const std::string &rows={}) {
    out<<"{\"type\":\"Cruise.RawMirrorGiftRegistry\",\"dungeon\":"<<dungeon
        <<",\"status\":"<<quote(status)<<",\"count\":"<<count<<",\"scanned\":"<<scanned;
    if(*reason)out<<",\"reason\":"<<quote(reason);
    if(!rows.empty())out<<",\"rows\":"<<rows;
    out<<"},";
}
void reject(Scan &scan,const char *reason) {
    scan.status="invalid";scan.reason=reason;scan.rows.clear();scan.completed.clear();scan.table.reset();
}
std::string keyword(int32_t value) {
    // Enumerate the literal names only once. An unknown enum value invalidates the scan.
    static const std::map<int32_t,const char*> names=[] {
        std::map<int32_t,const char *> known;
        void *kind=api.klass(KEYWORD);
        uint32_t align=0;
        if(!kind||api.value_size(kind,&align)!=sizeof(int32_t))return known;
        for (const char *name:{"None","Combustion","Laceration","Vibration","Burst","Sinking",
                              "Breath","Charge","Slash","Penetrate","Hit","Random"}) {
            const void *field=api.field(kind,name);
            if(!field||!(api.field_flags(field)&0x10u)||api.type(api.field_type(field))!=KEYWORD)continue;
            int32_t item=0;api.static_value(field,&item);known.emplace(item,name);
        }
        return known;
    }();
    const auto found=names.find(value);
    return found==names.end()?"":found->second;
}
void capture(std::ostringstream &out,const std::string &paths) {
    if(!activated) {
        // Only activate when the observer visits the Mirror Dungeon entrance/map.
        if(paths.find("MirrorDungeonEntrance")==std::string::npos &&
           paths.find("MirrorDungeonNodeUI")==std::string::npos &&
           paths.find("EnterMirrorDungeon")==std::string::npos)return;
        activated=true;
    }
    const auto now=millis();
    void *manager=existing_singleton("StaticDataManager");Root manager_hold(manager);
    bool ready=false;
    if(!manager_hold.valid()||api.object_class(manager_hold.reference->get())!=api.klass("StaticDataManager")||
       !get_bool(manager_hold.reference->get(),"get_IsDataLoaded",ready)||!ready) {
        previous_dungeon=0;emit(out,0,"unready");return;
    }
    manager=manager_hold.reference->get();
    void *common=get_ref(manager,"get_MirrorDungeonCommon","MirrorDungeonCommonStaticData");Root common_hold(common);
    int32_t dungeon=0;
    if(!common_hold.valid()||!get_int(common_hold.reference->get(),"GetCurrentDungeonId",dungeon)||dungeon<=0) {
        previous_dungeon=0;emit(out,0,"unready",0,0,"dungeon");return;
    }
    if(previous_dungeon!=dungeon) {
        previous_dungeon=dungeon;dungeon_seen_at=now;emit(out,dungeon,"stabilizing");return;
    }
    if(now-dungeon_seen_at<500){emit(out,dungeon,"stabilizing");return;}

    auto found=scans.find(dungeon);
    if(found==scans.end()) {
        if(scans.size()>=4){emit(out,dungeon,"invalid",0,0,"dungeons");return;}
        found=scans.emplace(dungeon,Scan{}).first;
    }
    Scan &scan=found->second;
    // A terminal invalid state is not repeatedly rescanned each render.
    if(*scan.reason){emit(out,dungeon,scan.status,scan.count,scan.next,scan.reason);return;}
    void *table=get_ref(manager_hold.reference->get(),"get_MirrorDungeonEgoGiftList","EGOGiftStaticDataList_MirrorDungeon");
    Root table_hold(table);
    void *list=table_hold.valid()&&api.object_class(table_hold.reference->get())==api.klass("EGOGiftStaticDataList_MirrorDungeon")
        ?formation_list(table_hold.reference->get(),"GetList",ELEMENT):nullptr;
    Root list_hold(list);
    int32_t count=0;
    if(!list_hold.valid()||!get_int(list_hold.reference->get(),"get_Count",count)||count<1||count>MAX_ROWS)
        reject(scan,"list");
    else if(scan.table&&(scan.table->get()!=list_hold.reference->get()||scan.count!=count))
        reject(scan,"changed");
    else if(!scan.table) {scan.table=list_hold.reference;scan.count=count;}
    if(*scan.reason){emit(out,dungeon,scan.status,scan.count,scan.next,scan.reason);return;}
    if(!scan.completed.empty()){emit(out,dungeon,"raw",scan.count,scan.next,"",scan.completed);return;}

    void *element=api.klass(ELEMENT);
    auto item=api.method(api.object_class(list_hold.reference->get()),"get_Item","System.Int32",ELEMENT);
    auto id=api.method(element,"get_ID","","System.Int32",false,true);
    auto tier=api.method(element,"GetTier","","System.Int32",false,true);
    auto ex=api.method(element,"IsExTier","","System.Boolean",false,true);
    auto kw=api.method(element,"get_Keyword","",KEYWORD,false,true);
    if(!item||!id||!tier||!ex||!kw){reject(scan,"signature");emit(out,dungeon,scan.status,scan.count,scan.next,scan.reason);return;}
    const auto chunk=millis();
    const int32_t limit=std::min(scan.count,scan.next+ROWS_PER_FRAME);
    for(;scan.next<limit;++scan.next) {
        void *args[]={&scan.next};
        Root entry(api.call(item,list_hold.reference->get(),args));
        void *row=entry.valid()?entry.reference->get():nullptr;
        int32_t row_id=0,rank=0,tag=0;bool special=false;
        if(!row||api.object_class(row)!=element||
           !api.value(id,entry.reference->get(),row_id)||row_id<=0||
           !api.value(tier,entry.reference->get(),rank)||rank<0||rank>64||
           !api.value(ex,entry.reference->get(),special)||
           !api.value(kw,entry.reference->get(),tag)) {reject(scan,"row");break;}
        const auto name=keyword(tag);
        if(name.empty()||scan.rows.count(row_id)){reject(scan,"keyword_or_duplicate");break;}
        scan.rows.emplace(row_id,"["+std::to_string(row_id)+","+std::to_string(rank)+","+quote(name)+
            (special?",true]":",false]"));
        if(millis()-chunk>=FRAME_BUDGET_MS){++scan.next;break;}
    }
    if(!*scan.reason && scan.next==scan.count) {
        int32_t last_count=0,last_dungeon=0;bool loaded=false;
        if(!get_bool(manager_hold.reference->get(),"get_IsDataLoaded",loaded)||!loaded||
           !get_int(common_hold.reference->get(),"GetCurrentDungeonId",last_dungeon)||last_dungeon!=dungeon||
           !get_int(list_hold.reference->get(),"get_Count",last_count)||last_count!=count||
           scan.rows.size()!=static_cast<size_t>(scan.count))reject(scan,"changed");
        else {
            std::ostringstream output;output<<'[';bool first=true;
            for(const auto &row:scan.rows){if(!first)output<<',';first=false;output<<row.second;}
            output<<']';scan.completed=output.str();scan.rows.clear();scan.status="raw";
        }
    }
    emit(out,dungeon,scan.status,scan.count,scan.next,scan.reason,scan.completed);
}
}
