// Render-thread FMOD adapter. A WAV may replace only an already-playing, uniquely
// identified voice or effect occurrence. No bank mutation, listener hooks or global mixer writes.
namespace skin_voice {
using namespace music_scene_trace;
using title_music::Backend;
using title_music::handle;
using limbus_managed::Ref;
struct Event {std::string name;Ref descriptor;int64_t retry;void *seen;};
struct State {
    title_music::Api a;
    Backend audio{a};
    const Method count=method("FMOD.Studio.EventDescription","getInstanceCount","System.Int32&","FMOD.RESULT");
    const Method position=method("FMOD.Studio.EventInstance","getTimelinePosition","System.Int32&","FMOD.RESULT");
    const Method once=method("FMOD.Studio.EventDescription","isOneshot","System.Boolean&","FMOD.RESULT");
    const bool available=a.bound()&&a.oneShot;
    int64_t check=0,scan=0;
    std::string version;
    std::vector<Event> events;
    size_t cursor=0;
    bool reportedBinding=false,reportedLive=false,reportedTail=false;
    int64_t clipEnd=0;
    // A short one-shot finishing must not fade the remaining stock dialogue
    // back in. Retain only its gain ticket, never the channel or a whole bus.
    struct Tail { Ref instance; void *description; float gain; int64_t deadline; int32_t positionMs; };
    std::vector<Tail> tails;
    enum Phase {Idle,Loading,Starting,Playing} phase=Idle;
    void reset() {
        audio.cancel();audio.restore();audio.instance.reset();audio.core.reset();audio.description=nullptr;
        phase=Idle;
        clipEnd=0;
    }
    int32_t timeline(const Ref &item) {
        int32_t ms=-1; void *args[]={&ms};
        return position && ok(position,item->get(),args) ? ms : -1;
    }
    void retireTails(int64_t now,bool all) {
        for(auto i=tails.begin();i!=tails.end();) {
            if(!all && now<i->deadline && live(i->instance,i->description)) {
                const auto ms=timeline(i->instance);
                if(ms<0 || i->positionMs<0 || ms>=i->positionMs-50) {
                    if(ms>=0)i->positionMs=ms;
                    ++i;continue;
                }
            }
            Backend ticket{a};
            ticket.restoreInstance=i->instance;
            ticket.restoreDescription=i->description;
            ticket.original=i->gain;
            ticket.restore(); // revalidates the exact instance, event and owned gain
            i=tails.erase(i);
        }
    }
    void finish(int64_t now) {
        // A failed open, early channel loss or change made by the game must
        // roll back immediately. Only a completed replacement gets a tail.
        if(clipEnd && now>=clipEnd-90 && audio.restoreInstance && tails.size()<4) {
            float gain=-1,finalGain=-1;
            void *get[]={&gain,&finalGain};
            if(ok(a.gain,audio.restoreInstance->get(),get)&&limbus_music::mayRestoreGain(0,gain)) {
                tails.push_back({audio.restoreInstance,audio.restoreDescription,audio.original,
                                 now+90000,timeline(audio.restoreInstance)});
                audio.restoreInstance.reset();
                if(!reportedTail){
                    reportedTail=true;
                    __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-voice-tail-held");
                }
            }
        }
        reset();
    }
    void refresh(int64_t now) {
        if(now<check)return;
        check=now+950;
        const auto id=hot_portrait::ask("","skin-generation");
        if(id==version)return;
        reset();retireTails(now,true);version=id;events.clear();cursor=0;
        reportedBinding=reportedLive=reportedTail=false;
        if(id.empty())return;
        for(int page=0;page<128;++page) {
            const auto line=hot_portrait::ask(std::to_string(page),"skin-voices");
            if(line.empty())break;
            for(size_t i=0;i<line.size();) {
                const auto cut=line.find('|',i);
                auto name=line.substr(i,cut-i);
                if(!name.empty()&&name.size()<=120)events.push_back({name,{},0,nullptr});
                if(cut==std::string::npos)break;
                i=cut+1;
            }
        }
        if(!events.empty())__android_log_print(ANDROID_LOG_INFO,"BybusMods",
            "skin-voice-index events=%zu counts=%d",events.size(),count?1:0);
    }
    bool live(const Ref &item,void *expected) {
        bool valid=false;
        void *desc=nullptr;
        int32_t state=-1;
        void *d[]={&desc},*s[]={&state};
        return item && api.value(a.valid,item->get(),valid)&&valid&&
            ok(a.stockDesc,item->get(),d)&&desc==expected&&ok(a.state,item->get(),s)&&state==a.playing;
    }
    void tick(int64_t now,bool muted) {
        if(!available||now<scan)return;
        if(!limbus_mods::active()){
            if(phase!=Idle||!tails.empty()){reset();retireTails(now,true);}
            return;
        }
        scan=now+(count?32:48);
        refresh(now);
        if(events.empty())return;
        bool ready=false,focused=false;
        if(muted||!api.value(a.focused,nullptr,focused)||!focused||!api.value(a.ready,nullptr,ready)||!ready){
            reset();retireTails(now,true);scan=now+400;return;
        }
        retireTails(now,false);
        audio.now=now;
        if(phase!=Idle){
            if(!live(audio.instance,audio.description)){reset();return;}
            if(phase==Loading) {
                auto p=audio.prepare({});
                if(p==limbus_music::Prepare::Pending)return;
                if(p!=limbus_music::Prepare::Ready||!audio.silenceOriginal({})){reset();return;}
                phase=Starting;
            }
            if(phase==Starting){
                auto result=audio.start();
                if(result==limbus_music::Start::Failed){reset();return;}
                if(result==limbus_music::Start::Playing){
                    phase=Playing;
                    uint32_t length=0;
                    void *duration[]={&length,&a.ms};
                    if(a.ms&&a.duration&&audio.sound&&ok(a.duration,audio.sound->get(),duration)
                       &&length>0&&length<=600000)clipEnd=now+length;
                    __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-voice-start");
                }
            } else if(!audio.healthy())finish(now);
            return;
        }
        if(tails.size()>=4)return;
        auto studio=limbus_managed::retain(api.gc,api.call(a.studio));
        if(!studio)return;
        const auto size=std::min<size_t>(events.size(),count?20:5);
        for(size_t i=0;i<size;++i) {
            Event &e=events[cursor++%events.size()];
            if(!e.descriptor) {
                if(now<e.retry)continue;
                // The title opens before the game loads its voice banks. A bank
                // becoming available at the lobby should not miss the first line.
                e.retry=now+3500;
                void *desc=nullptr;
                Root path(api.string_new(("event:/"+e.name).c_str()));
                if(!path.valid())continue;
                void *findArgs[]={path.reference->get(),&desc};
                if(!ok(a.event,studio->get(),findArgs))continue;
                auto candidate=box("FMOD.Studio.EventDescription",desc);
                if(!candidate)continue;
                if(once){
                    bool one=false;void *mode[]={&one};
                    if(!ok(once,candidate->get(),mode)||!one)continue;
                }
                e.descriptor=candidate;
                if(!reportedBinding){
                    reportedBinding=true;
                    __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-voice-resolved");
                }
            }
            if(count){
                int32_t n=0;void *nargs[]={&n};
                if(!ok(count,e.descriptor->get(),nargs)){e.descriptor.reset();e.seen=nullptr;continue;}
                if(n==0)e.seen=nullptr;
                if(n!=1)continue;
            }
            void *list=nullptr;void *refs[]={&list};
            if(!ok(a.events,e.descriptor->get(),refs)){e.descriptor.reset();e.seen=nullptr;continue;}
            Root arr(list);int32_t length=0,index=0;
            if(!arr.valid()){e.seen=nullptr;continue;}
            if(!api.value(array_length,arr.reference->get(),length))continue;
            if(length==0)e.seen=nullptr;
            if(length!=1)continue;
            void *args[]={&index};
            auto item=limbus_managed::retain(api.gc,api.call(array_get,arr.reference->get(),args));
            auto current=handle(item,"FMOD.Studio.EventInstance");
            auto desc=handle(e.descriptor,"FMOD.Studio.EventDescription");
            if(!current||!desc||e.seen==current||!live(item,desc))continue;
            e.seen=current;
            if(!reportedLive){
                reportedLive=true;
                __android_log_print(ANDROID_LOG_INFO,"BybusMods","skin-voice-instance");
            }
            int32_t ms=0;void *when[]={&ms};
            if(position&&ok(position,item->get(),when)&&ms>300)continue;
            const auto file=hot_portrait::ask(e.name,"skin-voice");
            if(file.empty()||hot_portrait::ask("","skin-generation")!=version)return;
            audio.file=file;audio.instance=item;audio.description=desc;
            audio.core=limbus_managed::retain(api.gc,api.call(a.core));
            audio.customMode=a.oneShot;
            phase=Loading;
            if(audio.prepare({})==limbus_music::Prepare::Failed)reset();
            return;
        }
    }
};
void poll(int64_t now,bool muted) {
    static State state;
    state.tick(now,muted);
}
}
