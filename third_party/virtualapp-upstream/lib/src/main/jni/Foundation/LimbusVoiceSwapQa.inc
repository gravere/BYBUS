/* Private read-only inspection of the verified dialogue's actual mixer route.
 * No new patch of game code, no bank or sample load, no mixer/voice mutation.
 * Called via the existing render observer; all inspected FMOD handles go
 * back through their registered managed API, never through raw dereference.
 */
namespace voice_swap_qa {
using voice_read_trace::box;
using voice_read_trace::fm;
using voice_read_trace::okay;
using Ref=limbus_managed::Ref;

struct Methods {
    Method studio=nullptr, ready=nullptr, eventById=nullptr, events=nullptr, eventId=nullptr;
    Method state=nullptr, eventGroup=nullptr, parentGroup=nullptr, banks=nullptr, buses=nullptr;
    Method bankCount=nullptr, bankState=nullptr, busGroup=nullptr, groupVolume=nullptr, groupPitch=nullptr;
    Method groupMute=nullptr, groupPaused=nullptr, groupDspCount=nullptr, groupDsp=nullptr, dspType=nullptr;
    int fader=-1,mixer=-1;
} m;
int64_t next=0, nextFull=0;
std::string selection, token, lastReport;
void *lastEvent=nullptr, *lastGroup=nullptr, *lastParent=nullptr;
bool stoppedChecked=false, survived=false;

void report(const char *s) {
    if (token.empty()||lastReport==s) return;
    hot_portrait::ask(token+"|"+s,"voice-qa-report-v2");
    lastReport=s;
}
void *rawHandle(void *object,const char *type) {
    auto c=api.klass(type);
    uint32_t align=0;
    if(!object||!c||api.value_size(c,&align)!=sizeof(void *))return nullptr;
    void *value=nullptr;
    const auto raw=api.unbox(object);
    if(raw)memcpy(&value,raw,sizeof(value));
    return value;
}
void *parent(void *g) {
    auto child=box("FMOD.ChannelGroup",g);
    void *result=nullptr;void *args[]={&result};
    return child&&okay(m.parentGroup,child->get(),args)&&result!=g?result:nullptr;
}
int state(void *e) {
    int value=-1;void *args[]={&value};
    return okay(m.state,e,args)?value:-1;
}
bool bind() {
    auto c=api.klass("FMODUnity.RuntimeManager");
    m.studio=api.method(c,"get_StudioSystem","","FMOD.Studio.System",true);
    m.ready=api.method(c,"get_IsInitialized","","System.Boolean",true);
    m.eventById=fm("FMOD.Studio.System","getEventByID","FMOD.GUID,FMOD.Studio.EventDescription&");
    m.events=fm("FMOD.Studio.EventDescription","getInstanceList","FMOD.Studio.EventInstance[]&");
    m.eventId=fm("FMOD.Studio.EventDescription","getID","FMOD.GUID&");
    m.state=fm("FMOD.Studio.EventInstance","getPlaybackState","FMOD.Studio.PLAYBACK_STATE&");
    m.eventGroup=fm("FMOD.Studio.EventInstance","getChannelGroup","FMOD.ChannelGroup&");
    m.parentGroup=fm("FMOD.ChannelGroup","getParentGroup","FMOD.ChannelGroup&");
    m.banks=fm("FMOD.Studio.System","getBankList","FMOD.Studio.Bank[]&");
    m.buses=fm("FMOD.Studio.Bank","getBusList","FMOD.Studio.Bus[]&");
    m.bankCount=fm("FMOD.Studio.Bank","getBusCount","System.Int32&");
    m.bankState=fm("FMOD.Studio.Bank","getLoadingState","FMOD.Studio.LOADING_STATE&");
    m.busGroup=fm("FMOD.Studio.Bus","getChannelGroup","FMOD.ChannelGroup&");
    m.groupVolume=fm("FMOD.ChannelGroup","getVolume","System.Single&");
    m.groupPitch=fm("FMOD.ChannelGroup","getPitch","System.Single&");
    m.groupMute=fm("FMOD.ChannelGroup","getMute","System.Boolean&");
    m.groupPaused=fm("FMOD.ChannelGroup","getPaused","System.Boolean&");
    m.groupDspCount=fm("FMOD.ChannelGroup","getNumDSPs","System.Int32&");
    m.groupDsp=fm("FMOD.ChannelGroup","getDSP","System.Int32,FMOD.DSP&");
    m.dspType=fm("FMOD.DSP","getType","FMOD.DSP_TYPE&");
    auto dspEnum=api.klass("FMOD.DSP_TYPE");
    auto literal=[&](const char *key,int &value) {
        auto f=dspEnum?api.field(dspEnum,key):nullptr;
        if(f&&(api.field_flags(f)&0x50u)==0x50u)api.static_value(f,&value);
    };
    literal("FADER",m.fader);literal("MIXER",m.mixer);
    uint32_t align=0;
    auto guid=api.klass("FMOD.GUID");
    return m.studio&&m.ready&&m.eventById&&m.events&&m.eventId&&m.state&&m.eventGroup&&m.parentGroup&&
        guid&&api.value_size(guid,&align)==sizeof(voice_read_trace::targetGuid)&&align<=alignof(uint64_t);
}
int arrayCount(const Ref &r,int max) {
    int n=-1;
    return r&&array_length&&array_get&&api.value(array_length,r->get(),n)&&n>=0&&n<=max?n:-1;
}
int nearestStudioBus(void *studio,void **chain,size_t depth) {
    void *bankArray=nullptr;void *args[]={&bankArray};
    if(!okay(m.banks,studio,args)||!bankArray)return -1;
    auto banks=limbus_managed::retain(api.gc,bankArray);
    const auto n=arrayCount(banks,1024);
    if(n<1)return -1;
    int total=0,nearest=static_cast<int>(depth);
    for(int i=0;i<n;++i) {
        auto bank=limbus_managed::retain(api.gc,element(banks->get(),i));
        if(!bank)return -1;
        int count=-1;void *countArgs[]={&count};
        if(!okay(m.bankCount,bank->get(),countArgs)) {
            int s=-1;void *sArgs[]={&s};
            if(okay(m.bankState,bank->get(),sArgs)&&s>=0&&s<=4&&s!=3)continue;
            return -1;
        }
        if(!count)continue;
        if(count<0||count>128||(total+=count)>256)return -1;
        void *busArray=nullptr;void *out[]={&busArray};
        if(!okay(m.buses,bank->get(),out))return -1;
        auto buses=limbus_managed::retain(api.gc,busArray);
        if(arrayCount(buses,128)!=count)return -1;
        for(int j=0;j<count;++j) {
            auto bus=limbus_managed::retain(api.gc,element(buses->get(),j));
            void *g=nullptr;void *gArgs[]={&g};
            if(!bus||!okay(m.busGroup,bus->get(),gArgs)||!g)continue;
            auto p=std::find(chain,chain+depth,g);
            if(p!=chain+depth)nearest=std::min(nearest,static_cast<int>(p-chain));
        }
    }
    return nearest==static_cast<int>(depth)?-1:nearest;
}
int controls(void *g) {
    auto group=box("FMOD.ChannelGroup",g);
    if(!group)return -1;
    float volume=-1,pitch=-1;bool muted=true,paused=true;int dspCount=-1;
    void *v[]={&volume},*p[]={&pitch},*u[]={&muted},*s[]={&paused},*d[]={&dspCount};
    auto o=group->get();
    if(!okay(m.groupVolume,o,v)||!okay(m.groupPitch,o,p)||!okay(m.groupMute,o,u)||!okay(m.groupPaused,o,s)||
        !okay(m.groupDspCount,o,d)||dspCount<1||dspCount>8||m.fader<0)return -1;
    if(std::abs(volume-1.0f)>=0.0005f||std::abs(pitch-1.0f)>=0.0005f||muted||paused)return 0;
    for(int i=0;i<dspCount;++i) {
        void *handle=nullptr;void *args[]={&i,&handle};
        if(!okay(m.groupDsp,o,args))return -1;
        auto dsp=box("FMOD.DSP",handle);
        int type=-1;void *typeArgs[]={&type};
        if(!dsp||!okay(m.dspType,dsp->get(),typeArgs)||type<0)return -1;
        if(type!=m.fader&&type!=m.mixer)return 0;
    }
    return 1;
}
void poll(int64_t now) {
    if(now<next)return;
    next=now+550;
    const auto wire=hot_portrait::ask("","voice-qa-selection-v2");
    const auto delimiter=wire.find('|');
    if(wire!=selection) {
        selection=wire;token=delimiter==std::string::npos?"":wire.substr(0,delimiter);
        lastEvent=nullptr;lastGroup=nullptr;lastParent=nullptr;stoppedChecked=false;survived=false;
        lastReport.clear();nextFull=0;
    }
    if(delimiter==std::string::npos||delimiter+1==wire.size()) {report("unselected");return;}
    static const bool bound=bind();
    if(!bound) {report("bind-signature");return;}
    bool ready=false;
    if(!api.value(m.ready,nullptr,ready)||!ready) {report("not-ready");return;}
    auto studio=limbus_managed::retain(api.gc,api.call(m.studio));
    if(!studio) {report("not-ready");return;}
    alignas(uint64_t) unsigned char guid[16];
    memcpy(guid,voice_read_trace::targetGuid,sizeof(guid));
    void *desc=nullptr;void *descArgs[]={guid,&desc};
    if(!okay(m.eventById,studio->get(),descArgs)||!desc) {report("mixer-await-stock");return;}
    auto description=box("FMOD.Studio.EventDescription",desc);
    alignas(uint64_t) unsigned char verify[16]={};void *idArgs[]={verify};
    if(!description||!okay(m.eventId,description->get(),idArgs)||memcmp(guid,verify,sizeof(guid)))return;
    void *events=nullptr;void *eventArgs[]={&events};
    if(!okay(m.events,description->get(),eventArgs))return;
    auto list=limbus_managed::retain(api.gc,events);
    const auto n=arrayCount(list,8);
    Ref playing;
    bool previousStopped=false;
    for(int i=0;i<n;++i) {
        auto e=limbus_managed::retain(api.gc,element(list->get(),i));
        if(!e)continue;
        const int s=state(e->get());
        if(s==0) {
            if(playing) {report("mixer-ambiguous");return;}
            playing=std::move(e);
        } else if(s==2&&lastEvent&&rawHandle(e->get(),"FMOD.Studio.EventInstance")==lastEvent)
            previousStopped=true;
    }
    if(!playing) {
        if(previousStopped&&!stoppedChecked&&lastGroup) {
            survived=lastParent&&parent(lastGroup)==lastParent;
            stoppedChecked=true;
            __android_log_print(ANDROID_LOG_INFO,"BybusVoiceSwap","core-parent-live-after-stock-stop=%d",survived);
        }
        if(lastReport.empty())report("mixer-await-stock");
        return;
    }
    const auto current=rawHandle(playing->get(),"FMOD.Studio.EventInstance");
    if(!current||now<nextFull)return;
    nextFull=now+1800;
    void *eventGroup=nullptr;void *groupArgs[]={&eventGroup};
    if(!okay(m.eventGroup,playing->get(),groupArgs)||!eventGroup) {report("mixer-parent");return;}
    void *chain[6]={parent(eventGroup)};
    if(!chain[0]) {report("mixer-parent");return;}
    size_t d=1;
    while(d<sizeof(chain)/sizeof(chain[0])) {
        auto g=parent(chain[d-1]);
        if(!g||std::find(chain,chain+d,g)!=chain+d)break;
        chain[d++]=g;
    }
    const int hop=nearestStudioBus(studio->get(),chain,d);
    const int neutral=controls(chain[0]);
    const auto above=d>1?chain[1]:nullptr;
    const bool same=lastGroup&&lastGroup==chain[0]&&lastParent==above;
    __android_log_print(ANDROID_LOG_INFO,"BybusVoiceSwap",
        "stock-only neutral-proof=%d nearest-studio-hop=%d distinct-event=%d same-group=%d stop-readback=%d",
        neutral,hop,lastEvent&&lastEvent!=current,same,survived&&same);
    if(current!=lastEvent||!same) {stoppedChecked=false;survived=false;}
    lastEvent=current;lastGroup=chain[0];lastParent=above;
    report(hop<0?"mixer-no-bus":neutral<0?"mixer-ancestor-controls-unproven":
        neutral?"mixer-ancestor-neutral":"mixer-ancestor-nonneutral");
}
} // namespace voice_swap_qa
