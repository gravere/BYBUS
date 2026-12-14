// Private, read-only QA. Run via the game's managed FMOD API so the calls
// stay in its normal linker namespace. No load/start/stop/mute/unload.
namespace voice_read_trace {
// Bank-local FSB sample 245 (1-based) -> WAV / WAIB / TLNB / EVTB.
constexpr unsigned char targetGuid[16] = {
    0x93,0xbb,0x80,0xf8,0xd1,0x60,0x6d,0x49,0x90,0x3d,0x14,0xa3,0x3d,0xf2,0xf1,0xf7
};
int64_t next = 0, began = 0;
bool reported = false, playing = false;
int played = 0, lastLookup = -2;

Method fm(const char *owner,const char *name,const char *args) {
    return api.method(api.klass(owner),name,args,"FMOD.RESULT");
}
bool okay(Method m,void *owner,void **args) {
    int result=-1;
    return owner && api.value(m,owner,result,args) && result==0;
}
limbus_managed::Ref box(const char *name, void *value) {
    auto *klass=api.klass(name);
    uint32_t alignment=0;
    if (!value || !klass || api.value_size(klass,&alignment)!=sizeof(value)) return {};
    auto hold=limbus_managed::retain(api.gc,api.object_new(klass));
    if (!hold) return {};
    auto *unboxed=api.unbox(hold->get());
    if (!unboxed) return {};
    memcpy(unboxed,&value,sizeof(value));
    return hold;
}
void poll(int64_t now) {
    if (now<next || played>=5) return;
    if (!began) began=now;
    if (now-began>240000) return;
    next=now+750;
    if (!array_length || !array_get) return;
    auto *manager=api.klass("FMODUnity.RuntimeManager");
    auto ready=api.method(manager,"get_IsInitialized","","System.Boolean",true);
    auto getter=api.method(manager,"get_StudioSystem","","FMOD.Studio.System",true);
    auto eventGet=fm("FMOD.Studio.System","getEventByID","FMOD.GUID,FMOD.Studio.EventDescription&");
    auto eventId=fm("FMOD.Studio.EventDescription","getID","FMOD.GUID&");
    auto *guidClass=api.klass("FMOD.GUID");
    uint32_t guidAlign=0;
    auto listInstances=fm("FMOD.Studio.EventDescription","getInstanceList","FMOD.Studio.EventInstance[]&");
    auto stateGet=fm("FMOD.Studio.EventInstance","getPlaybackState","FMOD.Studio.PLAYBACK_STATE&");
    const bool bound=ready&&getter&&eventGet&&eventId&&listInstances&&stateGet&&guidClass&&
        api.value_size(guidClass,&guidAlign)==sizeof(targetGuid)&&guidAlign<=alignof(uint64_t);
    if (!reported) {
        __android_log_print(ANDROID_LOG_INFO,"BybusVoiceRead","managed-read-api=%d",bound);
        reported=true;
    }
    if (!bound) return;
    bool initialized=false;
    if (!api.value(ready,nullptr,initialized) || !initialized) return;
    auto system=limbus_managed::retain(api.gc,api.call(getter));
    if (!system) return;
    alignas(uint64_t) unsigned char guid[16];
    memcpy(guid,targetGuid,sizeof(guid));
    void *eventValue=nullptr;void *eventArgs[]={guid,&eventValue};
    int lookup=-1;
    if (!api.value(eventGet,system->get(),lookup,eventArgs)) return;
    if (lookup!=lastLookup) {
        lastLookup=lookup;
        __android_log_print(ANDROID_LOG_INFO,"BybusVoiceRead","guid-event-lookup=%d",lookup);
    }
    if (lookup!=0 || !eventValue) return;
    auto event=box("FMOD.Studio.EventDescription",eventValue);
    alignas(uint64_t) unsigned char check[16]={};
    void *idArgs[]={check};
    if (!event || !okay(eventId,event->get(),idArgs) || memcmp(check,targetGuid,sizeof(check))) return;
    void *instanceArray=nullptr;void *instanceArgs[]={&instanceArray};
    if (!okay(listInstances,event->get(),instanceArgs)) return;
    auto instances=limbus_managed::retain(api.gc,instanceArray);
    int count=0;
    if (!instances || !api.value(array_length,instances->get(),count) || count<0 || count>8) return;
    bool current=false;
    for (int i=0;i<count;++i) {
        void *args[]={&i};
        auto instance=limbus_managed::retain(api.gc,api.call(array_get,instances->get(),args));
        int state=-1;void *stateArgs[]={&state};
        // FMOD_STUDIO_PLAYBACK_PLAYING = 0.
        if (instance && okay(stateGet,instance->get(),stateArgs) && state==0) current=true;
    }
    if (current != playing) {
        playing=current;
        if (playing) ++played;
        __android_log_print(ANDROID_LOG_INFO,"BybusVoiceRead","target-playing=%d observed=%d",playing,played);
    }
    next=now+200;
}
} // namespace voice_read_trace
