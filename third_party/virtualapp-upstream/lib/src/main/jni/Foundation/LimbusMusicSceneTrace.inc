// Opt-in local qualification. Samples managed scene and exact BGM event state;
// it does not open tracks, start or stop events, or touch audio settings.
namespace music_scene_trace {
constexpr const char *paths[] = {
    "event:/BGM/TitleBgm",
    "event:/BGM/TitleBgm_Lobby",
    "event:/BGM/LimbusCompany_BGM_Lobby"
};
int64_t started=0,next=0;
std::string last;
Method method(const char *type,const char *name,const char *args,const char *ret,bool stat=false) {
    return api.method(api.klass(type),name,args,ret,stat);
}
bool ok(Method m,void *self,void **args) {
    int32_t result=-1;
    return self && api.value(m,self,result,args) && result==0;
}
limbus_managed::Ref box(const char *name,void *handle) {
    auto *type=api.klass(name);
    uint32_t alignment=0;
    if(!handle||!type||api.value_size(type,&alignment)!=sizeof(handle))return {};
    auto object=limbus_managed::retain(api.gc,api.object_new(type));
    auto *storage=object?api.unbox(object->get()):nullptr;
    if(!storage)return {};
    memcpy(storage,&handle,sizeof(handle));
    return object;
}
#if defined(BYBUS_LOCAL_MUSIC_SCENE_TRACE)
} // namespace music_scene_trace
#include "LimbusLobbyOwnerTrace.inc"
namespace music_scene_trace {
void poll(int64_t now) {
    if(now<next)return;
    if(!started)started=now;
    if(now-started>300000)return;
    next=now+500;
    static const auto active_scene=method("UnityEngine.SceneManagement.SceneManager","GetActiveScene","","UnityEngine.SceneManagement.Scene",true);
    static const auto scene_name=method("UnityEngine.SceneManagement.Scene","get_name","","System.String");
    static const auto scene_loaded=method("UnityEngine.SceneManagement.Scene","get_isLoaded","","System.Boolean");
    static const auto ready=method("FMODUnity.RuntimeManager","get_IsInitialized","","System.Boolean",true);
    static const auto system=method("FMODUnity.RuntimeManager","get_StudioSystem","","FMOD.Studio.System",true);
    static const auto event=method("FMOD.Studio.System","getEvent","System.String,FMOD.Studio.EventDescription&","FMOD.RESULT");
    static const auto list=method("FMOD.Studio.EventDescription","getInstanceList","FMOD.Studio.EventInstance[]&","FMOD.RESULT");
    static const auto count=method("FMOD.Studio.EventDescription","getInstanceCount","System.Int32&","FMOD.RESULT");
    static const auto state=method("FMOD.Studio.EventInstance","getPlaybackState","FMOD.Studio.PLAYBACK_STATE&","FMOD.RESULT");
    if(!active_scene||!scene_name||!scene_loaded||!ready||!system||!event||!list||!count||
       !state||!api.string_new||!array_length||!array_get) {
        if(last.empty()) {
            __android_log_print(ANDROID_LOG_INFO,"BybusMusicScene","binding scene=%d/%d/%d fmod=%d/%d/%d/%d/%d/%d",
                !!active_scene,!!scene_name,!!scene_loaded,!!ready,!!system,!!event,!!list,!!count,!!state);
            last="unavailable";
        }
        return;
    }
    Root scene(api.call(active_scene));
    bool loaded=false;
    if(!scene.valid()||!api.value(scene_loaded,scene.reference->get(),loaded)||!loaded)return;
    Root sceneLabel(api.call(scene_name,scene.reference->get()));
    if(!sceneLabel.valid())return;
    const auto name=managed_json(sceneLabel.reference->get(),80);
    lobby_owner_trace::poll(now,name);
    bool initialized=false;
    Root mixer(api.value(ready,nullptr,initialized)&&initialized?api.call(system):nullptr);
    std::ostringstream summary;
    summary<<"scene="<<name<<" mixer="<<mixer.valid()<<" events=";
    if(mixer.valid())for(const auto path:paths) {
        auto key=limbus_managed::retain(api.gc,api.string_new(path));
        void *handle=nullptr;
        void *args[]={key?key->get():nullptr,&handle};
        auto desc=key&&ok(event,mixer.reference->get(),args)?box("FMOD.Studio.EventDescription",handle):limbus_managed::Ref{};
        int found=-1,active_count=-1;
        void *count_args[]={&found};
        if(desc&&ok(count,desc->get(),count_args)&&found>=0&&found<=8) {
            if(found==0)active_count=0;
            else {
                void *array=nullptr;
                void *list_args[]={&array};
                Root instances(ok(list,desc->get(),list_args)?array:nullptr);
                int length=0;
                if(instances.valid()&&api.value(array_length,instances.reference->get(),length)&&length==found) {
                    active_count=0;
                    for(int i=0;i<length;++i) {
                        void *index[]={&i};
                        Root instance(api.call(array_get,instances.reference->get(),index));
                        int playback=-1;void *state_args[]={&playback};
                        if(!instance.valid()||!ok(state,instance.reference->get(),state_args)){active_count=-1;break;}
                        // FMOD_STUDIO_PLAYBACK_PLAYING and SUSTAINING.
                        if(playback==0||playback==1)++active_count;
                    }
                }
            }
        }
        summary<<found<<'/'<<active_count<<',';
    }
    const auto report=summary.str();
    if(report!=last) {
        last=report;
        __android_log_print(ANDROID_LOG_INFO,"BybusMusicScene","%s",report.c_str());
    }
}
#endif
}  // namespace music_scene_trace
