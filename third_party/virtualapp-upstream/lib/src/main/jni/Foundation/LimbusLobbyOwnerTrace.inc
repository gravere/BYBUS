// Private, read-only qualification of the lobby's actual FMOD instance owner.
// Never read text, account fields or preferences. A UI/file name alone is not
// enough to declare ownership, so no replacement is started by this probe.
namespace lobby_owner_trace {
struct Candidate {
    std::string name;
    void *klass;
    std::vector<std::pair<std::string,const void *>> events;
};
std::vector<Candidate> candidates;
std::map<std::string,void *>::iterator cursor;
std::string last;
int64_t next=0,started=0;
bool scanning=false,scanned=false;
bool prefix(const std::string &name,const char *value) { return name.compare(0,strlen(value),value)==0; }
bool interesting(const std::string &name) {
    auto n=name;
    for(auto &ch:n) if(ch>='A'&&ch<='Z')ch=static_cast<char>(ch+('a'-'A'));
    return n.find("bgm")!=std::string::npos||n.find("jukebox")!=std::string::npos||
        n.find("lobby")!=std::string::npos||n.find("audio")!=std::string::npos||
        n.find("soundmanager")!=std::string::npos||n.find("soundcontroller")!=std::string::npos;
}
bool exactUi(const std::string &name) {
    return name=="MainUI.MainLobbyScreenUIContent"||name=="MainUI.MainLobbyBannerUI"||
        name=="MainUI.LobbyUIPresenter"||name=="MainUI.JukeboxUIPopup"||
        name=="MainUI.LobbyBGMSelectUI"||name=="MainUI.BGMCassetteTapeUI";
}
// The class index flattens generated nested types. This b509 coroutine
// identifies a declaration to inspect, not a proof of live playback ownership.
void traceKnownBgmDeclaration() {
    if(!api.declaring_type)return;
    auto *state=api.klass("<SetBgmLabelAfter>d__308");
    const auto *field=state?api.field(state,"<bgm>5__3"):nullptr;
    if(!field||api.type(api.field_type(field))!="FMOD.Studio.EventInstance"||
       (api.field_flags(field)&0x10u))return;
    auto *owner=api.declaring_type(state);
    const char *name=owner?api.class_name(owner):nullptr;
    const char *ns=owner?api.class_namespace(owner):nullptr;
    if(!name||!ns||!name[0])return;
    const std::string full=ns[0]?std::string(ns)+'.'+name:name;
    __android_log_print(ANDROID_LOG_INFO,"BybusLobbyOwner","bgm-declaration=%s",full.c_str());
    void *iter=nullptr;
    for(int j=0;j<128;++j) {
        auto m=api.methods(owner,&iter);if(!m)break;
        const char *methodName=api.method_name(m);
        if(!methodName||!interesting(methodName)||api.generic(m))continue;
        const auto type=api.type(api.returns(m));
        uint32_t impl=0;
        __android_log_print(ANDROID_LOG_INFO,"BybusLobbyOwner",
            "bgm-signature=%s.%s/%u->%s%s",full.c_str(),methodName,
            static_cast<unsigned>(api.argc(m)),type.c_str(),(api.flags(m,&impl)&0x10u)?"[static]":"");
    }
}
void scan() {
    if(!scanning){
        cursor=api.classes.lower_bound("LimbusCompany.");scanning=true;
        traceKnownBgmDeclaration();
    }
    const int64_t until=millis()+2;
    for(int i=0;cursor!=api.classes.end()&&i<380&&millis()<until;++i,++cursor) {
        const auto &name=cursor->first;
        if(!prefix(name,"LimbusCompany.")&&!prefix(name,"MainUI.")){
            if(name<"MainUI.")cursor=api.classes.lower_bound("MainUI.");
            else scanned=true;
            return;
        }
        if(prefix(name,"System.")||prefix(name,"Unity")||prefix(name,"FMOD"))continue;
        auto *klass=cursor->second;
        Candidate c{name,klass,{}};
        const bool sound=interesting(name),ui=exactUi(name);
        std::ostringstream ownership;
        void *iter=nullptr;
        for(int j=0;j<100;++j) {
            if(!sound&&!prefix(name,"LimbusCompany.SoundLibs.")&&j>=40)break;
            auto f=api.fields(klass,&iter);if(!f)break;
            const auto type=api.type(api.field_type(f));
            const char *fieldName=api.field_name?api.field_name(f):nullptr;
            if(!fieldName)continue;
            if(type=="FMOD.Studio.EventInstance"&&sound&&!(api.field_flags(f)&0x10u))
                c.events.emplace_back(fieldName,f);
            if(type.find("LimbusCompany.SoundLibs.CurrentBGM")!=std::string::npos||
               (name=="LimbusCompany.SoundLibs.CurrentBGM"&&type=="System.String"))
                ownership<<' '<<fieldName<<'='<<type<<((api.field_flags(f)&0x10u)?"[static]":"");
        }
        if(sound||prefix(name,"LimbusCompany.SoundLibs.")) {
            void *methods=nullptr;
            for(int j=0;j<96;++j) {
                auto m=api.methods(klass,&methods);if(!m)break;
                if(api.argc(m)!=0||api.generic(m))continue;
                const auto result=api.type(api.returns(m));
                if(result=="LimbusCompany.SoundLibs.CurrentBGM"||result=="FMOD.Studio.EventInstance") {
                    uint32_t impl=0;
                    ownership<<' '<<api.method_name(m)<<"()="<<result<<((api.flags(m,&impl)&0x10u)?"[static]":"");
                }
            }
        }
        if(!ownership.str().empty())
            __android_log_print(ANDROID_LOG_INFO,"BybusLobbyOwner","reference=%s%s",name.c_str(),ownership.str().c_str());
        if(!c.events.empty()||ui) {
            if(candidates.size()>=48){scanned=true;return;}
            std::ostringstream desc;desc<<name;
            for(const auto &f:c.events)desc<<' '<<f.first;
            __android_log_print(ANDROID_LOG_INFO,"BybusLobbyOwner","candidate=%s",desc.str().c_str());
            candidates.push_back(std::move(c));
        }
    }
    if(cursor==api.classes.end())scanned=true;
}
bool describe(void *obj,const void *f,Method state,Method getDescription,Method getPath,std::ostringstream &report) {
    auto *klass=api.klass("FMOD.Studio.EventInstance");
    uint32_t align=0;
    if(!klass||api.value_size(klass,&align)!=sizeof(void *))return false;
    void *raw=nullptr;
    api.field_value(obj,f,&raw);
    auto instance=music_scene_trace::box("FMOD.Studio.EventInstance",raw);
    int32_t s=-1;void *stateArgs[]={&s};
    if(!instance||!music_scene_trace::ok(state,instance->get(),stateArgs)||(s!=0&&s!=1))return false;
    void *desc=nullptr;void *descArgs[]={&desc};
    if(!music_scene_trace::ok(getDescription,instance->get(),descArgs))return false;
    auto box=music_scene_trace::box("FMOD.Studio.EventDescription",desc);
    void *path=nullptr;void *p[]={&path};
    if(box&&music_scene_trace::ok(getPath,box->get(),p)&&path) {
        Root held(path);
        if(held.valid()) {
            auto text=managed_json(held.reference->get(),110);
            if(prefix(text,"\"event:/BGM/")){report<<':'<<text;return true;}
        }
    }
    report<<":playing";
    return true;
}
void poll(int64_t now,const std::string &scene) {
    if(scene!="\"MainUIScene\""||now<next)return;
    if(!started)started=now;
    if(now-started>180000)return;
    if(!scanned){scan();next=now+75;return;}
    next=now+1200;
    using music_scene_trace::method;
    static auto state=method("FMOD.Studio.EventInstance","getPlaybackState","FMOD.Studio.PLAYBACK_STATE&","FMOD.RESULT");
    static auto desc=method("FMOD.Studio.EventInstance","getDescription","FMOD.Studio.EventDescription&","FMOD.RESULT");
    static auto path=method("FMOD.Studio.EventDescription","getPath","System.String&","FMOD.RESULT");
    auto *component=api.klass("UnityEngine.Component");
    if(!component||!state||!desc)return;
    std::ostringstream report;
    const int64_t until=millis()+7;
    for(const auto &c:candidates) {
        if(millis()>=until){report<<" budget";break;}
        if(!api.assignable(component,c.klass))continue;
        auto all=objects(c.klass);Root hold(all);
        const auto total=length(all);
        if(total<1||total>12)continue;
        for(int i=0;i<total;++i) {
            Root object(element(all,i));
            if(!object.valid()||!visible(object.reference->get()))continue;
            report<<' '<<c.name;
            for(const auto &f:c.events) {
                std::ostringstream stateOut;
                if(describe(object.reference->get(),f.second,state,desc,path,stateOut))
                    report<<'/'<<f.first<<stateOut.str();
            }
        }
    }
    const auto current=report.str();
    if(current!=last){last=current;__android_log_print(ANDROID_LOG_INFO,"BybusLobbyOwner","active=%s",last.c_str());}
}
} // namespace lobby_owner_trace
