// Opt-in scene-scoped adapter; preview playback can share an event with title.
// Only the exact live instance is attenuated. Never unload stock banks.
namespace title_music {
using namespace music_scene_trace;
using limbus_music::Prepare;
using limbus_music::Start;
using limbus_music::Target;
using limbus_music::Slot;
using limbus_managed::Ref;
template<class T> bool literal(const char *owner,const char *name,T &out) {
    auto *type=api.klass(owner);
    auto field=type?api.field(type,name):nullptr;
    uint32_t align=0;
    if(!field||(api.field_flags(field)&0x50u)!=0x50u||
       api.type(api.field_type(field))!=owner||api.value_size(type,&align)!=sizeof(out))return false;
    api.static_value(field,&out);
    return true;
}
void *handle(const Ref &ref,const char *type) {
    auto *klass=api.klass(type);
    uint32_t align=0;
    void *value=nullptr;
    if(ref&&klass&&api.object_class(ref->get())==klass&&api.value_size(klass,&align)==sizeof(value)) {
        if(auto data=api.unbox(ref->get()))memcpy(&value,data,sizeof(value));
    }
    return value;
}
struct Api {
    Method scene=method("UnityEngine.SceneManagement.SceneManager","GetActiveScene","","UnityEngine.SceneManagement.Scene",true);
    Method name=method("UnityEngine.SceneManagement.Scene","get_name","","System.String");
    Method legacySceneHandle=method("UnityEngine.SceneManagement.Scene","get_handle","","System.Int32");
    Method typedSceneHandle=method("UnityEngine.SceneManagement.Scene","get_handle","","UnityEngine.SceneManagement.SceneHandle");
    Method loaded=method("UnityEngine.SceneManagement.Scene","get_isLoaded","","System.Boolean");
    Method focused=method("UnityEngine.Application","get_isFocused","","System.Boolean",true);
    Method ready=method("FMODUnity.RuntimeManager","get_IsInitialized","","System.Boolean",true);
    Method studio=method("FMODUnity.RuntimeManager","get_StudioSystem","","FMOD.Studio.System",true);
    Method core=method("FMODUnity.RuntimeManager","get_CoreSystem","","FMOD.System",true);
    Method master=method("FMOD.System","getMasterChannelGroup","FMOD.ChannelGroup&","FMOD.RESULT");
    Method event=method("FMOD.Studio.System","getEvent","System.String,FMOD.Studio.EventDescription&","FMOD.RESULT");
    Method events=method("FMOD.Studio.EventDescription","getInstanceList","FMOD.Studio.EventInstance[]&","FMOD.RESULT");
    Method stockDesc=method("FMOD.Studio.EventInstance","getDescription","FMOD.Studio.EventDescription&","FMOD.RESULT");
    Method state=method("FMOD.Studio.EventInstance","getPlaybackState","FMOD.Studio.PLAYBACK_STATE&","FMOD.RESULT");
    Method valid=method("FMOD.Studio.EventInstance","isValid","","System.Boolean");
#if defined(BYBUS_LOCAL_LOBBY_MUSIC)
    Method paused=method("FMOD.Studio.EventInstance","getPaused","System.Boolean&","FMOD.RESULT");
#endif
    Method stockGroup=method("FMOD.Studio.EventInstance","getChannelGroup","FMOD.ChannelGroup&","FMOD.RESULT");
    Method parent=method("FMOD.ChannelGroup","getParentGroup","FMOD.ChannelGroup&","FMOD.RESULT");
    Method gain=method("FMOD.Studio.EventInstance","getVolume","System.Single&,System.Single&","FMOD.RESULT");
    Method setGain=method("FMOD.Studio.EventInstance","setVolume","System.Single","FMOD.RESULT");
    Method stream=method("FMOD.System","createStream","System.String,FMOD.MODE,FMOD.Sound&","FMOD.RESULT");
    Method opened=method("FMOD.Sound","getOpenState","FMOD.OPENSTATE&,System.UInt32&,System.Boolean&,System.Boolean&","FMOD.RESULT");
    Method play=method("FMOD.System","playSound","FMOD.Sound,FMOD.ChannelGroup,System.Boolean,FMOD.Channel&","FMOD.RESULT");
    Method channelPause=method("FMOD.Channel","setPaused","System.Boolean","FMOD.RESULT");
    Method channelGain=method("FMOD.Channel","setVolume","System.Single","FMOD.RESULT");
    Method position=method("FMOD.Channel","getPosition","System.UInt32&,FMOD.TIMEUNIT","FMOD.RESULT");
    Method duration=method("FMOD.Sound","getLength","System.UInt32&,FMOD.TIMEUNIT","FMOD.RESULT");
    Method channelPlaying=method("FMOD.Channel","isPlaying","System.Boolean&","FMOD.RESULT");
    Method stop=method("FMOD.Channel","stop","","FMOD.RESULT");
    Method release=method("FMOD.Sound","release","","FMOD.RESULT");
    uint32_t mode=0,ms=0,oneShot=0;
    int32_t openReady=-1,openLoading=-1,openConnecting=-1,openBuffering=-1;
    int32_t playing=-1,sustaining=-1;
    bool readSceneHandle(void *scene,int32_t &out) const {
        // Unity 6000.3 SceneHandle is a 32-bit EntityId value, not an Int32
        // return signature. Both alternatives are checked by exact IL2CPP metadata.
        return api.value(typedSceneHandle?typedSceneHandle:legacySceneHandle,scene,out);
    }
    bool bound() {
        uint32_t loop=0,nonblocking=0;
        std::string missing;
        auto require=[&](bool valid,const char *member) {
            if(!valid){if(!missing.empty())missing+=',';missing+=member;}
        };
        require(literal("FMOD.MODE","LOOP_NORMAL",loop)&&loop,"LOOP_NORMAL");
        require(literal("FMOD.MODE","NONBLOCKING",nonblocking)&&nonblocking,"NONBLOCKING");
        require(literal("FMOD.OPENSTATE","READY",openReady),"open.READY");
        require(literal("FMOD.OPENSTATE","LOADING",openLoading),"open.LOADING");
        require(literal("FMOD.OPENSTATE","CONNECTING",openConnecting),"open.CONNECTING");
        require(literal("FMOD.OPENSTATE","BUFFERING",openBuffering),"open.BUFFERING");
        require(literal("FMOD.Studio.PLAYBACK_STATE","PLAYING",playing),"playback.PLAYING");
        require(literal("FMOD.Studio.PLAYBACK_STATE","SUSTAINING",sustaining),"playback.SUSTAINING");
        mode=loop|nonblocking;
        literal("FMOD.TIMEUNIT","MS",ms);
        uint32_t once=0;
        if(literal("FMOD.MODE","LOOP_OFF",once)&&once)oneShot=once|nonblocking;
        const struct Binding { Method value; const char *label; } required[] = {
            {scene,"activeScene"},{name,"sceneName"},
            {typedSceneHandle?typedSceneHandle:legacySceneHandle,"sceneHandle"},
            {loaded,"sceneLoaded"},{focused,"applicationFocus"},{ready,"studioInitialized"},
            {studio,"studioSystem"},{core,"coreSystem"},{master,"masterGroup"},
            {event,"event"},{events,"instances"},{stockDesc,"instanceDescription"},
            {state,"instanceState"},{valid,"instanceValid"},{stockGroup,"instanceGroup"},
            {parent,"parentGroup"},{gain,"instanceGain"},{setGain,"setInstanceGain"},
            {stream,"createStream"},{opened,"soundOpenState"},{play,"playSound"},
            {channelPause,"pauseChannel"},{channelGain,"channelGain"},{channelPlaying,"channelPlaying"},
            {stop,"stopChannel"},{release,"releaseSound"},{array_length,"arrayLength"},{array_get,"arrayGet"}
        };
        for(const auto &item:required)require(item.value!=nullptr,item.label);
        require(api.string_new!=nullptr,"managedString");
        if(!missing.empty())__android_log_print(ANDROID_LOG_INFO,"BybusTitleMusic","unavailable-signatures=%s",missing.c_str());
        return missing.empty();
    }
};
limbus_music::Playback playback;
struct SlotConfig {
    std::string path;
    int64_t lastConfig=0;
    uint64_t generation=0;
};
SlotConfig titleConfig,lobbyConfig;
int64_t next=0;
uint64_t frame=0;
struct Backend {
    Api &a;
    std::string file;
    Ref instance,core,sound,channel,restoreInstance;
    void *description=nullptr,*restoreDescription=nullptr;
    float original=0.0f;
    int64_t now=0,begin=0,mutedAt=0;
    uint32_t customMode=0;
    explicit Backend(Api &value):a(value){}
    Prepare failed(const char *stage) {
        __android_log_print(ANDROID_LOG_INFO,"BybusTitleMusic","stream-unavailable stage=%s",stage);
        return Prepare::Failed;
    }
    Prepare prepare(const Target &) {
        if(channel)return Prepare::Ready;
        if(!instance||!core)return Prepare::Failed;
        if(!sound) {
            Root source(api.string_new(file.c_str()));
            void *raw=nullptr;
            void *args[]={source.valid()?source.reference->get():nullptr,customMode?&customMode:&a.mode,&raw};
            if(!source.valid()||!ok(a.stream,core->get(),args))return failed("create");
            sound=box("FMOD.Sound",raw);
            begin=now;
            if(!sound)return failed("sound");
        }
        int32_t state=-1;uint32_t percent=0;bool starving=false,disk=false;
        void *get[]={&state,&percent,&starving,&disk};
        if(now-begin>5000||!ok(a.opened,sound->get(),get))return failed("open-timeout");
        if(state==a.openLoading||state==a.openConnecting||state==a.openBuffering||starving)return Prepare::Pending;
        if(state!=a.openReady)return failed("open-state");
        void *nativeGroup=nullptr,*parent=nullptr,*master=nullptr;
        void *getGroup[]={&nativeGroup},*getParent[]={&parent},*getMaster[]={&master};
        if(!ok(a.stockGroup,instance->get(),getGroup))return failed("instance-group");
        auto group=box("FMOD.ChannelGroup",nativeGroup);
        if(!group||!ok(a.parent,group->get(),getParent)||!parent||parent==nativeGroup||
           !ok(a.master,core->get(),getMaster)||!master||parent==master)return failed("parent-group");
        auto stream=handle(sound,"FMOD.Sound");
        bool paused=true;void *rawChannel=nullptr;
        void *args[]={&stream,&parent,&paused,&rawChannel};
        if(!stream||!ok(a.play,core->get(),args))return failed("play");
        channel=box("FMOD.Channel",rawChannel);
        return channel?Prepare::Ready:Prepare::Failed;
    }
    bool silenceOriginal(const Target &) {
        float combined=0;
        void *get[]={&original,&combined};
        if(!instance||!channel||!ok(a.gain,instance->get(),get)||!std::isfinite(original)||
           original<=0||!std::isfinite(combined)||combined<=0)return false;
        float replacement=std::min(original,1.0f);
        void *setChannel[]={&replacement};
        if(!ok(a.channelGain,channel->get(),setChannel))return false;
        float muted=0;
        void *set[]={&muted};
        if(!ok(a.setGain,instance->get(),set))return false;
        restoreInstance=instance;restoreDescription=description;
        mutedAt=now;
        return true;
    }
    Start start() {
        float gain=-1,finalGain=-1;void *get[]={&gain,&finalGain};
        if(!restoreInstance||now-mutedAt>1400||!ok(a.gain,restoreInstance->get(),get))return Start::Failed;
        // FMOD calculates final gain asynchronously. Do not overlap two audible tracks.
        if(!limbus_music::mayRestoreGain(0,gain)||!limbus_music::mayRestoreGain(0,finalGain))return Start::Pending;
        bool paused=false;void *set[]={&paused};
        const bool success=channel&&ok(a.channelPause,channel->get(),set);
        if(success)__android_log_print(ANDROID_LOG_INFO,"BybusTitleMusic","replacement-started");
        return success?Start::Playing:Start::Failed;
    }
    bool healthy() {
        bool playing=false;void *getPlay[]={&playing};
        float gain=-1,combined=-1;void *getGain[]={&gain,&combined};
        return channel&&instance&&ok(a.channelPlaying,channel->get(),getPlay)&&playing&&
            ok(a.gain,instance->get(),getGain)&&limbus_music::mayRestoreGain(0,gain);
    }
    void cancel() {
        if(channel){ok(a.stop,channel->get(),nullptr);channel.reset();}
        if(sound){ok(a.release,sound->get(),nullptr);sound.reset();}
    }
    void restore() {
        if(!restoreInstance)return;
        bool valid=false;void *desc=nullptr;void *getDesc[]={&desc};
        float current=-1,combined=-1;void *get[]={&current,&combined},*set[]={&original};
        if(api.value(a.valid,restoreInstance->get(),valid)&&valid&&
           ok(a.stockDesc,restoreInstance->get(),getDesc)&&desc==restoreDescription&&
           ok(a.gain,restoreInstance->get(),get)&&limbus_music::mayRestoreGain(0,current)&&
           ok(a.setGain,restoreInstance->get(),set))
            __android_log_print(ANDROID_LOG_INFO,"BybusTitleMusic","original-restored");
        restoreInstance.reset();restoreDescription=nullptr;
    }
};
#if defined(BYBUS_LOCAL_LOBBY_MUSIC)
} // namespace title_music
#include "LimbusLobbyMusicScope.inc"
namespace title_music {
#endif
// Pre-open one silent channel on the same parent only near the end of an audible song.
// Keep the original restore ticket throughout a queue. The game still owns its scene and event.
struct Queue {
    Backend pending;
    void *owner=nullptr;
    uint32_t previous=0;
    bool tried=false;
    std::string playing;
    explicit Queue(Api &a):pending(a){}
    void clear(){
        pending.cancel();pending.instance.reset();pending.core.reset();pending.file.clear();
        owner=nullptr;previous=0;tried=false;playing.clear();
    }
    void step(Backend &live,const char *key) {
        auto &a=live.a;
        auto current=handle(live.channel,"FMOD.Channel");
        if(!current||!live.restoreInstance||!live.sound||!a.position||!a.duration||!a.ms||
            live.description!=live.restoreDescription){clear();return;}
        if(current!=owner){clear();owner=current;playing=live.file;}
        uint32_t pos=0,len=0;
        void *at[]={&pos,&a.ms},*length[]={&len,&a.ms};
        if(!ok(a.position,live.channel->get(),at)||!ok(a.duration,live.sound->get(),length)||
           len<800||pos>len)return;
        const bool wrapped=pos<previous && previous-pos>len/2;
        previous=pos;
        if(!tried&&len-pos<=1500) {
            tried=true;
            pending.file=hot_portrait::ask(playing,key);
            if(pending.file==playing)pending.file.clear();
        }
        if(!pending.file.empty()) {
            pending.now=live.now;pending.instance=live.instance;pending.core=live.core;
            const auto prepared=pending.prepare({});
            if(prepared==Prepare::Failed){pending.cancel();pending.file.clear();}
            else if(wrapped&&prepared==Prepare::Ready&&live.healthy()&&
                     hot_portrait::ask(playing,key)==pending.file) {
                float gain=std::min(live.original,1.0f);bool pause=false;
                void *volume[]={&gain},*resume[]={&pause};
                if(ok(a.channelGain,pending.channel->get(),volume)&&ok(a.channelPause,pending.channel->get(),resume)) {
                    std::swap(live.sound,pending.sound);std::swap(live.channel,pending.channel);
                    playing=pending.file;owner=handle(live.channel,"FMOD.Channel");
                    __android_log_print(ANDROID_LOG_INFO,"BybusTitleMusic","queue-advanced");
                }
            }
        }
        if(wrapped){pending.cancel();pending.file.clear();tried=false;previous=0;}
    }
};
void poll(int64_t now,bool muted) {
    if(now<next)return;
    next=now+200;
    static Api binding;
    static const bool bound=binding.bound();
    static bool announced=false;
    if(!announced){__android_log_print(ANDROID_LOG_INFO,"BybusTitleMusic","signature-ready=%d",bound);announced=true;}
    if(!bound)return;
    static Backend audio(binding);
    static Queue queue(binding);
    auto off=[&](){queue.clear();playback.tick(++frame,{},audio);};
    bool focused=false,loaded=false;
    if(muted||!api.value(binding.focused,nullptr,focused)||!focused){off();return;}
    Root scene(api.call(binding.scene));
    if(!scene.valid()||!api.value(binding.loaded,scene.reference->get(),loaded)||!loaded){off();return;}
    auto label=limbus_managed::retain(api.gc,api.call(binding.name,scene.reference->get()));
    int32_t sceneHandle=0;
    if(!label){off();return;}
    const auto sceneName=managed_json(label->get(),32);
    Slot slot=Slot::None;
    const char *pathKey=nullptr,*stockPath=nullptr;
    SlotConfig *config=nullptr;
#if defined(BYBUS_LOCAL_TITLE_MUSIC)
    if(sceneName=="\"LoginScene\""){slot=Slot::Title;pathKey="title-music-qa-path";stockPath=paths[0];config=&titleConfig;}
#endif
#if defined(BYBUS_LOCAL_LOBBY_MUSIC)
    if(sceneName=="\"MainUIScene\""){slot=Slot::Lobby;pathKey="lobby-music-qa-path";stockPath=paths[2];config=&lobbyConfig;}
#endif
    if(!config||!binding.readSceneHandle(scene.reference->get(),sceneHandle)||sceneHandle==0){off();return;}
    if(now-config->lastConfig>=700) {
        config->lastConfig=now;
        const auto wanted=hot_portrait::ask("",pathKey);
        if(wanted!=config->path){config->path=wanted;++config->generation;}
    }
    if(config->path.empty()){off();return;}
#if defined(BYBUS_LOCAL_LOBBY_MUSIC)
    if(slot==Slot::Lobby&&!lobby_music_scope::eligible()){off();return;}
#endif
    bool ready=false;
    if(!api.value(binding.ready,nullptr,ready)||!ready){off();return;}
    auto studio=limbus_managed::retain(api.gc,api.call(binding.studio));
    auto core=limbus_managed::retain(api.gc,api.call(binding.core));
    if(!studio||!core){off();return;}
    void *description=nullptr;
#if defined(BYBUS_LOCAL_LOBBY_MUSIC)
    lobby_music_scope::Owner owner;
    void *ownerId=nullptr;
    if(slot==Slot::Lobby) {
        owner=lobby_music_scope::current();
        ownerId=handle(owner.event,"FMOD.Studio.EventInstance");
        lobby_music_scope::report(owner.source,ownerId!=nullptr);
        bool live=false,paused=false;
        void *getPaused[]={&paused};
        if(!ownerId||!api.value(binding.valid,owner.event->get(),live)||!live||
           (binding.paused&&(!ok(binding.paused,owner.event->get(),getPaused)||paused))){off();return;}
        if(owner.source!=limbus_music::LobbySource::Stock) {
            void *out[]={&description};
            if(!ok(binding.stockDesc,owner.event->get(),out)||!description){off();return;}
        }
    }
#endif
    const bool knownPath=description==nullptr;
    if(knownPath) {
        // Login and ordinary lobby BGM retain their exact, known event guard.
        Root key(api.string_new(stockPath));
        void *find[]={key.valid()?key.reference->get():nullptr,&description};
        if(!key.valid()||!ok(binding.event,studio->get(),find)){off();return;}
    }
    auto desc=box("FMOD.Studio.EventDescription",description);
    void *rawList=nullptr;void *getList[]={&rawList};
    if(!desc||!ok(binding.events,desc->get(),getList)){off();return;}
    Root list(rawList);int32_t n=0;
    if(!list.valid()||!api.value(array_length,list.reference->get(),n)||n<1||
       (slot==Slot::Title?n!=1:n>12)){off();return;}
    Ref stock;
    void *stockId=nullptr;
    limbus_music::UniquePlaying selection;
    int32_t stopped=-1;
    if(slot==Slot::Lobby&&!literal("FMOD.Studio.PLAYBACK_STATE","STOPPED",stopped)){off();return;}
    for(int32_t index=0;index<n;++index) {
        void *getItem[]={&index};
        auto item=limbus_managed::retain(api.gc,api.call(array_get,list.reference->get(),getItem));
        auto id=handle(item,"FMOD.Studio.EventInstance");
        int32_t state=-1;void *getState[]={&state};
        if(!id||!ok(binding.state,item->get(),getState)){off();return;}
        const bool playing=state==binding.playing||state==binding.sustaining;
        if(!selection.observe(index,playing,slot==Slot::Lobby&&state==stopped)){off();return;}
        if(playing){stock=item;stockId=id;}
    }
    if(!stock||selection.index()<0){off();return;}
#if defined(BYBUS_LOCAL_LOBBY_MUSIC)
    if(slot==Slot::Lobby&&!limbus_music::ownsLobbyMusic(owner.source,knownPath,
            reinterpret_cast<uintptr_t>(ownerId),reinterpret_cast<uintptr_t>(stockId))){off();return;}
#endif
    audio.file=config->path;audio.now=now;audio.instance=stock;audio.description=description;audio.core=core;
    Target t;t.slot=slot;t.scene=static_cast<uint32_t>(sceneHandle);
    t.stock=reinterpret_cast<uintptr_t>(stockId);t.track=config->generation;
    t.description=reinterpret_cast<uintptr_t>(description);
    playback.tick(++frame,t,audio);
    queue.step(audio,slot==Slot::Title?"title-music-next":"lobby-music-next");
}
} // namespace title_music
